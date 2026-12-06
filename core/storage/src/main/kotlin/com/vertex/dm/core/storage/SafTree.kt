package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.FileNotFoundException

/** One entry listed inside a SAF tree. */
data class SafEntry(val name: String, val isDirectory: Boolean, val sizeBytes: Long)

/** One document inside a SAF tree. */
interface SafFile {
    val uriString: String
    fun length(): Long
    fun delete(): Boolean

    /** Random-access read/write over this document ("rw"; creates nothing). */
    fun openPart(): SeekablePart
}

/** Navigable view of a SAF tree directory. Test seam: production wraps DocumentFile. */
interface SafTree {
    fun findDir(name: String): SafTree?
    fun createDir(name: String): SafTree?
    fun findFile(name: String): SafFile?
    fun createFile(name: String, mimeType: String): SafFile?
    fun listEntries(): List<SafEntry>
    fun delete(): Boolean
}

/** Entry point into SAF trees. Production implementation wraps DocumentFile. */
interface SafTreeAccessor {
    /** The picked folder, or null when it cannot be opened (revoked permission, removed storage). */
    fun rootTree(treeUriString: String): SafTree?

    /** A single document by its content Uri, or null when it cannot be opened. */
    fun document(uriString: String): SafFile?
}

/** Production [SafTreeAccessor] backed by `DocumentFile` + `ContentResolver`. */
class DocumentFileSafTreeAccessor(
    private val context: Context,
) : SafTreeAccessor {

    override fun rootTree(treeUriString: String): SafTree? = runCatching {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
            ?.takeIf { it.exists() && it.isDirectory } ?: return null
        DocumentFileSafTree(context, tree)
    }.getOrNull()

    override fun document(uriString: String): SafFile? = runCatching {
        val doc = DocumentFile.fromSingleUri(context, Uri.parse(uriString))
            ?.takeIf { it.exists() && it.isFile } ?: return null
        DocumentFileSafFile(context, doc)
    }.getOrNull()
}

private class DocumentFileSafTree(
    private val context: Context,
    private val dir: DocumentFile,
) : SafTree {

    override fun findDir(name: String): SafTree? {
        val child = dir.findFile(name)?.takeIf { it.isDirectory } ?: return null
        return DocumentFileSafTree(context, child)
    }

    override fun createDir(name: String): SafTree? {
        findDir(name)?.let { return it }
        val created = dir.createDirectory(name) ?: return null
        return DocumentFileSafTree(context, created)
    }

    override fun findFile(name: String): SafFile? {
        val child = dir.findFile(name)?.takeIf { it.isFile } ?: return null
        return DocumentFileSafFile(context, child)
    }

    override fun createFile(name: String, mimeType: String): SafFile? {
        findFile(name)?.delete()
        val created = dir.createFile(mimeType, name) ?: return null
        return DocumentFileSafFile(context, created)
    }

    override fun listEntries(): List<SafEntry> =
        dir.listFiles().mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            SafEntry(name, child.isDirectory, if (child.isFile) child.length() else 0L)
        }

    override fun delete(): Boolean = dir.delete()
}

private class DocumentFileSafFile(
    private val context: Context,
    private val doc: DocumentFile,
) : SafFile {

    override val uriString: String get() = doc.uri.toString()

    override fun length(): Long = doc.length()

    override fun delete(): Boolean = doc.delete()

    override fun openPart(): SeekablePart {
        val pfd = context.contentResolver.openFileDescriptor(doc.uri, "rw")
            ?: throw FileNotFoundException("Cannot open ${doc.uri}")
        val readChannel = java.io.FileInputStream(pfd.fileDescriptor).channel
        val writeChannel = java.io.FileOutputStream(pfd.fileDescriptor).channel
        return ChannelSeekablePart(readChannel, writeChannel) {
            runCatching { readChannel.close() }
            runCatching { writeChannel.close() }
            runCatching { pfd.close() }
        }
    }
}
