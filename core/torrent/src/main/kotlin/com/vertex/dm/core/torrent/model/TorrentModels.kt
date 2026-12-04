package com.vertex.dm.core.torrent.model

/** Stable metadata states used before the full torrent download engine exists. */
enum class TorrentMetadataState {
    LOCAL_METADATA,
    FETCHING_METADATA,
    READY,
    FAILED,
}

data class TorrentFileDescriptor(
    val index: Int,
    val path: String,
    val sizeBytes: Long,
)

/** Per-file download priority the user picks; maps onto libtorrent [com.frostwire.jlibtorrent.Priority]. */
enum class TorrentFilePriority {
    SKIP,
    LOW,
    NORMAL,
    HIGH,
}

data class TorrentFileSelection(
    val index: Int,
    val priority: TorrentFilePriority,
)

/** Seeding configuration for one torrent. Ratio/time limits of 0 mean unlimited. */
data class SeedConfig(
    val enabled: Boolean,
    /** Stop seeding once uploaded/downloaded reaches this ratio; 0 = no ratio limit. */
    val ratioLimit: Float = 0f,
    /** Stop seeding after this many minutes; 0 = no time limit. */
    val timeLimitMinutes: Long = 0L,
)

data class TorrentMetadata(
    val name: String,
    val totalSizeBytes: Long,
    val fileCount: Int,
    val pieceLengthBytes: Int,
    val pieceCount: Int,
    val infoHashV1: String?,
    val infoHashV2: String?,
    val isPrivate: Boolean,
    val trackers: List<String>,
    val files: List<TorrentFileDescriptor>,
)

data class MagnetDescriptor(
    val originalUri: String,
    val displayName: String?,
    val infoHashV1: String?,
    val infoHashV2: String?,
    val trackers: List<String>,
)
