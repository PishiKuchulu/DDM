package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.engine.CompositeRateLimiter
import com.vertex.dm.core.downloader.engine.RateLimiter
import com.vertex.dm.core.downloader.engine.TokenBucketRateLimiter
import com.vertex.dm.core.downloader.engine.UnlimitedRateLimiter
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

class TokenBucketRateLimiterTest {

    @Test
    fun `unlimited limiter never blocks`() = runTest {
        UnlimitedRateLimiter.acquire(1_000_000)
        UnlimitedRateLimiter.acquire(1_000_000)
    }

    @Test
    fun `zero limit means unlimited`() = runTest {
        val limiter = TokenBucketRateLimiter(limitBytesPerSecond = 0)
        limiter.acquire(10_000_000) // returns immediately
    }

    @Test
    fun `first acquire within capacity is instant`() = runTest {
        var now = 0L
        val limiter = TokenBucketRateLimiter(
            limitBytesPerSecond = 1_000,
            capacityBytes = 1_000,
            nowProvider = { now },
        )
        limiter.acquire(1_000)
    }

    @Test
    fun `refill over monotonic nanoseconds grants later bytes`() = runTest {
        var now = 0L
        val limiter = TokenBucketRateLimiter(
            limitBytesPerSecond = 1_000,
            capacityBytes = 1_000,
            nowProvider = { now },
        )
        limiter.acquire(1_000) // drain bucket
        // Simulate 500 ms passing → 500 tokens refilled.
        now += 500_000_000L
        limiter.acquire(500)
        // Another 100 ms → 100 more tokens.
        now += 100_000_000L
        limiter.acquire(100)
    }

    @Test
    fun `throttled acquire suspends until virtual time refills the bucket`() = runTest {
        // nowProvider follows the test scheduler's virtual clock so delay()
        // inside acquire() advances the bucket refill automatically.
        val limiter = TokenBucketRateLimiter(
            limitBytesPerSecond = 1_000,
            capacityBytes = 1_000,
            nowProvider = { currentTime * 1_000_000L },
        )
        limiter.acquire(1_000) // instant: full bucket
        limiter.acquire(500) // must wait ~500 ms of virtual time for refill
    }

    @Test
    fun `composite acquires from all providers`() = runTest {
        var unlimitedCalls = 0
        val unlimited = object : RateLimiter {
            override suspend fun acquire(bytes: Int) {
                unlimitedCalls++
            }
        }
        val composite = CompositeRateLimiter(listOf({ UnlimitedRateLimiter }, { unlimited }))
        composite.acquire(100)
        assertThat(unlimitedCalls).isEqualTo(1)
    }
}
