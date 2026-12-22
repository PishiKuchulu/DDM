package com.vertex.dm.core.common.util

import java.net.URI

/**
 * Masks credentials, bearer tokens, and sensitive query parameters before
 * writing URLs or diagnostic messages to Room error logs, UI logs, or
 * exported diagnostic reports (SEC-06).
 */
object SecretRedactor {

    private val SENSITIVE_QUERY_KEYS = setOf(
        "token", "access_token", "refresh_token", "auth", "key", "api_key", "apikey",
        "secret", "sig", "signature", "password", "pass", "pwd", "session", "sid",
        "x-amz-signature", "x-amz-security-token", "x-amz-credential", "expires", "policy",
        "cookie", "jwt", "bearer",
    )

    private val URL_FINDER = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val AUTH_HEADER_FINDER = Regex("""(?i)(authorization|proxy-authorization|cookie)\s*:\s*[^\r\n]+""")

    /** Redacts userinfo (`user:pass@`) and sensitive query params in a single URL. */
    fun redactUrl(rawUrl: String): String {
        if (rawUrl.isBlank()) return rawUrl
        return runCatching {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme ?: return@runCatching rawUrl
            val host = uri.host ?: return@runCatching rawUrl
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val userPart = if (!uri.rawUserInfo.isNullOrEmpty()) "***@" else ""
            val pathPart = uri.rawPath.orEmpty()
            val queryPart = uri.rawQuery?.let { q ->
                val redacted = q.split('&').joinToString("&") { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) {
                        pair
                    } else {
                        val key = pair.substring(0, idx)
                        if (key.lowercase() in SENSITIVE_QUERY_KEYS) "$key=***" else pair
                    }
                }
                "?$redacted"
            }.orEmpty()
            val fragmentPart = uri.rawFragment?.let { "#$it" }.orEmpty()
            "$scheme://$userPart$host$portPart$pathPart$queryPart$fragmentPart"
        }.getOrDefault(rawUrl)
    }

    /** Redacts embedded URLs and Authorization/Cookie header lines from arbitrary log text. */
    fun redactText(text: String): String {
        val urlsRedacted = URL_FINDER.replace(text) { match -> redactUrl(match.value) }
        return AUTH_HEADER_FINDER.replace(urlsRedacted) { match ->
            val headerName = match.groupValues[1]
            "$headerName: [REDACTED]"
        }
    }
}
