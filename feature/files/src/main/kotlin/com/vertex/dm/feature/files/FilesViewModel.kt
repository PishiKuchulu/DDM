package com.vertex.dm.feature.files

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.data.domain.usecase.ObserveDownloadsUseCase
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.data.repository.FileRepository
import com.vertex.dm.core.data.repository.StorageSummary
import com.vertex.dm.core.storage.ArchiveExtractor
import com.vertex.dm.core.storage.StorageManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class FilesFilter(val id: String) {
    ALL("all"),
    FAVORITES("favorites"),
    VIDEO("video"),
    MUSIC("music"),
    IMAGE("image"),
    DOCUMENT("document"),
    ARCHIVE("archive"),
    APK("apk"),
    OTHER("other"),
    INCOMPLETE("incomplete"),
    TRASH("trash"),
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
    val incompleteDownloads: List<Download> = emptyList(),
    val trashedCount: Int = 0,
    val incompleteCount: Int = 0,
    val storageSummary: StorageSummary = StorageSummary(0, 0),
    val selection: Set<Long> = emptySet(),
    val freeBytes: Long = -1,
) {
    val isSelecting: Boolean get() = selection.isNotEmpty()
    val isEmpty: Boolean
        get() = !loading && when (filter) {
            FilesFilter.INCOMPLETE -> incompleteDownloads.isEmpty()
            else -> files.isEmpty()
        }
}

sealed interface FilesEvent {
    data class Deleted(val count: Int) : FilesEvent
    data class Message(val messageRes: Int) : FilesEvent
    data class Extracted(val count: Int) : FilesEvent
    data class ShareFile(val file: CompletedFile) : FilesEvent
}

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val fileRepository: FileRepository,
    observeDownloads: ObserveDownloadsUseCase,
    private val storageManager: StorageManager,
    private val archiveExtractor: ArchiveExtractor,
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

    private val controlsFlow = combine(filter, search, sort, sortDescending, viewMode) { f, q, s, sd, vm ->
        Controls(f, q, s, sd, vm)
    }

    val uiState: StateFlow<FilesUiState> = combine(
        controlsFlow,
        fileRepository.observeFiles(),
        fileRepository.observeTrashedFiles(),
        fileRepository.observeStorageSummary(),
        combine(observeDownloads(), selection, freeBytes) { downloads, sel, free ->
            Triple(downloads.filter { !it.isCompleted }, sel, free)
        },
    ) { ctrl, files, trashed, summary, (incomplete, sel, free) ->
        val filteredFiles = when (ctrl.filter) {
            FilesFilter.INCOMPLETE -> emptyList()
            FilesFilter.TRASH -> trashed
            FilesFilter.FAVORITES -> files.filter { it.favorite }
            else -> categoryFor(ctrl.filter)?.let { cat -> files.filter { it.category == cat } } ?: files
        }.filter {
            ctrl.search.isBlank() || it.fileName.contains(ctrl.search, ignoreCase = true)
        }.let { list ->
            when (ctrl.sort) {
                FilesSort.NAME -> list.sortedBy { it.fileName.lowercase() }
                FilesSort.DATE -> list.sortedBy { it.completedAt }
                FilesSort.SIZE -> list.sortedBy { it.fileSize }
                FilesSort.TYPE -> list.sortedBy { it.category.name }
            }
        }.let { if (ctrl.sortDescending) it.asReversed() else it }

        val filteredIncomplete = incomplete.filter {
            ctrl.search.isBlank() || it.displayName.contains(ctrl.search, ignoreCase = true)
        }

        FilesUiState(
            loading = false,
            filter = ctrl.filter,
            search = ctrl.search,
            sort = ctrl.sort,
            sortDescending = ctrl.sortDescending,
            viewMode = ctrl.viewMode,
            files = filteredFiles,
            incompleteDownloads = filteredIncomplete,
            trashedCount = trashed.size,
            incompleteCount = incomplete.size,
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
        viewMode.value = if (viewMode.value == ViewMode.LIST) ViewMode.GRID else ViewMode.LIST
    }

    fun toggleSelection(id: Long) {
        selection.value = if (id in selection.value) selection.value - id else selection.value + id
    }

    fun selectAll() {
        selection.value = uiState.value.files.map { it.downloadId }.toSet()
    }

    fun clearSelection() {
        selection.value = emptySet()
    }

    fun deleteSelected(moveToTrash: Boolean) {
        viewModelScope.launch {
            val targets = uiState.value.files.filter { it.downloadId in selection.value }
            var count = 0
            targets.forEach { file ->
                val ok = if (moveToTrash && uiState.value.filter != FilesFilter.TRASH) {
                    fileRepository.moveToTrash(file)
                } else {
                    fileRepository.deleteFile(file)
                }
                if (ok) count++
            }
            selection.value = emptySet()
            eventsInternal.emit(FilesEvent.Deleted(count))
        }
    }

    fun moveToTrash(file: CompletedFile) = viewModelScope.launch {
        if (fileRepository.moveToTrash(file)) {
            eventsInternal.emit(FilesEvent.Message(R.string.files_moved_to_trash))
        }
    }

    fun restoreFromTrash(file: CompletedFile) = viewModelScope.launch {
        if (fileRepository.restoreFromTrash(file)) {
            eventsInternal.emit(FilesEvent.Message(R.string.files_restored))
        }
    }

    fun deletePermanently(file: CompletedFile) = viewModelScope.launch {
        if (fileRepository.deleteFile(file)) {
            eventsInternal.emit(FilesEvent.Deleted(1))
        }
    }

    fun emptyTrash() = viewModelScope.launch {
        val trashed = uiState.value.files
        var count = 0
        trashed.forEach { if (fileRepository.deleteFile(it)) count++ }
        eventsInternal.emit(FilesEvent.Deleted(count))
    }

    fun removeEntryOnly(file: CompletedFile) = viewModelScope.launch {
        fileRepository.removeEntryOnly(file.downloadId)
        eventsInternal.emit(FilesEvent.Message(R.string.files_entry_removed))
    }

    fun renameFile(file: CompletedFile, newName: String) = viewModelScope.launch {
        if (newName.isBlank()) return@launch
        val ok = withContext(Dispatchers.IO) { fileRepository.renameFile(file, newName.trim()) }
        eventsInternal.emit(
            FilesEvent.Message(if (ok) R.string.files_renamed else R.string.files_rename_failed),
        )
    }

    fun extractZip(file: CompletedFile) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching { archiveExtractor.extractZip(file.filePath, null, file.fileName) }
        }
        result.onSuccess {
            eventsInternal.emit(FilesEvent.Extracted(it.entries))
        }.onFailure {
            eventsInternal.emit(FilesEvent.Message(R.string.files_extract_failed))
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

    fun notifyCopied() = viewModelScope.launch {
        eventsInternal.emit(FilesEvent.Message(R.string.files_link_copied))
    }

    private data class Controls(
        val filter: FilesFilter,
        val search: String,
        val sort: FilesSort,
        val sortDescending: Boolean,
        val viewMode: ViewMode,
    )
}
