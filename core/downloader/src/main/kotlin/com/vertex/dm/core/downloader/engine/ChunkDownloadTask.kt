package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.storage.PartFileNames
import com.vertex.dm.core.storage.SeekablePart
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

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
    /**
     * Open random-access handle to this chunk's part file. The caller opens
     * a fresh handle per attempt (the task closes it); the part may live on
     * a plain path or in a user-picked SAF folder.
     */
    private val part: SeekablePart,
    private val etag: String?,
    private val rateLimiter: RateLimiter,
    private val bufferSize: Int = 64 * 1024,
    /** Registers the live OkHttp call so pause/cancel can abort sockets. */
    private val callRegistry: MutableMap<Int, Call>? = null,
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
        // Part files live in cacheDir and can be evicted or truncated, so the
        // DB offset is not proof the bytes are on disk. A part shorter than
        // the trusted offset means the prefix is gone: restart this chunk
        // from zero instead of seeking past EOF and writing a zero hole.
        // length() is 0 for a missing part, which resets correctly too.
        if (part.length() < downloaded) downloaded = 0
        if (endByte >= 0 && downloaded >= (endByte - startByte + 1)) {
            return Outcome.Completed(downloaded)
        }

        val rangeStart = startByte + downloaded
        val rangeHeader =
            if (endByte >= 0) "bytes=$rangeStart-$endByte" else "bytes=$rangeStart-"

        val request = Request.Builder()
            .url(url)
            .header("Range", rangeHeader)
            .apply {
                if (etag != null) header("If-Range", etag)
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
                        // Range beyond content: either already complete (handled
                        // above) or the resume position no longer exists.
                        if (rangeStart > 0) return Outcome.RestartFromZero
                        throw VertexError.RangeNotSatisfiable()
                    }

                    response.code == 200 && rangeStart > 0 ->
                        // Server ignored If-Range / range — source changed.
                        return Outcome.RestartFromZero

                    response.code == 206 -> {
                        // A 206 answer must start exactly where we asked.
                        // Misaligned ranges would silently corrupt the file.
                        val actualStart = response.header("Content-Range")
                            ?.let { CONTENT_RANGE_START.find(it)?.groupValues?.getOrNull(1) }
                            ?.toLongOrNull()
                        if (actualStart != null && actualStart != rangeStart) {
                            return Outcome.RestartFromZero
                        }
                        if (actualStart == null && rangeStart > 0) {
                            // A 206 without Content-Range cannot be trusted
                            // to start at the resume offset; restart cleanly.
                            return Outcome.RestartFromZero
                        }
                    }

                    !response.isSuccessful ->
                        throw if (response.code in 500..599) {
                            VertexError.ServerError(response.code)
                        } else {
                            VertexError.LinkExpired(response.code)
                        }
                }

                val body = response.body ?: throw IOException("Empty body")
                val expectedTotal = if (endByte >= 0) endByte - startByte + 1 else -1L
                part.use {
                    // Drop bytes a previous failed attempt may have left beyond
                    // the trusted offset so assembly never sees stale data.
                    if (part.length() > downloaded) part.setLength(downloaded)
                    part.seek(downloaded)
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
                        part.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded)
                        rateLimiter.acquire(read)
                    }
                    part.sync()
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
        fun fileNameFor(downloadId: Long, chunkIndex: Int): String =
            PartFileNames.fileNameFor(downloadId, chunkIndex)

        /** Matches the leading offset of a `Content-Range: bytes 100-200/1234` header. */
        private val CONTENT_RANGE_START = Regex("""^bytes\s+(\d+)-""", RegexOption.IGNORE_CASE)
    }
}
