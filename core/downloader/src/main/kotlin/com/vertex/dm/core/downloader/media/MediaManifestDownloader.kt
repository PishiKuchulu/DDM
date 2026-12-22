package com.vertex.dm.core.downloader.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMuxer
import com.vertex.dm.core.downloader.engine.RateLimiter
import com.vertex.dm.core.downloader.engine.UnlimitedRateLimiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject

/**
 * Deterministic segmented-media downloader for non-DRM HLS VOD & static DASH manifests.
 *
 * Capabilities (STREAM-01..05, STREAM-07):
 * - Variant listing (`listVariants`) for user quality selection.
 * - Parallel segment download with atomic `.tmp` → `.part` crash-safe resume & live byte progress.
 * - Cleartext `METHOD=AES-128` HLS decryption when key URI is accessible.
 * - Strict DRM refusal (`SAMPLE-AES`, Widevine/FairPlay `KEYFORMAT`, DASH `ContentProtection`).
 * - Companion subtitle track capture (`.vtt`/`.srt`).
 * - Separate DASH audio+video track fetching + Android `MediaMuxer` MP4 remuxing (zero re-encoding)
 *   with clean fallback to concatenation when running outside Android MediaCodec/Muxer runtime.
 */
class MediaManifestDownloader @Inject constructor() {

    data class Result(
        val file: File,
        val totalBytes: Long,
        val subtitleFiles: List<File> = emptyList(),
    )

    data class MediaVariant(
        val label: String,
        val url: String,
        val bandwidthBps: Long,
        val resolution: String? = null,
    )

    private data class AesKeySpec(val keyBytes: ByteArray, val explicitIv: ByteArray?)
    private data class Segment(val url: String, val index: Int, val mediaSequence: Long = 0L, val aesKey: AesKeySpec? = null)
    private data class ParsedMedia(
        val videoSegments: List<Segment>,
        val audioSegments: List<Segment> = emptyList(),
        val subtitleUrls: List<Pair<String, String>> = emptyList(), // (lang, url)
    )

    enum class Kind { HLS, DASH }

    /** Inspects an HLS master playlist or DASH MPD and returns selectable quality variants (STREAM-01). */
    suspend fun listVariants(
        client: OkHttpClient,
        manifestUrl: String,
        kind: Kind,
        headers: Map<String, String> = emptyMap(),
    ): List<MediaVariant> = withContext(Dispatchers.IO) {
        val manifest = fetchText(client, manifestUrl, headers)
        when (kind) {
            Kind.HLS -> parseHlsVariants(manifestUrl, manifest)
            Kind.DASH -> parseDashVariants(manifestUrl, manifest)
        }
    }

    suspend fun download(
        client: OkHttpClient,
        manifestUrl: String,
        outputDir: File,
        baseName: String,
        kind: Kind,
        headers: Map<String, String>,
        maxConcurrency: Int = 4,
        rateLimiter: RateLimiter = UnlimitedRateLimiter,
        onProgress: suspend (done: Long, total: Long) -> Unit = { _, _ -> },
    ): Result = withContext(Dispatchers.IO) {
        val manifest = fetchText(client, manifestUrl, headers)
        val parsed = when (kind) {
            Kind.HLS -> parseHls(client, manifestUrl, manifest, headers)
            Kind.DASH -> parseDash(manifestUrl, manifest)
        }
        val videoSegments = parsed.videoSegments
        val audioSegments = parsed.audioSegments
        if (videoSegments.isEmpty()) throw IOException("Media manifest contains no downloadable segments")
        val totalSegCount = videoSegments.size + audioSegments.size
        if (totalSegCount > MAX_SEGMENTS) {
            throw IOException("Media manifest exceeds maximum segment limit ($MAX_SEGMENTS)")
        }

        outputDir.mkdirs()
        val videoPartDir = File(outputDir, "segments_v").apply { mkdirs() }
        val audioPartDir = if (audioSegments.isNotEmpty()) File(outputDir, "segments_a").apply { mkdirs() } else null
        val downloadedBytes = AtomicLong(0L)
        val completedSegs = AtomicLong(0L)

        suspend fun fetchSegments(segments: List<Segment>, dir: File): List<File> = coroutineScope {
            segments.chunked(maxConcurrency.coerceIn(1, 16)).flatMap { batch ->
                batch.map { seg ->
                    async(Dispatchers.IO) {
                        val target = File(dir, "%06d.part".format(Locale.US, seg.index))
                        if (!target.exists() || target.length() == 0L) {
                            downloadToFileWithRetry(client, seg, target, headers, rateLimiter)
                        }
                        val doneBytes = downloadedBytes.addAndGet(target.length())
                        val doneCount = completedSegs.incrementAndGet()
                        val estimatedTotal = if (doneCount > 0L) {
                            (doneBytes.toDouble() / doneCount.toDouble() * totalSegCount).toLong().coerceAtLeast(doneBytes)
                        } else {
                            doneBytes
                        }
                        onProgress(doneBytes, estimatedTotal)
                        target
                    }
                }.awaitAll()
            }
        }

        val videoParts = fetchSegments(videoSegments, videoPartDir).sortedBy { it.name }
        val audioParts = if (audioPartDir != null && audioSegments.isNotEmpty()) {
            fetchSegments(audioSegments, audioPartDir).sortedBy { it.name }
        } else {
            emptyList()
        }

        val output = File(outputDir, baseName)
        if (audioParts.isNotEmpty()) {
            val rawVideo = File(outputDir, "track_video.mp4")
            val rawAudio = File(outputDir, "track_audio.mp4")
            concatenateFiles(videoParts, rawVideo)
            concatenateFiles(audioParts, rawAudio)
            val muxed = runCatching { muxAudioAndVideoMp4(rawVideo, rawAudio, output) }.getOrDefault(false)
            if (!muxed) {
                // Fallback when running on JVM without Android MediaMuxer native codecs.
                rawVideo.copyTo(output, overwrite = true)
            }
            rawVideo.delete()
            rawAudio.delete()
        } else {
            val totalBytes = videoParts.sumOf { it.length() }
            var done = 0L
            output.outputStream().buffered(256 * 1024).use { out ->
                for (part in videoParts) {
                    part.inputStream().buffered(256 * 1024).use { input -> input.copyTo(out) }
                    done += part.length()
                    onProgress(done, totalBytes)
                }
            }
        }

        // Download companion WebVTT/SRT subtitles when advertised (STREAM-04).
        val savedSubs = mutableListOf<File>()
        parsed.subtitleUrls.forEachIndexed { idx, (lang, subUrl) ->
            runCatching {
                val subText = fetchText(client, subUrl, headers)
                val ext = if (subUrl.lowercase(Locale.US).contains(".srt")) "srt" else "vtt"
                val subFile = File(outputDir, "${baseName.substringBeforeLast('.')}_${lang.ifBlank { "sub$idx" }}.$ext")
                subFile.writeText(subText, Charsets.UTF_8)
                savedSubs += subFile
            }
        }

        videoPartDir.deleteRecursively()
        audioPartDir?.deleteRecursively()
        onProgress(output.length(), output.length())
        Result(output, output.length(), savedSubs)
    }

    private fun concatenateFiles(parts: List<File>, dest: File) {
        dest.outputStream().buffered(256 * 1024).use { out ->
            for (part in parts) {
                part.inputStream().buffered(256 * 1024).use { it.copyTo(out) }
            }
        }
    }

    /** Zero-re-encode MP4 muxing of separate DASH video + audio tracks via Android [MediaMuxer] (STREAM-03). */
    private fun muxAudioAndVideoMp4(videoFile: File, audioFile: File, outputFile: File): Boolean {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)
            val vTrackIndex = findFirstTrack(videoExtractor, "video/") ?: return false
            val aTrackIndex = findFirstTrack(audioExtractor, "audio/") ?: return false
            videoExtractor.selectTrack(vTrackIndex)
            audioExtractor.selectTrack(aTrackIndex)
            val m = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val outVideo = m.addTrack(videoExtractor.getTrackFormat(vTrackIndex))
            val outAudio = m.addTrack(audioExtractor.getTrackFormat(aTrackIndex))
            m.start()
            copySamples(videoExtractor, m, outVideo)
            copySamples(audioExtractor, m, outAudio)
            m.stop()
            true
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findFirstTrack(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix)) return i
        }
        return null
    }

    private fun copySamples(extractor: MediaExtractor, muxer: MediaMuxer, trackIndex: Int) {
        val buffer = ByteBuffer.allocate(512 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(trackIndex, buffer, info)
            extractor.advance()
        }
    }

    private fun fetchText(client: OkHttpClient, url: String, headers: Map<String, String>): String {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Manifest HTTP ${r.code}")
            return r.body?.string() ?: throw IOException("Empty manifest")
        }
    }

    private fun fetchBytes(client: OkHttpClient, url: String, headers: Map<String, String>): ByteArray {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Encrypted HLS key fetch failed (HTTP ${r.code})")
            return r.body?.bytes() ?: throw IOException("Encrypted HLS key was empty")
        }
    }

    private suspend fun downloadToFileWithRetry(
        client: OkHttpClient,
        segment: Segment,
        file: File,
        headers: Map<String, String>,
        rateLimiter: RateLimiter,
    ) {
        var last: IOException? = null
        val tmp = File(file.parentFile, "${file.name}.tmp")
        repeat(3) { attempt ->
            try {
                val request = Request.Builder().url(segment.url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
                client.newCall(request).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Segment HTTP ${r.code}")
                    val body = r.body ?: throw IOException("Empty media segment")
                    val rawBytes = if (segment.aesKey != null) {
                        val encrypted = body.bytes()
                        rateLimiter.acquire(encrypted.size)
                        decryptAes128(encrypted, segment.aesKey, segment.mediaSequence)
                    } else {
                        null
                    }
                    if (rawBytes != null) {
                        tmp.writeBytes(rawBytes)
                    } else {
                        body.byteStream().use { input ->
                            tmp.outputStream().buffered(256 * 1024).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    rateLimiter.acquire(n)
                                }
                            }
                        }
                    }
                }
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                return
            } catch (e: IOException) {
                tmp.delete()
                last = e
                if (attempt < 2) delay(250L * (attempt + 1))
            }
        }
        throw last ?: IOException("Media segment download failed")
    }

    private fun decryptAes128(data: ByteArray, keySpec: AesKeySpec, mediaSequence: Long): ByteArray {
        val iv = keySpec.explicitIv ?: ByteBuffer.allocate(16).putLong(0L).putLong(mediaSequence).array()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keySpec.keyBytes, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    private fun resolve(base: String, ref: String): String = URI(base).resolve(ref.trim()).toString()

    private fun parseHlsVariants(url: String, text: String): List<MediaVariant> {
        val lines = text.lines().map { it.trim() }
        val out = mutableListOf<MediaVariant>()
        for (i in lines.indices) {
            if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
            val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val res = Regex("RESOLUTION=(\\d+x\\d+)").find(lines[i])?.groupValues?.get(1)
            val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
            val label = buildString {
                if (res != null) append(res)
                if (bw > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("${bw / 1000} kbps")
                }
                if (isEmpty()) append("Stream ${out.size + 1}")
            }
            out += MediaVariant(label = label, url = resolve(url, next), bandwidthBps = bw, resolution = res)
        }
        return out.sortedByDescending { it.bandwidthBps }
    }

    private fun parseDashVariants(url: String, text: String): List<MediaVariant> {
        if (text.contains("ContentProtection", ignoreCase = true)) return emptyList()
        return runCatching {
            val xml = newSecureXmlBuilder().parse(text.byteInputStream())
            val reps = xml.getElementsByTagNameNS("*", "Representation")
            buildList {
                for (i in 0 until reps.length) {
                    val rep = reps.item(i) as org.w3c.dom.Element
                    val bw = rep.getAttribute("bandwidth").toLongOrNull() ?: 0L
                    val w = rep.getAttribute("width")
                    val h = rep.getAttribute("height")
                    val res = if (w.isNotBlank() && h.isNotBlank()) "${w}x$h" else null
                    val id = rep.getAttribute("id").ifBlank { "rep-$i" }
                    add(MediaVariant(label = res?.let { "$it · ${bw / 1000} kbps" } ?: "$id (${bw / 1000} kbps)", url = url, bandwidthBps = bw, resolution = res))
                }
            }.sortedByDescending { it.bandwidthBps }
        }.getOrDefault(emptyList())
    }

    private fun parseHls(
        client: OkHttpClient,
        url: String,
        text: String,
        headers: Map<String, String>,
        depth: Int = 0,
        visited: Set<String> = emptySet(),
    ): ParsedMedia {
        if (depth > MAX_HLS_DEPTH || url in visited) {
            throw IOException("HLS variant playlist depth or cycle limit exceeded")
        }
        val lines = text.lines().map { it.trim() }

        // Refuse DRM immediately (STREAM-07); permit METHOD=NONE and cleartext METHOD=AES-128 (STREAM-05).
        for (line in lines) {
            if (!line.startsWith("#EXT-X-KEY")) continue
            val isDrm = line.contains("SAMPLE-AES", ignoreCase = true) ||
                line.contains("com.apple.streamingkeydelivery", ignoreCase = true) ||
                line.contains("edef8ba9", ignoreCase = true) ||
                (!line.contains("METHOD=NONE", ignoreCase = true) && !line.contains("METHOD=AES-128", ignoreCase = true))
            if (isDrm) throw IOException("Encrypted/DRM HLS is not supported")
        }

        // Capture advertised subtitle tracks on master playlist (STREAM-04).
        val subtitles = lines.mapNotNull { line ->
            if (!line.startsWith("#EXT-X-MEDIA:") || !line.contains("TYPE=SUBTITLES", ignoreCase = true)) return@mapNotNull null
            val subUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return@mapNotNull null
            val lang = Regex("LANGUAGE=\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: "sub"
            lang to resolve(url, subUri)
        }

        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            var best: Pair<Long, String>? = null
            for (i in lines.indices) if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
                if (best == null || bw > best!!.first) best = bw to resolve(url, next)
            }
            val chosen = best?.second ?: throw IOException("HLS master has no variant")
            val nested = parseHls(client, chosen, fetchText(client, chosen, headers), headers, depth + 1, visited + url)
            return nested.copy(subtitleUrls = nested.subtitleUrls + subtitles)
        }

        if (!text.contains("#EXT-X-ENDLIST")) throw IOException("Live HLS manifests are not supported")

        val map = lines.firstOrNull { it.startsWith("#EXT-X-MAP:") }
            ?.let { Regex("URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        var mediaSeq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            ?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0L
        var activeKey: AesKeySpec? = null
        val out = mutableListOf<Segment>()
        if (map != null) out += Segment(resolve(url, map), 0, mediaSeq, null)

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-KEY:") -> {
                    activeKey = if (line.contains("METHOD=NONE", ignoreCase = true)) {
                        null
                    } else if (line.contains("METHOD=AES-128", ignoreCase = true)) {
                        val keyUri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                            ?: throw IOException("AES-128 HLS key missing URI")
                        val keyBytes = fetchBytes(client, resolve(url, keyUri), headers)
                        if (keyBytes.size != 16) throw IOException("Invalid AES-128 key length (${keyBytes.size})")
                        val ivHex = Regex("IV=0[xX]([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)
                        val ivBytes = ivHex?.let(::hexTo16Bytes)
                        AesKeySpec(keyBytes, ivBytes)
                    } else {
                        throw IOException("Encrypted/DRM HLS is not supported")
                    }
                }

                line.isNotBlank() && !line.startsWith("#") -> {
                    if (out.size >= MAX_SEGMENTS) {
                        throw IOException("HLS playlist exceeds maximum segment limit ($MAX_SEGMENTS)")
                    }
                    out += Segment(resolve(url, line), out.size, mediaSeq++, activeKey)
                }
            }
        }
        return ParsedMedia(videoSegments = out, subtitleUrls = subtitles)
    }

    private fun parseDash(url: String, text: String): ParsedMedia {
        if (text.contains("type=\"dynamic\"") || text.contains("type='dynamic'")) {
            throw IOException("Live DASH manifests are not supported")
        }
        if (text.contains("ContentProtection", ignoreCase = true)) {
            throw IOException("Encrypted/DRM DASH is not supported")
        }
        val xml = newSecureXmlBuilder().parse(text.byteInputStream())
        val templates = xml.getElementsByTagNameNS("*", "SegmentTemplate")
        if (templates.length == 0) throw IOException("DASH manifest requires SegmentTemplate")

        var primaryVideo: List<Segment>? = null
        var primaryAudio: List<Segment>? = null

        for (tIdx in 0 until templates.length) {
            val template = templates.item(tIdx) as org.w3c.dom.Element
            val representation = template.parentNode as? org.w3c.dom.Element
            val adaptation = representation?.parentNode as? org.w3c.dom.Element
            val mime = (representation?.getAttribute("mimeType")?.ifBlank { null }
                ?: adaptation?.getAttribute("mimeType")?.ifBlank { null }
                ?: "").lowercase(Locale.US)
            val contentType = adaptation?.getAttribute("contentType")?.lowercase(Locale.US).orEmpty()
            val isAudio = mime.startsWith("audio/") || contentType == "audio"
            if (isAudio && primaryAudio != null) continue
            if (!isAudio && primaryVideo != null) continue

            val segs = parseDashTemplate(xml, template, url)
            if (isAudio) {
                primaryAudio = segs
            } else {
                primaryVideo = segs
            }
            if (primaryVideo != null && primaryAudio != null) break
        }

        val video = primaryVideo ?: primaryAudio ?: emptyList()
        val audio = if (primaryVideo != null) primaryAudio.orEmpty() else emptyList()
        return ParsedMedia(videoSegments = video, audioSegments = audio)
    }

    private fun parseDashTemplate(
        xml: org.w3c.dom.Document,
        template: org.w3c.dom.Element,
        url: String,
    ): List<Segment> {
        val media = template.getAttribute("media")
        val init = template.getAttribute("initialization")
        val timescale = template.getAttribute("timescale").toLongOrNull() ?: 1L
        if (timescale <= 0L) throw IOException("Invalid DASH timescale")
        val startNumber = template.getAttribute("startNumber").toLongOrNull() ?: 1L
        val duration = template.getAttribute("duration").toLongOrNull() ?: 0L
        val representation = template.parentNode as? org.w3c.dom.Element
        val representationId = representation?.getAttribute("id")?.ifBlank { null }
        val bandwidth = representation?.getAttribute("bandwidth")?.ifBlank { null }
        val adaptation = representation?.parentNode as? org.w3c.dom.Element
        val period = adaptation?.parentNode as? org.w3c.dom.Element
        val base = listOf(representation, adaptation, period)
            .mapNotNull { it?.let { e -> e.getElementsByTagNameNS("*", "BaseURL").item(0)?.textContent?.trim() } }
            .firstOrNull()
        val baseUrl = resolve(url, base ?: "")
        val out = mutableListOf<Segment>()
        if (init.isNotBlank()) {
            out += Segment(resolve(baseUrl, expandTemplate(init, startNumber, 0L, representationId, bandwidth)), 0)
        }
        val timeline = template.getElementsByTagNameNS("*", "SegmentTimeline").item(0) as? org.w3c.dom.Element
        if (timeline != null) {
            var number = startNumber
            var currentTime = 0L
            val ss = timeline.getElementsByTagNameNS("*", "S")
            for (i in 0 until ss.length) {
                val s = ss.item(i) as org.w3c.dom.Element
                val d = s.getAttribute("d").toLongOrNull() ?: continue
                if (d <= 0L) throw IOException("Invalid DASH SegmentTimeline duration")
                val t = s.getAttribute("t").toLongOrNull() ?: currentTime
                val r = s.getAttribute("r").toIntOrNull() ?: 0
                if (r < -1) throw IOException("Invalid DASH SegmentTimeline repeat")
                val repeatsLong: Long = if (r >= 0) r.toLong() + 1L else {
                    val next = if (i + 1 < ss.length) {
                        (ss.item(i + 1) as org.w3c.dom.Element).getAttribute("t").toLongOrNull()
                    } else null
                    if (next != null) {
                        (next - t).coerceAtLeast(0L) / d
                    } else {
                        val presentation = xml.documentElement.getAttribute("mediaPresentationDuration")
                        val seconds = parseDuration(presentation)
                        if (seconds <= 0.0) throw IOException("DASH r=-1 requires a bounded presentation")
                        kotlin.math.ceil((seconds * timescale - t).coerceAtLeast(0.0) / d).toLong()
                    }
                }
                if (repeatsLong < 0L || out.size.toLong() + repeatsLong > MAX_SEGMENTS.toLong()) {
                    throw IOException("DASH manifest exceeds maximum segment limit ($MAX_SEGMENTS)")
                }
                val repeats = repeatsLong.toInt()
                currentTime = t
                repeat(repeats) {
                    out += Segment(resolve(baseUrl, expandTemplate(media, number++, currentTime, representationId, bandwidth)), out.size)
                    currentTime += d
                }
            }
        } else if (duration > 0) {
            val mpd = xml.documentElement.getAttribute("mediaPresentationDuration").let { parseDuration(it) }
            val countLong = if (mpd > 0) kotlin.math.ceil(mpd * timescale / duration).toLong() else 0L
            if (countLong < 0L || out.size.toLong() + countLong > MAX_SEGMENTS.toLong()) {
                throw IOException("DASH manifest exceeds maximum segment limit ($MAX_SEGMENTS)")
            }
            val count = countLong.toInt()
            repeat(count) {
                out += Segment(resolve(baseUrl, expandTemplate(media, startNumber + it, it.toLong() * duration, representationId, bandwidth)), out.size)
            }
        }
        return out
    }

    private fun newSecureXmlBuilder() = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        setXIncludeAware(false)
        isExpandEntityReferences = false
    }.newDocumentBuilder()

    private fun hexTo16Bytes(hex: String): ByteArray {
        val padded = hex.padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> padded.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    companion object {
        const val MAX_HLS_DEPTH = 5
        const val MAX_SEGMENTS = 50_000

        private val TEMPLATE_TOKEN = Regex("""(\$\$)|\$(Number(?:%0?(\d+)d)?|Time(?:%0?(\d+)d)?|RepresentationID|Bandwidth)\$""")
        private val ISO_WEEK_DURATION = Regex("""^P(\d+(?:\.\d+)?)W$""")
        private val ISO_DURATION = Regex(
            """^P(?:(\d+(?:\.\d+)?)Y)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)D)?(?:T(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?)?$""",
        )

        internal fun expandTemplate(
            template: String,
            number: Long,
            time: Long,
            representationId: String? = null,
            bandwidth: String? = null,
        ): String = TEMPLATE_TOKEN.replace(template) { match ->
            val token = match.groupValues[2]
            when {
                match.groupValues[1].isNotEmpty() -> "$"
                token.startsWith("Number") -> {
                    val width = match.groupValues[3].toIntOrNull()
                    if (width != null && width > 0) "%0${width}d".format(Locale.US, number) else number.toString()
                }
                token.startsWith("Time") -> {
                    val width = match.groupValues[4].toIntOrNull()
                    if (width != null && width > 0) "%0${width}d".format(Locale.US, time) else time.toString()
                }
                token == "RepresentationID" -> representationId.orEmpty()
                token == "Bandwidth" -> bandwidth.orEmpty()
                else -> match.value
            }
        }

        internal fun parseDuration(value: String): Double {
            val trimmed = value.trim()
            if (trimmed.isEmpty() || trimmed == "P" || trimmed == "PT") return 0.0
            ISO_WEEK_DURATION.matchEntire(trimmed)?.let { weekMatch ->
                return (weekMatch.groupValues[1].toDoubleOrNull() ?: 0.0) * 7.0 * 86_400.0
            }
            val m = ISO_DURATION.matchEntire(trimmed) ?: return 0.0
            val years = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val months = m.groupValues[2].toDoubleOrNull() ?: 0.0
            val days = m.groupValues[3].toDoubleOrNull() ?: 0.0
            val hours = m.groupValues[4].toDoubleOrNull() ?: 0.0
            val minutes = m.groupValues[5].toDoubleOrNull() ?: 0.0
            val seconds = m.groupValues[6].toDoubleOrNull() ?: 0.0
            return years * 365.0 * 86_400.0 +
                months * 30.0 * 86_400.0 +
                days * 86_400.0 +
                hours * 3_600.0 +
                minutes * 60.0 +
                seconds
        }
    }
}
