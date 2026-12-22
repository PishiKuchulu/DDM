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
        override suspend fun addLocalTorrent(
            metadata: TorrentMetadata,
            sourceUri: String?,
            saveLocationTreeUri: String?,
            selectedFileIndices: Set<Int>?,
        ): Long {
            calls++
            return 1L
        }
        override suspend fun addMagnet(magnet: MagnetDescriptor, saveLocationTreeUri: String?): Long {
            calls++
            return 1L
        }
    }
}
