package com.vertex.dm.core.downloader

import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.downloader.engine.RetryPolicy
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun `retryable errors retried until cap`() {
        val policy = RetryPolicy(maxRetries = 3)
        assertThat(policy.shouldRetry(0, VertexError.NetworkLost())).isTrue()
        assertThat(policy.shouldRetry(2, VertexError.NetworkLost())).isTrue()
        assertThat(policy.shouldRetry(3, VertexError.NetworkLost())).isFalse()
    }

    @Test
    fun `permanent errors never retried`() {
        val policy = RetryPolicy(maxRetries = 3)
        assertThat(policy.shouldRetry(0, VertexError.InvalidUrl("x"))).isFalse()
        assertThat(policy.shouldRetry(0, VertexError.LinkExpired(410))).isFalse()
        assertThat(policy.shouldRetry(0, VertexError.ChecksumMismatch("SHA-256"))).isFalse()
    }

    @Test
    fun `server 5xx retried but 4xx not`() {
        val policy = RetryPolicy(maxRetries = 5)
        assertThat(policy.shouldRetry(0, VertexError.ServerError(503))).isTrue()
        assertThat(policy.shouldRetry(0, VertexError.ServerError(404))).isFalse()
    }

    @Test
    fun `delay grows exponentially and is capped`() {
        val policy = RetryPolicy(maxRetries = 10, baseDelayMs = 1_000, maxDelayMs = 60_000)
        val d0 = policy.delayForNextAttempt(0)
        val d1 = policy.delayForNextAttempt(1)
        val d3 = policy.delayForNextAttempt(3)
        val d20 = policy.delayForNextAttempt(20)
        assertThat(d0).isAtLeast(800)
        assertThat(d0).isAtMost(1_200)
        assertThat(d1).isAtLeast(1_600)
        assertThat(d1).isAtMost(2_400)
        assertThat(d3).isAtLeast(6_400)
        assertThat(d3).isAtMost(9_600)
        assertThat(d20).isAtMost(72_000) // cap + jitter
    }

    @Test
    fun `fatal classification`() {
        assertThat(RetryPolicy.isFatal(VertexError.NetworkLost())).isFalse()
        assertThat(RetryPolicy.isFatal(VertexError.SourceChanged())).isTrue()
    }
}
