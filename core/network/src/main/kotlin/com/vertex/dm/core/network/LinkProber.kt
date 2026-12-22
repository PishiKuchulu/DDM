package com.vertex.dm.core.network

import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.common.errors.ErrorMapper
import com.vertex.dm.core.network.di.ProbeClient
import com.vertex.dm.core.network.model.LinkInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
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

    /**
     * @param connectTimeoutSeconds optional override of the probe client's
     *   connect timeout (the engine passes the user's setting).
     */
    suspend fun probe(
        url: String,
        userAgent: String? = null,
        connectTimeoutSeconds: Int? = null,
        headers: Map<String, String> = emptyMap(),
    ): Result<LinkInfo> = runCatching {
        val request = Request.Builder()
            .url(url)
            .apply {
                headers.forEach { (k, v) ->
                    if (!k.equals("Range", ignoreCase = true) && k.isNotBlank()) {
                        header(k, v)
                    }
                }
                if (userAgent != null) header("User-Agent", userAgent)
            }
            .header("Range", "bytes=0-0")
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

        val initialResponse = callClient.newCall(request).execute()
        val response = if (initialResponse.code == 405 || initialResponse.code == 501) {
            initialResponse.close()
            val headReq = Request.Builder()
                .url(url)
                .apply {
                    headers.forEach { (k, v) ->
                        if (!k.equals("Range", ignoreCase = true) && k.isNotBlank()) header(k, v)
                    }
                    if (userAgent != null) header("User-Agent", userAgent)
                }
                .head()
                .build()
            callClient.newCall(headReq).execute()
        } else {
            initialResponse
        }

        response.use { resp ->
            val code = resp.code
            when {
                code == 401 ->
                    throw VertexError.PermissionDenied("Authentication required (HTTP 401)")
                code == 429 ->
                    throw VertexError.ServerError(429)
                code in 400..499 && code != 416 ->
                    throw VertexError.LinkExpired(code)
                code in 500..599 ->
                    throw VertexError.ServerError(code)
            }

            val totalFromRange = resp.header("Content-Range")
                ?.substringAfter('/')
                ?.toLongOrNull()
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = resp.header("Accept-Ranges")
                ?.equals("bytes", ignoreCase = true) == true
            val supportsRange = code == 206 || (resp.request.method == "HEAD" && acceptRanges)

            val totalBytes = when {
                code == 206 && totalFromRange != null && totalFromRange >= 0 -> totalFromRange
                code != 206 && contentLength > 0 -> contentLength
                else -> -1L
            }

            val parsedDigest = parseDigestHeader(resp.header("Digest"), resp.header("Content-MD5"))
            val finalUrlStr = resp.request.url.toString()
            val downgraded = url.startsWith("https://", ignoreCase = true) &&
                finalUrlStr.startsWith("http://", ignoreCase = true)

            LinkInfo(
                finalUrl = finalUrlStr,
                fileName = parseFileName(resp.header("Content-Disposition"), resp.request.url.encodedPath),
                mimeType = resp.header("Content-Type")?.substringBefore(';')?.trim(),
                totalBytes = totalBytes,
                supportsRange = supportsRange,
                eTag = resp.header("ETag"),
                lastModified = resp.header("Last-Modified"),
                acceptRangesHeader = acceptRanges,
                digestAlgorithm = parsedDigest?.first,
                digestValue = parsedDigest?.second,
                downgradedToHttp = downgraded,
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

        private fun decodePercent(value: String): String = runCatching {
            // Preserve literal '+' per RFC 3986 / RFC 5987 (URLDecoder treats '+' as space).
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(value)

        /**
         * Extracts `(algorithm, lowercaseHex)` from RFC 3230 `Digest` or `Content-MD5` headers (CORE-20).
         */
        internal fun parseDigestHeader(digestHeader: String?, contentMd5: String?): Pair<String, String>? {
            if (!digestHeader.isNullOrBlank()) {
                val entries = digestHeader.split(',').map { it.trim() }
                for (entry in entries) {
                    val idx = entry.indexOf('=')
                    if (idx <= 0) continue
                    val rawAlg = entry.substring(0, idx).trim().lowercase()
                    val rawVal = entry.substring(idx + 1).trim()
                    val alg = when (rawAlg) {
                        "sha-512", "sha512" -> "SHA-512"
                        "sha-256", "sha256" -> "SHA-256"
                        "sha", "sha-1", "sha1" -> "SHA-1"
                        "md5" -> "MD5"
                        else -> null
                    } ?: continue
                    val hex = base64OrHexToHex(rawVal) ?: continue
                    return alg to hex
                }
            }
            if (!contentMd5.isNullOrBlank()) {
                base64OrHexToHex(contentMd5.trim())?.let { return "MD5" to it }
            }
            return null
        }

        private fun base64OrHexToHex(value: String): String? {
            if (Regex("^[0-9a-fA-F]{32,128}$").matches(value) && value.length % 2 == 0) {
                return value.lowercase()
            }
            return runCatching {
                val bytes = java.util.Base64.getDecoder().decode(value)
                if (bytes.size in setOf(16, 20, 32, 64)) {
                    bytes.joinToString("") { "%02x".format(it) }
                } else {
                    null
                }
            }.getOrNull()
        }
    }
}
