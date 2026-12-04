package com.vertex.dm.core.downloader.media

import com.vertex.dm.core.downloader.engine.RateLimiter
import com.vertex.dm.core.downloader.engine.UnlimitedRateLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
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
        rateLimiter: RateLimiter = UnlimitedRateLimiter,
        /** Registers live OkHttp calls so pause/cancel can abort sockets. */
        callRegistry: MutableSet<okhttp3.Call>? = null,
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val manifest = fetchText(client, manifestUrl, headers, callRegistry)
        val segments = when (kind) {
            Kind.HLS -> parseHls(client, manifestUrl, manifest, headers, callRegistry = callRegistry)
            Kind.DASH -> parseDash(manifestUrl, manifest)
        }
        if (segments.isEmpty()) throw IOException("Media manifest contains no downloadable segments")
        if (segments.size > MAX_SEGMENTS) throw IOException("Media manifest exceeds the $MAX_SEGMENTS segment limit")
        outputDir.mkdirs()
        val partDir = File(outputDir, "segments").apply { mkdirs() }
        var doneBytes = 0L
        // Cumulative total across segments, checked inside the per-segment
        // task: a batch of 16 segments must not overshoot the cap by a
        // whole batch before any check runs.
        val cumulativeBytes = java.util.concurrent.atomic.AtomicLong(0L)
        val partFiles = coroutineScope {
            segments.chunked(maxConcurrency.coerceIn(1, 16)).flatMap { batch ->
                val downloaded = batch.map { seg ->
                    async(Dispatchers.IO) {
                        ensureActive()
                        val f = File(partDir, "%06d.part".format(seg.index))
                        // A part is only reusable when its recorded size
                        // matches; a partial segment is re-downloaded, never
                        // treated as complete.
                        val sizeFile = File(partDir, "%06d.size".format(seg.index))
                        val expected = sizeFile.takeIf { it.exists() }
                            ?.readText()?.trim()?.toLongOrNull()
                        if (f.exists() && f.length() > 0L && expected != null && f.length() == expected) {
                            f
                        } else {
                            downloadToFileWithRetry(client, seg.url, f, headers, rateLimiter, callRegistry)
                            f
                        }.also {
                            val running = cumulativeBytes.addAndGet(it.length())
                            if (running > MAX_TOTAL_BYTES) {
                                throw IOException("Media download exceeds the ${MAX_TOTAL_BYTES / (1024 * 1024)} MiB total size limit")
                            }
                        }
                    }
                }.awaitAll()
                doneBytes += downloaded.sumOf { it.length() }
                if (doneBytes > MAX_TOTAL_BYTES) {
                    throw IOException("Media download exceeds the ${MAX_TOTAL_BYTES / (1024 * 1024)} MiB total size limit")
                }
                onProgress(doneBytes, -1L)
                downloaded
            }
        }
        val ordered = partFiles.sortedBy { it.name }
        val output = File(outputDir, baseName)
        var done = 0L
        output.outputStream().buffered(256 * 1024).use { out ->
            for (part in ordered) {
                currentCoroutineContext().ensureActive()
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

    private fun fetchText(client: OkHttpClient, url: String, headers: Map<String, String>, callRegistry: MutableSet<okhttp3.Call>? = null): String {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        val call = client.newCall(request)
        callRegistry?.add(call)
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) throw IOException("Manifest HTTP ${r.code}")
                val body = r.body ?: throw IOException("Empty manifest")
                // Manifests are small text; cap the body so a hostile server
                // cannot force an unbounded allocation.
                val bytes = body.byteStream().use { readCapped(it, MAX_MANIFEST_BYTES) }
                return bytes.toString(Charsets.UTF_8)
            }
        } finally {
            callRegistry?.remove(call)
        }
    }

    /** Reads at most [limit] bytes; throws instead of allocating more. */
    private fun readCapped(input: InputStream, limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > limit) throw IOException("Manifest exceeds the $limit byte limit")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private suspend fun downloadToFileWithRetry(
        client: OkHttpClient,
        url: String,
        file: File,
        headers: Map<String, String>,
        rateLimiter: RateLimiter,
        callRegistry: MutableSet<okhttp3.Call>? = null,
    ) {
        // Segments land in a .tmp file first and are renamed into place, so
        // a crash or cancel can never leave a partial .part behind. The
        // expected size (when the server reports one) is recorded next to
        // the part so a later run can tell a complete part from a partial one.
        val tmp = File(file.parentFile, file.name + ".tmp")
        val sizeFile = File(file.parentFile, file.nameWithoutExtension + ".size")
        var last: IOException? = null
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
                val call = client.newCall(request)
                callRegistry?.add(call)
                try {
                    call.execute().use { r ->
                        if (!r.isSuccessful) throw IOException("Segment HTTP ${r.code}")
                        val body = r.body ?: throw IOException("Empty media segment")
                        val contentLength = r.header("Content-Length")?.toLongOrNull()
                        body.byteStream().use { input ->
                            FileOutputStream(tmp).buffered(256 * 1024).use { out ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    out.write(buffer, 0, read)
                                    rateLimiter.acquire(read)
                                }
                            }
                        }
                        if (contentLength != null && contentLength >= 0 && tmp.length() != contentLength) {
                            throw IOException("Segment size mismatch: expected $contentLength, got ${tmp.length()}")
                        }
                        if (!tmp.renameTo(file)) throw IOException("Could not finalize media segment")
                        if (contentLength != null && contentLength >= 0) sizeFile.writeText(contentLength.toString())
                    }
                } finally {
                    callRegistry?.remove(call)
                }
                return
            } catch (e: IOException) {
                last = e
                tmp.delete()
                if (attempt < 2) delay(250L * (attempt + 1))
            }
        }
        throw last ?: IOException("Media segment download failed")
    }

    private fun resolve(base: String, ref: String): String = URI(base).resolve(ref.trim()).toString()

    /** Segments must stay on the manifest host; cross-host segments are rejected. */
    private fun resolveSameHost(base: String, ref: String): String {
        val resolved = resolve(base, ref)
        val baseHost = URI(base).host?.lowercase()
            ?: throw IOException("Manifest URL has no host")
        val host = URI(resolved).host?.lowercase()
            ?: throw IOException("Segment URL has no host")
        if (host != baseHost) {
            throw IOException("Media segment host $host differs from manifest host $baseHost")
        }
        return resolved
    }

    private fun parseHls(client: OkHttpClient, url: String, text: String, headers: Map<String,String>, depth: Int = 0, callRegistry: MutableSet<okhttp3.Call>? = null): List<Segment> {
        if (text.lines().any { it.startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE") })
            throw IOException("Encrypted/DRM HLS is not supported")
        if (text.lines().any { it.startsWith("#EXT-X-BYTERANGE") })
            throw IOException("HLS BYTERANGE segments are not supported")
        val lines = text.lines().map { it.trim() }
        if (lines.count { it.startsWith("#EXT-X-MAP:") } > 1)
            throw IOException("HLS playlists with multiple EXT-X-MAP entries are not supported")
        val map = lines.firstOrNull { it.startsWith("#EXT-X-MAP:") }
            ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            if (depth >= MAX_MASTER_DEPTH) throw IOException("HLS master playlist recursion exceeds the $MAX_MASTER_DEPTH level limit")
            var best: Pair<Long,String>? = null
            for (i in lines.indices) if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val next = lines.drop(i+1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                if (best == null || bw > best!!.first) best = bw to resolveSameHost(url, next)
            }
            val chosen = best?.second ?: throw IOException("HLS master has no variant")
            return parseHls(client, chosen, fetchText(client, chosen, headers, callRegistry), headers, depth + 1, callRegistry)
        }
        if (!text.contains("#EXT-X-ENDLIST")) throw IOException("Live HLS manifests are not supported")
        val refs = lines.filter { it.isNotBlank() && !it.startsWith("#") }
        val out = mutableListOf<Segment>()
        if (map != null) out += Segment(resolveSameHost(url, map), -1)
        // Enforce the cap as the list grows, not after parsing: a hostile
        // playlist could otherwise allocate the full list before any check.
        for ((i, ref) in refs.withIndex()) {
            if (out.size >= MAX_SEGMENTS) throw IOException("HLS manifest exceeds the $MAX_SEGMENTS segment limit")
            out += Segment(resolveSameHost(url, ref), i)
        }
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
        if (init.isNotBlank()) out += Segment(resolveSameHost(url, resolve(baseUrl, expand(init, startNumber, 0L))), -1)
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
                if (d <= 0) throw IOException("Invalid DASH SegmentTimeline duration")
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
                    if (out.size >= MAX_SEGMENTS) throw IOException("DASH manifest exceeds the $MAX_SEGMENTS segment limit")
                    out += Segment(resolveSameHost(url, resolve(baseUrl, expand(media, number++, currentTime))), out.size)
                    currentTime += d
                }
            }
        } else if (duration > 0) {
            val mpd = xml.documentElement.getAttribute("mediaPresentationDuration").let { parseDuration(it) }
            val count = if (mpd > 0) kotlin.math.ceil(mpd * timescale / duration).toInt() else 0
            if (count > MAX_SEGMENTS) throw IOException("DASH manifest exceeds the $MAX_SEGMENTS segment limit")
            repeat(count) { out += Segment(resolveSameHost(url, resolve(baseUrl, expand(media, startNumber + it, it.toLong() * duration))), out.size) }
        }
        return out.filter { it.index >= 0 || init.isNotBlank() }
    }

    private fun expand(template: String, number: Long, time: Long): String {
        // Only plain $Number$ / $Time$ are supported; formatted numbers
        // ($Number%0Nd$) and $RepresentationID$ would silently produce
        // wrong URLs, so the manifest is rejected instead.
        if (UNSUPPORTED_DASH_TOKEN.containsMatchIn(template)) {
            throw IOException("DASH SegmentTemplate uses an unsupported substitution (RepresentationID or formatted Number)")
        }
        return template.replace("$" + "Number$", number.toString()).replace("$" + "Time$", time.toString())
    }
    private fun parseDuration(value: String): Double {
        val m = Regex("""PT(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""").matchEntire(value) ?: return 0.0
        return (m.groupValues[1].toDoubleOrNull() ?: 0.0) * 3600 + (m.groupValues[2].toDoubleOrNull() ?: 0.0) * 60 + (m.groupValues[3].toDoubleOrNull() ?: 0.0)
    }

    companion object {
        /** Hard bounds against hostile manifests expanding without limit. */
        const val MAX_SEGMENTS = 10_000
        /** Manifest text cap (HLS playlist / DASH MPD). */
        const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024
        const val MAX_MASTER_DEPTH = 5

        private val UNSUPPORTED_DASH_TOKEN =
            Regex("""\$(RepresentationID|Bandwidth|Number%[^$]*)\$""")
    }
}
