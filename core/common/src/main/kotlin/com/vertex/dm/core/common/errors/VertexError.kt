package com.vertex.dm.core.common.errors

import com.vertex.dm.core.common.util.SecretRedactor

/** High-level classification driving engine retries and UI remediation prompts (CORE-10). */
enum class ErrorCategory { RETRYABLE, PERMANENT, USER_ACTION }

/**
 * Typed error hierarchy for the download pipeline.
 *
 * Every error knows whether it is worth retrying and whether user action
 * (e.g. refreshing an expired link, signing in, or freeing storage) is needed.
 */
sealed class VertexError(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** True when a retry with backoff may succeed. */
    abstract val isRetryable: Boolean

    open val category: ErrorCategory
        get() = if (isRetryable) ErrorCategory.RETRYABLE else ErrorCategory.PERMANENT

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

    class TlsError(cause: Throwable? = null) :
        VertexError("Secure TLS/certificate verification failed: ${cause?.message ?: "untrusted certificate"}", cause) {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
    }

    class ServerError(val code: Int, val retryAfterMs: Long? = null) : VertexError("Server error $code") {
        override val isRetryable: Boolean get() = code in 500..599 || code == 429
    }

    class LinkExpired(val code: Int) :
        VertexError("Link is no longer valid (HTTP $code)") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
    }

    class HtmlResponseDetected(val contentType: String) :
        VertexError("Server returned a web page ($contentType) instead of a file — login or captcha may be required") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
    }

    class CleartextDowngradeBlocked(val url: String) :
        VertexError("Blocked insecure HTTPS-to-HTTP downgrade for ${SecretRedactor.redactUrl(url)}") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
    }

    class InvalidUrl(val url: String) : VertexError("Invalid URL: ${SecretRedactor.redactUrl(url)}") {
        override val isRetryable: Boolean get() = false
    }

    class UnsupportedProtocol(val url: String) :
        VertexError("Unsupported protocol: ${SecretRedactor.redactUrl(url)}") {
        override val isRetryable: Boolean get() = false
    }

    /** A transport kind is persisted before its execution engine is available. */
    class UnsupportedDownloadKind(val kind: String) :
        VertexError("Download kind is not supported by the active engine: $kind") {
        override val isRetryable: Boolean get() = false
    }

    class RangeNotSatisfiable : VertexError("Server cannot serve the requested range") {
        override val isRetryable: Boolean get() = false
    }

    class PermissionDenied(val detail: String) : VertexError("Permission denied: $detail") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
    }

    class StorageUnavailable(val detail: String) :
        VertexError("Storage unavailable: $detail") {
        override val isRetryable: Boolean get() = true
    }

    class ChecksumMismatch(val algorithm: String) :
        VertexError("Integrity check failed ($algorithm)") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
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

    /** Storage-related condition; not fatal by itself, engine waits instead of failing. */
    class InsufficientStorage(val requiredBytes: Long, val availableBytes: Long) :
        VertexError("Not enough storage: need $requiredBytes, have $availableBytes") {
        override val isRetryable: Boolean get() = false
        override val category: ErrorCategory get() = ErrorCategory.USER_ACTION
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
        t is javax.net.ssl.SSLException -> VertexError.TlsError(t)
        t is java.io.IOException && t.message?.contains("broken pipe", ignoreCase = true) == true ->
            VertexError.ConnectionReset(t)
        t is java.io.IOException -> VertexError.NetworkLost()
        else -> VertexError.Unknown(t)
    }
}
