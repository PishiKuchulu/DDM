package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.media.MediaManifestDownloader
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

/**
 * Extended Phase A2/A3 verification against a real HTTP server: unsupported
 * manifest classes must fail SAFELY (explicit IOException, no output file),
 * and every supported structure must assemble in presentation order.
 */
class MediaManifestDownloaderExtendedTest {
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

    private fun dir() = Files.createTempDirectory("vertex-media").toFile()

    private suspend fun downloadHls(name: String = "video.ts") =
        MediaManifestDownloader().download(
            client, server.url("/playlist.m3u8").toString(), dir(), name,
            MediaManifestDownloader.Kind.HLS, emptyMap(),
        )

    private suspend fun downloadDash(name: String = "video.mp4") =
        MediaManifestDownloader().download(
            client, server.url("/manifest.mpd").toString(), dir(), name,
            MediaManifestDownloader.Kind.DASH, emptyMap(),
        )

    // ------------------------------------------------------------------ HLS

    @Test fun `hls rejects live playlists without ENDLIST`() = runTest {
        serve("/playlist.m3u8" to "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXTINF:1,\n/a.ts\n")
        try {
            downloadHls()
            fail("Live playlist must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("Live", ignoreCase = true))
        }
    }

    @Test fun `hls rejects encrypted AES-128 streams`() = runTest {
        serve("/playlist.m3u8" to "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:1,\n/a.ts\n#EXT-X-ENDLIST\n")
        try {
            downloadHls()
            fail("Encrypted HLS must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("Encrypted", ignoreCase = true))
        }
    }

    @Test fun `hls accepts METHOD=NONE key lines`() = runTest {
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:1,\n/a.ts\n#EXT-X-ENDLIST\n",
            "/a.ts" to "A",
        )
        assertEquals("A", downloadHls().file.readText())
    }

    @Test fun `hls prepends EXT-X-MAP init segment before media segments`() = runTest {
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXT-X-MAP:URI=\"init.ts\"\n#EXTINF:1,\n/a.ts\n#EXTINF:1,\n/b.ts\n#EXT-X-ENDLIST\n",
            "/init.ts" to "I",
            "/a.ts" to "A",
            "/b.ts" to "B",
        )
        val result = downloadHls()
        assertEquals("IAB", result.file.readText())
    }

    @Test fun `hls resolves absolute segment urls`() = runTest {
        // Segment URLs are absolute (different port than the playlist server).
        val segmentServer = MockWebServer().also { it.start() }
        try {
            segmentServer.enqueue(MockResponse().setBody("ABS"))
            val absolute = segmentServer.url("/media/seg.ts").toString()
            serve("/playlist.m3u8" to "#EXTM3U\n#EXTINF:1,\n$absolute\n#EXT-X-ENDLIST\n")
            assertEquals("ABS", downloadHls().file.readText())
        } finally {
            segmentServer.shutdown()
        }
    }

    @Test fun `hls retries transient segment failures`() = runTest {
        var hits = 0
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.path == "/playlist.m3u8") {
                    MockResponse().setBody("#EXTM3U\n#EXTINF:1,\n/a.ts\n#EXT-X-ENDLIST\n")
                } else {
                    // First two segment requests fail transiently, third succeeds.
                    if (hits++ < 2) MockResponse().setResponseCode(500) else MockResponse().setBody("OK")
                }
            }
        }
        assertEquals("OK", downloadHls().file.readText())
    }

    @Test fun `hls empty playlist fails clearly`() = runTest {
        serve("/playlist.m3u8" to "#EXTM3U\n#EXT-X-ENDLIST\n")
        try {
            downloadHls()
            fail("Empty playlist must fail")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("no downloadable segments", ignoreCase = true))
        }
    }

    @Test fun `hls rejects BYTERANGE segments`() = runTest {
        serve("/playlist.m3u8" to "#EXTM3U\n#EXT-X-BYTERANGE:100@0\n#EXTINF:1,\n/a.ts\n#EXT-X-ENDLIST\n")
        try {
            downloadHls()
            fail("BYTERANGE playlist must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("BYTERANGE", ignoreCase = true))
        }
    }

    @Test fun `hls rejects multiple EXT-X-MAP entries`() = runTest {
        serve("/playlist.m3u8" to "#EXTM3U\n#EXT-X-MAP:URI=\"i1.ts\"\n#EXT-X-MAP:URI=\"i2.ts\"\n#EXTINF:1,\n/a.ts\n#EXT-X-ENDLIST\n")
        try {
            downloadHls()
            fail("Multi-MAP playlist must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("MAP", ignoreCase = true))
        }
    }

    @Test fun `hls rejects cross-host segments`() = runTest {
        val manifestHost = server.url("/").host
        val otherHost = if (manifestHost == "localhost") "127.0.0.1" else "localhost"
        serve("/playlist.m3u8" to "#EXTM3U\n#EXTINF:1,\nhttp://$otherHost:${server.port}/a.ts\n#EXT-X-ENDLIST\n")
        try {
            downloadHls()
            fail("Cross-host segment must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("differs from manifest host", ignoreCase = true))
        }
    }

    @Test fun `hls reuses only size-validated segments`() = runTest {
        val dir = dir()
        val partDir = java.io.File(dir, "segments").apply { mkdirs() }
        java.io.File(partDir, "000000.part").writeText("AAA")
        java.io.File(partDir, "000000.size").writeText("3")
        // /a.ts is deliberately not served: the run must not fetch it.
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXTINF:1,\n/a.ts\n#EXTINF:1,\n/b.ts\n#EXT-X-ENDLIST\n",
            "/b.ts" to "BBB",
        )
        val result = MediaManifestDownloader().download(
            client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
            MediaManifestDownloader.Kind.HLS, emptyMap(),
        )
        assertEquals("AAABBB", result.file.readText())
    }

    @Test fun `hls re-downloads a partial segment whose size is unknown`() = runTest {
        val dir = dir()
        val partDir = java.io.File(dir, "segments").apply { mkdirs() }
        java.io.File(partDir, "000000.part").writeText("AA")
        serve(
            "/playlist.m3u8" to "#EXTM3U\n#EXTINF:1,\n/a.ts\n#EXTINF:1,\n/b.ts\n#EXT-X-ENDLIST\n",
            "/a.ts" to "AAA",
            "/b.ts" to "BBB",
        )
        val result = MediaManifestDownloader().download(
            client, server.url("/playlist.m3u8").toString(), dir, "video.ts",
            MediaManifestDownloader.Kind.HLS, emptyMap(),
        )
        assertEquals("AAABBB", result.file.readText())
    }

    @Test fun `dash rejects formatted number templates`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number%05d${'$'}.m4s" startNumber="1" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve("/manifest.mpd" to mpd)
        try {
            downloadDash()
            fail("Formatted Number template must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("unsupported", ignoreCase = true))
        }
    }

    @Test fun `dash rejects RepresentationID templates`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}RepresentationID${'$'}.m4s" startNumber="1" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve("/manifest.mpd" to mpd)
        try {
            downloadDash()
            fail("RepresentationID template must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("unsupported", ignoreCase = true))
        }
    }

    // ----------------------------------------------------------------- DASH

    @Test fun `dash segment timeline with explicit t and multiple entries`() = runTest {
        // Two S entries: d=2 at t=0, d=2 at t=6 (gap must not shift numbering).
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT10S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" initialization="i.mp4" startNumber="1"><SegmentTimeline><S t="0" d="2"/><S t="6" d="2"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/i.mp4" to "I",
            "/s-1.m4s" to "A",
            "/s-2.m4s" to "B",
        )
        assertEquals("IAB", downloadDash().file.readText())
    }

    @Test fun `dash timeline r equals minus one resolves against next explicit t`() = runTest {
        // First S: d=1, r=-1 → repeats until t of next S (=3) → segments 1,2,3.
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT10S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" startNumber="1"><SegmentTimeline><S t="0" d="1" r="-1"/><S t="3" d="1"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/s-1.m4s" to "1",
            "/s-2.m4s" to "2",
            "/s-3.m4s" to "3",
            "/s-4.m4s" to "4",
        )
        assertEquals("1234", downloadDash().file.readText())
    }

    @Test fun `dash timeline r equals minus one as last entry uses presentation duration`() = runTest {
        // d=1, r=-1, no next S: bounded by mediaPresentationDuration PT5S → 5 segments.
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT5S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" startNumber="1"><SegmentTimeline><S t="0" d="1" r="-1"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/s-1.m4s" to "1",
            "/s-2.m4s" to "2",
            "/s-3.m4s" to "3",
            "/s-4.m4s" to "4",
            "/s-5.m4s" to "5",
        )
        assertEquals("12345", downloadDash().file.readText())
    }

    @Test fun `dash timeline r positive repeats segments`() = runTest {
        // r=2 → 3 repeats of d=1 starting at t=0 → segments 1..3.
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT10S"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" startNumber="1"><SegmentTimeline><S t="0" d="1" r="2"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/s-1.m4s" to "1",
            "/s-2.m4s" to "2",
            "/s-3.m4s" to "3",
        )
        assertEquals("123", downloadDash().file.readText())
    }

    @Test fun `dash unbounded r equals minus one without duration fails safely`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" startNumber="1"><SegmentTimeline><S t="0" d="1" r="-1"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        serve("/manifest.mpd" to mpd)
        try {
            downloadDash()
            fail("Unbounded r=-1 must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains("bounded", ignoreCase = true))
        }
    }

    @Test fun `dash rejects dynamic live manifests`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD type="dynamic"><Period><AdaptationSet><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s.m4s" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve("/manifest.mpd" to mpd)
        try {
            downloadDash()
            fail("Dynamic MPD must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Live", ignoreCase = true))
        }
    }

    @Test fun `dash rejects DRM protected manifests`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet><ContentProtection schemeIdUri="urn:mpeg:dash:mp4protection:2011"/><Representation><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="s.m4s" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve("/manifest.mpd" to mpd)
        try {
            downloadDash()
            fail("DRM MPD must be rejected")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("DRM", ignoreCase = true))
        }
    }

    @Test fun `dash multi representation manifest downloads first representation in order`() = runTest {
        // Realistic shape: two Representations under one AdaptationSet; the
        // first (document order) provides the downloaded stream.
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT4S"><Period><AdaptationSet mimeType="video/mp4"><Representation id="low" bandwidth="100"><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="lo-${'$'}Number${'$'}.m4s" initialization="lo-init.mp4" startNumber="1" duration="2"/></Representation><Representation id="high" bandwidth="900"><BaseURL>${server.url("/")}</BaseURL><SegmentTemplate timescale="1" media="hi-${'$'}Number${'$'}.m4s" initialization="hi-init.mp4" startNumber="1" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/lo-init.mp4" to "LI",
            "/lo-1.m4s" to "L1",
            "/lo-2.m4s" to "L2",
        )
        assertEquals("LIL1L2", downloadDash().file.readText())
    }

    @Test fun `dash relative base url resolves against manifest url`() = runTest {
        val mpd = """<?xml version="1.0"?><MPD mediaPresentationDuration="PT2S"><Period><AdaptationSet><Representation><BaseURL>media/</BaseURL><SegmentTemplate timescale="1" media="s-${'$'}Number${'$'}.m4s" startNumber="1" duration="2"/></Representation></AdaptationSet></Period></MPD>"""
        serve(
            "/manifest.mpd" to mpd,
            "/media/s-1.m4s" to "R",
        )
        assertEquals("R", downloadDash().file.readText())
    }
}
