package com.vertex.dm.feature.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.RefreshLinkUseCase
import com.vertex.dm.core.data.domain.usecase.RemoveDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.VerifyChecksumUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.storage.ArchiveExtractor
import com.vertex.dm.core.torrent.engine.TorrentEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface DetailsUiState {
    data object Loading : DetailsUiState
    data class Ready(
        val download: Download,
        val torrentMetadata: TorrentMetadataEntity? = null,
        val torrentFiles: List<TorrentFileEntity> = emptyList(),
        val torrentDetails: TorrentEngine.DetailsSnapshot? = null,
    ) : DetailsUiState
    data object NotFound : DetailsUiState
}

sealed interface DetailsEvent {
    data class CopyToClipboard(val text: String) : DetailsEvent
    data object Deleted : DetailsEvent
    data class ChecksumVerified(val match: Boolean) : DetailsEvent
    data class Message(val messageRes: Int) : DetailsEvent
    data class Extracted(val entries: Int) : DetailsEvent
    data class RefreshSizeMismatch(val newUrl: String, val expectedBytes: Long, val newBytes: Long) : DetailsEvent
}

@HiltViewModel
class DownloadDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeDownloads: ObserveDownloadsUseCase,
    private val control: DownloadControlUseCase,
    private val remove: RemoveDownloadUseCase,
    private val verify: VerifyChecksumUseCase,
    private val refreshLinkUseCase: RefreshLinkUseCase,
    private val repository: DownloadRepository,
    torrentRepository: TorrentRepository,
    private val archiveExtractor: ArchiveExtractor,
) : ViewModel() {

    val downloadId: Long = savedStateHandle.get<Long>("downloadId")
        ?: savedStateHandle.get<String>("downloadId")?.toLongOrNull()
        ?: -1L

    private val torrentPollTicker = flow {
        while (true) {
            emit(Unit)
            delay(2_000L)
        }
    }

    val uiState: StateFlow<DetailsUiState> = combine(
        observeDownloads.byId(downloadId),
        torrentRepository.observeMetadata(downloadId),
        torrentRepository.observeFiles(downloadId),
        torrentPollTicker,
    ) { download, meta, files, _ ->
        when (download) {
            null -> DetailsUiState.NotFound
            else -> DetailsUiState.Ready(
                download = download,
                torrentMetadata = meta,
                torrentFiles = files,
                torrentDetails = if (download.kind == DownloadKind.TORRENT) {
                    repository.getTorrentDetails(downloadId)
                } else null,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsUiState.Loading)

    private val eventsInternal = MutableSharedFlow<DetailsEvent>()
    val events: SharedFlow<DetailsEvent> = eventsInternal.asSharedFlow()

    fun pause() = viewModelScope.launch { control.pause(downloadId) }
    fun resume() = viewModelScope.launch { control.resume(downloadId) }
    fun cancel() = viewModelScope.launch { control.cancel(downloadId) }
    fun restart() = viewModelScope.launch { control.restart(downloadId) }
    fun retry() = viewModelScope.launch { control.retry(downloadId) }
    fun forceStart() = viewModelScope.launch { control.forceStart(downloadId) }

    fun setPriority(priority: DownloadPriority) = viewModelScope.launch {
        repository.setPriority(downloadId, priority)
    }

    fun setSpeedLimitKbps(kbps: Int) = viewModelScope.launch {
        repository.updateSpeedLimit(downloadId, kbps.coerceAtLeast(0) * 1024L)
        eventsInternal.emit(DetailsEvent.Message(R.string.details_speed_limit_saved))
    }

    fun refreshLink(newUrl: String, allowSizeMismatchRestart: Boolean = false) = viewModelScope.launch {
        when (val res = refreshLinkUseCase(downloadId, newUrl, allowSizeMismatchRestart)) {
            RefreshLinkUseCase.Result.UpdatedAndResumed ->
                eventsInternal.emit(DetailsEvent.Message(R.string.details_link_refreshed))
            RefreshLinkUseCase.Result.InvalidUrl ->
                eventsInternal.emit(DetailsEvent.Message(R.string.details_link_invalid))
            RefreshLinkUseCase.Result.NotFound -> Unit
            is RefreshLinkUseCase.Result.SizeMismatch ->
                eventsInternal.emit(DetailsEvent.RefreshSizeMismatch(newUrl, res.expectedBytes, res.newBytes))
            is RefreshLinkUseCase.Result.ProbeError ->
                eventsInternal.emit(DetailsEvent.Message(R.string.details_link_refresh_failed))
        }
    }

    fun extractZip() = viewModelScope.launch {
        val dl = (uiState.value as? DetailsUiState.Ready)?.download ?: return@launch
        val uri = dl.finalFileUri ?: return@launch
        val res = withContext(Dispatchers.IO) {
            runCatching { archiveExtractor.extractZip(uri, dl.saveLocationUri, dl.fileName) }
        }
        res.onSuccess {
            eventsInternal.emit(DetailsEvent.Extracted(it.entries))
        }.onFailure {
            eventsInternal.emit(DetailsEvent.Message(R.string.details_extract_failed))
        }
    }

    fun delete(deleteFile: Boolean) = viewModelScope.launch {
        remove(downloadId, deleteFile)
        eventsInternal.emit(DetailsEvent.Deleted)
    }

    fun copyLink(url: String) = viewModelScope.launch {
        eventsInternal.emit(DetailsEvent.CopyToClipboard(url))
    }

    fun copyPath(path: String) = viewModelScope.launch {
        eventsInternal.emit(DetailsEvent.CopyToClipboard(path))
    }

    fun verifyChecksum(algorithm: String, expected: String) = viewModelScope.launch {
        val result = verify(downloadId, algorithm, expected)
        eventsInternal.emit(
            DetailsEvent.ChecksumVerified(match = result is VerifyChecksumUseCase.Result.Match),
        )
    }

    // --- Torrent controls (TOR-03, TOR-04, TOR-06, TOR-11, TOR-14) ---

    fun setTorrentFilePriority(fileIndex: Int, priority: Int) = viewModelScope.launch {
        repository.setTorrentFilePriorities(downloadId, mapOf(fileIndex to priority))
    }

    fun setTorrentSequential(enabled: Boolean) = viewModelScope.launch {
        repository.setTorrentSequential(downloadId, enabled)
    }

    fun forceRecheckTorrent() {
        repository.forceRecheckTorrent(downloadId)
        viewModelScope.launch { eventsInternal.emit(DetailsEvent.Message(R.string.details_torrent_recheck_started)) }
    }

    fun forceReannounceTorrent() {
        repository.forceReannounceTorrent(downloadId)
        viewModelScope.launch { eventsInternal.emit(DetailsEvent.Message(R.string.details_torrent_reannounced)) }
    }

    fun addTorrentTracker(trackerUrl: String) = viewModelScope.launch {
        val ok = repository.addTorrentTracker(downloadId, trackerUrl.trim())
        eventsInternal.emit(
            DetailsEvent.Message(
                if (ok) R.string.details_torrent_tracker_added else R.string.details_torrent_tracker_failed,
            ),
        )
    }
}
