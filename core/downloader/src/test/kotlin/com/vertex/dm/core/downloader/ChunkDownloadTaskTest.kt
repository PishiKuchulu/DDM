package com.vertex.dm.core.downloader

import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.downloader.engine.ChunkDownloadTask
import com.vertex.dm.core.downloader.engine.UnlimitedRateLimiter
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

/**
 * Real-HTTP integration tests for [ChunkDownloadTask] against MockWebServer.
 * Every server behavior the engine relies on is pinned down here:
 * 206 resume, 200-on-range (source changed), 416 semantics, misaligned
 * Content-Range, redirects, truncated bodies and over-long bodies.
 */
class ChunkDownloadTaskTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    /** Pure-ASCII body: 100 characters == exactly 100 bytes on the wire. */
    private val chunkBody = "abcdefghijklmnopqrstuvwxyz".repeat(4).take(100)
    private fun bytes(s: String) = s.toByteArray()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = server.url("/file.bin").toString()

    /** assertThrows for suspend blocks. */
    private suspend fun assertThrowsSuspend(type: KClass<out Throwable>, block: suspend () -> Unit) {
        val thrown = runCatching { block() }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(type.java)
    }

    private fun openPart(file: File): com.vertex.dm.core.storage.SeekablePart {
        val raf = java.io.RandomAccessFile(file, "rw")
        return com.vertex.dm.core.storage.ChannelSeekablePart(raf.channel, raf.channel) {
            runCatching { raf.close() }
        }
    }

    private fun task(
        startByte: Long = 0,
        endByte: Long = 99,
        alreadyDownloaded: Long = 0,
        tempFile: File = tmp.newFile(),
        etag: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = ChunkDownloadTask(
        client = client,
        url = url(),
        userAgent = "VertexTest/1.0",
        referrer = null,
        extraHeaders = extraHeaders,
        chunkIndex = 0,
        startByte = startByte,
        endByte = endByte,
        alreadyDownloaded = alreadyDownloaded,
        part = openPart(tempFile),
        etag = etag,
        rateLimiter = UnlimitedRateLimiter,
        callRegistry = null,
    )

    // --------------------------------------------------------------- 206

    @Test
    fun `206 with matching range writes exactly the requested bytes`() = runTest {
        val body = chunkBody.substring(50, 100)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 50-99/100")
                .setBody(body),
        )
        val file = tmp.newFile()
        val progress = mutableListOf<Long>()
        val outcome = task(startByte = 50, endByte = 99, tempFile = file).execute(
            isCanceled = { false },
            onProgress = { progress.add(it) },
        )
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(50))
        assertThat(file.readBytes()).isEqualTo(bytes(body))
        assertThat(progress.last()).isEqualTo(50)
        // Range header actually requested
        val recorded = server.takeRequest()
        assertThat(recorded.getHeader("Range")).isEqualTo("bytes=50-99")
        assertThat(recorded.getHeader("User-Agent")).isEqualTo("VertexTest/1.0")
    }

    @Test
    fun `resume appends at alreadyDownloaded offset keeping earlier bytes`() = runTest {
        // First 10 bytes already on disk from a previous attempt.
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody.substring(0, 10)))
        val rest = chunkBody.substring(10)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-99/100")
                .setBody(rest),
        )
        val outcome = task(alreadyDownloaded = 10, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    @Test
    fun `misaligned 206 content-range triggers restart from zero`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-89/90")
                .setBody(chunkBody.substring(0, 90)),
        )
        val outcome = task(startByte = 10, endByte = 99).execute(
            isCanceled = { false },
            onProgress = {},
        )
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.RestartFromZero)
    }

    // --------------------------------------------------------------- 200

    @Test
    fun `200 answering a range request beyond zero triggers restart`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(chunkBody))
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody.substring(0, 25)))
        val outcome = task(alreadyDownloaded = 25, tempFile = file).execute(
            isCanceled = { false },
            onProgress = {},
        )
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.RestartFromZero)
    }

    @Test
    fun `200 on fresh request streams whole body`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Length", "100")
                .setBody(chunkBody),
        )
        val file = tmp.newFile()
        val outcome = task(tempFile = file).execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    @Test
    fun `body longer than the chunk range is capped at expected size`() = runTest {
        // A single-chunk plan for a 100-byte file, but the server streams 150.
        val longBody = chunkBody + chunkBody.substring(0, 50)
        server.enqueue(MockResponse().setResponseCode(200).setBody(longBody))
        val file = tmp.newFile()
        val outcome = task(tempFile = file).execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.length()).isEqualTo(100)
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    @Test
    fun `unknown size streams until eof`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody(chunkBody, 16))
        val file = tmp.newFile()
        val outcome = task(endByte = -1, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    // --------------------------------------------------------------- 416

    @Test
    fun `416 while resuming triggers restart from zero`() = runTest {
        server.enqueue(MockResponse().setResponseCode(416))
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody.substring(0, 10)))
        val outcome = task(alreadyDownloaded = 10, tempFile = file).execute(
            isCanceled = { false },
            onProgress = {},
        )
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.RestartFromZero)
    }

    @Test
    fun `416 on fresh request is fatal range not satisfiable`() = runTest {
        server.enqueue(MockResponse().setResponseCode(416))
        assertThrowsSuspend(VertexError.RangeNotSatisfiable::class) {
            task().execute(isCanceled = { false }, onProgress = {})
        }
    }

    // ----------------------------------------------------------- failures

    @Test
    fun `500 maps to server error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        assertThrowsSuspend(VertexError.ServerError::class) {
            task().execute(isCanceled = { false }, onProgress = {})
        }
    }

    @Test
    fun `404 maps to link expired`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertThrowsSuspend(VertexError.LinkExpired::class) {
            task().execute(isCanceled = { false }, onProgress = {})
        }
    }

    @Test
    fun `407 proxy auth surfaces as ProtocolException before the task mapping runs`() = runTest {
        // AUD-598: a 407 never reaches the task's status mapping — OkHttp
        // itself throws ProtocolException ("Received HTTP_PROXY_AUTH (407)
        // code while not using proxy") when no proxy authenticator is
        // configured, so execute() propagates it raw. At engine level
        // ErrorMapper turns an IOException into NetworkLost (retryable);
        // there is no dedicated proxy-auth error type.
        server.enqueue(MockResponse().setResponseCode(407))
        val thrown = runCatching {
            task().execute(isCanceled = { false }, onProgress = {})
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(java.net.ProtocolException::class.java)
        assertThat(thrown!!.message).contains("407")
    }

    @Test
    fun `truncated body below expected size raises connection reset`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-99/100")
                .setBody(chunkBody.substring(0, 40)),
        )
        assertThrowsSuspend(VertexError.ConnectionReset::class) {
            task().execute(isCanceled = { false }, onProgress = {})
        }
    }

    @Test
    fun `extra headers reach the server`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-99/100")
                .setBody(chunkBody),
        )
        task(
            tempFile = tmp.newFile(),
            extraHeaders = mapOf("X-Custom" to "yes"),
            etag = "\"v1\"",
        ).execute(isCanceled = { false }, onProgress = {})
        val recorded = server.takeRequest()
        assertThat(recorded.getHeader("X-Custom")).isEqualTo("yes")
        assertThat(recorded.getHeader("If-Range")).isEqualTo("\"v1\"")
    }

    // ---------------------------------------------------------- redirects

    @Test
    fun `cross-path redirect is followed and range preserved`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "/final.bin"),
        )
        val body = chunkBody.substring(50)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 50-99/100")
                .setBody(body),
        )
        val file = tmp.newFile()
        val outcome = task(startByte = 50, endByte = 99, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(50))
        assertThat(file.readBytes()).isEqualTo(bytes(body))
        assertThat(server.takeRequest().path).isEqualTo("/file.bin")
        assertThat(server.takeRequest().getHeader("Range")).isEqualTo("bytes=50-99")
    }

    // ------------------------------------------------------------ already complete

    @Test
    fun `fully downloaded chunk short-circuits without a request`() = runTest {
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody))
        val outcome = task(alreadyDownloaded = 100, tempFile = file).execute(
            isCanceled = { false },
            onProgress = {},
        )
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(server.requestCount).isEqualTo(0)
    }

    // ------------------------------------------------------------ stale bytes

    @Test
    fun `truncated part file restarts the chunk from zero`() = runTest {
        // DB claims 50 bytes, but only 10 survived on disk (cache eviction).
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody.substring(0, 10)))
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-99/100")
                .setBody(chunkBody),
        )
        val outcome = task(alreadyDownloaded = 50, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
        assertThat(server.takeRequest().getHeader("Range")).isEqualTo("bytes=0-99")
    }

    @Test
    fun `missing part file restarts the chunk from zero`() = runTest {
        val file = File(tmp.root, "gone.part")
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(chunkBody),
        )
        val outcome = task(alreadyDownloaded = 50, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
        assertThat(server.takeRequest().getHeader("Range")).isEqualTo("bytes=0-99")
    }

    @Test
    fun `db claims complete but part file is gone restarts the chunk`() = runTest {
        val file = File(tmp.root, "gone2.part")
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(chunkBody),
        )
        val outcome = task(alreadyDownloaded = 100, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    @Test
    fun `stale bytes beyond the trusted offset are truncated`() = runTest {
        // A previous failed attempt left 100 bytes; trusted offset is 10.
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody))
        val rest = chunkBody.substring(10)
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-99/100")
                .setBody(rest),
        )
        val outcome = task(alreadyDownloaded = 10, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    // AUD-574: a 206 without Content-Range cannot be trusted to resume.

    @Test
    fun `206 without content-range restarts from zero when resuming`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(chunkBody.substring(50)),
        )
        val file = tmp.newFile()
        file.writeBytes(bytes(chunkBody.substring(0, 50)))
        val outcome = task(startByte = 50, endByte = 99, alreadyDownloaded = 0, tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        // rangeStart is 50 (> 0) and the response carries no Content-Range.
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.RestartFromZero)
    }

    @Test
    fun `206 without content-range on a fresh request streams normally`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setBody(chunkBody),
        )
        val file = tmp.newFile()
        val outcome = task(tempFile = file)
            .execute(isCanceled = { false }, onProgress = {})
        assertThat(outcome).isEqualTo(ChunkDownloadTask.Outcome.Completed(100))
        assertThat(file.readBytes()).isEqualTo(bytes(chunkBody))
    }

    // AUD-598: a write failure is an error, never a false Completed.

    @Test
    fun `unwritable part file fails instead of completing`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-99/100")
                .setBody(chunkBody),
        )
        val dirAsFile = tmp.newFolder()
        val thrown = runCatching {
            task(tempFile = dirAsFile).execute(isCanceled = { false }, onProgress = {})
        }.exceptionOrNull()
        // The write failed loudly; no Completed outcome was produced.
        assertThat(thrown).isNotNull()
    }
}
