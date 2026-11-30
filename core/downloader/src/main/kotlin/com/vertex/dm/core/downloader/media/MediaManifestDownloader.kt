package com.vertex.dm.core.downloader.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import javax.inject.Inject

/**
 * Small, deterministic segmented-media downloader for non-DRM VOD manifests.
 * Supports common HLS master/media playlists and static DASH SegmentTemplate
 * manifests. Encryption/DRM and live manifests are rejected rather
 * than silently producing corrupt output.
 */
class MediaManifestDownloader @Inject constructor() {
    data class Result(val file: File, val totalBytes: Long)
    private data class Segment(val url: String, val index: Int)

    suspend fun download(
        client: OkHttpClient,
        manifestUrl: String,
        outputDir: File,
        baseName: String,
        kind: Kind,
        headers: Map<String, String>,
        maxConcurrency: Int = 4,
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val manifest = fetchText(client, manifestUrl, headers)
        val segments = when (kind) {
            Kind.HLS -> parseHls(client, manifestUrl, manifest, headers)
            Kind.DASH -> parseDash(manifestUrl, manifest)
        }
        if (segments.isEmpty()) throw IOException("Media manifest contains no downloadable segments")
        outputDir.mkdirs()
        val partDir = File(outputDir, "segments").apply { mkdirs() }
        val partFiles = coroutineScope {
            segments.chunked(maxConcurrency.coerceIn(1, 16)).flatMap { batch ->
                batch.map { seg ->
                    async(Dispatchers.IO) {
                        val f = File(partDir, "%06d.part".format(seg.index))
                        if (!f.exists() || f.length() == 0L) downloadToFileWithRetry(client, seg.url, f, headers)
                        f
                    }
                }.awaitAll()
            }
        }
        val ordered = partFiles.sortedBy { it.name }
        val output = File(outputDir, baseName)
        var done = 0L
        output.outputStream().buffered(256 * 1024).use { out ->
            for (part in ordered) {
                part.inputStream().buffered(256 * 1024).use { input ->
                    input.copyTo(out)
                }
                done += part.length()
                onProgress(done, ordered.sumOf { it.length() })
            }
        }
        partDir.deleteRecursively()
        Result(output, output.length())
    }

    enum class Kind { HLS, DASH }

    private fun fetchText(client: OkHttpClient, url: String, headers: Map<String, String>): String {
        val request = Request.Builder().url(url).apply { headers.forEach { (k,v) -> header(k,v) } }.build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Manifest HTTP ${r.code}")
            return r.body?.string() ?: throw IOException("Empty manifest")
        }
    }

    private suspend fun downloadToFileWithRetry(client: OkHttpClient, url: String, file: File, headers: Map<String, String>) {
        var last: IOException? = null
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(url).apply { headers.forEach { (k,v) -> header(k,v) } }.build()
                client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Segment HTTP ${r.code}")
                    val body = r.body ?: throw IOException("Empty media segment")
                    body.byteStream().use { input -> file.outputStream().buffered(256 * 1024).use { input.copyTo(it) } }
                }
                return
            } catch (e: IOException) {
                last = e
                if (attempt < 2) delay(250L * (attempt + 1))
            }
        }
        throw last ?: IOException("Media segment download failed")
    }

    private fun resolve(base: String, ref: String): String = URI(base).resolve(ref.trim()).toString()

    private fun parseHls(client: OkHttpClient, url: String, text: String, headers: Map<String,String>): List<Segment> {
        if (text.lines().any { it.startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE") })
            throw IOException("Encrypted/DRM HLS is not supported")
        val lines = text.lines().map { it.trim() }
        val map = lines.firstOrNull { it.startsWith("#EXT-X-MAP:") }
            ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            var best: Pair<Long,String>? = null
            for (i in lines.indices) if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val next = lines.drop(i+1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                if (best == null || bw > best!!.first) best = bw to resolve(url,next)
            }
            val chosen = best?.second ?: throw IOException("HLS master has no variant")
            return parseHls(client, chosen, fetchText(client, chosen, headers), headers)
        }
        if (!text.contains("#EXT-X-ENDLIST")) throw IOException("Live HLS manifests are not supported")
        val refs = lines.filter { it.isNotBlank() && !it.startsWith("#") }
        val out = mutableListOf<Segment>()
        if (map != null) out += Segment(resolve(url, map), -1)
        out += refs.mapIndexed { i, ref -> Segment(resolve(url, ref), i) }
        return out.mapIndexed { i, seg -> seg.copy(index = i) }
    }

    private fun parseDash(url: String, text: String): List<Segment> {
        if (text.contains("type=\"dynamic\"") || text.contains("type='dynamic'")) throw IOException("Live DASH manifests are not supported")
        if (text.contains("ContentProtection", ignoreCase = true)) throw IOException("Encrypted/DRM DASH is not supported")
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            setXIncludeAware(false)
            isExpandEntityReferences = false
        }
        val xml = factory.newDocumentBuilder().parse(text.byteInputStream())
        val templates = xml.getElementsByTagNameNS("*", "SegmentTemplate")
        if (templates.length == 0) throw IOException("DASH manifest requires SegmentTemplate")
        val template = templates.item(0) as org.w3c.dom.Element
        val media = template.getAttribute("media")
        val init = template.getAttribute("initialization")
        val timescale = template.getAttribute("timescale").toLongOrNull() ?: 1L
        val startNumber = template.getAttribute("startNumber").toLongOrNull() ?: 1L
        val duration = template.getAttribute("duration").toLongOrNull() ?: 0L
        val representation = template.parentNode as? org.w3c.dom.Element
        val adaptation = representation?.parentNode as? org.w3c.dom.Element
        val period = adaptation?.parentNode as? org.w3c.dom.Element
        val base = listOf(representation, adaptation, period).mapNotNull { it?.let { e -> e.getElementsByTagNameNS("*","BaseURL").item(0)?.textContent?.trim() } }.firstOrNull()
        val baseUrl = resolve(url, base ?: "")
        val out = mutableListOf<Segment>()
        if (init.isNotBlank()) out += Segment(resolve(baseUrl, expand(init, startNumber, 0L)), -1)
        val timeline = template.getElementsByTagNameNS("*", "SegmentTimeline").item(0) as? org.w3c.dom.Element
        if (timeline != null) {
            var number = startNumber; var currentTime = 0L
            val ss = timeline.getElementsByTagNameNS("*", "S")
            for (i in 0 until ss.length) {
                val s = ss.item(i) as org.w3c.dom.Element
                val d = s.getAttribute("d").toLongOrNull() ?: continue
                val t = s.getAttribute("t").toLongOrNull() ?: currentTime
                val r = s.getAttribute("r").toIntOrNull() ?: 0
                if (r < -1) throw IOException("Invalid DASH SegmentTimeline repeat")
                val repeats = if (r >= 0) r + 1 else {
                    // r=-1 repeats until the next explicit t, or until the
                    // presentation duration when this is the last S element.
                    val next = if (i + 1 < ss.length) {
                        (ss.item(i + 1) as org.w3c.dom.Element).getAttribute("t").toLongOrNull()
                    } else null
                    if (next != null) {
                        ((next - t).coerceAtLeast(0L) / d).toInt()
                    } else {
                        val presentation = xml.documentElement.getAttribute("mediaPresentationDuration")
                        val seconds = parseDuration(presentation)
                        if (seconds <= 0.0) throw IOException("DASH r=-1 requires a bounded presentation")
                        kotlin.math.ceil((seconds * timescale - t).coerceAtLeast(0.0) / d).toInt()
                    }
                }
                currentTime = t
                repeat(repeats) {
                    out += Segment(resolve(baseUrl, expand(media, number++, currentTime)), out.size)
                    currentTime += d
                }
            }
        } else if (duration > 0) {
            val mpd = xml.documentElement.getAttribute("mediaPresentationDuration").let { parseDuration(it) }
            val count = if (mpd > 0) kotlin.math.ceil(mpd * timescale / duration).toInt() else 0
            repeat(count) { out += Segment(resolve(baseUrl, expand(media, startNumber + it, it.toLong() * duration)), out.size) }
        }
        return out.filter { it.index >= 0 || init.isNotBlank() }
    }

    private fun expand(template: String, number: Long, time: Long): String = template.replace("$" + "Number$", number.toString()).replace("$" + "Time$", time.toString())
    private fun parseDuration(value: String): Double {
        val m = Regex("""PT(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""").matchEntire(value) ?: return 0.0
        return (m.groupValues[1].toDoubleOrNull() ?: 0.0) * 3600 + (m.groupValues[2].toDoubleOrNull() ?: 0.0) * 60 + (m.groupValues[3].toDoubleOrNull() ?: 0.0)
    }
}
