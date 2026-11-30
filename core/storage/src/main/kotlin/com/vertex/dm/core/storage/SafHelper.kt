package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin helpers around the Storage Access Framework: takes/keeps persisted tree
 * permissions and lists existing file names inside a user folder.
 */
@Singleton
class SafHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Content resolver access for callers (e.g. reading imported txt files). */
    fun contentResolver() = context.contentResolver

    /** Persists long-lived read/write access to the picked tree. */
    fun persistTreePermission(treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    fun isTreeAccessible(treeUriString: String): Boolean {
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return false
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
    }

    fun displayNameOfTree(treeUriString: String): String? = runCatching {
        DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))?.name
    }.getOrNull()

    /** Existing file names in the tree (used for duplicate handling). */
    fun existingNames(treeUriString: String): Set<String> = runCatching {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
            ?: return emptySet()
        tree.listFiles().mapNotNull { it.name }.toSet()
    }.getOrDefault(emptySet())

    fun deleteInTree(treeUriString: String, fileName: String): Boolean = runCatching {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString)) ?: return false
        tree.findFile(fileName)?.delete() ?: false
    }.getOrDefault(false)

    companion object {
        /** Existing file names inside an app-private directory. */
        fun existingNamesIn(dir: File): Set<String> =
            dir.listFiles()?.map { it.name }?.toSet() ?: emptySet()
    }
}
