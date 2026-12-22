package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.model.ImportResult
import java.util.Locale
import javax.inject.Inject

/**
 * Validates bulk link input (pasted text, clipboard blob, `.txt`, or IDM `.ef2`).
 * Supports bounded numeric pattern expansion (`file[001-100].jpg`, `[1-20:2]`, INTEG-05)
 * and magnet URIs while never auto-upgrading bare words to hosts.
 */
class ImportLinksUseCase @Inject constructor() {

    /** Splits free-form text into valid URLs and invalid lines. */
    operator fun invoke(text: String): ImportResult {
        val rawLines = extractCandidateLines(text)
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        for (line in rawLines) {
            val expanded = expandPattern(line)
            if (expanded != null) {
                var anyValid = false
                for (candidate in expanded) {
                    val norm = normalizeExplicit(candidate)
                    if (norm != null) {
                        valid += norm
                        anyValid = true
                    }
                    if (valid.size >= MAX_TOTAL_URLS) break
                }
                if (!anyValid) invalid += line
            } else {
                val normalized = normalizeExplicit(line)
                if (normalized != null) valid += normalized else invalid += line
            }
            if (valid.size >= MAX_TOTAL_URLS) break
        }
        return ImportResult(validUrls = valid.distinct(), invalidLines = invalid)
    }

    /** Parses the raw bytes of an imported `.txt` or `.ef2` file. */
    operator fun invoke(bytes: ByteArray): ImportResult =
        invoke(String(bytes, Charsets.UTF_8))

    private fun extractCandidateLines(text: String): List<String> {
        // IDM .ef2 export blocks wrap each entry in `<` ... `>` with the URL on the first line (AUTO-05).
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val isEf2 = lines.any { it == "<" } && lines.any { it == ">" }
        if (!isEf2) return lines
        val extracted = mutableListOf<String>()
        var inside = false
        var tookUrl = false
        for (line in lines) {
            when {
                line == "<" -> { inside = true; tookUrl = false }
                line == ">" -> { inside = false; tookUrl = false }
                inside && !tookUrl -> {
                    extracted += line
                    tookUrl = true
                }
            }
        }
        return extracted
    }

    private fun normalizeExplicit(line: String): String? = when {
        line.contains("://") || line.startsWith("magnet:", ignoreCase = true) -> UrlValidator.normalize(line)
        else -> null
    }

    companion object {
        const val MAX_PATTERN_EXPANSION = 500
        const val MAX_TOTAL_URLS = 2_000

        // Matches `[001-100]` or `[1-50:2]` numeric ranges (INTEG-05).
        private val PATTERN_REGEX = Regex("""\[(\d+)-(\d+)(?::(\d+))?]""")

        internal fun expandPattern(line: String): List<String>? {
            val match = PATTERN_REGEX.find(line) ?: return null
            val startStr = match.groupValues[1]
            val endStr = match.groupValues[2]
            val step = match.groupValues[3].toIntOrNull()?.coerceAtLeast(1) ?: 1
            val start = startStr.toIntOrNull() ?: return null
            val end = endStr.toIntOrNull() ?: return null
            if (end < start) return null
            val padWidth = if (startStr.startsWith("0") && startStr.length > 1) startStr.length else 0
            val prefix = line.substring(0, match.range.first)
            val suffix = line.substring(match.range.last + 1)
            val out = mutableListOf<String>()
            var current = start
            while (current <= end && out.size < MAX_PATTERN_EXPANSION) {
                val formatted = if (padWidth > 0) "%0${padWidth}d".format(Locale.US, current) else current.toString()
                out += prefix + formatted + suffix
                current += step
            }
            return out
        }
    }
}
