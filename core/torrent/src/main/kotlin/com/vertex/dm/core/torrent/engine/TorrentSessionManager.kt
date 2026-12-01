package com.vertex.dm.core.torrent.engine

import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.Sha256Hash
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Owns the single native libtorrent session used by Vertex.
 * All jlibtorrent objects remain behind the core:torrent boundary.
 */
class TorrentSessionManager {
    private val lock = Any()
    private var session: SessionManager? = null

    fun isRunning(): Boolean = synchronized(lock) { session?.isRunning == true }

    fun start() = synchronized(lock) {
        if (session == null) {
            SessionManager(false).also { it.start() }.let { session = it }
        }
    }

    fun startDht() = synchronized(lock) {
        session?.startDht()
    }

    fun stopDht() = synchronized(lock) {
        session?.stopDht()
    }

    fun download(info: TorrentInfo, saveDir: File) = synchronized(lock) {
        requireRunning().download(info, saveDir)
    }

    fun download(
        magnetUri: String,
        saveDir: File,
        flags: torrent_flags_t,
    ) = synchronized(lock) {
        requireRunning().download(magnetUri, saveDir, flags)
    }

    fun find(info: TorrentInfo): TorrentHandle? = synchronized(lock) {
        session?.find(info)
    }

    fun find(sha1: Sha1Hash): TorrentHandle? = synchronized(lock) {
        session?.find(sha1)
    }

    fun find(sha256: Sha256Hash): TorrentHandle? = synchronized(lock) {
        session?.find(sha256)
    }

    fun getTorrentHandles(): Array<TorrentHandle> = synchronized(lock) {
        session?.getTorrentHandles() ?: emptyArray()
    }

    fun remove(handle: TorrentHandle) = synchronized(lock) {
        session?.remove(handle)
    }


    suspend fun stop() = withContext(Dispatchers.IO) {
        val toStop = synchronized(lock) {
            session.also { session = null }
        }
        toStop?.stop()
    }

    /**
     * Stops DHT and the session when no torrent handles remain. Safe to
     * call after any torrent completes or is cancelled; a session with live
     * torrents is left alone. Callers must also check the download rows —
     * a torrent that only just started has no handle registered yet.
     */
    suspend fun stopIfIdle() {
        val idle = synchronized(lock) { session?.getTorrentHandles().isNullOrEmpty() }
        if (!idle) return
        synchronized(lock) { session?.stopDht() }
        stop()
    }

    private fun requireRunning(): SessionManager =
        session ?: error("BitTorrent session is not running")
}
