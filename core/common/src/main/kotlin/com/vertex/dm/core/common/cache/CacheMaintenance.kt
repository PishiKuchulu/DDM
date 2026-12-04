package com.vertex.dm.core.common.cache

import java.io.File

/**
 * Pure file operations over managed cache directories. No Android APIs, so
 * these run in plain JVM unit tests. Every operation only touches child
 * directories named by a numeric download id; anything else is left alone.
 */
object CacheMaintenance {

    data class MoveOutcome(
        val moved: Int,
        val skippedActive: Int,
        val failed: List<String>,
    )

    data class ClearOutcome(
        val deletedDirs: Int,
        val freedBytes: Long,
        val skippedActive: Int,
    )

    fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.listFiles().orEmpty().forEach { total += directorySizeBytes(it) }
        return total
    }

    fun totalSizeBytes(dirs: List<File>): Long = dirs.sumOf { directorySizeBytes(it) }

    /**
     * Moves idle per-download dirs from [fromParts]/[fromTorrents] to the
     * matching `to*` roots. Active entries are skipped; a failed move leaves
     * the entry in place and is reported, never thrown.
     */
    fun migrateIdle(
        fromParts: File,
        toParts: File,
        fromTorrents: File,
        toTorrents: File,
        isActiveDownload: (Long) -> Boolean,
        isActiveTorrent: (Long) -> Boolean,
    ): MoveOutcome {
        var moved = 0
        var skipped = 0
        val failed = mutableListOf<String>()
        moveIdleEntries(fromParts, toParts, isActiveDownload) { m, s, f ->
            moved += m; skipped += s; failed += f
        }
        moveIdleEntries(fromTorrents, toTorrents, isActiveTorrent) { m, s, f ->
            moved += m; skipped += s; failed += f
        }
        return MoveOutcome(moved, skipped, failed)
    }

    /**
     * Deletes idle per-download dirs under every given root and returns the
     * space reclaimed. Active entries are never deleted.
     */
    fun clearIdle(
        partsRoots: List<File>,
        torrentRoots: List<File>,
        isActiveDownload: (Long) -> Boolean,
        isActiveTorrent: (Long) -> Boolean,
    ): ClearOutcome {
        var deleted = 0
        var freed = 0L
        var skipped = 0
        partsRoots.forEach { root ->
            deleteIdleEntries(root, isActiveDownload) { d, f, s ->
                deleted += d; freed += f; skipped += s
            }
        }
        torrentRoots.forEach { root ->
            deleteIdleEntries(root, isActiveTorrent) { d, f, s ->
                deleted += d; freed += f; skipped += s
            }
        }
        return ClearOutcome(deleted, freed, skipped)
    }

    private fun moveIdleEntries(
        from: File,
        to: File,
        isActive: (Long) -> Boolean,
        report: (moved: Int, skipped: Int, failed: List<String>) -> Unit,
    ) {
        if (from == to || !from.isDirectory) {
            report(0, 0, emptyList())
            return
        }
        var moved = 0
        var skipped = 0
        val failed = mutableListOf<String>()
        from.listFiles().orEmpty().forEach { child ->
            val id = child.name.toLongOrNull() ?: return@forEach
            if (!child.isDirectory) return@forEach
            if (isActive(id)) {
                skipped++
                return@forEach
            }
            val dest = File(to, child.name)
            if (dest.exists()) {
                failed += child.name
                return@forEach
            }
            to.mkdirs()
            if (child.renameTo(dest)) {
                moved++
            } else if (copyDirectory(child, dest)) {
                // Cross-volume move: rename cannot cross FileStores, so copy
                // the tree, verify every file's size, then delete the source.
                if (child.deleteRecursively()) moved++ else failed += child.name
            } else {
                // A failed copy must not leave a partial tree behind.
                dest.deleteRecursively()
                failed += child.name
            }
        }
        report(moved, skipped, failed)
    }

    /** Recursive copy; false when any file fails to copy or verify. */
    private fun copyDirectory(source: File, dest: File): Boolean {
        dest.mkdirs()
        var ok = true
        source.listFiles().orEmpty().forEach { child ->
            val target = File(dest, child.name)
            if (child.isDirectory) {
                if (!copyDirectory(child, target)) ok = false
            } else {
                runCatching {
                    child.inputStream().use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (target.length() != child.length()) ok = false
                }.onFailure { ok = false }
            }
        }
        return ok
    }

    private fun deleteIdleEntries(
        root: File,
        isActive: (Long) -> Boolean,
        report: (deleted: Int, freed: Long, skipped: Int) -> Unit,
    ) {
        if (!root.isDirectory) {
            report(0, 0L, 0)
            return
        }
        var deleted = 0
        var freed = 0L
        var skipped = 0
        root.listFiles().orEmpty().forEach { child ->
            val id = child.name.toLongOrNull() ?: return@forEach
            if (!child.isDirectory) return@forEach
            if (isActive(id)) {
                skipped++
                return@forEach
            }
            val size = directorySizeBytes(child)
            if (child.deleteRecursively()) {
                deleted++
                freed += size
            }
        }
        report(deleted, freed, skipped)
    }
}
