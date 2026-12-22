package com.vertex.dm.core.torrent.engine

import com.frostwire.jlibtorrent.SessionManager
import com.frostwire.jlibtorrent.SettingsPack
import com.frostwire.jlibtorrent.Sha1Hash
import com.frostwire.jlibtorrent.Sha256Hash
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.swig.settings_pack
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import com.vertex.dm.core.torrent.model.TorrentConfig
import com.vertex.dm.core.torrent.model.TorrentEncryptionMode
import com.vertex.dm.core.torrent.model.TorrentProxyConfig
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

    fun applySettings(config: TorrentConfig) = synchronized(lock) {
        val active = session ?: return@synchronized
        val pack = SettingsPack()
        pack.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), config.enableDht)
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), config.enableUpnp)
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), config.enableUpnp)
        pack.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), config.enableLsd)
        pack.setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), config.enableUtp)
        pack.setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), config.enableUtp)
        pack.setInteger(
            settings_pack.int_types.connections_limit.swigValue(),
            config.maxConnections.coerceIn(10, 500),
        )
        pack.setInteger(
            settings_pack.int_types.upload_rate_limit.swigValue(),
            config.uploadLimitBps.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        )
        val enc = when (config.encryptionMode) {
            TorrentEncryptionMode.DISABLED -> settings_pack.enc_policy.pe_disabled.swigValue()
            TorrentEncryptionMode.PREFERRED -> settings_pack.enc_policy.pe_enabled.swigValue()
            TorrentEncryptionMode.FORCED -> settings_pack.enc_policy.pe_forced.swigValue()
        }
        pack.setInteger(settings_pack.int_types.in_enc_policy.swigValue(), enc)
        pack.setInteger(settings_pack.int_types.out_enc_policy.swigValue(), enc)

        if (config.bindInterface.isNotBlank()) {
            pack.setString(
                settings_pack.string_types.listen_interfaces.swigValue(),
                config.bindInterface.trim(),
            )
        }

        val proxy = config.proxy
        val hasAuth = !proxy.username.isNullOrBlank()
        val proxyTypeSwig = when (proxy.type) {
            TorrentProxyConfig.Type.NONE -> settings_pack.proxy_type_t.none.swigValue()
            TorrentProxyConfig.Type.HTTP ->
                if (hasAuth) settings_pack.proxy_type_t.http_pw.swigValue() else settings_pack.proxy_type_t.http.swigValue()
            TorrentProxyConfig.Type.SOCKS5 ->
                if (hasAuth) settings_pack.proxy_type_t.socks5_pw.swigValue() else settings_pack.proxy_type_t.socks5.swigValue()
        }
        pack.setInteger(settings_pack.int_types.proxy_type.swigValue(), proxyTypeSwig)
        if (proxy.type != TorrentProxyConfig.Type.NONE && proxy.host.isNotBlank() && proxy.port in 1..65535) {
            pack.setString(settings_pack.string_types.proxy_hostname.swigValue(), proxy.host.trim())
            pack.setInteger(settings_pack.int_types.proxy_port.swigValue(), proxy.port)
            pack.setBoolean(settings_pack.bool_types.proxy_peer_connections.swigValue(), true)
            pack.setBoolean(settings_pack.bool_types.proxy_tracker_connections.swigValue(), true)
            if (hasAuth) {
                pack.setString(settings_pack.string_types.proxy_username.swigValue(), proxy.username.orEmpty())
                pack.setString(settings_pack.string_types.proxy_password.swigValue(), proxy.password.orEmpty())
            }
        }
        active.applySettings(pack)
        if (config.enableDht) active.startDht() else active.stopDht()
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

    private fun requireRunning(): SessionManager =
        session ?: error("BitTorrent session is not running")
}
