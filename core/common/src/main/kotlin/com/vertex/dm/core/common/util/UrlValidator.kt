package com.vertex.dm.core.common.util

import java.net.URI
import java.net.URISyntaxException

/**
 * Validates and normalizes download URLs. Pure JVM (no android.* imports)
 * so it stays fully unit-testable on the host.
 */
object UrlValidator {

    private val SUPPORTED_SCHEMES = setOf("http", "https")
    private val URL_REGEX = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
    private val MAGNET_REGEX = Regex("""magnet:\?[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)

    /** Returns a normalized HTTP(S) or validated Magnet URI, or null when unusable. */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // Magnet is a URI without an authority/host, so it must be handled
        // separately from HTTP(S). Require a BitTorrent xt parameter here so
        // malformed magnet-looking strings never enter the download pipeline.
        if (trimmed.startsWith("magnet:", ignoreCase = true)) {
            return runCatching {
                val uri = URI(trimmed)
                if (!uri.scheme.equals("magnet", ignoreCase = true)) return@runCatching null
                if (uri.rawQuery.isNullOrBlank()) return@runCatching null
                val hasBtih = uri.rawQuery.orEmpty().split('&').any { part ->
                    val key = part.substringBefore('=', part).let {
                        runCatching { java.net.URLDecoder.decode(it, Charsets.UTF_8.name()) }.getOrDefault(it)
                    }
                    key.equals("xt", ignoreCase = true) &&
                        part.substringAfter('=', "").let { value ->
                            value.contains("urn:btih:", ignoreCase = true) ||
                                value.contains("urn:btmh:", ignoreCase = true)
                        }
                }
                if (!hasBtih) null else trimmed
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
        val path = uri.path ?: return@runCatching null
        val raw = path.substringAfterLast('/')
        if (raw.isBlank()) null else raw
    }.getOrNull()
}
