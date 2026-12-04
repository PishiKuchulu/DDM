package com.vertex.dm.core.downloader

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.downloader.media.MediaManifestDownloader
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

/**
 * Uses path-based dispatching (not FIFO enqueue order) because segments are
 * fetched concurrently: a queue-based MockWebServer would assign bodies to
 * whichever request arrived first, making the test inherently racy.
 */
class MediaManifestDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before fun setUp() { server = MockWebServer().also { it.start() }; client = OkHttpClient() }
    @After fun tearDown() { server.shutdown() }

    private fun serve(vararg routes: Pair<String, String>) {
        val map = routes.toMap()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path?.substringBefore('?') ?: "/"
                val body = map.entries.firstOrNull { path == it.key || path.endsWith(it.key, ignoreCase = true) }?.value
                return if (body != null) MockResponse().setBody(body) else MockResponse().setResponseCode(404)
            }
        }
    }

    @Test fun `hls vod concatenates segments in manifest order`() = runTest {
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:1,\n/a.ts\n#EXTINF:1,\n/b.ts\n#EXT-X-ENDLIST\n",
            "/a.ts" to "AAA",
            "/b.ts" to "BBB",
        )
        val dir = Files.createTempDirectory("vertex-hls").toFile()
        val result = MediaManifestDownloader().download(client, server.url("/playlist.m3u8").toString(), dir, "video.ts", MediaManifestDownloader.Kind.HLS, emptyMap())
        assertEquals("AAABBB", result.file.readText())
        assertEquals(6, result.totalBytes)
    }

    @Test fun `hls master selects highest bandwidth variant`() = runTest {
        serve(
            "/master.m3u8" to "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nhigh.m3u8\n",
            "/high.m3u8" to "#EXTM3U\n#EXTINF:1,\n/high.ts\n#EXT-X-ENDLIST\n",
            "/low.m3u8" to "#EXTM3U\n#EXTINF:1,\n/low.ts\n#EXT-X-ENDLIST\n",
            "/high.ts" to "HIGH",
            "/low.ts" to "LOW",
        )
        val dir = Files.createTempDirectory("vertex-hls-master").toFile()
        val result = MediaManifestDownloader().download(client, server.url("/master.m3u8").toString(), dir, "video.ts", MediaManifestDownloader.Kind.HLS, emptyMap())
        assertEquals("HIGH", result.file.readText())
    }

    @Test fun `dash static segment template assembles init and media`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet mimeType="video/mp4"><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="seg-${'$'}Number${'$'}.m4s" initialization="init.mp4" startNumber="1" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/init.mp4" to "INIT",
            "/seg-1.m4s" to "ONE",
            "/seg-2.m4s" to "TWO",
        )
        val dir = Files.createTempDirectory("vertex-dash").toFile()
        val result = MediaManifestDownloader().download(client, server.url("/manifest.mpd").toString(), dir, "video.mp4", MediaManifestDownloader.Kind.DASH, emptyMap())
        assertTrue(result.file.exists())
        assertEquals("INITONETWO", result.file.readText())
    }

    @Test fun `hls reports progress per segment batch before assembly`() = runTest {
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:1,\n/a.ts\n#EXTINF:1,\n/b.ts\n#EXT-X-ENDLIST\n",
            "/a.ts" to "AAA",
            "/b.ts" to "BBB",
        )
        val dir = Files.createTempDirectory("vertex-hls-progress").toFile()
        val seen = mutableListOf<Pair<Long, Long>>()
        MediaManifestDownloader().download(
            client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
            MediaManifestDownloader.Kind.HLS, emptyMap(),
            onProgress = { done, total -> seen.add(done to total) },
        )
        // Batch progress reports an unknown total (-1); assembly reports the real total.
        assertTrue(seen.any { it.second == -1L })
        assertEquals(6L, seen.last().first)
        assertEquals(6L, seen.last().second)
    }

    // AUD-567/568/583: manifest and playlist size caps.

    @Test fun `fetchText caps manifest at 2MiB`() = runTest {
        val big = "x".repeat(3 * 1024 * 1024)
        serve("/playlist.m3u8" to big)
        val dir = Files.createTempDirectory("vertex-hls-big").toFile()
        val thrown = runCatching {
            MediaManifestDownloader().download(
                client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
                MediaManifestDownloader.Kind.HLS, emptyMap(),
            )
        }.exceptionOrNull()
        assertTrue(thrown is java.io.IOException)
        assertTrue(thrown!!.message!!.contains("2", ignoreCase = true) || thrown.message!!.contains("limit", ignoreCase = true))
    }

    @Test fun `parseHls enforces segment cap incrementally`() = runTest {
        // MAX_SEGMENTS + 1 refs: the cap must fire while parsing, before any
        // segment is fetched.
        val lines = buildString {
            append("#EXTM3U\n#EXT-X-TARGETDURATION:2\n")
            for (i in 0..MediaManifestDownloader.MAX_SEGMENTS) {
                append("#EXTINF:1,\n/seg$i.ts\n")
            }
            append("#EXT-X-ENDLIST\n")
        }
        serve("/playlist.m3u8" to lines)
        assertThat(lines.length).isLessThan(2 * 1024 * 1024)
        val dir = Files.createTempDirectory("vertex-hls-cap").toFile()
        val thrown = runCatching {
            MediaManifestDownloader().download(
                client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
                MediaManifestDownloader.Kind.HLS, emptyMap(),
            )
        }.exceptionOrNull()
        assertTrue(thrown is java.io.IOException)
        assertTrue(thrown!!.message!!.contains("segment limit", ignoreCase = true))
    }

    @Test fun `parseDash rejects zero duration segment`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet mimeType="video/mp4"><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="seg-${'$'}Number${'$'}.m4s" initialization="init.mp4" startNumber="1"><SegmentTimeline><S t="0" d="0"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/init.mp4" to "INIT",
        )
        val dir = Files.createTempDirectory("vertex-dash-zero").toFile()
        val thrown = runCatching {
            MediaManifestDownloader().download(
                client, server.url("/manifest.mpd").toString(), dir, "video.mp4",
                MediaManifestDownloader.Kind.DASH, emptyMap(),
            )
        }.exceptionOrNull()
        assertTrue(thrown is java.io.IOException)
        assertTrue(thrown!!.message!!.contains("duration", ignoreCase = true))
    }

    @Test fun `download enforces total cap across segments`() = runTest {
        // AUD-567: segments whose cumulative bytes exceed MAX_TOTAL_BYTES
        // (4 GiB) throw before the batch finishes. Downloading 4 GiB for a
        // test is infeasible, so the segment part is pre-seeded as a sparse
        // file: setLength reports the full logical size while occupying no
        // disk, and the matching .size file makes the downloader reuse it
        // instead of fetching the segment.
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:1,\n/seg0.ts\n#EXT-X-ENDLIST\n",
        )
        val dir = Files.createTempDirectory("vertex-hls-totalcap").toFile()
        val partDir = java.io.File(dir, "segments").apply { mkdirs() }
        val part = java.io.File(partDir, "000000.part")
        val overCap = MediaManifestDownloader.MAX_TOTAL_BYTES + 1
        java.io.RandomAccessFile(part, "rw").use { it.setLength(overCap) }
        java.io.File(partDir, "000000.size").writeText(overCap.toString())
        try {
            val thrown = runCatching {
                MediaManifestDownloader().download(
                    client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
                    MediaManifestDownloader.Kind.HLS, emptyMap(),
                )
            }.exceptionOrNull()
            assertTrue(thrown is java.io.IOException)
            assertTrue(thrown!!.message!!.contains("total size limit", ignoreCase = true))
        } finally {
            dir.deleteRecursively()
        }
    }
}
