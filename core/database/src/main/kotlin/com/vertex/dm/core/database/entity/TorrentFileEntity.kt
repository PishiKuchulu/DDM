package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Per-file selection and priority row for BitTorrent downloads (TOR-03, TOR-04).
 *
 * Priority values map directly to libtorrent Priority ordinals:
 * 0 = IGNORE (skip), 4 = DEFAULT (normal), 6 = HIGH, 7 = TOP_PRIORITY (max).
 */
@Entity(
    tableName = "torrent_files",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["download_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["download_id", "file_index"], unique = true),
    ],
)
data class TorrentFileEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "download_id")
    val downloadId: Long,
    @ColumnInfo(name = "file_index")
    val fileIndex: Int,
    val path: String,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    val priority: Int = PRIORITY_NORMAL,
    val selected: Boolean = true,
    @ColumnInfo(name = "renamed_path")
    val renamedPath: String? = null,
) {
    companion object {
        const val PRIORITY_IGNORE = 0
        const val PRIORITY_NORMAL = 4
        const val PRIORITY_HIGH = 6
        const val PRIORITY_MAX = 7
    }
}
