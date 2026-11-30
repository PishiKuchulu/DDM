package com.vertex.dm.core.common

/**
 * Queue priority. Higher priority downloads are started first by the queue scheduler.
 */
enum class DownloadPriority(val rank: Int) {
    LOW(0),
    NORMAL(1),
    HIGH(2);

    companion object {
        fun fromNameOrNull(name: String?): DownloadPriority =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: NORMAL
    }
}
