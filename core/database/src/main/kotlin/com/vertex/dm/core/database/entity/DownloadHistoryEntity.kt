package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Completion metadata shown on the Files/Library screen.
 */
@Entity(tableName = "download_history")
data class DownloadHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    val downloadId: Long,
    val filePath: String,
    val fileName: String,
    val fileSize: Long,
    val category: String,
    val mimeType: String?,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long,

    @ColumnInfo(name = "opened_at")
    val openedAt: Long?,
    val favorite: Boolean,
    val sourceUrl: String,

    @ColumnInfo(name = "trashed_at")
    val trashedAt: Long? = null,
)
