package com.vertex.dm.core.common

/** Transport/content pipeline used by a download. */
enum class DownloadKind {
    DIRECT,
    HLS,
    DASH,
    TORRENT;

    companion object {
        fun fromName(name: String?): DownloadKind =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: DIRECT
    }
}
