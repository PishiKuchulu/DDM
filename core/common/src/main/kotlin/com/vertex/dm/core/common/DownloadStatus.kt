package com.vertex.dm.core.common

/**
 * Lifecycle states of a single download. Persisted in Room via its [name].
 */
enum class DownloadStatus {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    PAUSED,
    WAITING_FOR_NETWORK,
    WAITING_FOR_WIFI,
    WAITING_FOR_STORAGE,
    WAITING_FOR_BATTERY,
    WAITING_FOR_SCHEDULE,
    COMPLETED,
    FAILED,
    CANCELED,
    CORRUPTED,
    EXPIRED;

    val isActive: Boolean
        get() = this == PREPARING || this == DOWNLOADING

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELED ||
            this == CORRUPTED || this == EXPIRED

    val isWaiting: Boolean
        get() = this == WAITING_FOR_NETWORK || this == WAITING_FOR_WIFI ||
            this == WAITING_FOR_STORAGE || this == WAITING_FOR_BATTERY ||
            this == WAITING_FOR_SCHEDULE
}
