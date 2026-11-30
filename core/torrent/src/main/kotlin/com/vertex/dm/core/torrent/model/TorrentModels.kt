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
