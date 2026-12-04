package com.vertex.dm.core.downloader

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.downloader.engine.AdjustableRateLimiter
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AdjustableRateLimiterTest {

    @Test
    fun `zero initial limit never blocks`() = runTest {
        val limiter = AdjustableRateLimiter(initialLimitBps = 0)
        limiter.acquire(10_000_000)
        assertThat(limiter.limitBps).isEqualTo(0)
    }

    @Test
    fun `negative limit clamps to unlimited`() {
        val limiter = AdjustableRateLimiter(initialLimitBps = -500)
        assertThat(limiter.limitBps).isEqualTo(0)
    }

    @Test
    fun `setLimit updates the reported cap`() {
        val limiter = AdjustableRateLimiter(initialLimitBps = 0)
        limiter.setLimit(204_800)
        assertThat(limiter.limitBps).isEqualTo(204_800)
        limiter.setLimit(-1)
        assertThat(limiter.limitBps).isEqualTo(0)
    }

    @Test
    fun `throttling follows the limit set while running`() = runTest {
        // nowProvider follows the test scheduler's virtual clock so delay()
        // inside acquire() advances the bucket refill automatically.
        val limiter = AdjustableRateLimiter(
            initialLimitBps = 0,
            nowProvider = { currentTime * 1_000_000L },
        )
        limiter.acquire(10_000_000) // unlimited: instant

        limiter.setLimit(1_000)
        limiter.acquire(1_000) // fresh full bucket at the new cap: instant
        limiter.acquire(500) // must wait ~500 ms of virtual time for refill

        limiter.setLimit(0)
        limiter.acquire(10_000_000) // unlimited again: instant
    }
}
