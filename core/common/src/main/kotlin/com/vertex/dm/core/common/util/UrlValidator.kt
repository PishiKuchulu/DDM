package com.vertex.dm.core.common.util

import java.net.URI
import java.net.URISyntaxException

/**
 * Validates and normalizes download URLs. Pure JVM (no android.* imports)
 * so it stays fully unit-testable on the host.
 */
object UrlValidator {

    private val SUPPORTED_SCHEMES = setOf("http", "https", "ftp", "ftps")
    private val URL_REGEX = Regex("""(?:https?|ftps?)://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val MAGNET_REGEX = Regex("""magnet:\?[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val BTIH_HEX = Regex("^[0-9a-fA-F]{40}$")
    private val BTIH_BASE32 = Regex("^[A-Za-z2-7]{32}$")
    private val BTMH_SHA256 = Regex("^1220[0-9a-fA-F]{64}$")

    /** Returns a normalized HTTP(S) or validated Magnet URI, or null when unusable. */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // Magnet is a URI without an authority/host, so it must be handled
        // separately from HTTP(S). Require a valid BitTorrent xt info-hash
        // (40-char hex / 32-char base32 btih, or 1220+64-char hex btmh) so
        // malformed magnet-looking strings never enter the download pipeline.
        if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            return runCatching {
                val uri = URI(trimmed)
                if (!uri.scheme.equals("magnet", ignoreCase = true)) return@runCatching null
                // Magnet URIs are opaque: rawQuery is always null, the
                // parameters live in the scheme-specific part after '?'.
                val magnetQuery = uri.rawSchemeSpecificPart?.removePrefix("?")
                if (magnetQuery.isNullOrBlank()) return@runCatching null
                val hasValidHash = magnetQuery.split('&').any { part ->
                    val key = decodePercent(part.substringBefore('=', part))
                    if (!key.equals("xt", ignoreCase = true)) return@any false
                    val value = decodePercent(part.substringAfter('=', "")).trim()
                    isValidBitTorrentXt(value)
                }
                if (!hasValidHash) null else trimmed
            }.getOrNull()
        }

        val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme !in SUPPORTED_SCHEMES) return null
            if (uri.host.isNullOrBlank()) return null
            candidate
        } catch (_: URISyntaxException) {
            null
        }
    }

    fun isValid(raw: String): Boolean = normalize(raw) != null

    /**
     * Extracts every valid supported download link from free-form text, preserving order and
     * removing duplicates. Used by the share-target and bulk import flows.
     */
    fun extractUrls(text: String): List<String> {
        return (URL_REGEX.findAll(text).map { it.value } + MAGNET_REGEX.findAll(text).map { it.value })
            .map { it.trimEnd('.', ',') }
            .mapNotNull { normalize(it) }
            .toList()
            .distinct()
    }

    /** Decoded last path segment of the URL without query/fragment — may be null. */
    fun lastPathSegment(url: String): String? = runCatching {
        val uri = URI(url)
        val rawPath = uri.rawPath ?: return@runCatching null
        val raw = rawPath.substringAfterLast('/')
        if (raw.isBlank()) null else decodePercent(raw).ifBlank { null }
    }.getOrNull()

    private fun isValidBitTorrentXt(value: String): Boolean {
        val lower = value.lowercase()
        return when {
            lower.startsWith("urn:btih:") -> {
                val payload = value.substring("urn:btih:".length).trim()
                BTIH_HEX.matches(payload) || BTIH_BASE32.matches(payload)
            }
            lower.startsWith("urn:btmh:") -> {
                val payload = value.substring("urn:btmh:".length).trim()
                BTMH_SHA256.matches(payload)
            }
            else -> false
        }
    }

    private fun decodePercent(value: String): String = runCatching {
        java.net.URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrDefault(value)
}
