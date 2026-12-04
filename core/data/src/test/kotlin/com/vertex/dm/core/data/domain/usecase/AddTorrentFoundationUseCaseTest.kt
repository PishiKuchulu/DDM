package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentMetadata
import com.vertex.dm.core.torrent.parser.TorrentMetadataParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class AddTorrentFoundationUseCaseTest {
    @Test
    fun `invalid magnet is rejected before repository call`() = runTest {
        val repository = RecordingTorrentRepository()
        val useCase = AddTorrentFoundationUseCase(TorrentMetadataParser(), repository)
        val result = useCase.importMagnet("magnet:?dn=no-hash")
        assertTrue(result is AddTorrentFoundationUseCase.Result.Invalid)
        assertTrue(repository.calls == 0)
    }

    private class RecordingTorrentRepository : TorrentRepository {
        var calls = 0
        override suspend fun addLocalTorrent(metadata: TorrentMetadata, sourceUri: String?, saveLocationTreeUri: String?): Long {
            calls++
            return 1L
        }
        override suspend fun addMagnet(magnet: MagnetDescriptor, saveLocationTreeUri: String?): Long {
            calls++
            return 1L
        }
        override suspend fun getTorrentMetadata(downloadId: Long) = null
        override fun observeTorrentMetadata(downloadId: Long) =
            kotlinx.coroutines.flow.flowOf<com.vertex.dm.core.database.entity.TorrentMetadataEntity?>(null)
        override suspend fun getTorrentFiles(downloadId: Long) = emptyList<com.vertex.dm.core.torrent.model.TorrentFileDescriptor>()
        override suspend fun updateTorrentMetadataFiles(downloadId: Long, metadata: TorrentMetadata) = Unit
        override suspend fun getFileSelections(downloadId: Long) = emptyList<com.vertex.dm.core.torrent.model.TorrentFileSelection>()
        override suspend fun updateFileSelection(downloadId: Long, selections: List<com.vertex.dm.core.torrent.model.TorrentFileSelection>) = Unit
        override suspend fun getExtraTrackers(downloadId: Long) = emptyList<String>()
        override suspend fun addExtraTracker(downloadId: Long, url: String) = Result.success(Unit)
        override suspend fun removeExtraTracker(downloadId: Long, url: String) = Result.success(Unit)
        override suspend fun setSeedEnabled(downloadId: Long, enabled: Boolean) = Unit
        override suspend fun setSeedLimits(downloadId: Long, ratioLimit: Float, timeLimitMinutes: Long) = Unit
    }
}
