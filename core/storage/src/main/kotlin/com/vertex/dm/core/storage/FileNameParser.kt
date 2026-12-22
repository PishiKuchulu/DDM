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

    private val INVALID_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    /** Unicode bidi control characters used in spoofing attacks (e.g. RLO U+202E). */
    private val BIDI_CONTROL_CHARS = Regex("""[\u202A-\u202E\u2066-\u2069\u200E\u200F]""")
    private val TRAILING_DOTS_SPACES = Regex("""[. ]+$""")
    private val LEADING_DOTS_SPACES = Regex("""^[. ]+""")
    private val RESERVED_WINDOWS = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )
    private val EXECUTABLE_EXTENSIONS = setOf(
        "apk", "apks", "xapk", "exe", "msi", "bat", "cmd", "sh", "ps1", "vbs", "js", "jar", "dex", "scr", "com", "pif",
    )
    private val LURE_EXTENSIONS = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "jpg", "jpeg", "png", "gif", "webp", "mp3", "mp4", "zip",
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
        var name = BIDI_CONTROL_CHARS.replace(raw, "").trim()
        name = INVALID_CHARS.replace(name, "_")
        name = name.replace('\t', ' ')
        // Collapse runs of whitespace
        name = name.replace(Regex("\\s+"), " ").trim()
        name = TRAILING_DOTS_SPACES.replace(name, "")
        name = LEADING_DOTS_SPACES.replace(name, "")
        // NFC normalization keeps combined Unicode forms consistent
        name = Normalizer.normalize(name, Normalizer.Form.NFC)
        if (name.isBlank()) name = fallbackName(mimeType, "download")
        name = neutralizeDeceptiveDoubleExtension(name)
        if (name.length > MAX_NAME_LENGTH) name = truncateKeepingExtension(name)
        val stem = name.substringBefore('.').trimEnd(' ')
        if (stem.uppercase(java.util.Locale.ROOT) in RESERVED_WINDOWS) name = "_$name"
        name = ensureExtension(name, mimeType)
        return name
    }

    /** True when the file extension belongs to an executable/installable/script type (SEC-07). */
    fun isExecutableOrScript(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return ext in EXECUTABLE_EXTENSIONS
    }

    /**
     * Neutralizes deceptive double extensions such as `invoice.pdf.apk` → `invoice_pdf.apk`
     * so users are never misled by a fake document/media extension before an executable suffix.
     */
    private fun neutralizeDeceptiveDoubleExtension(name: String): String {
        val lastDot = name.lastIndexOf('.')
        if (lastDot <= 0) return name
        val finalExt = name.substring(lastDot + 1).lowercase(java.util.Locale.ROOT)
        if (finalExt !in EXECUTABLE_EXTENSIONS) return name
        val withoutFinal = name.substring(0, lastDot)
        val prevDot = withoutFinal.lastIndexOf('.')
        if (prevDot <= 0) return name
        val lureExt = withoutFinal.substring(prevDot + 1).trim().lowercase(java.util.Locale.ROOT)
        return if (lureExt in LURE_EXTENSIONS) {
            withoutFinal.substring(0, prevDot) + "_" + lureExt + "." + name.substring(lastDot + 1)
        } else {
            name
        }
    }

    /** Truncates the base while keeping a valid trailing extension intact. */
    private fun truncateKeepingExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot - 1 in 1..10) name.substring(dot) else ""
        val base = if (ext.isEmpty()) name else name.substring(0, dot)
        val kept = base.take((MAX_NAME_LENGTH - ext.length).coerceAtLeast(1)).trimEnd(' ', '.')
        return kept + ext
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

    private const val MAX_NAME_LENGTH = 180
}
