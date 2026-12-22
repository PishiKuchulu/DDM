package com.vertex.dm.core.downloader.engine

/**
 * Pure chunk-planning logic: decides how a byte range splits into parts.
 *
 * Rules:
 * - No range support or unknown size → one streaming chunk (end = -1).
 * - Small files (below [minChunkBytes]) → single chunk even with range support.
 * - Otherwise N = min(requestedConnections, ceil(total / minChunkBytes)) parts.
 */
object ChunkPlanner {

    const val MIN_CHUNK_BYTES: Long = 2L * 1024 * 1024 // 2 MB
    const val MIN_CHUNK_BYTES_FOR_SPLIT: Long = 4L * 1024 * 1024 // don't split below 4 MB
    const val MAX_CONNECTIONS: Int = 16

    data class ChunkPlan(
        val startByte: Long,
        val endByte: Long, // inclusive; -1 means "until EOF"
    )

    fun plan(
        totalBytes: Long,
        supportsRange: Boolean,
        requestedConnections: Int,
    ): List<ChunkPlan> {
        val connections = requestedConnections.coerceIn(1, MAX_CONNECTIONS)
        if (totalBytes <= 0) {
            // Unknown size — stream until EOF.
            return listOf(ChunkPlan(startByte = 0, endByte = -1))
        }
        if (!supportsRange || totalBytes < MIN_CHUNK_BYTES_FOR_SPLIT) {
            return listOf(ChunkPlan(startByte = 0, endByte = totalBytes - 1))
        }
        val bySize = ((totalBytes + MIN_CHUNK_BYTES - 1) / MIN_CHUNK_BYTES).toInt()
        val parts = connections.coerceAtMost(bySize)
        if (parts <= 1) {
            return listOf(ChunkPlan(startByte = 0, endByte = totalBytes - 1))
        }
        return (0 until parts).map { index ->
            val start = totalBytes * index / parts
            val end = totalBytes * (index + 1) / parts - 1
            ChunkPlan(startByte = start, endByte = end)
        }
    }
}
