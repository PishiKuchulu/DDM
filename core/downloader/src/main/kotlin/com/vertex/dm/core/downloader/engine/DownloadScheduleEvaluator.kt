package com.vertex.dm.core.downloader.engine

import java.time.ZonedDateTime

/** Pure scheduler rule evaluator; kept independent for deterministic tests. */
object DownloadScheduleEvaluator {
    fun allowsNow(
        daysMask: Int,
        startMinutes: Int,
        endMinutes: Int,
        now: ZonedDateTime,
    ): Boolean {
        if (daysMask == 0) return true
        val minute = now.hour * 60 + now.minute
        val start = startMinutes.coerceIn(0, 1439)
        val end = endMinutes.coerceIn(0, 1439)

        fun selected(dayIndex: Int): Boolean =
            (daysMask and (1 shl dayIndex.coerceIn(0, 6))) != 0

        if (start == end) return selected(now.dayOfWeek.value - 1)
        if (start < end) return selected(now.dayOfWeek.value - 1) && minute in start until end

        // Cross-midnight: the post-midnight portion belongs to the previous day.
        return when {
            minute >= start -> selected(now.dayOfWeek.value - 1)
            minute < end -> selected((now.dayOfWeek.value - 2 + 7) % 7)
            else -> false
        }
    }
}
