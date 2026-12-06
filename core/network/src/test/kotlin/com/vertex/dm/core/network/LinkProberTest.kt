package com.vertex.dm.core.network

import com.vertex.dm.core.common.errors.VertexError
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Real-HTTP integration tests for [LinkProber]: the `Range: bytes=0-0`
 * strategy, Content-Range size extraction, Content-Disposition naming
 * (quoted + RFC 5987) and error mapping.
 */
class LinkProberTest {

    private lateinit var server: MockWebServer
    private lateinit var prober: LinkProber

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        // Loopback fixtures: bypass the SSRF host check (covered separately).
        prober = LinkProber(client) { true }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = server.url("/video.mp4").toString()

    @Test
    fun `206 answer proves range support and reports full size`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/123456")
                .setHeader("ETag", "\"abc\"")
                .setHeader("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT")
                .setHeader("Content-Type", "video/mp4")
                .setBody("x"),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.supportsRange).isTrue()
        assertThat(info.totalBytes).isEqualTo(123_456)
        assertThat(info.eTag).isEqualTo("\"abc\"")
        assertThat(info.mimeType).isEqualTo("video/mp4")
    }

    @Test
    fun `200 answer means no range support and uses content length`() = runTest {
        // A body of exactly 987 bytes → Content-Length: 987.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Accept-Ranges", "none")
                .setHeader("Content-Type", "application/zip")
                .setBody("a".repeat(987)),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.supportsRange).isFalse()
        assertThat(info.totalBytes).isEqualTo(987)
        assertThat(info.acceptRangesHeader).isFalse()
    }

    @Test
    fun `unknown size reported as -1`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setChunkedBody("whatever", 8),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.totalBytes).isEqualTo(-1)
        assertThat(info.supportsRange).isFalse()
    }

    @Test
    fun `quoted content-disposition filename wins over url`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setHeader("Content-Disposition", "attachment; filename=\"report final.pdf\"")
                .setBody("x"),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.fileName).isEqualTo("report final.pdf")
    }

    @Test
    fun `rfc5987 utf-8 filename star is decoded`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setHeader(
                    "Content-Disposition",
                    "attachment; filename=\"fallback.mp3\"; filename*=UTF-8''%D9%85%D9%88%D8%B2%DB%8C%DA%A9.mp3",
                )
                .setBody("x"),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.fileName).isEqualTo("موزیک.mp3")
    }

    @Test
    fun `url last segment used when no disposition header`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.fileName).isEqualTo("video.mp4")
    }

    @Test
    fun `404 fails with link expired`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        val result = prober.probe(url())
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VertexError.LinkExpired::class.java)
    }

    @Test
    fun `500 fails with server error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        val result = prober.probe(url())
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VertexError.ServerError::class.java)
    }

    @Test
    fun `416 is tolerated not treated as expired link`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(416)
                .setHeader("Content-Range", "bytes */10"),
        )
        val info = prober.probe(url()).getOrThrow()
        assertThat(info.supportsRange).isFalse()
        assertThat(info.totalBytes).isEqualTo(-1)
    }

    @Test
    fun `user agent header is sent when provided`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        prober.probe(url(), "Vertex/1.1").getOrThrow()
        val recorded = server.takeRequest()
        assertThat(recorded.getHeader("User-Agent")).isEqualTo("Vertex/1.1")
        assertThat(recorded.getHeader("Range")).isEqualTo("bytes=0-0")
    }

    @Test
    fun `cookies and custom headers reach the server`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        prober.probe(
            url(),
            headers = mapOf("Cookie" to "session=secret", "X-Custom" to "yes"),
        ).getOrThrow()
        val recorded = server.takeRequest()
        assertThat(recorded.getHeader("Cookie")).isEqualTo("session=secret")
        assertThat(recorded.getHeader("X-Custom")).isEqualTo("yes")
    }

    @Test
    fun `referrer is sent as Referer header`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        prober.probe(url(), referrer = "https://example.com/page").getOrThrow()
        assertThat(server.takeRequest().getHeader("Referer"))
            .isEqualTo("https://example.com/page")
    }

    @Test
    fun `explicit Referer header wins over referrer`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        prober.probe(
            url(),
            headers = mapOf("Referer" to "https://other.example/x"),
            referrer = "https://example.com/page",
        ).getOrThrow()
        assertThat(server.takeRequest().getHeader("Referer"))
            .isEqualTo("https://other.example/x")
    }

    @Test
    fun `401 without credentials fails as expired`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val result = prober.probe(url())
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VertexError.LinkExpired::class.java)
    }

    @Test
    fun `401 with credentials returns unknown metadata instead of failing`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val info = prober.probe(
            url(),
            headers = mapOf("Cookie" to "session=secret"),
        ).getOrThrow()
        assertThat(info.totalBytes).isEqualTo(-1)
        assertThat(info.supportsRange).isFalse()
    }

    @Test
    fun `cross-host redirect strips cookie and custom headers`() = runTest {
        val target = MockWebServer()
        target.start()
        try {
            target.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-0/10")
                    .setBody("x"),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .setHeader("Location", "http://127.0.0.1:${target.port}/video.mp4"),
            )
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addNetworkInterceptor(
                    com.vertex.dm.core.network.di.RedirectHeaderStripInterceptor(),
                )
                .build()
            val redirectingProber = LinkProber(client) { true }
            redirectingProber.probe(
                url(),
                "Vertex/1.1",
                headers = mapOf("Cookie" to "session=secret", "X-Custom" to "yes"),
            ).getOrThrow()
            val first = server.takeRequest()
            assertThat(first.getHeader("Cookie")).isEqualTo("session=secret")
            val redirected = target.takeRequest()
            assertThat(redirected.getHeader("Cookie")).isNull()
            assertThat(redirected.getHeader("X-Custom")).isNull()
            assertThat(redirected.getHeader("User-Agent")).isEqualTo("Vertex/1.1")
            assertThat(redirected.getHeader("Range")).isEqualTo("bytes=0-0")
        } finally {
            target.shutdown()
        }
    }

    @Test
    fun `same-host redirect keeps cookie`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/video.mp4"),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/10")
                .setBody("x"),
        )
        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .addNetworkInterceptor(
                com.vertex.dm.core.network.di.RedirectHeaderStripInterceptor(),
            )
            .build()
        val redirectingProber = LinkProber(client) { true }
        redirectingProber.probe(
            url(),
            headers = mapOf("Cookie" to "session=secret"),
        ).getOrThrow()
        server.takeRequest()
        assertThat(server.takeRequest().getHeader("Cookie")).isEqualTo("session=secret")
    }

    @Test
    fun `default host check rejects loopback urls`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("x"))
        val strictProber = LinkProber(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build(),
        )
        val result = strictProber.probe(url())
        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(VertexError.InvalidUrl::class.java)
        assertThat(server.requestCount).isEqualTo(0)
    }

    // Regression test for the reported 1.12.6 failure: a host 302s to its
    // own CDN on another host, and the CDN only serves the file to a
    // request carrying the session cookie. The fake hosts resolve to
    // loopback through a custom Dns, so no real DNS is involved.
    private fun cdnGatedOnCookie() = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse =
            if (request.getHeader("Cookie") == "session=secret") {
                MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-0/987654")
                    .setHeader("Content-Type", "video/mp4")
                    .setBody("x")
            } else {
                MockResponse().setResponseCode(403)
            }
    }

    private fun fakeHostDns() = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            if (hostname.endsWith("example.com") || hostname.endsWith("example.net")) {
                listOf(InetAddress.getByName("127.0.0.1"))
            } else {
                Dns.SYSTEM.lookup(hostname)
            }
    }

    @Test
    fun `same domain redirect to cookie gated cdn returns the size`() = runTest {
        val cdn = MockWebServer()
        cdn.start()
        try {
            cdn.dispatcher = cdnGatedOnCookie()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setResponseCode(302)
                        .setHeader(
                            "Location",
                            "http://cdn.example.com:${cdn.port}/video.mp4",
                        )
            }
            val client = OkHttpClient.Builder()
                .dns(fakeHostDns())
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addNetworkInterceptor(
                    com.vertex.dm.core.network.di.RedirectHeaderStripInterceptor(),
                )
                .build()
            val redirectingProber = LinkProber(client) { true }
            val info = redirectingProber.probe(
                "http://dl.example.com:${server.port}/video.mp4",
                headers = mapOf("Cookie" to "session=secret"),
            ).getOrThrow()
            assertThat(info.totalBytes).isEqualTo(987_654)
            assertThat(cdn.takeRequest().getHeader("Cookie")).isEqualTo("session=secret")
        } finally {
            cdn.shutdown()
        }
    }

    @Test
    fun `different domain redirect strips the cookie so the cdn refuses`() = runTest {
        val cdn = MockWebServer()
        cdn.start()
        try {
            cdn.dispatcher = cdnGatedOnCookie()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setResponseCode(302)
                        .setHeader(
                            "Location",
                            "http://cdn.example.net:${cdn.port}/video.mp4",
                        )
            }
            val client = OkHttpClient.Builder()
                .dns(fakeHostDns())
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addNetworkInterceptor(
                    com.vertex.dm.core.network.di.RedirectHeaderStripInterceptor(),
                )
                .build()
            val redirectingProber = LinkProber(client) { true }
            // The CDN answers 403 without the cookie; credentials were
            // supplied, so the prober reports unknown metadata instead of
            // failing — the size stays unknown, which is the visible symptom.
            val info = redirectingProber.probe(
                "http://dl.example.com:${server.port}/video.mp4",
                headers = mapOf("Cookie" to "session=secret"),
            ).getOrThrow()
            assertThat(info.totalBytes).isEqualTo(-1)
            assertThat(cdn.takeRequest().getHeader("Cookie")).isNull()
        } finally {
            cdn.shutdown()
        }
    }
}
