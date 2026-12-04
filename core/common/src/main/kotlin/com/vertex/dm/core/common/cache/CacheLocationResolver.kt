package com.vertex.dm.core.common.cache

import android.content.Context
import java.io.File

/**
 * Maps a [CacheLocationSetting] to filesystem directories.
 *
 * A SAF tree URI is deliberately NOT a custom location here: chunk parts are
 * written with `RandomAccessFile` and libtorrent needs a real path, and a
 * `content://` tree has no `java.io.File` behind it (scoped storage also
 * forbids direct `File` writes into shared-storage folders). Custom therefore
 * means one of the app-private cache dirs the OS already exposes per volume
 * (`context.externalCacheDirs`, which includes SD cards) — writable with no
 * permission and usable as a plain path.
 */
object CacheLocationResolver {

    /** App-private cache dir on primary external storage, or the files-dir fallback. */
    fun externalRoot(context: Context): File =
        context.externalCacheDir
            ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "cache")

    /** Every volume's app-private cache dir, de-duplicated by canonical path. */
    fun availableCustomRoots(context: Context): List<File> =
        context.externalCacheDirs
            .filterNotNull()
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }

    /** True when [path] is one of the currently available custom roots and writable. */
    fun isCustomPathUsable(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val dir = File(path)
        if (!dir.isDirectory || !dir.canWrite()) return false
        val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        return availableCustomRoots(context).any {
            runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) == canonical
        }
    }

    /** The chosen cache root. An unusable custom path falls back to internal. */
    fun cacheRoot(context: Context, setting: CacheLocationSetting): File = when (setting.mode) {
        CacheLocationMode.INTERNAL -> context.cacheDir
        CacheLocationMode.EXTERNAL -> externalRoot(context)
        CacheLocationMode.CUSTOM ->
            if (isCustomPathUsable(context, setting.customPath)) File(setting.customPath!!)
            else context.cacheDir
    }

    /**
     * Where torrent work dirs live. INTERNAL keeps the pre-1.12.3 location
     * (`downloads/torrents` under external files) instead of moving multi-GB
     * torrent data into `cacheDir`, which the system may evict under storage
     * pressure; EXTERNAL and CUSTOM put them under the chosen cache root.
     */
    fun torrentRoot(context: Context, setting: CacheLocationSetting): File =
        if (setting.mode == CacheLocationMode.INTERNAL) {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads/torrents")
        } else {
            File(cacheRoot(context, setting), "torrents")
        }

    fun partsRoot(context: Context, setting: CacheLocationSetting): File =
        File(cacheRoot(context, setting), "parts")

    fun legacyPartsRoot(context: Context): File = File(context.cacheDir, "parts")

    fun legacyTorrentRoot(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads/torrents")

    fun allPartsRoots(context: Context, setting: CacheLocationSetting): List<File> =
        listOf(partsRoot(context, setting), legacyPartsRoot(context)).distinct()

    fun allTorrentRoots(context: Context, setting: CacheLocationSetting): List<File> =
        listOf(torrentRoot(context, setting), legacyTorrentRoot(context)).distinct()

    /**
     * The directory holding one download's temp files. Prefers the current
     * root when the entry exists there; otherwise returns the legacy root
     * that still holds it, so a download started before a location switch is
     * cleaned up where it actually lives. A fresh entry lands on the current root.
     */
    fun entryDir(currentRoot: File, legacyRoots: List<File>, id: Long): File {
        val current = File(currentRoot, id.toString())
        if (current.exists()) return current
        legacyRoots
            .map { File(it, id.toString()) }
            .firstOrNull { it.exists() }
            ?.let { return it }
        return current
    }
}
