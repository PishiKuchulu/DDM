package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.torrent.model.TorrentMetadata
import com.vertex.dm.core.torrent.parser.TorrentMetadataParser
import com.vertex.dm.core.torrent.validation.TorrentValidation
import javax.inject.Inject

/**
 * Entry point for importing torrent metadata into the paused download queue.
 * Actual execution is handled by the F2 torrent engine after explicit resume.
 */
class AddTorrentFoundationUseCase @Inject constructor(
    private val parser: TorrentMetadataParser,
    private val repository: TorrentRepository,
) {
    sealed interface Result {
        data class LocalSuccess(val downloadId: Long, val metadata: TorrentMetadata) : Result
        data class MagnetSuccess(val downloadId: Long) : Result
        data class Invalid(val message: String) : Result
        data class Duplicate(val message: String) : Result
    }

    /** Parses local `.torrent` bytes for the pre-start file-selection tree UI (TOR-03). */
    fun parsePreview(data: ByteArray): kotlin.Result<TorrentMetadata> = parser.parse(data)

    suspend fun importTorrent(
        data: ByteArray,
        sourceUri: String? = null,
        saveLocationTreeUri: String? = null,
        selectedFileIndices: Set<Int>? = null,
    ): Result {
        val metadata = parser.parse(data).getOrElse { return Result.Invalid(it.message ?: "Invalid torrent") }
        return runCatching {
            Result.LocalSuccess(
                repository.addLocalTorrent(metadata, sourceUri, saveLocationTreeUri, selectedFileIndices),
                metadata,
            )
        }.getOrElse { error ->
            if (error.message?.contains("already exists", ignoreCase = true) == true) {
                Result.Duplicate(error.message ?: "Torrent already exists")
            } else {
                Result.Invalid(error.message ?: "Could not import torrent")
            }
        }
    }

    suspend fun importMagnet(
        magnetUri: String,
        saveLocationTreeUri: String? = null,
    ): Result {
        val descriptor = TorrentValidation.parseMagnet(magnetUri)
            .getOrElse { return Result.Invalid(it.message ?: "Invalid magnet URI") }
        return runCatching {
            Result.MagnetSuccess(repository.addMagnet(descriptor, saveLocationTreeUri))
        }.getOrElse { error ->
            if (error.message?.contains("already exists", ignoreCase = true) == true) {
                Result.Duplicate(error.message ?: "Torrent already exists")
            } else {
                Result.Invalid(error.message ?: "Could not import magnet")
            }
        }
    }
}
