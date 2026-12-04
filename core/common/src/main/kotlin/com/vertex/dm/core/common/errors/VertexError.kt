package com.vertex.dm.core.common.errors

/**
 * Typed error hierarchy for the download pipeline.
 *
 * Every error knows whether it is worth retrying; permanent errors fail the
 * download immediately instead of burning retries.
 */
sealed class VertexError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** True when a retry with backoff may succeed. */
    abstract val isRetryable: Boolean

    class NetworkLost : VertexError("Network connection lost") {
        override val isRetryable: Boolean get() = true
    }

    class Timeout(cause: Throwable? = null) : VertexError("Connection timed out", cause) {
        override val isRetryable: Boolean get() = true
    }

    class DnsFailure(cause: Throwable? = null) : VertexError("Could not resolve host", cause) {
        override val isRetryable: Boolean get() = true
    }

    class ConnectionReset(cause: Throwable? = null) : VertexError("Connection was reset", cause) {
        override val isRetryable: Boolean get() = true
    }

    class ServerError(val code: Int) : VertexError("Server error $code") {
        override val isRetryable: Boolean get() = code in 500..599
    }

    class LinkExpired(val code: Int) :
        VertexError("Link is no longer valid (HTTP $code)") {
        override val isRetryable: Boolean get() = false
    }

    class InvalidUrl(val url: String) : VertexError("Invalid URL: $url") {
        override val isRetryable: Boolean get() = false
    }

    class RangeNotSatisfiable : VertexError("Server cannot serve the requested range") {
        override val isRetryable: Boolean get() = false
    }

    class StorageUnavailable(val detail: String) :
        VertexError("Storage unavailable: $detail") {
        override val isRetryable: Boolean get() = false
    }

    /** TLS failure (bad certificate, handshake failure): retrying cannot fix it. */
    class SslFailure(cause: Throwable? = null) : VertexError("TLS connection failed", cause) {
        override val isRetryable: Boolean get() = false
    }

    /** Checksum configured with only one of algorithm/value, or an unknown algorithm. */
    class InvalidChecksumConfig(val detail: String) :
        VertexError("Invalid checksum configuration: $detail") {
        override val isRetryable: Boolean get() = false
    }

    class ChecksumMismatch(val algorithm: String) :
        VertexError("Integrity check failed ($algorithm)") {
        override val isRetryable: Boolean get() = false
    }

    class FileSizeMismatch(val expected: Long, val actual: Long) :
        VertexError("Size mismatch: expected $expected bytes, got $actual") {
        override val isRetryable: Boolean get() = false
    }

    class SourceChanged : VertexError("File changed on server since download started") {
        override val isRetryable: Boolean get() = false
    }

    class Canceled : VertexError("Download canceled") {
        override val isRetryable: Boolean get() = false
    }

    class Paused : VertexError("Download paused") {
        override val isRetryable: Boolean get() = false
    }

    class Unknown(cause: Throwable?) : VertexError("Unexpected error", cause) {
        override val isRetryable: Boolean get() = true
    }
}

/**
 * Maps low-level [Throwable]s coming from OkHttp / IO into typed [VertexError]s.
 */
object ErrorMapper {

    fun fromThrowable(t: Throwable): VertexError = when {
        t is VertexError -> t
        t is java.net.UnknownHostException -> VertexError.DnsFailure(t)
        t is java.net.SocketTimeoutException -> VertexError.Timeout(t)
        t is java.net.ConnectException -> VertexError.ConnectionReset(t)
        t is javax.net.ssl.SSLException -> VertexError.SslFailure(t)
        t is java.io.FileNotFoundException -> VertexError.StorageUnavailable(t.message ?: "File not found")
        t is java.io.IOException && isStorageFailure(t) ->
            VertexError.StorageUnavailable(t.message ?: "Storage failure")
        t is java.io.IOException && t.message?.contains("broken pipe", ignoreCase = true) == true ->
            VertexError.ConnectionReset(t)
        t is java.io.IOException -> VertexError.NetworkLost()
        else -> VertexError.Unknown(t)
    }

    /** ENOSPC / permission-denied / read-only-filesystem style IO failures. */
    private fun isStorageFailure(t: java.io.IOException): Boolean {
        val message = t.message.orEmpty().lowercase()
        return "no space left" in message || "enospc" in message ||
            "permission denied" in message || "eacces" in message ||
            "read-only file system" in message || "erofs" in message ||
            "no such file or directory" in message
    }
}
