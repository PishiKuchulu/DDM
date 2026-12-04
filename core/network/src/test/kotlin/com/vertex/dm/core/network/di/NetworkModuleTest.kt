package com.vertex.dm.core.network.di

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.util.HostValidator
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * AUD-561/562, RT-01/RT-02: the redirect interceptor re-validates every hop.
 * The two MockWebServers are addressed by different host spellings of the
 * same loopback interface ("127.0.0.1" vs "localhost"), which the
 * interceptor treats as a cross-host hop; HostValidator rejects both as
 * non-public, which is exactly the private-host refusal under test.
 */
class NetworkModuleTest {

    private lateinit var serverA: MockWebServer
    private lateinit var serverB: MockWebServer

    @Before
    fun setUp() {
        serverA = MockWebServer().also { it.start() }
        serverB = MockWebServer().also { it.start() }
    }

    @After
    fun tearDown() {
        serverA.shutdown()
        serverB.shutdown()
    }

    private fun clientWith(check: ((String) -> Boolean)?) =
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .addNetworkInterceptor(RedirectHeaderStripInterceptor(check))
            .build()

    private fun ipUrl(server: MockWebServer, path: String): String =
        server.url(path).toString().replace("localhost", "127.0.0.1")

    private fun redirectDispatcher(targetUrl: String, body: String = "target-body") =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.path?.substringBefore('?')) {
                    "/start" -> MockResponse().setResponseCode(302)
                        .setHeader("Location", targetUrl)
                    "/target" -> MockResponse().setResponseCode(200).setBody(body)
                    else -> MockResponse().setResponseCode(404)
                }
        }

    @Test
    fun `redirect to private host throws mentioning the host`() {
        serverA.dispatcher = redirectDispatcher(serverB.url("/target").toString())
        val client = clientWith(HostValidator::validateUrl)
        val request = Request.Builder().url(ipUrl(serverA, "/start")).build()
        val thrown = assertThrows(IOException::class.java) { client.newCall(request).execute() }
        assertThat(thrown.message).contains("localhost")
        // The follow-up was refused before it was issued: B saw nothing.
        assertThat(serverB.requestCount).isEqualTo(0)
    }

    @Test
    fun `same host redirect succeeds`() {
        serverA.dispatcher = redirectDispatcher(serverA.url("/target").toString())
        val client = clientWith(HostValidator::validateUrl)
        client.newCall(Request.Builder().url(serverA.url("/start")).build()).execute().use {
            assertThat(it.isSuccessful).isTrue()
            assertThat(it.body?.string()).isEqualTo("target-body")
        }
    }

    @Test
    fun `cross host redirect drops referer`() {
        serverA.dispatcher = redirectDispatcher(serverB.url("/target").toString())
        serverB.dispatcher = redirectDispatcher(serverB.url("/target").toString())
        val client = clientWith { true }
        val request = Request.Builder()
            .url(ipUrl(serverA, "/start"))
            .header("Referer", "https://example.com/secret-download")
            .header("Cookie", "session=abc")
            .build()
        client.newCall(request).execute().use {
            assertThat(it.isSuccessful).isTrue()
            assertThat(it.body?.string()).isEqualTo("target-body")
        }
        val followUp = serverB.takeRequest(5, TimeUnit.SECONDS)
        assertThat(followUp).isNotNull()
        assertThat(followUp!!.getHeader("Referer")).isNull()
        assertThat(followUp.getHeader("Cookie")).isNull()
    }

    @Test
    fun `same host redirect keeps referer`() {
        serverA.dispatcher = redirectDispatcher(serverA.url("/target").toString())
        val client = clientWith { true }
        val request = Request.Builder()
            .url(serverA.url("/start"))
            .header("Referer", "https://example.com/secret-download")
            .build()
        client.newCall(request).execute().use { assertThat(it.isSuccessful).isTrue() }
        // The follow-up is the second request A received.
        serverA.takeRequest(5, TimeUnit.SECONDS)
        val followUp = serverA.takeRequest(5, TimeUnit.SECONDS)
        assertThat(followUp).isNotNull()
        assertThat(followUp!!.getHeader("Referer")).isEqualTo("https://example.com/secret-download")
    }
}
