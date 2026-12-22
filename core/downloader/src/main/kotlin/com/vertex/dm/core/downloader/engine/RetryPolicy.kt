package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.errors.VertexError
import kotlin.math.min
import kotlin.random.Random

/**
 * Exponential backoff with jitter:
 * delay = min(cap, base * 2^attempt) ± 20%.
 */
class RetryPolicy(
    private val maxRetries: Int,
    private val baseDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 60_000L,
    private val jitterFraction: Double = 0.2,
) {

    /** True when another attempt should be made. */
    fun shouldRetry(attemptsSoFar: Int, error: VertexError): Boolean =
        error.isRetryable && attemptsSoFar < maxRetries

    /** Delay before the next attempt. */
    fun delayForNextAttempt(attemptsSoFar: Int): Long {
        val exp = baseDelayMs * (1L shl min(attemptsSoFar, 30))
        val capped = min(exp, maxDelayMs)
        val jitter = capped * jitterFraction * (Random.nextDouble() * 2 - 1)
        return (capped + jitter).toLong().coerceAtLeast(100L)
    }

    companion object {
        /** Whether the error permanently kills the download. */
        fun isFatal(error: VertexError): Boolean = !error.isRetryable
    }
}
