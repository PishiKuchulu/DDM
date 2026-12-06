package com.vertex.dm.core.common.cache

/** Where the app keeps temporary files (chunk .part files, torrent work dirs). */
enum class CacheLocationMode {
    /** `context.cacheDir` — the behaviour before 1.12.3. */
    INTERNAL,

    /** `context.externalCacheDir`, with the app-private files-dir cache fallback. */
    EXTERNAL,

    /** One of `context.externalCacheDirs` (a storage volume's app-private cache dir). */
    CUSTOM,
}

/** Persisted cache-location choice. `customPath` is only read when mode is CUSTOM. */
data class CacheLocationSetting(
    val mode: CacheLocationMode = CacheLocationMode.INTERNAL,
    val customPath: String? = null,
    /**
     * SAF tree Uri of a user-picked folder for DIRECT downloads' chunk parts,
     * as an overlay on the volume choice: when set (and reachable), direct
     * parts live under this folder; torrent work and HLS/DASH segments stay
     * on the volume roots. Null means parts follow the volume mode.
     */
    val customFolderUri: String? = null,
)

/**
 * Synchronous read of the current cache-location choice and the directories it
 * resolves to. Implemented in `:core:datastore` on top of the settings store;
 * engines take this interface so they never depend on persistence directly.
 */
interface CacheLocationSource {
    fun setting(): CacheLocationSetting
    fun cacheRoot(): java.io.File
    fun partsRoot(): java.io.File
    fun torrentRoot(): java.io.File

    /** SAF tree Uri of the user-picked folder for direct-download parts, if any. */
    fun customFolderUri(): String? = null

    /** Every parts root that may hold leftovers: the current one plus the legacy internal one. */
    fun allPartsRoots(): List<java.io.File>

    /** Every torrent root that may hold leftovers: the current one plus the legacy one. */
    fun allTorrentRoots(): List<java.io.File>
}
