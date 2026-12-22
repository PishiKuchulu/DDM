package com.vertex.dm.core.storage

import android.webkit.MimeTypeMap
import com.vertex.dm.core.common.DownloadCategory

/**
 * Central extension ↔ MIME ↔ category mapping. Pure JVM (uses MimeTypeMap only
 * opportunistically) and fully unit-testable.
 *
 * MIME values follow IANA registrations / Android conventions so files land in
 * the right MediaStore collection and open with the right apps.
 */
object MimeTypeMapper {

    private data class ExtInfo(val mime: String, val category: DownloadCategory)

    private val map: Map<String, ExtInfo> = buildMap {
        // Video
        put("mp4", ExtInfo("video/mp4", DownloadCategory.VIDEO))
        put("webm", ExtInfo("video/webm", DownloadCategory.VIDEO))
        put("mkv", ExtInfo("video/x-matroska", DownloadCategory.VIDEO))
        put("mov", ExtInfo("video/quicktime", DownloadCategory.VIDEO))
        put("avi", ExtInfo("video/x-msvideo", DownloadCategory.VIDEO))
        put("m4v", ExtInfo("video/mp4", DownloadCategory.VIDEO))
        put("3gp", ExtInfo("video/3gpp", DownloadCategory.VIDEO))
        put("ts", ExtInfo("video/mp2t", DownloadCategory.VIDEO))
        put("flv", ExtInfo("video/x-flv", DownloadCategory.VIDEO))
        put("mpg", ExtInfo("video/mpeg", DownloadCategory.VIDEO))
        put("mpeg", ExtInfo("video/mpeg", DownloadCategory.VIDEO))
        put("wmv", ExtInfo("video/x-ms-wmv", DownloadCategory.VIDEO))

        // Audio
        put("mp3", ExtInfo("audio/mpeg", DownloadCategory.MUSIC))
        put("m4a", ExtInfo("audio/mp4", DownloadCategory.MUSIC))
        put("aac", ExtInfo("audio/aac", DownloadCategory.MUSIC))
        put("wav", ExtInfo("audio/x-wav", DownloadCategory.MUSIC))
        put("flac", ExtInfo("audio/flac", DownloadCategory.MUSIC))
        put("ogg", ExtInfo("audio/ogg", DownloadCategory.MUSIC))
        put("oga", ExtInfo("audio/ogg", DownloadCategory.MUSIC))
        put("opus", ExtInfo("audio/opus", DownloadCategory.MUSIC))
        put("amr", ExtInfo("audio/amr", DownloadCategory.MUSIC))
        put("wma", ExtInfo("audio/x-ms-wma", DownloadCategory.MUSIC))
        put("mid", ExtInfo("audio/midi", DownloadCategory.MUSIC))
        put("midi", ExtInfo("audio/midi", DownloadCategory.MUSIC))

        // Image
        put("jpg", ExtInfo("image/jpeg", DownloadCategory.IMAGE))
        put("jpeg", ExtInfo("image/jpeg", DownloadCategory.IMAGE))
        put("png", ExtInfo("image/png", DownloadCategory.IMAGE))
        put("webp", ExtInfo("image/webp", DownloadCategory.IMAGE))
        put("gif", ExtInfo("image/gif", DownloadCategory.IMAGE))
        put("bmp", ExtInfo("image/bmp", DownloadCategory.IMAGE))
        put("heic", ExtInfo("image/heic", DownloadCategory.IMAGE))
        put("heif", ExtInfo("image/heif", DownloadCategory.IMAGE))
        put("svg", ExtInfo("image/svg+xml", DownloadCategory.IMAGE))
        put("ico", ExtInfo("image/x-icon", DownloadCategory.IMAGE))
        put("tiff", ExtInfo("image/tiff", DownloadCategory.IMAGE))
        put("tif", ExtInfo("image/tiff", DownloadCategory.IMAGE))

        // Archives
        put("zip", ExtInfo("application/zip", DownloadCategory.ARCHIVE))
        put("rar", ExtInfo("application/vnd.rar", DownloadCategory.ARCHIVE))
        put("7z", ExtInfo("application/x-7z-compressed", DownloadCategory.ARCHIVE))
        put("tar", ExtInfo("application/x-tar", DownloadCategory.ARCHIVE))
        put("gz", ExtInfo("application/gzip", DownloadCategory.ARCHIVE))
        put("bz2", ExtInfo("application/x-bzip2", DownloadCategory.ARCHIVE))
        put("xz", ExtInfo("application/x-xz", DownloadCategory.ARCHIVE))
        put("zst", ExtInfo("application/zstd", DownloadCategory.ARCHIVE))
        put("tgz", ExtInfo("application/gzip", DownloadCategory.ARCHIVE))
        put("iso", ExtInfo("application/x-iso9660-image", DownloadCategory.ARCHIVE))
        put("cab", ExtInfo("application/vnd.ms-cab-compressed", DownloadCategory.ARCHIVE))

        // Documents
        put("pdf", ExtInfo("application/pdf", DownloadCategory.DOCUMENT))
        put("txt", ExtInfo("text/plain", DownloadCategory.DOCUMENT))
        put("rtf", ExtInfo("application/rtf", DownloadCategory.DOCUMENT))
        put("csv", ExtInfo("text/csv", DownloadCategory.DOCUMENT))
        put("tsv", ExtInfo("text/tab-separated-values", DownloadCategory.DOCUMENT))
        put("md", ExtInfo("text/markdown", DownloadCategory.DOCUMENT))
        put("log", ExtInfo("text/plain", DownloadCategory.DOCUMENT))
        put("doc", ExtInfo("application/msword", DownloadCategory.DOCUMENT))
        put("docx", ExtInfo("application/vnd.openxmlformats-officedocument.wordprocessingml.document", DownloadCategory.DOCUMENT))
        put("xls", ExtInfo("application/vnd.ms-excel", DownloadCategory.DOCUMENT))
        put("xlsx", ExtInfo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", DownloadCategory.DOCUMENT))
        put("ppt", ExtInfo("application/vnd.ms-powerpoint", DownloadCategory.DOCUMENT))
        put("pptx", ExtInfo("application/vnd.openxmlformats-officedocument.presentationml.presentation", DownloadCategory.DOCUMENT))
        put("odt", ExtInfo("application/vnd.oasis.opendocument.text", DownloadCategory.DOCUMENT))
        put("ods", ExtInfo("application/vnd.oasis.opendocument.spreadsheet", DownloadCategory.DOCUMENT))
        put("epub", ExtInfo("application/epub+zip", DownloadCategory.DOCUMENT))
        put("mobi", ExtInfo("application/x-mobipocket-ebook", DownloadCategory.DOCUMENT))
        put("json", ExtInfo("application/json", DownloadCategory.DOCUMENT))
        put("xml", ExtInfo("application/xml", DownloadCategory.DOCUMENT))
        put("htm", ExtInfo("text/html", DownloadCategory.DOCUMENT))
        put("html", ExtInfo("text/html", DownloadCategory.DOCUMENT))

        // Apps
        put("apk", ExtInfo("application/vnd.android.package-archive", DownloadCategory.APK))
        put("apks", ExtInfo("application/octet-stream", DownloadCategory.APK))
        put("xapk", ExtInfo("application/octet-stream", DownloadCategory.APK))
        put("aab", ExtInfo("application/octet-stream", DownloadCategory.APK))
        put("obb", ExtInfo("application/octet-stream", DownloadCategory.APK))
    }

    fun mimeForExtension(ext: String): String? = map[ext.lowercase()]?.mime

    /** Reverse lookup: canonical extension for a MIME type, null when unknown. */
    fun extensionFromMime(mime: String): String? = reverse[mime.trim().lowercase()]

    private val reverse: Map<String, String> = buildMap {
        map.forEach { (ext, info) -> putIfAbsent(info.mime.lowercase(), ext) }
        // Common canonical overrides / aliases (first hit wins).
        put("audio/mpeg", "mp3")
        put("audio/mp4", "m4a")
        put("audio/x-m4a", "m4a")
        put("image/jpeg", "jpg")
        put("video/mp4", "mp4")
        put("video/x-m4v", "m4v")
        put("image/svg+xml", "svg")
        put("video/quicktime", "mov")
        put("video/x-matroska", "mkv")
        put("video/x-msvideo", "avi")
        put("video/mp2t", "ts")
        put("application/zip", "zip")
        put("application/x-zip-compressed", "zip")
        put("application/pdf", "pdf")
        put("application/json", "json")
        put("text/plain", "txt")
        put("text/html", "html")
        put("text/csv", "csv")
        put("text/markdown", "md")
        put("application/x-7z-compressed", "7z")
        put("application/x-rar-compressed", "rar")
        put("application/vnd.rar", "rar")
        put("application/gzip", "gz")
        put("application/x-tar", "tar")
        put("application/vnd.android.package-archive", "apk")
    }

    fun mimeForFileName(fileName: String): String? =
        extensionOf(fileName)?.let { mimeForExtension(it) }

    fun categoryForExtension(ext: String): DownloadCategory =
        categoryForExtensionOrNull(ext) ?: DownloadCategory.OTHER

    private fun categoryForExtensionOrNull(ext: String): DownloadCategory? =
        map[ext.lowercase()]?.category

    fun categoryForFileName(fileName: String): DownloadCategory =
        categoryForFileNameOrNull(fileName) ?: DownloadCategory.OTHER

    private fun categoryForFileNameOrNull(fileName: String): DownloadCategory? =
        extensionOf(fileName)?.let { categoryForExtensionOrNull(it) }

    fun categoryForMime(mime: String?): DownloadCategory? {
        mime ?: return null
        return when {
            mime.startsWith("video/", ignoreCase = true) -> DownloadCategory.VIDEO
            mime.startsWith("audio/", ignoreCase = true) -> DownloadCategory.MUSIC
            mime.startsWith("image/", ignoreCase = true) -> DownloadCategory.IMAGE
            mime.equals("application/vnd.android.package-archive", true) -> DownloadCategory.APK
            mime.contains("zip", true) || mime.contains("rar", true) ||
                mime.contains("tar", true) || mime.contains("compressed", true) ||
                mime.contains("gzip", true) -> DownloadCategory.ARCHIVE
            mime.startsWith("text/", true) ||
                mime.contains("pdf", true) || mime.contains("word", true) ||
                mime.contains("excel", true) || mime.contains("powerpoint", true) ||
                mime.contains("document", true) || mime.contains("opendocument", true) -> DownloadCategory.DOCUMENT
            else -> null
        }
    }

    /** Resolves category from all available hints; extension wins, MIME is fallback. */
    fun resolveCategory(fileName: String?, mime: String?): DownloadCategory {
        // A file with any extension is classified by that extension — even an
        // unknown one (e.g. `.bin`) deliberately beats the MIME hint.
        if (fileName != null && extensionOf(fileName) != null) {
            return categoryForFileName(fileName)
        }
        return categoryForMime(mime) ?: DownloadCategory.OTHER
    }

    fun extensionOf(fileName: String): String? {
        val name = fileName.trim()
        if (!name.contains('.')) return null
        val ext = name.substringAfterLast('.').lowercase()
        return if (ext.length in 1..10 && ext.all { it.isLetterOrDigit() }) ext else null
    }

    /** System-wide MIME database fallback (not unit-testable, kept tiny). */
    fun systemMimeFor(ext: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase())
}
