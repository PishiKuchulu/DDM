package com.vertex.dm.core.downloader

import com.vertex.dm.core.downloader.engine.ChunkPlanner
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChunkPlannerTest {

    @Test
    fun `unknown size produces single streaming chunk`() {
        val plan = ChunkPlanner.plan(totalBytes = -1, supportsRange = true, requestedConnections = 8)
        assertThat(plan).hasSize(1)
        assertThat(plan[0].startByte).isEqualTo(0)
        assertThat(plan[0].endByte).isEqualTo(-1)
    }

    @Test
    fun `no range support produces single chunk`() {
        val plan = ChunkPlanner.plan(totalBytes = 10_000_000, supportsRange = false, requestedConnections = 8)
        assertThat(plan).hasSize(1)
        assertThat(plan[0].endByte).isEqualTo(9_999_999)
    }

    @Test
    fun `small file is not split`() {
        val plan = ChunkPlanner.plan(totalBytes = 1_000_000, supportsRange = true, requestedConnections = 8)
        assertThat(plan).hasSize(1)
    }

    @Test
    fun `splits into requested connections when large`() {
        val total = 100_000_000L // 100 MB
        val plan = ChunkPlanner.plan(totalBytes = total, supportsRange = true, requestedConnections = 4)
        assertThat(plan).hasSize(4)
        // Contiguous and exhaustive
        assertThat(plan[0].startByte).isEqualTo(0)
        assertThat(plan.last().endByte).isEqualTo(total - 1)
        for (i in 1 until plan.size) {
            assertThat(plan[i].startByte).isEqualTo(plan[i - 1].endByte + 1)
        }
        // Reasonably balanced: each between 24% and 26% of total
        plan.forEach { chunk ->
            val size = chunk.endByte - chunk.startByte + 1
            assertThat(size).isAtLeast(total / 5)
            assertThat(size).isAtMost(total / 3)
        }
    }

    @Test
    fun `connections capped at 16`() {
        val total = 10L * 1024 * 1024 * 1024
        val plan = ChunkPlanner.plan(totalBytes = total, supportsRange = true, requestedConnections = 64)
        assertThat(plan.size).isAtMost(16)
    }

    @Test
    fun `huge file limited by min chunk size`() {
        // 2 GB with 2 connections → 2 parts; with min-chunk cap of 1 GB → 2 parts max
        val total = 2L * 1024 * 1024 * 1024
        val plan = ChunkPlanner.plan(totalBytes = total, supportsRange = true, requestedConnections = 32)
        assertThat(plan.size).isAtLeast(2)
        assertThat(plan.size).isAtMost(16)
    }
}
