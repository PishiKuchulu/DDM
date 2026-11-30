package com.vertex.dm.feature.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.StorageSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class FilesFilter(val id: String) {
    ALL("all"),
    VIDEO("video"),
    MUSIC("music"),
    IMAGE("image"),
    DOCUMENT("document"),
    ARCHIVE("archive"),
    APK("apk"),
    OTHER("other"),
    INCOMPLETE("incomplete"),
}

enum class FilesSort(val id: String) { NAME("name"), DATE("date"), SIZE("size"), TYPE("type") }

enum class ViewMode { LIST, GRID }

data class FilesUiState(
    val loading: Boolean = true,
    val filter: FilesFilter = FilesFilter.ALL,
    val search: String = "",
    val sort: FilesSort = FilesSort.DATE,
    val sortDescending: Boolean = true,
    val viewMode: ViewMode = ViewMode.LIST,
    val files: List<CompletedFile> = emptyList(),
    val incompleteCount: Int = 0,
    val storageSummary: StorageSummary = StorageSummary(0, 0),
    val selection: Set<Long> = emptySet(),
    val freeBytes: Long = -1,
) {
    val isSelecting: Boolean get() = selection.isNotEmpty()
    val isEmpty: Boolean get() = !loading && files.isEmpty()
}

sealed interface FilesEvent {
    data class Deleted(val count: Int) : FilesEvent
    data object ShareRequested : FilesEvent
    data class ShareFile(val file: CompletedFile) : FilesEvent
}

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    observeDownloads: ObserveDownloadsUseCase,
    private val storageManager: com.vertex.dm.core.storage.StorageManager,
) : ViewModel() {

    private val filter = MutableStateFlow(FilesFilter.ALL)
    private val search = MutableStateFlow("")
    private val sort = MutableStateFlow(FilesSort.DATE)
    private val sortDescending = MutableStateFlow(true)
    private val viewMode = MutableStateFlow(ViewMode.LIST)
    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val freeBytes = MutableStateFlow(-1L)

    private val eventsInternal = MutableSharedFlow<FilesEvent>()
    val events: SharedFlow<FilesEvent> = eventsInternal.asSharedFlow()

    private fun categoryFor(filter: FilesFilter): DownloadCategory? = when (filter) {
        FilesFilter.VIDEO -> DownloadCategory.VIDEO
        FilesFilter.MUSIC -> DownloadCategory.MUSIC
        FilesFilter.IMAGE -> DownloadCategory.IMAGE
        FilesFilter.DOCUMENT -> DownloadCategory.DOCUMENT
        FilesFilter.ARCHIVE -> DownloadCategory.ARCHIVE
        FilesFilter.APK -> DownloadCategory.APK
        FilesFilter.OTHER -> DownloadCategory.OTHER
        else -> null
    }

    val uiState: StateFlow<FilesUiState> = combine(
        combine(filter, search, sort, sortDescending) { f, s, so, sd -> Triple(f, s, so) to sd },
        combine(fileRepository.observeFiles(), viewMode, selection) { files, vm, sel ->
            Triple(files, vm, sel)
        },
        fileRepository.observeStorageSummary(),
        combine(observeDownloads(), freeBytes) { downloads, free ->
            downloads.count { !it.isCompleted } to free
        },
    ) { (sortTriple, descending), (files, mode, sel), summary, (incomplete, free) ->
        val (f, query, sortKey) = sortTriple
        val filtered = when (f) {
            FilesFilter.INCOMPLETE -> emptyList() // handled via incompleteCount + downloads tab
            else -> categoryFor(f)?.let { cat -> files.filter { it.category == cat } } ?: files
        }.filter {
            query.isBlank() || it.fileName.contains(query, ignoreCase = true)
        }.let { list ->
            when (sortKey) {
                FilesSort.NAME -> list.sortedBy { it.fileName.lowercase() }
                FilesSort.DATE -> list.sortedBy { it.completedAt }
                FilesSort.SIZE -> list.sortedBy { it.fileSize }
                FilesSort.TYPE -> list.sortedBy { it.category.name }
            }
        }.let { if (descending) it.asReversed() else it }

        FilesUiState(
            loading = false,
            filter = f,
            search = query,
            sort = sortKey,
            sortDescending = descending,
            viewMode = mode,
            files = filtered,
            incompleteCount = incomplete,
            storageSummary = summary,
            selection = sel,
            freeBytes = free,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilesUiState())

    init {
        viewModelScope.launch {
            while (true) {
                freeBytes.value = storageManager.freeBytesAtPrivateDir()
                kotlinx.coroutines.delay(5_000)
            }
        }
    }

    fun setFilter(value: FilesFilter) {
        filter.value = value
        clearSelection()
    }

    fun setSearch(value: String) {
        search.value = value
    }

    fun setSort(value: FilesSort) {
        sort.value = value
    }

    fun toggleSortDirection() {
        sortDescending.value = !sortDescending.value
    }

    fun toggleViewMode() {
        viewMode.value =
            if (viewMode.value == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
    }

    fun toggleSelection(id: Long) {
        selection.value =
            if (id in selection.value) selection.value - id else selection.value + id
    }

    fun selectAll() {
        selection.value = uiState.value.files.map { it.downloadId }.toSet()
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun deleteSelected() {
        viewModelScope.launch {
            val targets = uiState.value.files.filter { it.downloadId in selection.value }
            var deleted = 0
            targets.forEach { if (fileRepository.deleteFile(it)) deleted++ }
            selection.value = emptySet()
            eventsInternal.emit(FilesEvent.Deleted(deleted))
        }
    }

    fun share(file: CompletedFile) {
        viewModelScope.launch { eventsInternal.emit(FilesEvent.ShareFile(file)) }
    }

    fun markOpened(file: CompletedFile) {
        viewModelScope.launch { fileRepository.markOpened(file.downloadId) }
    }

    fun toggleFavorite(file: CompletedFile) {
        viewModelScope.launch { fileRepository.setFavorite(file.downloadId, !file.favorite) }
    }
}
