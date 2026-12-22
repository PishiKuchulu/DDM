package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.errors.VertexError
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * Downloads one byte range into its temp part file, honoring the rate limiter
 * and reporting progress through [onProgress] (cumulative chunk bytes).
 *
 * HTTP response contract:
 * - 206 with a matching `Content-Range` start → resume data, appended at the
 *   exact offset.
 * - 206 whose `Content-Range` starts elsewhere → the server is misaligned;
 *   reported as [Outcome.RestartFromZero] so the engine can re-plan.
 * - 200 to a request whose range starts beyond zero → the server ignored
 *   `If-Range`/`Range` (source changed) → [Outcome.RestartFromZero].
 * - 416 while resuming (range start > 0) → local state is stale (the source
 *   shrank or changed) → [Outcome.RestartFromZero].
 * - 416 on a fresh request (range start == 0) → the server cannot serve
 *   ranges at all → fatal [VertexError.RangeNotSatisfiable] (never retried,
 *   never silently treated as success).
 */
class ChunkDownloadTask(
    private val client: OkHttpClient,
    private val url: String,
    private val userAgent: String?,
    private val referrer: String?,
    private val extraHeaders: Map<String, String>,
    private val chunkIndex: Int,
    private val startByte: Long,
    /** Inclusive end; -1 = stream until EOF. */
    private val endByte: Long,
    private val alreadyDownloaded: Long,
    private val tempFile: File,
    private val etag: String?,
    private val rateLimiter: RateLimiter,
    private val bufferSize: Int = 64 * 1024,
    /** Registers the live OkHttp call so pause/cancel can abort sockets. */
    private val callRegistry: MutableMap<Int, Call>? = null,
    private val lastModified: String? = null,
    /** When false, unexpected text/html responses fail cleanly as HtmlResponseDetected (CORE-11). */
    private val allowHtml: Boolean = true,
) {

    /**
     * Result of one chunk execution.
     *
     * @property completed final cumulative byte count when finished normally.
     * @property RestartFromZero server sent the full body / a misaligned range
     *           — caller must restart the whole download from zero.
     */
    sealed interface Outcome {
        data class Completed(val totalBytes: Long) : Outcome
        data object RestartFromZero : Outcome
    }

    /**
     * Network+disk loop. The OkHttp call itself is blocking, but the rate
     * limiter suspends instead of sleeping, so cancellation stays responsive.
     */
    suspend fun execute(
        isCanceled: () -> Boolean,
        onProgress: (cumulativeBytes: Long) -> Unit,
    ): Outcome {
        var downloaded = alreadyDownloaded
        if (endByte >= 0 && downloaded >= (endByte - startByte + 1)) {
            return Outcome.Completed(downloaded)
        }

        val rangeStart = startByte + downloaded
        val rangeHeader =
            if (endByte >= 0) "bytes=$rangeStart-$endByte" else "bytes=$rangeStart-"

        val ifRangeValue = etag?.takeIf { it.isNotBlank() } ?: lastModified?.takeIf { it.isNotBlank() }
        val request = Request.Builder()
            .url(url)
            .header("Range", rangeHeader)
            .apply {
                if (ifRangeValue != null) header("If-Range", ifRangeValue)
                if (userAgent != null) header("User-Agent", userAgent)
                if (referrer != null) header("Referer", referrer)
                extraHeaders.forEach { (k, v) -> header(k, v) }
            }
            .get()
            .build()

        val call = client.newCall(request)
        callRegistry?.put(chunkIndex, call)
        try {
            call.execute().use { response ->
                when {
                    response.code == 416 -> {
                        if (rangeStart > 0) return Outcome.RestartFromZero
                        throw VertexError.RangeNotSatisfiable()
                    }

                    response.code == 401 ->
                        throw VertexError.PermissionDenied("Authentication required (HTTP 401)")

                    response.code == 429 ->
                        throw VertexError.ServerError(429, parseRetryAfterMs(response.header("Retry-After")))

                    response.code == 200 && rangeStart > 0 ->
                        return Outcome.RestartFromZero

                    response.code == 206 -> {
                        val actualStart = response.header("Content-Range")
                            ?.let { CONTENT_RANGE_START.find(it)?.groupValues?.getOrNull(1) }
                            ?.toLongOrNull()
                        if (actualStart != null && actualStart != rangeStart) {
                            return Outcome.RestartFromZero
                        }
                    }

                    !response.isSuccessful ->
                        throw if (response.code in 500..599) {
                            VertexError.ServerError(response.code, parseRetryAfterMs(response.header("Retry-After")))
                        } else {
                            VertexError.LinkExpired(response.code)
                        }
                }

                val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                if (!allowHtml && (contentType == "text/html" || contentType == "application/xhtml+xml")) {
                    throw VertexError.HtmlResponseDetected(contentType)
                }

                val body = response.body ?: throw IOException("Empty body")
                val expectedTotal = if (endByte >= 0) endByte - startByte + 1 else -1L
                RandomAccessFile(tempFile, "rw").use { raf ->
                    if (downloaded == 0L && expectedTotal in 1L..MAX_PREALLOC_BYTES && raf.length() < expectedTotal) {
                        // Pre-allocate bounded chunk temp file to reduce fragmentation (CORE-15).
                        runCatching { raf.setLength(expectedTotal) }
                    } else if (raf.length() > downloaded) {
                        // Drop bytes a previous failed attempt may have left beyond
                        // the trusted offset so assembly never sees stale data.
                        raf.setLength(downloaded)
                    }
                    raf.seek(downloaded)
                    val source = body.byteStream()
                    val buffer = ByteArray(bufferSize)
                    while (true) {
                        if (isCanceled()) throw VertexError.Canceled()
                        if (expectedTotal >= 0 && downloaded >= expectedTotal) break
                        val toRead = if (expectedTotal >= 0) {
                            minOf(buffer.size.toLong(), expectedTotal - downloaded).toInt()
                        } else {
                            buffer.size
                        }
                        val read = source.read(buffer, 0, toRead)
                        if (read <= 0) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded)
                        rateLimiter.acquire(read)
                    }
                    raf.fd.sync()
                }

                // Verify chunk completeness when size is known.
                if (expectedTotal >= 0 && downloaded < expectedTotal) {
                    throw VertexError.ConnectionReset()
                }
                return Outcome.Completed(downloaded)
            }
        } finally {
            callRegistry?.remove(chunkIndex)
        }
    }

    companion object {
        private const val MAX_PREALLOC_BYTES: Long = 256L * 1024 * 1024 // cap per-chunk prealloc at 256 MiB
        private const val MAX_RETRY_AFTER_MS: Long = 300_000L // cap Retry-After delay at 5 minutes

        fun fileNameFor(downloadId: Long, chunkIndex: Int): String =
            "d${downloadId}_c$chunkIndex.part"

        /** Parses RFC 9110 `Retry-After` (delta-seconds or HTTP-date) into bounded milliseconds (CORE-09). */
        fun parseRetryAfterMs(header: String?, nowEpochMillis: Long = System.currentTimeMillis()): Long? {
            val trimmed = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            trimmed.toLongOrNull()?.let { seconds ->
                return if (seconds >= 0L) (seconds * 1_000L).coerceAtMost(MAX_RETRY_AFTER_MS) else null
            }
            return runCatching {
                val target = java.time.ZonedDateTime.parse(
                    trimmed,
                    java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
                ).toInstant().toEpochMilli()
                (target - nowEpochMillis).coerceIn(0L, MAX_RETRY_AFTER_MS)
            }.getOrNull()
        }

        /** Matches the leading offset of a `Content-Range: bytes 100-200/1234` header. */
        private val CONTENT_RANGE_START = Regex("""^bytes\s+(\d+)-""", RegexOption.IGNORE_CASE)
    }
}
