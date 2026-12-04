package com.vertex.dm.core.torrent.engine

import java.io.File

/**
 * Persists libtorrent fast-resume data as one file per torrent, next to the
 * torrent's working directory. Loading never throws: a missing, empty or
 * oversized file returns null and the caller re-adds without resume data,
 * which makes libtorrent do a full re-check instead of crashing.
 */
class TorrentResumeStore {

    fun fileFor(workDir: File): File = File(workDir, RESUME_FILE_NAME)

    fun save(workDir: File, data: ByteArray): Boolean {
        if (data.isEmpty() || data.size > MAX_RESUME_BYTES) return false
        return runCatching {
            workDir.mkdirs()
            fileFor(workDir).writeBytes(data)
            true
        }.getOrDefault(false)
    }

    fun load(workDir: File): ByteArray? {
        val file = fileFor(workDir)
        return runCatching {
            if (!file.isFile || !file.canRead()) return null
            if (file.length() <= 0 || file.length() > MAX_RESUME_BYTES) return null
            file.readBytes().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun delete(workDir: File): Boolean =
        runCatching { fileFor(workDir).delete() }.getOrDefault(false)

    companion object {
        const val RESUME_FILE_NAME = "resume.dat"
        const val MAX_RESUME_BYTES = 16 * 1024 * 1024
    }
}
