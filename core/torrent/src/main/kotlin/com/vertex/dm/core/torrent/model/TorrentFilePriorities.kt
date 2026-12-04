package com.vertex.dm.core.torrent.model

import com.frostwire.jlibtorrent.Priority

/**
 * Maps user file selections onto libtorrent file priorities.
 *
 * FrostWire jlibtorrent 2.0.12.9 has no `setFilePriorities` symbol (verified
 * against the 2.0.12.9 jar: `TorrentHandle.prioritizeFiles(Priority[])` and
 * `filePriority(Int, Priority)` are the real entry points). Unlisted files
 * keep NORMAL; an index outside the torrent is dropped, never applied.
 */
object TorrentFilePriorities {

    fun toPriorityArray(
        selections: List<TorrentFileSelection>,
        fileCount: Int,
    ): Array<Priority> {
        require(fileCount >= 0) { "fileCount must not be negative" }
        val result = Array(fileCount) { Priority.NORMAL }
        selections.forEach { selection ->
            if (selection.index in 0 until fileCount) {
                result[selection.index] = selection.priority.toLibtorrent()
            }
        }
        return result
    }

    fun fromPriorityArray(priorities: Array<Priority>): List<TorrentFileSelection> =
        priorities.mapIndexed { index, priority ->
            TorrentFileSelection(index, priority.toModel())
        }

    fun TorrentFilePriority.toLibtorrent(): Priority = when (this) {
        TorrentFilePriority.SKIP -> Priority.IGNORE
        TorrentFilePriority.LOW -> Priority.TWO
        TorrentFilePriority.NORMAL -> Priority.NORMAL
        TorrentFilePriority.HIGH -> Priority.SEVEN
    }

    fun Priority.toModel(): TorrentFilePriority = when (swig()) {
        Priority.IGNORE.swig() -> TorrentFilePriority.SKIP
        Priority.NORMAL.swig() -> TorrentFilePriority.NORMAL
        Priority.TWO.swig() -> TorrentFilePriority.LOW
        Priority.SEVEN.swig() -> TorrentFilePriority.HIGH
        else -> TorrentFilePriority.NORMAL
    }
}
