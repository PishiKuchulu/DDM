package com.vertex.dm.core.network

import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.common.errors.ErrorMapper
import com.vertex.dm.core.network.di.ProbeClient
import com.vertex.dm.core.network.model.LinkInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Probes a link to learn everything needed before enqueueing a download:
 * final URL, file name, size, MIME type and range/resume support.
 *
 * Strategy: issue a small GET with `Range: bytes=0-0`. A 206 answer proves
 * range support and usually reports the full size via `Content-Range`.
 * A plain 200 still yields headers and starts a normal single-stream download.
 */
@Singleton
class LinkProber @Inject constructor(
    @ProbeClient private val client: OkHttpClient,
) {

    private var urlCheck: (String) -> Boolean =
        com.vertex.dm.core.common.util.HostValidator::validateUrl

    /** Test seam: a permissive check keeps loopback fixtures working. */
    constructor(
        client: OkHttpClient,
        urlCheck: (String) -> Boolean,
    ) : this(client) {
        this.urlCheck = urlCheck
    }

    /**
     * @param connectTimeoutSeconds optional override of the probe client's
     *   connect timeout (the engine passes the user's setting).
     * @param headers cookies/custom headers for this download; without them
     *   an authenticated URL fails here before the chunks ever run.
     * @param referrer the download's referrer, sent as `Referer` exactly
     *   like the chunk phase sends it; an explicit `Referer` entry in
     *   [headers] wins.
     */
    suspend fun probe(
        url: String,
        userAgent: String? = null,
        connectTimeoutSeconds: Int? = null,
        headers: Map<String, String> = emptyMap(),
        referrer: String? = null,
    ): Result<LinkInfo> = runCatching {
        if (!urlCheck(url)) throw VertexError.InvalidUrl(url)
        val mergedHeaders = headers.toMutableMap()
        if (referrer != null &&
            mergedHeaders.keys.none { it.equals("Referer", ignoreCase = true) }
        ) {
            mergedHeaders["Referer"] = referrer
        }
        val credentialsSupplied = mergedHeaders.keys.any {
            it.equals("Cookie", ignoreCase = true) ||
                it.equals("Authorization", ignoreCase = true)
        }
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-0")
            .apply {
                if (userAgent != null) header("User-Agent", userAgent)
                mergedHeaders.forEach { (k, v) -> header(k, v) }
            }
            .get()
            .build()

        val callClient = if (connectTimeoutSeconds != null) {
            // Shares the pool/dispatcher with the base client; only the
            // connect timeout differs.
            client.newBuilder()
                .connectTimeout(connectTimeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
                .build()
        } else {
            client
        }

        callClient.newCall(request).execute().use { response ->
            val code = response.code
            when {
                code in 401..403 && credentialsSupplied ->
                    // Credentials were sent and still rejected: not proof the
                    // link expired (wrong scope, stale cookie, ...). Return
                    // unknown metadata and let the chunk phase decide.
                    return@use LinkInfo(
                        finalUrl = response.request.url.toString(),
                        fileName = parseFileName(
                            response.header("Content-Disposition"),
                            response.request.url.encodedPath,
                        ),
                        mimeType = response.header("Content-Type")?.substringBefore(';')?.trim(),
                        totalBytes = -1L,
                        supportsRange = false,
                        eTag = response.header("ETag"),
                        lastModified = response.header("Last-Modified"),
                        acceptRangesHeader = false,
                    )
                code in 400..499 && code !in listOf(416) ->
                    throw VertexError.LinkExpired(code)
                code in 500..599 ->
                    throw VertexError.ServerError(code)
            }

            val totalFromRange = response.header("Content-Range")
                ?.substringAfter('/')
                ?.toLongOrNull()
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val supportsRange = code == 206

            // When the server ignored the range request the body is the whole
            // file; content-length is then the full size. When 206, the body is
            // only one byte and the real size lives in Content-Range.
            val totalBytes = when {
                supportsRange && totalFromRange != null && totalFromRange >= 0 -> totalFromRange
                !supportsRange && contentLength > 0 -> contentLength
                else -> -1L
            }

            LinkInfo(
                finalUrl = response.request.url.toString(),
                fileName = parseFileName(response.header("Content-Disposition"), response.request.url.encodedPath),
                mimeType = response.header("Content-Type")?.substringBefore(';')?.trim(),
                totalBytes = totalBytes,
                supportsRange = supportsRange,
                eTag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                acceptRangesHeader = response.header("Accept-Ranges")
                    ?.equals("bytes", ignoreCase = true) == true,
            )
        }
    }.recoverCatching { t ->
        throw ErrorMapper.fromThrowable(t)
    }

    companion object {
        /**
         * Extracts a file name from a Content-Disposition header, supporting both
         * `filename=name.ext` and RFC 5987 `filename*=UTF-8''percent%20encoded`.
         */
        fun parseFileName(header: String?, encodedPath: String?): String? {
            header ?: return urlSegment(encodedPath)
            val utf8Name = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;]+)""")
                .find(header)?.groupValues?.getOrNull(1)
            if (utf8Name != null) {
                val decoded = decodePercent(utf8Name.trim())
                if (decoded.isNotBlank()) return decoded
            }
            val quoted = Regex("""filename\s*=\s*"([^"]+)"""").find(header)?.groupValues?.getOrNull(1)
            if (quoted != null && quoted.isNotBlank()) return quoted
            val plain = Regex("""filename\s*=\s*([^;]+)""").find(header)?.groupValues?.getOrNull(1)
            if (plain != null && plain.isNotBlank()) return plain.trim()
            return urlSegment(encodedPath)
        }

        private fun urlSegment(encodedPath: String?): String? {
            val segment = encodedPath?.substringAfterLast('/') ?: return null
            if (segment.isBlank()) return null
            return decodePercent(segment).ifBlank { null }
        }

        private fun decodePercent(value: String): String =
            com.vertex.dm.core.common.util.UrlValidator.percentDecode(value)
    }
}
