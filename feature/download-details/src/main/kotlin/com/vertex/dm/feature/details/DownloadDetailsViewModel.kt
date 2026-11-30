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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    data class ChecksumVerified(val match: Boolean) : DetailsEvent
    data class OpenFailed(val messageRes: Int) : DetailsEvent
}

@HiltViewModel
class DownloadDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    observeDownloads: ObserveDownloadsUseCase,
    private val control: DownloadControlUseCase,
    private val remove: RemoveDownloadUseCase,
    private val verify: VerifyChecksumUseCase,
    private val repository: DownloadRepository,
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

    fun pause() = viewModelScope.launch { control.pause(downloadId) }
    fun resume() = viewModelScope.launch { control.resume(downloadId) }
    fun cancel() = viewModelScope.launch { control.cancel(downloadId) }
    fun restart() = viewModelScope.launch { control.restart(downloadId) }
    fun retry() = viewModelScope.launch { control.retry(downloadId) }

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

    /** Manual checksum verification for completed files. */
    fun verifyChecksum(algorithm: String, expected: String) = viewModelScope.launch {
        val result = verify(downloadId, algorithm, expected)
        eventsInternal.emit(
            DetailsEvent.ChecksumVerified(
                match = result is VerifyChecksumUseCase.Result.Match,
            ),
        )
    }
}
