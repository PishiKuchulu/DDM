package com.vertex.dm.core.storage

import java.text.Normalizer

/**
 * Deterministic, Unicode-safe file-name resolution and sanitization.
 *
 * Priority order:
 * 1. explicit user input,
 * 2. Content-Disposition header (parsed upstream, passed in),
 * 3. URL last path segment,
 * 4. fallback name derived from the MIME type.
 */
object FileNameParser {

    private val INVALID_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
    private val TRAILING_DOTS_SPACES = Regex("""[. ]+$""")
    private val LEADING_DOTS_SPACES = Regex("""^[. ]+""")
    private val RESERVED_WINDOWS = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    /** Picks the best name from the available hints. Never returns blank. */
    fun resolve(
        userInput: String?,
        contentDispositionName: String?,
        urlSegment: String?,
        mimeType: String?,
        fallbackBase: String = "download",
    ): String {
        val candidate = userInput?.takeIf { it.isNotBlank() }
            ?: contentDispositionName?.takeIf { it.isNotBlank() }
            ?: urlSegment?.takeIf { it.isNotBlank() }
            ?: fallbackName(mimeType, fallbackBase)
        return sanitize(candidate, mimeType)
    }

    /**
     * Strips filesystem-hostile characters, control chars and reserved names
     * while preserving Unicode letters (Persian, Arabic, CJK…).
     */
    fun sanitize(raw: String, mimeType: String? = null): String {
        var name = raw.trim()
        name = INVALID_CHARS.replace(name, "_")
        name = name.replace('\t', ' ')
        // Collapse runs of whitespace
        name = name.replace(Regex("\\s+"), " ").trim()
        name = TRAILING_DOTS_SPACES.replace(name, "")
        name = LEADING_DOTS_SPACES.replace(name, "")
        // NFC normalization keeps combined Unicode forms consistent
        name = Normalizer.normalize(name, Normalizer.Form.NFC)
        if (name.isBlank()) name = fallbackName(mimeType, "download")
        if (name.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) name = truncateKeepingExtension(name)
        // Compare the stem, not the whole name: "CON.txt" is reserved on
        // Windows exactly like "CON". The extension is kept.
        if (name.substringBefore('.').uppercase() in RESERVED_WINDOWS) name = "_$name"
        name = ensureExtension(name, mimeType)
        // An appended extension can push a byte-exact name over the limit.
        if (name.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) name = truncateKeepingExtension(name)
        return name
    }

    /** Truncates the base to the UTF-8 byte budget, keeping the extension intact. */
    private fun truncateKeepingExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot - 1 in 1..10) name.substring(dot) else ""
        val base = if (ext.isEmpty()) name else name.substring(0, dot)
        val budget = (MAX_NAME_BYTES - ext.toByteArray(Charsets.UTF_8).size).coerceAtLeast(1)
        val kept = truncateToUtf8Bytes(base, budget).trimEnd(' ', '.')
        return kept + ext
    }

    /** Cuts [text] to at most [maxBytes] UTF-8 bytes, never splitting a character. */
    private fun truncateToUtf8Bytes(text: String, maxBytes: Int): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val codePoint = text.codePointAt(end)
            val charBytes = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
            if (bytes + charBytes > maxBytes) break
            bytes += charBytes
            end += Character.charCount(codePoint)
        }
        return text.substring(0, end)
    }

    /** Appends an extension inferred from the MIME type when none exists. */
    fun ensureExtension(name: String, mimeType: String?): String {
        if (name.contains('.')) return name
        val ext = mimeType?.let { MimeTypeMapper.extensionFromMime(it) } ?: return name
        return "$name.$ext"
    }

    /** "file.zip" + existing [file.zip, file (1).zip] -> "file (2).zip". */
    fun dedupe(name: String, existing: Set<String>): String {
        if (name !in existing) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        var candidate = "$base ($counter)$ext"
        while (candidate in existing) {
            counter++
            candidate = "$base ($counter)$ext"
        }
        return candidate
    }

    private fun fallbackName(mimeType: String?, base: String): String =
        mimeType?.let { MimeTypeMapper.extensionFromMime(it) }
            ?.let { "$base.$it" } ?: base

    private const val MAX_NAME_BYTES = 255
}
