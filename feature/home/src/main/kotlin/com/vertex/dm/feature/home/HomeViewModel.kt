package com.vertex.dm.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.QueueUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.storage.StorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/** Dashboard state: everything the home screen renders. */
enum class HomeFilter { ALL, ACTIVE, QUEUED, PAUSED, FAILED, COMPLETED }

data class HomeUiState(
    val loading: Boolean = true,
    val active: List<Download> = emptyList(),
    val queued: List<Download> = emptyList(),
    val paused: List<Download> = emptyList(),
    val waiting: List<Download> = emptyList(),
    val recentCompleted: List<Download> = emptyList(),
    val completed: List<Download> = emptyList(),
    val failed: List<Download> = emptyList(),
    val totalSpeedBps: Long = 0,
    val networkStatus: NetworkStatus = NetworkStatus.OFFLINE,
    val freeBytes: Long = -1,
    val anyActive: Boolean = false,
    val query: String = "",
    val filter: HomeFilter = HomeFilter.ALL,
) {
    private fun matches(d: Download): Boolean = query.isBlank() ||
        d.displayName.contains(query, ignoreCase = true) || d.url.contains(query, ignoreCase = true)

    private fun allowed(d: Download): Boolean = when (filter) {
        HomeFilter.ALL -> true
        HomeFilter.ACTIVE -> d.isActive || d.status.isWaiting
        HomeFilter.QUEUED -> d.status == DownloadStatus.QUEUED
        HomeFilter.PAUSED -> d.status == DownloadStatus.PAUSED
        HomeFilter.FAILED -> d.isFailed
        HomeFilter.COMPLETED -> d.isCompleted
    }

    fun filtered(list: List<Download>): List<Download> = list.filter(::matches).filter(::allowed)

    val isEmpty: Boolean
        get() = !loading && (listOf(active, queued, paused, waiting, recentCompleted, failed)
            .flatten().any(::matches) || completed.any(::matches))
}

sealed interface HomeEvent {
    data class ShowMessage(val messageRes: Int) : HomeEvent
    data class CopyToClipboard(val text: String) : HomeEvent
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    observeDownloads: ObserveDownloadsUseCase,
    private val control: DownloadControlUseCase,
    private val queue: QueueUseCase,
    networkMonitor: NetworkMonitor,
    private val storageManager: StorageManager,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val eventsInternal = MutableSharedFlow<HomeEvent>()
    val events: SharedFlow<HomeEvent> = eventsInternal.asSharedFlow()

    private val freeBytes = MutableStateFlow(-1L)

    private val searchQuery = MutableStateFlow("")
    private val filter = MutableStateFlow(HomeFilter.ALL)

    private val downloadsFlow = observeDownloads()

    val uiState: StateFlow<HomeUiState> = combine(
        downloadsFlow,
        networkMonitor.status,
        freeBytes,
        searchQuery,
        filter,
    ) { downloads, network, free, query, selectedFilter ->
        val active = downloads.filter { it.isActive }
        val queued = queue.orderedQueue(downloads.filter { it.status == DownloadStatus.QUEUED })
        val paused = downloads.filter { it.status == DownloadStatus.PAUSED }
        val waiting = downloads.filter { it.status.isWaiting }
        HomeUiState(
            loading = false,
            active = active,
            queued = queued,
            paused = paused,
            waiting = waiting,
            recentCompleted = downloads.filter { it.isCompleted }.take(6),
            completed = downloads.filter { it.isCompleted },
            failed = downloads.filter { it.isFailed },
            totalSpeedBps = active.sumOf { it.speedBps },
            networkStatus = network,
            freeBytes = free,
            anyActive = active.isNotEmpty(),
            query = query,
            filter = selectedFilter,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setQuery(value: String) = viewModelScope.launch {
        // Keep search input lightweight; the source flow remains the single source of truth.
        searchQuery.value = value
    }

    fun setFilter(value: HomeFilter) = viewModelScope.launch { filter.value = value }

    init {
        // Keep free-space roughly fresh (cheap stat call).
        viewModelScope.launch {
            while (true) {
                try {
                    freeBytes.value = storageManager.freeBytesAtPrivateDir()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    eventsInternal.emit(
                        HomeEvent.ShowMessage(
                            com.vertex.dm.core.common.R.string.error_unknown,
                        ),
                    )
                }
                kotlinx.coroutines.delay(5_000)
            }
        }
    }

    /** Runs a control action, surfacing failures as a message instead of killing the coroutine. */
    private fun launchCatching(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            eventsInternal.emit(
                HomeEvent.ShowMessage(com.vertex.dm.core.common.R.string.error_unknown),
            )
        }
    }

    fun pause(id: Long) = launchCatching { control.pause(id) }
    fun resume(id: Long) = launchCatching { control.resume(id) }
    fun cancel(id: Long) = launchCatching { control.cancel(id) }
    fun restart(id: Long) = launchCatching { control.restart(id) }
    fun retry(id: Long) = launchCatching { control.retry(id) }
    fun retryAllFailed() = launchCatching { control.retryAllFailed() }
    fun pauseAll() = launchCatching { control.pauseAll() }
    fun resumeAll() = launchCatching { control.resumeAll() }
    fun moveUp(id: Long) = launchCatching { queue.moveUp(id) }
    fun moveDown(id: Long) = launchCatching { queue.moveDown(id) }
    fun copyLink(url: String) = launchCatching {
        eventsInternal.emit(HomeEvent.CopyToClipboard(url))
    }
    fun cyclePriority(id: Long, current: DownloadPriority) = launchCatching {
        val next = when (current) {
            DownloadPriority.LOW -> DownloadPriority.NORMAL
            DownloadPriority.NORMAL -> DownloadPriority.HIGH
            DownloadPriority.HIGH -> DownloadPriority.LOW
        }
        queue.setPriority(id, next)
    }
}
