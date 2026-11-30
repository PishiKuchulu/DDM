package com.vertex.dm.core.torrent.parser

import com.vertex.dm.core.torrent.model.TorrentFileDescriptor
import com.vertex.dm.core.torrent.model.TorrentMetadata
import com.vertex.dm.core.torrent.validation.TorrentValidation
import com.frostwire.jlibtorrent.TorrentInfo

/**
 * Parses local .torrent metadata only. It does not start a network session or download data.
 */
class TorrentMetadataParser {
    fun parse(data: ByteArray): Result<TorrentMetadata> = runCatching {
        TorrentValidation.validateTorrentSize(data.size).getOrThrow()
        val info = TorrentInfo(data)
        require(info.isValid()) { "Invalid torrent metadata" }
        TorrentValidation.validateFileCount(info.numFiles()).getOrThrow()
        val storage = info.files()
        val files = buildList(info.numFiles()) {
            for (index in 0 until info.numFiles()) {
                val path = storage.fileName(index)
                TorrentValidation.validateTorrentPath(path).getOrThrow()
                val size = storage.fileSize(index)
                require(size >= 0) { "Invalid negative torrent file size" }
                add(TorrentFileDescriptor(index, path, size))
            }
        }
        val v1 = info.infoHashV1()?.toHex()
        val v2 = info.infoHashV2()?.toHex()
        require(v1 != null || v2 != null) { "Torrent has no supported info-hash" }
        TorrentMetadata(
            name = info.name().takeIf { it.isNotBlank() } ?: "torrent",
            totalSizeBytes = info.totalSize().also { require(it >= 0) },
            fileCount = info.numFiles(),
            pieceLengthBytes = info.pieceLength(),
            pieceCount = info.numPieces(),
            infoHashV1 = v1,
            infoHashV2 = v2,
            isPrivate = info.isPrivate(),
            trackers = info.trackers().map { it.url() }.filter { it.isNotBlank() }.distinct(),
            files = files,
        )
    }
}
