package com.vertex.dm.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.domain.usecase.QueueUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.storage.StorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Dashboard state: everything the home screen renders. */
enum class HomeFilter { ALL, ACTIVE, QUEUED, PAUSED, FAILED, COMPLETED, TORRENTS }

enum class HomeSort { DATE_DESC, NAME_ASC, SIZE_DESC, PROGRESS_DESC }

data class HomeStats(
    val totalDownloads: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val torrentCount: Int = 0,
    val totalBytesDownloaded: Long = 0L,
    val activeSpeedBps: Long = 0L,
)

data class HomeUiState(
    val loading: Boolean = true,
    val active: List<Download> = emptyList(),
    val queued: List<Download> = emptyList(),
    val paused: List<Download> = emptyList(),
    val waiting: List<Download> = emptyList(),
    val recentCompleted: List<Download> = emptyList(),
    val completed: List<Download> = emptyList(),
    val failed: List<Download> = emptyList(),
    val allDownloads: List<Download> = emptyList(),
    val totalSpeedBps: Long = 0,
    val aggregateSpeedSamples: List<Long> = List(60) { 0L },
    val networkStatus: NetworkStatus = NetworkStatus.OFFLINE,
    val freeBytes: Long = -1,
    val anyActive: Boolean = false,
    val query: String = "",
    val filter: HomeFilter = HomeFilter.ALL,
    val sort: HomeSort = HomeSort.DATE_DESC,
    val selectedIds: Set<Long> = emptySet(),
    val stats: HomeStats = HomeStats(),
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
        HomeFilter.TORRENTS -> d.kind == DownloadKind.TORRENT
    }

    private fun sortList(list: List<Download>): List<Download> = when (sort) {
        HomeSort.DATE_DESC -> list.sortedByDescending { it.createdAt }
        HomeSort.NAME_ASC -> list.sortedBy { it.displayName.lowercase() }
        HomeSort.SIZE_DESC -> list.sortedByDescending { if (it.totalBytes > 0) it.totalBytes else it.downloadedBytes }
        HomeSort.PROGRESS_DESC -> list.sortedByDescending { it.fraction }
    }

    fun filtered(list: List<Download>, preserveQueueOrder: Boolean = false): List<Download> {
        val base = list.filter(::matches).filter(::allowed)
        return if (preserveQueueOrder) base else sortList(base)
    }

    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()

    val isEmpty: Boolean
        get() = !loading && allDownloads.none { matches(it) && allowed(it) }
}

sealed interface HomeEvent {
    data class ShowMessage(val messageRes: Int) : HomeEvent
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
    private val sort = MutableStateFlow(HomeSort.DATE_DESC)
    private val selectedIds = MutableStateFlow<Set<Long>>(emptySet())

    private val downloadsFlow = observeDownloads()

    private val uiControls = combine(searchQuery, filter, sort, selectedIds) { q, f, s, sel ->
        HomeControls(q, f, s, sel)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        downloadsFlow,
        networkMonitor.status,
        freeBytes,
        uiControls,
    ) { downloads, network, free, controls ->
        val active = downloads.filter { it.isActive }
        val queued = queue.orderedQueue(downloads.filter { it.status == DownloadStatus.QUEUED })
        val paused = downloads.filter { it.status == DownloadStatus.PAUSED }
        val waiting = downloads.filter { it.status.isWaiting }
        val completed = downloads.filter { it.isCompleted }
        val failed = downloads.filter { it.isFailed }
        val validIds = downloads.mapTo(HashSet()) { it.id }
        val totalSpeed = active.sumOf { it.speedBps }

        HomeUiState(
            loading = false,
            active = active,
            queued = queued,
            paused = paused,
            waiting = waiting,
            recentCompleted = completed.take(6),
            completed = completed,
            failed = failed,
            allDownloads = downloads,
            totalSpeedBps = totalSpeed,
            aggregateSpeedSamples = aggregateSparkline(active),
            networkStatus = network,
            freeBytes = free,
            anyActive = active.isNotEmpty(),
            query = controls.query,
            filter = controls.filter,
            sort = controls.sort,
            selectedIds = controls.selectedIds.intersect(validIds),
            stats = HomeStats(
                totalDownloads = downloads.size,
                completedCount = completed.size,
                failedCount = failed.size,
                torrentCount = downloads.count { it.kind == DownloadKind.TORRENT },
                totalBytesDownloaded = downloads.sumOf { it.downloadedBytes.coerceAtLeast(0L) },
                activeSpeedBps = totalSpeed,
            ),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setQuery(value: String) {
        searchQuery.value = value
    }

    fun setFilter(value: HomeFilter) {
        filter.value = value
    }

    fun setSort(value: HomeSort) {
        sort.value = value
    }

    fun toggleSelection(id: Long) {
        selectedIds.update { current -> if (id in current) current - id else current + id }
    }

    fun clearSelection() {
        selectedIds.value = emptySet()
    }

    fun pauseSelected() = viewModelScope.launch {
        val ids = selectedIds.value
        ids.forEach { control.pause(it) }
        clearSelection()
    }

    fun resumeSelected() = viewModelScope.launch {
        val ids = selectedIds.value
        ids.forEach { control.resume(it) }
        clearSelection()
    }

    fun cancelSelected() = viewModelScope.launch {
        val ids = selectedIds.value
        ids.forEach { control.cancel(it) }
        clearSelection()
    }

    fun deleteSelected() = viewModelScope.launch {
        val ids = selectedIds.value
        ids.forEach { control.delete(it, deleteFile = false) }
        clearSelection()
    }

    fun exportLinksText(): String {
        val state = uiState.value
        val targets = if (state.selectedIds.isNotEmpty()) {
            state.allDownloads.filter { it.id in state.selectedIds }
        } else {
            state.filtered(state.allDownloads)
        }
        return targets.joinToString("\n") { it.url }
    }

    fun notifyMessage(messageRes: Int) = viewModelScope.launch {
        eventsInternal.emit(HomeEvent.ShowMessage(messageRes))
    }

    init {
        viewModelScope.launch {
            while (true) {
                freeBytes.value = storageManager.freeBytesAtPrivateDir()
                kotlinx.coroutines.delay(5_000)
            }
        }
    }

    fun pause(id: Long) = viewModelScope.launch { control.pause(id) }
    fun resume(id: Long) = viewModelScope.launch { control.resume(id) }
    fun cancel(id: Long) = viewModelScope.launch { control.cancel(id) }
    fun restart(id: Long) = viewModelScope.launch { control.restart(id) }
    fun retry(id: Long) = viewModelScope.launch { control.retry(id) }
    fun forceStart(id: Long) = viewModelScope.launch { control.forceStart(id) }
    fun retryAllFailed() = viewModelScope.launch { control.retryAllFailed() }
    fun pauseAll() = viewModelScope.launch { control.pauseAll() }
    fun resumeAll() = viewModelScope.launch { control.resumeAll() }
    fun moveUp(id: Long) = viewModelScope.launch { queue.moveUp(id) }
    fun moveDown(id: Long) = viewModelScope.launch { queue.moveDown(id) }
    fun cyclePriority(id: Long, current: DownloadPriority) = viewModelScope.launch {
        val next = when (current) {
            DownloadPriority.LOW -> DownloadPriority.NORMAL
            DownloadPriority.NORMAL -> DownloadPriority.HIGH
            DownloadPriority.HIGH -> DownloadPriority.LOW
        }
        queue.setPriority(id, next)
    }

    private data class HomeControls(
        val query: String,
        val filter: HomeFilter,
        val sort: HomeSort,
        val selectedIds: Set<Long>,
    )

    companion object {
        /**
         * Sums per-tick speed samples across all active downloads (right-aligned
         * to the latest tick) instead of concatenating individual series.
         */
        internal fun aggregateSparkline(active: List<Download>, window: Int = 60): List<Long> {
            if (active.isEmpty()) return List(window) { 0L }
            val result = LongArray(window)
            active.forEach { dl ->
                val samples = dl.speedSamples.takeLast(window)
                val offset = window - samples.size
                for (i in samples.indices) {
                    result[offset + i] += samples[i].coerceAtLeast(0L)
                }
            }
            return result.toList()
        }
    }
}
