package com.vertex.dm.core.common.util

import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Pure formatting helpers shared by UI and notifications. Locale-stable so that
 * size/speed strings do not flip between Arabic and Latin digits unexpectedly;
 * UI code can localize the surrounding labels.
 */
object TimeUtils {

    private const val KB = 1024.0
    private const val MB = 1024.0 * 1024.0
    private const val GB = 1024.0 * 1024.0 * 1024.0

    /** 1536 -> "1.5 KB"; negative -> "—" (unknown). */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val value: Double
        val unit: String
        when {
            bytes >= GB -> { value = bytes / GB; unit = "GB" }
            bytes >= MB -> { value = bytes / MB; unit = "MB" }
            else -> { value = bytes / KB; unit = "KB" }
        }
        return if (value >= 100) String.format(Locale.US, "%.0f %s", value, unit)
        else String.format(Locale.US, "%.1f %s", value, unit)
    }

    /** Bytes-per-second to a human readable speed, e.g. "1.2 MB/s". */
    fun formatSpeed(bytesPerSecond: Long): String =
        if (bytesPerSecond <= 0) "0 B/s" else formatBytes(bytesPerSecond) + "/s"

    /** Formats a duration given in seconds, e.g. "1h 05m", "12m 30s", "45s". */
    fun formatEta(seconds: Long): String {
        if (seconds < 0) return "—"
        if (seconds < 60) return "${seconds}s"
        val hours = TimeUnit.SECONDS.toHours(seconds)
        val minutes = TimeUnit.SECONDS.toMinutes(seconds) % 60
        val secs = seconds % 60
        return when {
            hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, minutes)
            minutes > 0 -> String.format(Locale.US, "%dm %02ds", minutes, secs)
            else -> "${secs}s"
        }
    }

    /** Compact elapsed-time formatting, e.g. "3h 05m 12s". */
    fun formatDuration(millis: Long): String {
        if (millis < 0) return "—"
        val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(millis)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return when {
            hours > 0 -> String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, seconds)
            minutes > 0 -> String.format(Locale.US, "%dm %02ds", minutes, seconds)
            else -> "${seconds}s"
        }
    }

    /** Relative time like "3m ago" / "2h ago" / "yesterday". */
    fun formatRelativeTime(then: Long, now: Long = System.currentTimeMillis()): String {
        val diff = now - then
        if (diff < 0) return ""
        val minutes = TimeUnit.MILLISECONDS.toMinutes(diff)
        val hours = TimeUnit.MILLISECONDS.toHours(diff)
        val days = TimeUnit.MILLISECONDS.toDays(diff)
        return when {
            minutes < 1 -> "now"
            minutes < 60 -> "${minutes}m"
            hours < 24 -> "${hours}h"
            days == 1L -> "yesterday"
            days < 30 -> "${days}d"
            else -> "${days / 30}mo"
        }
    }

    /** True when [millis] is within [windowMs] of now (used for "recent" sections). */
    fun isRecent(millis: Long, windowMs: Long, now: Long = System.currentTimeMillis()): Boolean =
        abs(now - millis) <= windowMs
}
