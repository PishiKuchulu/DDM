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
                // Magnet URIs are opaque, so rawQuery is always null; the
                // query lives in the scheme-specific part after the '?'.
                val query = uri.rawSchemeSpecificPart?.removePrefix("?").orEmpty()
                if (query.isBlank()) return@runCatching null
                val hasBtih = query.split('&').any { part ->
                    val key = percentDecode(part.substringBefore('=', part))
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
     * Percent-decodes %XX sequences as UTF-8. Unlike [java.net.URLDecoder]
     * this leaves '+' as a literal plus: '+' is only a space in
     * application/x-www-form-urlencoded bodies, never in URIs, magnet
     * queries, paths or Content-Disposition values.
     */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi != -1 && lo != -1) {
                    bytes.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            // Malformed '%' is kept literally; other chars go in as UTF-8.
            bytes.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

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
