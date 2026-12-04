package com.vertex.dm.core.torrent.engine

import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SettingsPack
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.swig.settings_pack
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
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

    /** Last-applied torrent settings, re-applied when a fresh session starts. */
    private var pendingSettings: TorrentSettings? = null

    data class TorrentSettings(
        val proxy: ProxySettings,
        val dhtEnabled: Boolean,
        val uploadLimitBps: Long,
    )

    fun isRunning(): Boolean = synchronized(lock) { session?.isRunning == true }

    fun start() = synchronized(lock) {
        if (session == null) {
            SessionManager(false).also { it.start() }.let { session = it }
            pendingSettings?.let { applyPack(session!!, it) }
        }
    }

    /**
     * Applies proxy / DHT / upload-limit settings to the live session, or
     * remembers them for the next session when none is running yet.
     *
     * Proxy support (jlibtorrent 2.0.12.9, verified against the jar's
     * `settings_pack` API): tracker and peer connections are routed through
     * the configured MANUAL proxy via `proxy_hostname`/`proxy_port`/
     * `proxy_type` plus `proxy_peer_connections` and
     * `proxy_tracker_connections`. DHT is UDP: an HTTP proxy cannot carry
     * it, and a SOCKS5 proxy only does when the proxy supports UDP
     * associate — so the DHT toggle below is the honest control for DHT
     * traffic, and a configured proxy never implies DHT is proxied.
     */
    fun applyTorrentSettings(proxy: ProxySettings, dhtEnabled: Boolean, uploadLimitBps: Long) =
        synchronized(lock) {
            val settings = TorrentSettings(proxy, dhtEnabled, uploadLimitBps)
            pendingSettings = settings
            session?.let { applyPack(it, settings) }
        }

    private fun applyPack(session: SessionManager, settings: TorrentSettings) {
        val pack = SettingsPack()
        pack.setEnableDht(settings.dhtEnabled)
        pack.uploadRateLimit(settings.uploadLimitBps.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        val proxy = settings.proxy
        if (proxy.mode == ProxyMode.MANUAL && proxy.isUsable) {
            val hasAuth = !proxy.username.isNullOrBlank() && !proxy.password.isNullOrBlank()
            val type = when (proxy.type) {
                ProxyType.SOCKS5 -> if (hasAuth) settings_pack.proxy_type_t.socks5_pw else settings_pack.proxy_type_t.socks5
                ProxyType.HTTP, ProxyType.HTTPS -> if (hasAuth) settings_pack.proxy_type_t.http_pw else settings_pack.proxy_type_t.http
            }
            pack.setInteger(settings_pack.int_types.proxy_type.swigValue(), type.swigValue())
            pack.setInteger(settings_pack.int_types.proxy_port.swigValue(), proxy.port)
            pack.setString(settings_pack.string_types.proxy_hostname.swigValue(), proxy.host.trim())
            proxy.username?.takeIf { it.isNotBlank() }?.let {
                pack.setString(settings_pack.string_types.proxy_username.swigValue(), it)
            }
            proxy.password?.takeIf { it.isNotBlank() }?.let {
                pack.setString(settings_pack.string_types.proxy_password.swigValue(), it)
            }
            pack.setBoolean(settings_pack.bool_types.proxy_peer_connections.swigValue(), true)
            pack.setBoolean(settings_pack.bool_types.proxy_tracker_connections.swigValue(), true)
            pack.setBoolean(settings_pack.bool_types.proxy_hostnames.swigValue(), true)
        } else {
            pack.setInteger(
                settings_pack.int_types.proxy_type.swigValue(),
                settings_pack.proxy_type_t.none.swigValue(),
            )
        }
        runCatching { session.applySettings(pack) }
        if (settings.dhtEnabled) runCatching { session.startDht() }
        else runCatching { session.stopDht() }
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

    /**
     * Adds a torrent with fast-resume data and initial file priorities.
     * The resume file is the bencoded blob produced by
     * `AddTorrentParams.writeResumeData`; when it is missing, empty or
     * corrupt, the underlying session ignores it and libtorrent re-checks
     * the files instead of failing the add.
     */
    fun download(
        info: TorrentInfo,
        saveDir: File,
        resumeFile: File?,
        filePriorities: Array<Priority>?,
    ) = synchronized(lock) {
        requireRunning().download(
            info,
            saveDir,
            resumeFile,
            filePriorities,
            emptyList(),
            torrent_flags_t(),
        )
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

    fun addListener(listener: AlertListener) = synchronized(lock) {
        session?.addListener(listener)
    }

    fun removeListener(listener: AlertListener) = synchronized(lock) {
        session?.removeListener(listener)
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
