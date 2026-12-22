package com.vertex.dm.core.downloader.engine

import java.util.ArrayDeque

/**
 * Rolling-window speed measurement with sparkline samples.
 * Window default: 8 seconds; samples emitted at ~1 Hz, up to 60 kept.
 *
 * Timestamps come from a monotonic source ([System.nanoTime] by default) so
 * clock adjustments never produce negative or spiky speeds; division by a
 * near-zero interval is guarded.
 */
class SpeedTracker(
    private val windowMs: Long = 8_000,
    private val maxSamples: Int = 60,
    private val nowProvider: () -> Long = System::nanoTime,
) {

    private class Sample(val timestamp: Long, val totalBytes: Long)

    private val windowNanos: Long = windowMs * 1_000_000L
    private val samples = ArrayDeque<Sample>()
    private var lastTotalBytes = 0L
    private var lastTimestamp = -1L
    private val sparkline = ArrayDeque<Long>()

    /** Feed cumulative downloaded bytes. Call after every read or per chunk tick. */
    fun onBytes(cumulativeBytes: Long, now: Long = nowProvider()) {
        if (lastTimestamp < 0) {
            lastTimestamp = now
            lastTotalBytes = cumulativeBytes
            return
        }
        // Detect reset (restart / new phase)
        if (cumulativeBytes < lastTotalBytes) {
            samples.clear()
            sparkline.clear()
            lastTimestamp = now
            lastTotalBytes = cumulativeBytes
            return
        }
        if (now <= lastTimestamp) return
        samples.addLast(Sample(now, cumulativeBytes))
        prune(now)
        lastTimestamp = now
        lastTotalBytes = cumulativeBytes
    }

    /** Current speed over the rolling window in bytes/second. */
    fun speedBps(now: Long = nowProvider()): Long {
        prune(now)
        val first = samples.peekFirst() ?: return 0L
        val last = samples.peekLast() ?: return 0L
        val elapsed = (last.timestamp - first.timestamp).coerceAtLeast(0)
        if (elapsed <= 0L) return 0L
        return ((last.totalBytes - first.totalBytes) * 1_000_000_000L / elapsed)
            .coerceAtLeast(0)
    }

    /** Average since tracking began (bytes/second). */
    fun averageBps(now: Long = nowProvider()): Long {
        if (samples.isEmpty()) return 0L
        val first = samples.peekFirst() ?: return 0L
        val last = samples.peekLast() ?: return 0L
        val elapsed = (last.timestamp - first.timestamp).coerceAtLeast(1)
        return ((last.totalBytes - first.totalBytes) * 1_000_000_000L / elapsed)
            .coerceAtLeast(0)
    }

    /** Adds a sample point for the sparkline (call ~1 Hz from the aggregator). */
    fun pushSparklineSample(bps: Long) {
        sparkline.addLast(bps)
        while (sparkline.size > maxSamples) sparkline.removeFirst()
    }

    fun sparklineSamples(): List<Long> = sparkline.toList()

    fun reset() {
        samples.clear()
        sparkline.clear()
        lastTimestamp = -1
        lastTotalBytes = 0
    }

    private fun prune(now: Long) {
        while (samples.isNotEmpty() && now - samples.peekFirst().timestamp > windowNanos) {
            samples.removeFirst()
        }
    }
}
