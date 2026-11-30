package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.model.ImportResult
import javax.inject.Inject

/**
 * Validates bulk link input (pasted text, clipboard blob or imported .txt).
 * Uses the shared URL extractor so behavior matches the share sheet flow.
 *
 * A line only counts as a URL when it already carries an http(s) scheme —
 * bare words like "broken" are never auto-upgraded to hosts during import.
 */
class ImportLinksUseCase @Inject constructor() {

    /** Splits free-form text into valid URLs and invalid lines. */
    operator fun invoke(text: String): ImportResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        lines.forEach { line ->
            val normalized =
                if (line.contains("://")) UrlValidator.normalize(line) else null
            if (normalized != null) valid += normalized else invalid += line
        }
        return ImportResult(validUrls = valid.distinct(), invalidLines = invalid)
    }

    /** Parses the raw bytes of an imported .txt file. */
    operator fun invoke(bytes: ByteArray): ImportResult =
        invoke(String(bytes, Charsets.UTF_8))
}
