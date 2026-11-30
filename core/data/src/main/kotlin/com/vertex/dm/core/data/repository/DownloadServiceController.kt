package com.vertex.dm.core.data.repository

/**
 * Keeps the foreground download service alive while work is in flight.
 * Implemented in the service module to avoid a circular Gradle dependency.
 */
interface DownloadServiceController {
    /** Starts (or keeps) the foreground service. Safe to call repeatedly. */
    fun ensureServiceRunning()
}
