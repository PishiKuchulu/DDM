package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One physical byte-range of a multi-part download. Chunk progress is flushed
 * periodically and on pause/failure so downloads survive process death.
 */
@Entity(
    tableName = "download_chunks",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("downloadId")],
)
data class DownloadChunkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val downloadId: Long,

    @ColumnInfo(name = "chunk_index")
    val chunkIndex: Int,

    /** Inclusive start offset within the final file. */
    val startByte: Long,

    /** Inclusive end offset within the final file. */
    val endByte: Long,

    val downloadedBytes: Long,

    /** RUNNING / DONE / PENDING. */
    val status: String,

    /** Absolute path of the temp part file inside app-private storage. */
    @ColumnInfo(name = "temp_file_path")
    val tempFilePath: String,

    val eTag: String?,

    @ColumnInfo(name = "last_updated")
    val lastUpdated: Long,
)
