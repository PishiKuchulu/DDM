package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.engine.SpeedTracker
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SpeedTrackerTest {

    @Test
    fun `steady stream computes stable speed`() {
        val tracker = SpeedTracker(windowMs = 10_000)
        var now = 0L
        tracker.onBytes(0, now)
        // 1000 bytes per 100 ms → 10_000 B/s (time is in nanoseconds)
        var total = 0L
        repeat(20) {
            now += 100_000_000L
            total += 1_000
            tracker.onBytes(total, now)
        }
        assertThat(tracker.speedBps(now)).isEqualTo(10_000)
    }

    @Test
    fun `speed limited to rolling window`() {
        val tracker = SpeedTracker(windowMs = 1_000)
        var now = 0L
        tracker.onBytes(0, now)
        // Old burst: 100k in first 500ms
        now = 500_000_000L
        tracker.onBytes(100_000, now)
        // Quiet for 5s → old samples pruned out
        now = 5_500_000_000L
        tracker.onBytes(100_000, now)
        val speed = tracker.speedBps(now)
        // Window contains (at most) the last quiet sample → ~0
        assertThat(speed).isAtMost(1_000)
    }

    @Test
    fun `tiny intervals never produce spikes or negative speeds`() {
        val tracker = SpeedTracker(windowMs = 8_000)
        var now = 0L
        tracker.onBytes(0, now)
        now += 1L // one nanosecond
        tracker.onBytes(5_000, now)
        now += 1L
        tracker.onBytes(5_000, now)
        // Same-timestamp and 1ns samples must not crash or explode.
        assertThat(tracker.speedBps(now)).isAtLeast(0)
    }

    @Test
    fun `reset on backward bytes`() {
        val tracker = SpeedTracker()
        var now = 0L
        tracker.onBytes(50_000, now)
        now += 100_000_000L
        tracker.onBytes(60_000, now)
        now += 100_000_000L
        tracker.onBytes(0, now) // restart
        assertThat(tracker.speedBps(now)).isEqualTo(0)
    }

    @Test
    fun `sparkline keeps bounded samples`() {
        val tracker = SpeedTracker(maxSamples = 10)
        repeat(50) {
            tracker.pushSparklineSample(1_000)
        }
        assertThat(tracker.sparklineSamples()).hasSize(10)
    }
}
