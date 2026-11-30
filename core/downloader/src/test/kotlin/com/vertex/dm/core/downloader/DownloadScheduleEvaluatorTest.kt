package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.engine.DownloadScheduleEvaluator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class DownloadScheduleEvaluatorTest {
    private val zone = ZoneId.of("UTC")

    private fun at(day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(2026, 8, day, hour, minute, 0, 0, zone)

    @Test fun `cross midnight uses previous selected weekday after midnight`() {
        // 2026-08-31 is Monday; 01:00 belongs to Sunday night's window.
        val sundayMask = 1 shl 6
        assertTrue(DownloadScheduleEvaluator.allowsNow(sundayMask, 22 * 60, 2 * 60, at(31, 1, 0)))
    }

    @Test fun `cross midnight does not require current weekday selection after midnight`() {
        val mondayMask = 1 shl 0
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayMask, 22 * 60, 2 * 60, at(31, 23, 0)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayMask, 22 * 60, 2 * 60, at(31, 1, 0)))
    }

    @Test fun `same start and end means selected day all day`() {
        val mondayMask = 1 shl 0
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayMask, 0, 0, at(31, 12, 0)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayMask, 0, 0, at(30, 12, 0)))
    }
}
