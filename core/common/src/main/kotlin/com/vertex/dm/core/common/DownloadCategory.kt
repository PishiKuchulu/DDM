package com.vertex.dm.core.common

/**
 * High-level file category used for library filtering, folder routing and icon selection.
 */
enum class DownloadCategory {
    VIDEO,
    MUSIC,
    IMAGE,
    DOCUMENT,
    ARCHIVE,
    APK,
    OTHER;

    companion object {
        fun fromNameOrNull(name: String?): DownloadCategory =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: OTHER
    }
}
