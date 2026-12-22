package com.vertex.dm.core.storage.model

/**
 * Where a finished file lands. The engine always assembles into one of these
 * targets, keeping chunk temp files private until verification succeeds.
 */
sealed interface DownloadTarget {

    /** Existing file descriptor once the target has been created. */
    data class Prepared(
        val target: DownloadTarget,
        /** file:// or content:// uri of the created destination. */
        val uri: String,
        val displayName: String,
    )

    data class AppPrivate(
        val directory: java.io.File,
        val fileName: String,
    ) : DownloadTarget {
        val file: java.io.File get() = java.io.File(directory, fileName)
    }

    data class SafDocument(
        /** Persisted tree uri chosen via ACTION_OPEN_DOCUMENT_TREE. */
        val treeUri: String,
        val fileName: String,
        val mimeType: String?,
    ) : DownloadTarget

    data class MediaStoreEntry(
        /** MediaStore collection uri. */
        val collection: String,
        val relativePath: String,
        val fileName: String,
        val mimeType: String,
    ) : DownloadTarget
}
