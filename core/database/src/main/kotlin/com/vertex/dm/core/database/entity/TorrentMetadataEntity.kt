package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Index

/** Durable F1 torrent metadata. One row belongs to exactly one download row. */
@Entity(
    tableName = "torrent_metadata",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["download_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["info_hash_v1"], unique = true),
        Index(value = ["info_hash_v2"], unique = true),
    ],
)
data class TorrentMetadataEntity(
    @PrimaryKey
    @ColumnInfo(name = "download_id")
    val downloadId: Long,
    @ColumnInfo(name = "info_hash_v1")
    val infoHashV1: String?,
    @ColumnInfo(name = "info_hash_v2")
    val infoHashV2: String?,
    @ColumnInfo(name = "metadata_state")
    val metadataState: String,
    @ColumnInfo(name = "torrent_name")
    val torrentName: String,
    @ColumnInfo(name = "total_size_bytes")
    val totalSizeBytes: Long,
    @ColumnInfo(name = "file_count")
    val fileCount: Int,
    @ColumnInfo(name = "piece_length_bytes")
    val pieceLengthBytes: Int,
    @ColumnInfo(name = "piece_count")
    val pieceCount: Int,
    @ColumnInfo(name = "is_private")
    val isPrivate: Boolean,
    @ColumnInfo(name = "trackers_json")
    val trackersJson: String,
    @ColumnInfo(name = "source_uri")
    val sourceUri: String?,
    @ColumnInfo(name = "files_json")
    val filesJson: String = "[]",
    @ColumnInfo(name = "file_selection_json")
    val fileSelectionJson: String? = null,
    @ColumnInfo(name = "extra_trackers_json")
    val extraTrackersJson: String = "[]",
    @ColumnInfo(name = "seed_enabled")
    val seedEnabled: Boolean = false,
    @ColumnInfo(name = "seed_explicit")
    val seedExplicit: Boolean = false,
    @ColumnInfo(name = "seed_ratio_limit")
    val seedRatioLimit: Float = 0f,
    @ColumnInfo(name = "seed_time_limit_minutes")
    val seedTimeLimitMinutes: Long = 0L,
)
