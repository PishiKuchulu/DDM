package com.vertex.dm.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Named download queue with independent concurrency, speed limit, and Wi-Fi rules (QUEUE-02). */
@Entity(tableName = "download_queues")
data class DownloadQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "max_concurrent")
    val maxConcurrent: Int = 3,
    @ColumnInfo(name = "speed_limit_bps")
    val speedLimitBps: Long = 0L,
    @ColumnInfo(name = "wifi_only")
    val wifiOnly: Boolean = false,
    @ColumnInfo(name = "is_default")
    val isDefault: Boolean = false,
) {
    companion object {
        const val DEFAULT_QUEUE_ID = 1L
    }
}
