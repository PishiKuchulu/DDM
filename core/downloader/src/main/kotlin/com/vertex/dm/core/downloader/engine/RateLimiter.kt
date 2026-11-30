package com.vertex.dm.core.downloader.engine

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Classic token-bucket rate limiter. Bytes are "tokens"; a downloader must
 * acquire tokens for every buffer it wants to read, throttling throughput.
 *
 * A [limitBytesPerSecond] of 0 creates an unlimited pass-through. Time comes
 * from a monotonic source ([System.nanoTime] by default) so wall-clock jumps
 * (NTP corrections, manual date changes) can never corrupt the refill math.
 */
interface RateLimiter {
    suspend fun acquire(bytes: Int)
}

object UnlimitedRateLimiter : RateLimiter {
    override suspend fun acquire(bytes: Int) { /* no-op */ }
}

class TokenBucketRateLimiter(
    limitBytesPerSecond: Long,
    /** Bucket capacity in bytes — also the burst size. */
    private val capacityBytes: Long = limitBytesPerSecond.coerceAtLeast(1),
    private val nowProvider: () -> Long = System::nanoTime,
) : RateLimiter {

    private val limit = limitBytesPerSecond.coerceAtLeast(0)
    private val mutex = Mutex()
    private var tokens = capacityBytes.toDouble()
    private var lastRefillNanos = nowProvider()

    override suspend fun acquire(bytes: Int) {
        if (limit == 0L) return
        var remaining = bytes.toLong()
        while (remaining > 0) {
            val granted = mutex.withLock { refillAndGrant(remaining) }
            if (granted > 0) {
                remaining -= granted
            } else {
                // Wait for roughly one token-chunk worth of refill time.
                val waitFor = (CHUNK.toDouble() / limit * 1_000).toLong().coerceIn(1, 100)
                kotlinx.coroutines.delay(waitFor)
            }
        }
    }

    private fun refillAndGrant(requested: Long): Long {
        val now = nowProvider()
        val elapsedNanos = (now - lastRefillNanos).coerceAtLeast(0)
        if (elapsedNanos > 0) {
            val refilled = limit.toDouble() * elapsedNanos / 1_000_000_000.0
            tokens = min(tokens + refilled, capacityBytes.toDouble())
            lastRefillNanos = now
        }
        val grant = min(requested.toDouble(), tokens).toLong()
        if (grant > 0) tokens -= grant
        return grant
    }

    private companion object {
        const val CHUNK = 8_192L
    }
}

/** Factory used by the engine to build per-download limiters. */
class RateLimiterFactory {
    fun create(limitBytesPerSecond: Long): RateLimiter =
        if (limitBytesPerSecond <= 0) UnlimitedRateLimiter
        else TokenBucketRateLimiter(limitBytesPerSecond)
}

/**
 * Combines several limiters (global + per-download). Providers are resolved on
 * every acquire so live setting changes affect running downloads immediately.
 */
class CompositeRateLimiter(
    private val providers: List<() -> RateLimiter>,
) : RateLimiter {
    override suspend fun acquire(bytes: Int) {
        providers.forEach { it().acquire(bytes) }
    }
}

/** Simple monotonically increasing id source for debug/notifications. */
object IdGenerator {
    private val counter = AtomicLong(1)
    fun next(): Long = counter.getAndIncrement()
}
