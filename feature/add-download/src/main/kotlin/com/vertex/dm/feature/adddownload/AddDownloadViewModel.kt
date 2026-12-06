package com.vertex.dm.feature.adddownload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.DownloadControlUseCase
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.model.LinkInfo
import com.vertex.dm.core.torrent.validation.TorrentValidation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Metadata preview shown before confirming the download. */
data class LinkPreview(
    val fileName: String?,
    val totalBytes: Long,
    val mimeType: String?,
    val category: DownloadCategory,
    val supportsRange: Boolean,
    val eTag: String?,
    val finalUrl: String,
)

data class AddDownloadUiState(
    val url: String = "",
    val bulkMode: Boolean = false,
    val bulkText: String = "",
    val bulkValid: List<String> = emptyList(),
    val bulkInvalid: List<String> = emptyList(),
    val probing: Boolean = false,
    val preview: LinkPreview? = null,
    val customFileName: String = "",
    val connections: Int = 4,
    val speedLimitKbps: Int = 0,
    val category: DownloadCategory? = null,
    val requiresCharging: Boolean = false,
    val requiresUnmeteredNetwork: Boolean = false,
    val userAgent: String = "",
    val referrer: String = "",
    val headersText: String = "",
    val saveLocationTreeUri: String? = null,
    val defaultSaveLocationUri: String? = null,
    val checksumAlgorithm: String = "",
    val expectedChecksum: String = "",
    val adding: Boolean = false,
    val showAdvanced: Boolean = false,
    /** Start the download immediately instead of adding it paused. */
    val startImmediately: Boolean = true,
    /** Global file-exists policy snapshot; drives the ASK dialog. */
    val globalConflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    /** One-time per-download answer from the conflict dialog. */
    val conflictChoice: ConflictPolicy? = null,
    val clipboardSuggestionEnabled: Boolean = true,
    /** Local .torrent just imported; its files can be picked before starting. */
    val importedTorrentId: Long? = null,
    val importedTorrentFiles: List<com.vertex.dm.core.torrent.model.TorrentFileDescriptor> = emptyList(),
    val importedFileSelections: Map<Int, com.vertex.dm.core.torrent.model.TorrentFilePriority> = emptyMap(),
) {
    val isUrlValid: Boolean get() = UrlValidator.isValid(url)
    val canAddSingle: Boolean get() = isUrlValid && !adding
    val canAddBulk: Boolean get() = bulkValid.isNotEmpty() && !adding
}

sealed interface AddDownloadEvent {
    data class DownloadAdded(val count: Int) : AddDownloadEvent
    data class Error(val messageRes: Int) : AddDownloadEvent
    data class ConfirmConflict(val fileName: String) : AddDownloadEvent
}

@HiltViewModel
class AddDownloadViewModel @Inject constructor(
    private val addDownload: AddDownloadUseCase,
    private val importLinks: ImportLinksUseCase,
    private val addTorrent: AddTorrentFoundationUseCase,
    private val downloadRepository: DownloadRepository,
    private val control: DownloadControlUseCase,
    private val linkProber: LinkProber,
    private val settings: SettingsRepository,
    private val safHelper: com.vertex.dm.core.storage.SafHelper,
) : ViewModel() {

    private val stateInternal = MutableStateFlow(AddDownloadUiState())
    val uiState: StateFlow<AddDownloadUiState> = stateInternal.asStateFlow()

    private val eventsInternal = MutableSharedFlow<AddDownloadEvent>()
    val events: SharedFlow<AddDownloadEvent> = eventsInternal.asSharedFlow()

    /** Pending auto-probe after a URL edit; cancelled by the next edit or by an explicit probe. */
    private var pendingProbeJob: Job? = null

    companion object {
        /** Quiet period after the last URL keystroke before auto-probing. */
        private const val PROBE_DEBOUNCE_MS = 600L
    }

    /** Runs an add action, surfacing unexpected failures as an error event instead of killing the coroutine. */
    private fun launchCatching(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            eventsInternal.emit(AddDownloadEvent.Error(R.string.add_failed))
        }
    }

    /** Persists the picked SAF tree permission and remembers the folder. */
    fun onFolderPicked(uri: android.net.Uri) {
        safHelper.persistTreePermission(uri)
        stateInternal.update { it.copy(saveLocationTreeUri = uri.toString()) }
    }

    /** Imports a local .torrent file and queues it without starting it. */
    fun onTorrentImported(uri: android.net.Uri) {
        launchCatching {
            val data = readCappedBytes(uri)
            if (data == null) {
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
                return@launchCatching
            }

            when (val result = addTorrent.importTorrent(
                data = data,
                sourceUri = uri.toString(),
                saveLocationTreeUri = stateInternal.value.saveLocationTreeUri,
            )) {
                is AddTorrentFoundationUseCase.Result.LocalSuccess -> {
                    // Import never starts network activity implicitly. Keep
                    // the screen open so the user can pick files first.
                    stateInternal.update {
                        it.copy(
                            importedTorrentId = result.downloadId,
                            importedTorrentFiles = result.metadata.files,
                            importedFileSelections = emptyMap(),
                        )
                    }
                }
                is AddTorrentFoundationUseCase.Result.Duplicate ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_duplicate))
                is AddTorrentFoundationUseCase.Result.Invalid ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
                is AddTorrentFoundationUseCase.Result.MagnetSuccess ->
                    eventsInternal.emit(AddDownloadEvent.DownloadAdded(1))
            }
        }
    }

    fun setImportedFileWanted(index: Int, wanted: Boolean) {
        val id = stateInternal.value.importedTorrentId ?: return
        val updated = stateInternal.value.importedFileSelections.toMutableMap()
        if (wanted) {
            if (updated[index] == com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP) {
                updated[index] = com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL
            }
        } else {
            updated[index] = com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP
        }
        applyImportedSelections(id, updated)
    }

    fun setImportedFilePriority(
        index: Int,
        priority: com.vertex.dm.core.torrent.model.TorrentFilePriority,
    ) {
        val id = stateInternal.value.importedTorrentId ?: return
        val updated = stateInternal.value.importedFileSelections.toMutableMap()
        updated[index] = priority
        applyImportedSelections(id, updated)
    }

    private fun applyImportedSelections(
        id: Long,
        updated: Map<Int, com.vertex.dm.core.torrent.model.TorrentFilePriority>,
    ) {
        stateInternal.update { it.copy(importedFileSelections = updated) }
        launchCatching {
            control.setTorrentFileSelection(
                id,
                updated.map { (index, priority) ->
                    com.vertex.dm.core.torrent.model.TorrentFileSelection(index, priority)
                },
            )
        }
    }

    /** Reads an imported .txt file and feeds the bulk parser. */
    fun onTxtImported(uri: android.net.Uri) {
        launchCatching {
            val text = readCappedBytes(uri)?.toString(Charsets.UTF_8)
            if (text != null) onPasteFromClipboard(text)
        }
    }

    /**
     * Reads a user-picked file off the Main thread, rejecting anything over
     * 16 MiB. Size-first where the provider reports one, then a capped
     * streaming read, so an oversized file is never fully materialised.
     */
    private suspend fun readCappedBytes(uri: android.net.Uri): ByteArray? =
        withContext(Dispatchers.IO) {
            val resolver = safHelper.contentResolver() ?: return@withContext null
            val reportedSize = runCatching {
                resolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull()
            if (reportedSize != null &&
                reportedSize > TorrentValidation.MAX_TORRENT_FILE_BYTES
            ) return@withContext null
            runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > TorrentValidation.MAX_TORRENT_FILE_BYTES) {
                            throw IllegalArgumentException(
                                "Import exceeds the 16 MiB safety limit",
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }.getOrNull()
        }

    init {
        launchCatching {
            val prefs = settings.current()
            stateInternal.update {
                it.copy(
                    connections = prefs.defaultConnections,
                    saveLocationTreeUri = prefs.defaultSaveLocationUri,
                    defaultSaveLocationUri = prefs.defaultSaveLocationUri,
                    userAgent = prefs.userAgent,
                    globalConflictPolicy = prefs.filenameConflictPolicy,
                    clipboardSuggestionEnabled = prefs.clipboardSuggestionEnabled,
                )
            }
        }
    }

    fun onUrlChange(url: String) {
        stateInternal.update { it.copy(url = url, preview = null) }
        pendingProbeJob?.cancel()
        // A typed or pasted link probes itself after a short quiet period,
        // so the size preview appears without hunting for the fetch button.
        val normalized = UrlValidator.normalize(url) ?: return
        if (normalized.startsWith("magnet:", ignoreCase = true)) return
        pendingProbeJob = viewModelScope.launch {
            delay(PROBE_DEBOUNCE_MS)
            probeLink()
        }
    }

    fun onBulkModeChange(enabled: Boolean) {
        stateInternal.update { it.copy(bulkMode = enabled) }
    }

    fun onBulkTextChange(text: String) {
        val result = importLinks(text)
        stateInternal.update {
            it.copy(bulkText = text, bulkValid = result.validUrls, bulkInvalid = result.invalidLines)
        }
    }

    fun onPasteFromClipboard(text: String) {
        if (stateInternal.value.bulkMode) {
            onBulkTextChange(text)
        } else {
            val extracted = UrlValidator.extractUrls(text).firstOrNull() ?: text
            onUrlChange(extracted)
        }
    }

    /** Fires a metadata probe for the preview card. */
    fun probeLink() {
        // An explicit probe supersedes any pending auto-probe: paste and the
        // fetch button already call this right after setting the URL.
        pendingProbeJob?.cancel()
        val url = UrlValidator.normalize(stateInternal.value.url) ?: return
        if (url.startsWith("magnet:", ignoreCase = true)) {
            stateInternal.update { it.copy(probing = false, preview = null) }
            return
        }
        stateInternal.update { it.copy(probing = true, preview = null) }
        launchCatching {
            linkProber.probe(
                url,
                stateInternal.value.userAgent.ifBlank { null },
                // The preview must send what the chunks will send: without
                // the download's own headers a cookie-gated host 403s here
                // and no size ever appears.
                headers = parseHeaders(stateInternal.value.headersText),
                referrer = stateInternal.value.referrer.ifBlank { null },
            )
                .onSuccess { info -> stateInternal.update { it.copy(probing = false, preview = info.toPreview()) } }
                .onFailure {
                    stateInternal.update { it.copy(probing = false) }
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_probe_failed))
                }
        }
    }

    fun onCustomFileNameChange(name: String) {
        stateInternal.update { it.copy(customFileName = name) }
    }

    fun onConnectionsChange(count: Int) {
        stateInternal.update { it.copy(connections = count.coerceIn(1, 16)) }
    }

    fun onSpeedLimitChange(kbps: Int) {
        stateInternal.update { it.copy(speedLimitKbps = kbps.coerceAtLeast(0)) }
    }

    fun onCategoryChange(category: DownloadCategory?) {
        stateInternal.update { it.copy(category = category) }
    }

    fun onRequiresChargingChange(enabled: Boolean) {
        stateInternal.update { it.copy(requiresCharging = enabled) }
    }

    fun onRequiresUnmeteredChange(enabled: Boolean) {
        stateInternal.update { it.copy(requiresUnmeteredNetwork = enabled) }
    }

    fun onUserAgentChange(value: String) {
        stateInternal.update { it.copy(userAgent = value) }
    }

    fun onReferrerChange(value: String) {
        stateInternal.update { it.copy(referrer = value) }
    }

    fun onHeadersChange(value: String) {
        stateInternal.update { it.copy(headersText = value) }
    }

    fun onSaveLocationChange(treeUri: String?) {
        stateInternal.update { it.copy(saveLocationTreeUri = treeUri) }
    }

    fun onChecksumAlgorithmChange(value: String) {
        stateInternal.update { it.copy(checksumAlgorithm = value) }
    }

    fun onExpectedChecksumChange(value: String) {
        stateInternal.update { it.copy(expectedChecksum = value) }
    }

    fun onShowAdvancedChange(show: Boolean) {
        stateInternal.update { it.copy(showAdvanced = show) }
    }

    fun onStartImmediatelyChange(enabled: Boolean) {
        stateInternal.update { it.copy(startImmediately = enabled) }
    }

    fun submit() {
        val state = stateInternal.value
        if (state.bulkMode) {
            submitBulk(state)
        } else {
            submitSingle(state)
        }
    }

    private fun submitSingle(state: AddDownloadUiState) {
        val url = UrlValidator.normalize(state.url) ?: return
        stateInternal.update { it.copy(adding = true) }
        launchCatching {
            if (url.startsWith("magnet:", ignoreCase = true)) {
                submitMagnet(url, state)
                return@launchCatching
            }
            val request = buildRequest(
                url = url,
                fileName = state.customFileName.ifBlank {
                    state.preview?.fileName ?: UrlValidator.lastPathSegment(url)
                },
                state = stateInternal.value,
            )
            when (val result = addDownload(request)) {
                is AddDownloadUseCase.Result.Success ->
                    eventsInternal.emit(AddDownloadEvent.DownloadAdded(1))

                AddDownloadUseCase.Result.DuplicateActive ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_duplicate))

                is AddDownloadUseCase.Result.InvalidUrl ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_invalid_url))

                is AddDownloadUseCase.Result.ProbeFailed ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_failed))

                is AddDownloadUseCase.Result.FileExists -> {
                    // ASK policy: pause submission and let the user decide.
                    stateInternal.update { it.copy(adding = false) }
                    eventsInternal.emit(AddDownloadEvent.ConfirmConflict(result.fileName))
                    return@launchCatching
                }
            }
            stateInternal.update { it.copy(adding = false, conflictChoice = null) }
        }
    }

    /** Single-add magnet path, via the typed magnet entry point. */
    private suspend fun submitMagnet(url: String, state: AddDownloadUiState) {
        when (val result = addTorrent.importMagnet(
            magnetUri = url,
            saveLocationTreeUri = state.saveLocationTreeUri,
        )) {
            is AddTorrentFoundationUseCase.Result.MagnetSuccess -> {
                if (state.startImmediately) control.resume(result.downloadId)
                eventsInternal.emit(AddDownloadEvent.DownloadAdded(1))
            }
            is AddTorrentFoundationUseCase.Result.Duplicate ->
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_duplicate))
            is AddTorrentFoundationUseCase.Result.Invalid ->
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_invalid_url))
            is AddTorrentFoundationUseCase.Result.LocalSuccess ->
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_failed))
        }
        stateInternal.update { it.copy(adding = false, conflictChoice = null) }
    }

    /** User answered the file-exists dialog → store the choice and re-submit. */
    fun onConflictResolved(policy: ConflictPolicy) {
        stateInternal.update { it.copy(conflictChoice = policy) }
        submit()
    }

    fun onConflictDismissed() {
        stateInternal.update { it.copy(conflictChoice = null, adding = false) }
    }

    private fun submitBulk(state: AddDownloadUiState) {
        stateInternal.update { it.copy(adding = true) }
        launchCatching {
            var added = 0
            state.bulkValid.forEach { url ->
                // Bulk mode never raises per-file dialogs: conflicts resolve
                // as "keep both" (auto-rename) so every URL is enqueued.
                val request = buildRequest(url = url, fileName = null, state = state)
                    .copy(conflictPolicy = state.conflictChoice ?: ConflictPolicy.AUTO_RENAME)
                if (addDownload(request) is AddDownloadUseCase.Result.Success) added++
            }
            eventsInternal.emit(AddDownloadEvent.DownloadAdded(added))
            stateInternal.update { it.copy(adding = false, conflictChoice = null) }
        }
    }

    private fun buildRequest(
        url: String,
        fileName: String?,
        state: AddDownloadUiState,
    ): AddDownloadRequest = AddDownloadRequest(
        url = url,
        fileName = fileName,
        category = state.category ?: state.preview?.category,
        saveLocationTreeUri = state.saveLocationTreeUri,
        connections = state.connections,
        speedLimitBps = state.speedLimitKbps * 1024L,
        userAgent = state.userAgent.ifBlank { null },
        referrer = state.referrer.ifBlank { null },
        headers = parseHeaders(state.headersText),
        requiresCharging = state.requiresCharging,
        requiresUnmeteredNetwork = state.requiresUnmeteredNetwork,
        checksumAlgorithm = state.checksumAlgorithm.ifBlank { null },
        expectedChecksum = state.expectedChecksum.ifBlank { null },
        conflictPolicy = state.conflictChoice,
        autoStart = state.startImmediately,
    )

    private fun parseHeaders(text: String): Map<String, String> =
        text.lines()
            .mapNotNull { line ->
                val idx = line.indexOf(':')
                if (idx <= 0 || idx == line.length - 1) return@mapNotNull null
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
            .filter { it.first.isNotBlank() && it.second.isNotBlank() }
            .toMap()

    private fun LinkInfo.toPreview(): LinkPreview = LinkPreview(
        fileName = fileName,
        totalBytes = totalBytes,
        mimeType = mimeType,
        category = com.vertex.dm.core.storage.MimeTypeMapper.resolveCategory(fileName, mimeType),
        supportsRange = supportsRange,
        eTag = eTag,
        finalUrl = finalUrl,
    )
}
