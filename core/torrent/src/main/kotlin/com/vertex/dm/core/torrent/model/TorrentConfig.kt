package com.vertex.dm.core.torrent.model

/** Protocol encryption policy for BitTorrent peers (obfuscation only, not anonymity — TOR-09). */
enum class TorrentEncryptionMode {
    DISABLED,
    PREFERRED,
    FORCED;

    companion object {
        fun fromName(raw: String?): TorrentEncryptionMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PREFERRED
    }
}

/** Optional proxy configuration forwarded to libtorrent trackers and peers (TOR-16). */
data class TorrentProxyConfig(
    val type: Type = Type.NONE,
    val host: String = "",
    val port: Int = 0,
    val username: String? = null,
    val password: String? = null,
) {
    enum class Type { NONE, HTTP, SOCKS5 }
}

/** Runtime configuration applied to [com.vertex.dm.core.torrent.engine.TorrentSessionManager] (TOR-08..18). */
data class TorrentConfig(
    val enableDht: Boolean = true,
    val enablePex: Boolean = true,
    val enableUpnp: Boolean = true,
    val enableUtp: Boolean = true,
    val enableLsd: Boolean = false,
    val encryptionMode: TorrentEncryptionMode = TorrentEncryptionMode.PREFERRED,
    val seedingEnabled: Boolean = false,
    val maxSeedRatio: Float = 1.0f,
    val maxSeedMinutes: Int = 30,
    val uploadLimitBps: Long = 0L,
    val maxConnections: Int = 120,
    val bindInterface: String = "",
    val proxy: TorrentProxyConfig = TorrentProxyConfig(),
    val sequentialDownload: Boolean = false,
    val filePriorities: Map<Int, Int> = emptyMap(),
)
