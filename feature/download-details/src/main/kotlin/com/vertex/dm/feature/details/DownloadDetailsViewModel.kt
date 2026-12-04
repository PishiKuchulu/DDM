package com.vertex.dm.feature.details

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.RemoveDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.VerifyChecksumUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.TorrentRepository
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.core.torrent.model.TorrentFileDescriptor
import com.vertex.dm.core.torrent.model.TorrentFilePriority
import com.vertex.dm.core.torrent.model.TorrentFileSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DetailsUiState {
    data object Loading : DetailsUiState
    data class Ready(val download: Download) : DetailsUiState
    data object NotFound : DetailsUiState
}

sealed interface DetailsEvent {
    data class CopyToClipboard(val text: String) : DetailsEvent
    data object Deleted : DetailsEvent
    data class ChecksumVerified(val result: VerifyChecksumUseCase.Result) : DetailsEvent
    data class OpenFailed(val messageRes: Int) : DetailsEvent
    data object TrackerInvalid : DetailsEvent
    data class Error(val messageRes: Int) : DetailsEvent
}

@HiltViewModel
class DownloadDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeDownloads: ObserveDownloadsUseCase,
    private val control: DownloadControlUseCase,
    private val remove: RemoveDownloadUseCase,
    private val verify: VerifyChecksumUseCase,
    private val repository: DownloadRepository,
    private val torrentRepository: TorrentRepository,
) : ViewModel() {

    val downloadId: Long = savedStateHandle.get<Long>("downloadId")
        ?: savedStateHandle.get<String>("downloadId")?.toLongOrNull()
        ?: -1L

    val uiState: StateFlow<DetailsUiState> = observeDownloads.byId(downloadId)
        .map { entity ->
            when {
                entity == null -> DetailsUiState.NotFound
                else -> DetailsUiState.Ready(entity)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsUiState.Loading)

    private val eventsInternal = MutableSharedFlow<DetailsEvent>()
    val events: SharedFlow<DetailsEvent> = eventsInternal.asSharedFlow()

    val torrentMetadata: StateFlow<TorrentMetadataEntity?> =
        torrentRepository.observeTorrentMetadata(downloadId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val seedSnapshot: StateFlow<TorrentEngine.SeedSnapshot?> =
        repository.observeSeedSnapshot(downloadId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val torrentFilesInternal = MutableStateFlow<List<TorrentFileDescriptor>>(emptyList())
    val torrentFiles: StateFlow<List<TorrentFileDescriptor>> = torrentFilesInternal.asStateFlow()

    private val fileSelectionsInternal =
        MutableStateFlow<Map<Int, TorrentFilePriority>>(emptyMap())
    val fileSelections: StateFlow<Map<Int, TorrentFilePriority>> = fileSelectionsInternal.asStateFlow()

    private val fileProgressInternal = MutableStateFlow<List<TorrentEngine.FileProgress>>(emptyList())
    val fileProgress: StateFlow<List<TorrentEngine.FileProgress>> = fileProgressInternal.asStateFlow()

    private val verifyingInternal = MutableStateFlow(false)
    val verifying: StateFlow<Boolean> = verifyingInternal.asStateFlow()

    private val trackersInternal = MutableStateFlow<List<String>>(emptyList())
    val trackers: StateFlow<List<String>> = trackersInternal.asStateFlow()

    init {
        viewModelScope.launch {
            torrentMetadata.collect { metadata ->
                if (metadata == null) return@collect
                try {
                    torrentFilesInternal.value = torrentRepository.getTorrentFiles(downloadId)
                    fileSelectionsInternal.value = torrentRepository.getFileSelections(downloadId)
                        .associate { it.index to it.priority }
                    val stored = com.vertex.dm.core.torrent.model.TorrentMetadataJson.trackersFromJson(metadata.trackersJson)
                    val extra = torrentRepository.getExtraTrackers(downloadId)
                    trackersInternal.value = (stored + extra).distinct()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    eventsInternal.emit(
                        DetailsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown),
                    )
                }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                try {
                    val state = uiState.value
                    val download = (state as? DetailsUiState.Ready)?.download
                    if (download?.kind == com.vertex.dm.core.common.DownloadKind.TORRENT &&
                        (download.isActive || seedSnapshot.value != null)
                    ) {
                        fileProgressInternal.value = repository.torrentFileProgress(downloadId)
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    eventsInternal.emit(
                        DetailsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown),
                    )
                }
                delay(1_500)
            }
        }
    }

    /** Runs a control action, surfacing failures as an error event instead of killing the coroutine. */
    private fun launchCatching(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            eventsInternal.emit(
                DetailsEvent.Error(com.vertex.dm.core.common.R.string.error_unknown),
            )
        }
    }

    fun pause() = launchCatching { control.pause(downloadId) }
    fun resume() = launchCatching { control.resume(downloadId) }

    /** Speed cap in KB/s from the details editor; 0 = unlimited. */
    fun setSpeedLimit(kbps: Int) = launchCatching {
        control.setSpeedLimit(downloadId, kbps.coerceAtLeast(0).toLong() * 1024)
    }
    fun cancel() = launchCatching { control.cancel(downloadId) }
    fun restart() = launchCatching { control.restart(downloadId) }
    fun retry() = launchCatching { control.retry(downloadId) }

    fun delete(deleteFile: Boolean) = launchCatching {
        remove(downloadId, deleteFile)
        eventsInternal.emit(DetailsEvent.Deleted)
    }

    fun openFailed(messageRes: Int = com.vertex.dm.core.common.R.string.error_unknown) =
        launchCatching { eventsInternal.emit(DetailsEvent.OpenFailed(messageRes)) }

    fun copyLink(url: String) = viewModelScope.launch {
        eventsInternal.emit(DetailsEvent.CopyToClipboard(url))
    }

    fun copyPath(path: String) = viewModelScope.launch {
        eventsInternal.emit(DetailsEvent.CopyToClipboard(path))
    }

    /** Manual checksum verification for completed files. */
    fun verifyChecksum(algorithm: String, expected: String) = launchCatching {
        verifyingInternal.value = true
        try {
            val result = verify(downloadId, algorithm, expected)
            eventsInternal.emit(DetailsEvent.ChecksumVerified(result))
        } finally {
            verifyingInternal.value = false
        }
    }

    fun setFileWanted(index: Int, wanted: Boolean) {
        val updated = fileSelectionsInternal.value.toMutableMap()
        if (wanted) {
            if (updated[index] == TorrentFilePriority.SKIP) updated[index] = TorrentFilePriority.NORMAL
        } else {
            updated[index] = TorrentFilePriority.SKIP
        }
        applySelections(updated)
    }

    fun setFilePriority(index: Int, priority: TorrentFilePriority) {
        val updated = fileSelectionsInternal.value.toMutableMap()
        updated[index] = priority
        applySelections(updated)
    }

    private fun applySelections(updated: Map<Int, TorrentFilePriority>) {
        fileSelectionsInternal.value = updated
        launchCatching {
            control.setTorrentFileSelection(
                downloadId,
                updated.map { (index, priority) -> TorrentFileSelection(index, priority) },
            )
        }
    }

    fun addTracker(url: String) = launchCatching {
        control.addTorrentTracker(downloadId, url)
            .onFailure { eventsInternal.emit(DetailsEvent.TrackerInvalid) }
    }

    fun removeTracker(url: String) = launchCatching {
        control.removeTorrentTracker(downloadId, url)
            .onFailure { eventsInternal.emit(DetailsEvent.TrackerInvalid) }
    }

    fun setSeedEnabled(enabled: Boolean) = launchCatching {
        control.setSeedEnabled(downloadId, enabled)
    }

    fun setSeedLimits(ratio: Float, timeLimitMinutes: Long) = launchCatching {
        control.setSeedLimits(downloadId, ratio, timeLimitMinutes)
    }
}
