package com.vertex.dm.core.torrent.model

/**
 * Client-side seed-limit enforcement. libtorrent 2.x exposes no per-torrent
 * ratio/time limit in this jlibtorrent build, so the engine polls the status
 * and stops the torrent itself once a limit is reached.
 */
object SeedLimits {

    fun shouldStop(
        uploadedPayloadBytes: Long,
        downloadedPayloadBytes: Long,
        seedingDurationSeconds: Long,
        ratioLimit: Float,
        timeLimitMinutes: Long,
    ): Boolean {
        if (timeLimitMinutes > 0 && seedingDurationSeconds >= timeLimitMinutes * 60) return true
        if (ratioLimit > 0f && downloadedPayloadBytes > 0) {
            val ratio = uploadedPayloadBytes.toDouble() / downloadedPayloadBytes.toDouble()
            if (ratio >= ratioLimit.toDouble()) return true
        }
        return false
    }

    /** Current share ratio; null until anything has been downloaded. */
    fun ratio(uploadedPayloadBytes: Long, downloadedPayloadBytes: Long): Double? =
        if (downloadedPayloadBytes > 0) {
            uploadedPayloadBytes.toDouble() / downloadedPayloadBytes.toDouble()
        } else {
            null
        }

    /**
     * Ratio against the torrent's total size. This is the denominator that
     * stays meaningful for a pure seed re-add, where the bytes downloaded
     * in the current session are ~0 and [ratio] is always null.
     */
    fun ratioAgainstTotal(uploadedPayloadBytes: Long, totalSizeBytes: Long): Double? =
        if (totalSizeBytes > 0) {
            uploadedPayloadBytes.toDouble() / totalSizeBytes.toDouble()
        } else {
            null
        }

    /**
     * Like [shouldStop] but with the ratio computed against total torrent
     * size, so a ratio limit can fire on a pure seed re-add.
     */
    fun shouldStopForTotal(
        uploadedPayloadBytes: Long,
        totalSizeBytes: Long,
        seedingDurationSeconds: Long,
        ratioLimit: Float,
        timeLimitMinutes: Long,
    ): Boolean {
        if (timeLimitMinutes > 0 && seedingDurationSeconds >= timeLimitMinutes * 60) return true
        if (ratioLimit > 0f && totalSizeBytes > 0) {
            val ratio = uploadedPayloadBytes.toDouble() / totalSizeBytes.toDouble()
            if (ratio >= ratioLimit.toDouble()) return true
        }
        return false
    }
}
