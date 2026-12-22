package com.vertex.dm.core.network.model

/**
 * Metadata of a direct-download link, filled by [com.vertex.dm.core.network.LinkProber].
 *
 * @param finalUrl URL after redirects.
 * @param fileName best-effort file name (Content-Disposition wins over URL path).
 * @param mimeType server-provided content type.
 * @param totalBytes total size in bytes, -1 when unknown.
 * @param supportsRange true when the server answered 206 to a range probe.
 * @param eTag entity tag, used to validate resume.
 * @param lastModified last-modified header, fallback resume validator.
 */
data class LinkInfo(
    val finalUrl: String,
    val fileName: String?,
    val mimeType: String?,
    val totalBytes: Long,
    val supportsRange: Boolean,
    val eTag: String?,
    val lastModified: String?,
    val acceptRangesHeader: Boolean,
    val digestAlgorithm: String? = null,
    val digestValue: String? = null,
    val downgradedToHttp: Boolean = false,
)
