package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.engine.DownloadScheduleEvaluator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Phase A4 boundary matrix: a 22:00→02:00 cross-midnight window must be
 * inclusive at the start, exclusive at the end, and the post-midnight part
 must belong to the PREVIOUS day's selection.
 *
 * 2026-08-31 is a Monday; 2026-09-01 is a Tuesday.
 */
class DownloadScheduleEvaluatorBoundaryTest {
    private val zone = ZoneId.of("UTC")

    private fun monday(h: Int, m: Int) = ZonedDateTime.of(2026, 8, 31, h, m, 0, 0, zone)
    private fun tuesday(h: Int, m: Int) = ZonedDateTime.of(2026, 9, 1, h, m, 0, 0, zone)
    private fun wednesday(h: Int, m: Int) = ZonedDateTime.of(2026, 9, 2, h, m, 0, 0, zone)

    private val mondayOnly = 1 shl 0   // 0000001
    private val tuesdayOnly = 1 shl 1  // 0000010
    private val allDays = 0b1111111

    private val start = 22 * 60
    private val end = 2 * 60

    // ---- Exact matrix requested for 22:00 → 02:00 (Monday selected) ----

    @Test fun `21 59 monday is outside the window`() {
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, monday(21, 59)))
    }

    @Test fun `22 00 monday is inside the window`() {
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, monday(22, 0)))
    }

    @Test fun `23 59 monday is inside the window`() {
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, monday(23, 59)))
    }

    @Test fun `00 01 tuesday is inside monday window`() {
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, tuesday(0, 1)))
    }

    @Test fun `01 59 tuesday is inside monday window`() {
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, tuesday(1, 59)))
    }

    @Test fun `02 00 tuesday is outside the window end exclusive`() {
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, tuesday(2, 0)))
    }

    @Test fun `02 01 tuesday is outside the window`() {
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, tuesday(2, 1)))
    }

    // ---- Weekday boundaries: Monday 22:00 → Tuesday 02:00 ----

    @Test fun `tuesday 01 00 belongs to monday selection not tuesday`() {
        // Only Monday selected: Tuesday post-midnight is allowed…
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, start, end, tuesday(1, 0)))
        // …but with only Tuesday selected the same instant must NOT be allowed,
        // because that window belongs to Monday night.
        assertFalse(DownloadScheduleEvaluator.allowsNow(tuesdayOnly, start, end, tuesday(1, 0)))
    }

    @Test fun `tuesday night window does not leak into tuesday morning when only tuesday selected`() {
        // Tuesday 22:30 with Tuesday selected: inside Tuesday's own window.
        assertTrue(DownloadScheduleEvaluator.allowsNow(tuesdayOnly, start, end, tuesday(22, 30)))
        // …and Wednesday 01:00 is inside Tuesday's window.
        assertTrue(DownloadScheduleEvaluator.allowsNow(tuesdayOnly, start, end, wednesday(1, 0)))
        // Monday 23:00 is NOT inside Tuesday's window.
        assertFalse(DownloadScheduleEvaluator.allowsNow(tuesdayOnly, start, end, monday(23, 0)))
    }

    @Test fun `sunday to monday overnight window crosses the week boundary`() {
        // Sunday bit (index 6) selected: Sunday 22:00 → Monday 02:00.
        val sundayOnly = 1 shl 6
        assertTrue(DownloadScheduleEvaluator.allowsNow(sundayOnly, start, end, ZonedDateTime.of(2026, 8, 30, 23, 0, 0, 0, zone)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(sundayOnly, start, end, monday(1, 0)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(sundayOnly, start, end, monday(3, 0)))
    }

    // ---- Normal same-day window (09:00 → 17:00) ----

    @Test fun `same day window boundaries`() {
        val s = 9 * 60; val e = 17 * 60
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(9, 0)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(12, 30)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(16, 59)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(8, 59)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(17, 0)))
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, monday(17, 1)))
    }

    @Test fun `same day window does not apply on unselected days`() {
        val s = 9 * 60; val e = 17 * 60
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, s, e, tuesday(12, 0)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(allDays, s, e, tuesday(12, 0)))
    }

    @Test fun `zero mask means schedule disabled - evaluator allows everything`() {
        // The engine only consults the evaluator when daysMask != 0; mask 0
        // means "no schedule" and must not block anything.
        assertTrue(DownloadScheduleEvaluator.allowsNow(0, 9 * 60, 17 * 60, monday(3, 0)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(0, 22 * 60, 2 * 60, monday(23, 0)))
    }

    @Test fun `out of range minutes are clamped not crashed`() {
        // Malformed settings must never throw; start=-50 clamps to 0 → window [00:00, 02:00).
        assertFalse(DownloadScheduleEvaluator.allowsNow(mondayOnly, -50, 2 * 60, monday(3, 0)))
        assertTrue(DownloadScheduleEvaluator.allowsNow(mondayOnly, 22 * 60, 2 * 60, monday(23, 0)))
    }
}
