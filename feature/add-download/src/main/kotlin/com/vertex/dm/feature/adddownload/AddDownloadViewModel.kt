package com.vertex.dm.feature.adddownload

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadQueueDao
import com.vertex.dm.core.database.entity.DownloadQueueEntity
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.model.LinkInfo
import com.vertex.dm.core.storage.SafHelper
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.torrent.model.TorrentMetadata
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    val digestAlgorithm: String? = null,
    val digestValue: String? = null,
)

/** Parsed local `.torrent` awaiting pre-start file selection (TOR-03). */
data class PendingTorrentImport(
    val data: ByteArray,
    val sourceUri: String,
    val metadata: TorrentMetadata,
    val selectedIndices: Set<Int>,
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
    val connections: Int = 8,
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
    val queues: List<DownloadQueueEntity> = emptyList(),
    val selectedQueueId: Long = 1L,
    val globalConflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    val conflictChoice: ConflictPolicy? = null,
    val clipboardSuggestionEnabled: Boolean = true,
    val fat32Warning: Boolean = false,
    val torrentLegalAccepted: Boolean = false,
    val showTorrentLegalNotice: Boolean = false,
    val pendingTorrentImport: PendingTorrentImport? = null,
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
    private val linkProber: LinkProber,
    private val settings: SettingsRepository,
    private val safHelper: SafHelper,
    private val cookieStore: CookieStore,
    private val storageManager: StorageManager,
    private val queueDao: DownloadQueueDao,
) : ViewModel() {

    private val stateInternal = MutableStateFlow(AddDownloadUiState())
    val uiState: StateFlow<AddDownloadUiState> = stateInternal.asStateFlow()

    private val eventsInternal = MutableSharedFlow<AddDownloadEvent>()
    val events: SharedFlow<AddDownloadEvent> = eventsInternal.asSharedFlow()

    private var pendingStartNow = false
    private var pendingLegalAction: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            val prefs = settings.current()
            stateInternal.update {
                it.copy(
                    connections = prefs.defaultConnections.coerceIn(1, 32),
                    saveLocationTreeUri = prefs.defaultSaveLocationUri,
                    defaultSaveLocationUri = prefs.defaultSaveLocationUri,
                    userAgent = prefs.userAgent,
                    globalConflictPolicy = prefs.filenameConflictPolicy,
                    clipboardSuggestionEnabled = prefs.clipboardSuggestionEnabled,
                    torrentLegalAccepted = prefs.torrentLegalAccepted,
                )
            }
        }
        viewModelScope.launch {
            queueDao.observeAll().collect { queues ->
                stateInternal.update { it.copy(queues = queues) }
            }
        }
    }

    /** Persists the picked SAF tree permission and updates this download's target folder. */
    fun onFolderPicked(uri: Uri) {
        safHelper.persistTreePermission(uri)
        val uriString = uri.toString()
        stateInternal.update { state ->
            state.copy(
                saveLocationTreeUri = uriString,
                fat32Warning = storageManager.mayExceedFat32Limit(
                    state.preview?.totalBytes ?: -1L,
                    uriString,
                ),
            )
        }
    }

    fun onResetFolderToDefault() {
        stateInternal.update { state ->
            val fallback = state.defaultSaveLocationUri
            state.copy(
                saveLocationTreeUri = fallback,
                fat32Warning = storageManager.mayExceedFat32Limit(
                    state.preview?.totalBytes ?: -1L,
                    fallback,
                ),
            )
        }
    }

    fun onQueueSelected(queueId: Long) {
        stateInternal.update { it.copy(selectedQueueId = queueId) }
    }

    /** Reads a `.torrent` file and opens the pre-start file-selection dialog (TOR-03). */
    fun onTorrentImported(uri: Uri) {
        if (!stateInternal.value.torrentLegalAccepted) {
            pendingLegalAction = { loadTorrentPreview(uri) }
            stateInternal.update { it.copy(showTorrentLegalNotice = true) }
            return
        }
        loadTorrentPreview(uri)
    }

    private fun loadTorrentPreview(uri: Uri) {
        viewModelScope.launch {
            val data = runCatching {
                safHelper.contentResolver()?.openInputStream(uri)?.use {
                    readBoundedBytes(it, MAX_TORRENT_IMPORT_BYTES)
                }
            }.getOrNull()
            if (data == null) {
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
                return@launch
            }
            val metadata = addTorrent.parsePreview(data).getOrNull()
            if (metadata == null) {
                eventsInternal.emit(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
                return@launch
            }
            val allIndices = metadata.files.indices.toSet()
            stateInternal.update {
                it.copy(
                    pendingTorrentImport = PendingTorrentImport(
                        data = data,
                        sourceUri = uri.toString(),
                        metadata = metadata,
                        selectedIndices = allIndices,
                    ),
                )
            }
        }
    }

    fun toggleTorrentFileSelection(index: Int) {
        stateInternal.update { state ->
            val pending = state.pendingTorrentImport ?: return@update state
            val updated = if (index in pending.selectedIndices) {
                pending.selectedIndices - index
            } else {
                pending.selectedIndices + index
            }
            state.copy(pendingTorrentImport = pending.copy(selectedIndices = updated))
        }
    }

    fun selectAllTorrentFiles(selectAll: Boolean) {
        stateInternal.update { state ->
            val pending = state.pendingTorrentImport ?: return@update state
            val updated = if (selectAll) pending.metadata.files.indices.toSet() else emptySet()
            state.copy(pendingTorrentImport = pending.copy(selectedIndices = updated))
        }
    }

    fun dismissTorrentPreview() {
        stateInternal.update { it.copy(pendingTorrentImport = null) }
    }

    fun confirmTorrentImport(startNow: Boolean) {
        val pending = stateInternal.value.pendingTorrentImport ?: return
        if (pending.metadata.files.isNotEmpty() && pending.selectedIndices.isEmpty()) return
        stateInternal.update { it.copy(adding = true, pendingTorrentImport = null) }
        viewModelScope.launch {
            when (
                val result = addTorrent.importTorrent(
                    data = pending.data,
                    sourceUri = pending.sourceUri,
                    saveLocationTreeUri = stateInternal.value.saveLocationTreeUri,
                    selectedFileIndices = pending.selectedIndices.takeIf { pending.metadata.files.isNotEmpty() },
                )
            ) {
                is AddTorrentFoundationUseCase.Result.LocalSuccess -> {
                    if (startNow) downloadRepository.resume(result.downloadId)
                    eventsInternal.emit(AddDownloadEvent.DownloadAdded(1))
                }
                is AddTorrentFoundationUseCase.Result.Duplicate ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_duplicate))
                is AddTorrentFoundationUseCase.Result.Invalid,
                is AddTorrentFoundationUseCase.Result.MagnetSuccess,
                -> eventsInternal.emit(AddDownloadEvent.Error(R.string.add_torrent_import_failed))
            }
            stateInternal.update { it.copy(adding = false) }
        }
    }

    fun acceptTorrentLegalNotice() {
        viewModelScope.launch {
            settings.setTorrentLegalAccepted(true)
            stateInternal.update { it.copy(torrentLegalAccepted = true, showTorrentLegalNotice = false) }
            val action = pendingLegalAction
            pendingLegalAction = null
            action?.invoke()
        }
    }

    fun dismissTorrentLegalNotice() {
        pendingLegalAction = null
        stateInternal.update { it.copy(showTorrentLegalNotice = false) }
    }

    /** Reads an imported `.txt` or `.ef2` file and feeds the bulk parser. */
    fun onTxtImported(uri: Uri) {
        viewModelScope.launch {
            val text = runCatching {
                safHelper.contentResolver()?.openInputStream(uri)?.use { stream ->
                    readBoundedBytes(stream, MAX_TXT_IMPORT_BYTES).toString(Charsets.UTF_8)
                }
            }.getOrNull()
            if (text != null) {
                onBulkModeChange(true)
                onBulkTextChange(text)
            }
        }
    }

    fun onUrlChange(url: String) {
        stateInternal.update { it.copy(url = url, preview = null, fat32Warning = false) }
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

    /** Fires a metadata probe for the preview card, forwarding stored domain cookies (CORE-25). */
    fun probeLink() {
        val url = UrlValidator.normalize(stateInternal.value.url) ?: return
        if (url.startsWith("magnet:", ignoreCase = true) ||
            url.startsWith("ftp://", ignoreCase = true) ||
            url.startsWith("ftps://", ignoreCase = true)
        ) {
            stateInternal.update { it.copy(probing = false, preview = null) }
            return
        }
        stateInternal.update { it.copy(probing = true, preview = null) }
        viewModelScope.launch {
            val state = stateInternal.value
            val headers = parseHeaders(state.headersText).toMutableMap()
            if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                cookieStore.cookieHeaderFor(url)?.takeIf { it.isNotBlank() }?.let {
                    headers["Cookie"] = it
                }
            }
            linkProber.probe(
                url = url,
                userAgent = state.userAgent.ifBlank { null },
                headers = headers,
            )
                .onSuccess { info ->
                    val preview = info.toPreview()
                    stateInternal.update { cur ->
                        cur.copy(
                            probing = false,
                            preview = preview,
                            fat32Warning = storageManager.mayExceedFat32Limit(
                                preview.totalBytes,
                                cur.saveLocationTreeUri,
                            ),
                            checksumAlgorithm = cur.checksumAlgorithm.ifBlank { preview.digestAlgorithm.orEmpty() },
                            expectedChecksum = cur.expectedChecksum.ifBlank { preview.digestValue.orEmpty() },
                        )
                    }
                }
                .onFailure {
                    stateInternal.update { it.copy(probing = false) }
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_probe_failed))
                }
        }
    }

    fun onCustomFileNameChange(name: String) = stateInternal.update { it.copy(customFileName = name) }

    fun onConnectionsChange(count: Int) = stateInternal.update { it.copy(connections = count.coerceIn(1, 32)) }

    fun onSpeedLimitChange(kbps: Int) = stateInternal.update { it.copy(speedLimitKbps = kbps.coerceAtLeast(0)) }

    fun onCategoryChange(category: DownloadCategory?) = stateInternal.update { it.copy(category = category) }

    fun onRequiresChargingChange(enabled: Boolean) = stateInternal.update { it.copy(requiresCharging = enabled) }

    fun onRequiresUnmeteredChange(enabled: Boolean) = stateInternal.update { it.copy(requiresUnmeteredNetwork = enabled) }

    fun onUserAgentChange(value: String) = stateInternal.update { it.copy(userAgent = value) }

    fun onReferrerChange(value: String) = stateInternal.update { it.copy(referrer = value) }

    fun onHeadersChange(value: String) = stateInternal.update { it.copy(headersText = value) }

    fun onChecksumAlgorithmChange(value: String) = stateInternal.update { it.copy(checksumAlgorithm = value) }

    fun onExpectedChecksumChange(value: String) = stateInternal.update { it.copy(expectedChecksum = value) }

    fun onShowAdvancedChange(show: Boolean) = stateInternal.update { it.copy(showAdvanced = show) }

    fun submit(startNow: Boolean = false) {
        pendingStartNow = startNow
        val state = stateInternal.value
        val isTorrentIntent = if (state.bulkMode) {
            state.bulkValid.any { it.startsWith("magnet:", ignoreCase = true) || it.lowercase().endsWith(".torrent") }
        } else {
            val u = state.url.trim().lowercase()
            u.startsWith("magnet:") || u.substringBefore('?').endsWith(".torrent")
        }
        if (isTorrentIntent && !state.torrentLegalAccepted) {
            pendingLegalAction = { proceedSubmit(startNow) }
            stateInternal.update { it.copy(showTorrentLegalNotice = true) }
            return
        }
        proceedSubmit(startNow)
    }

    private fun proceedSubmit(startNow: Boolean) {
        val state = stateInternal.value
        if (state.bulkMode) {
            submitBulk(state, startNow)
        } else {
            submitSingle(state, startNow)
        }
    }

    private fun submitSingle(state: AddDownloadUiState, startNow: Boolean) {
        val url = UrlValidator.normalize(state.url) ?: return
        stateInternal.update { it.copy(adding = true) }
        viewModelScope.launch {
            val request = buildRequest(
                url = url,
                fileName = state.customFileName.ifBlank {
                    state.preview?.fileName ?: UrlValidator.lastPathSegment(url)
                },
                state = stateInternal.value,
                startNow = startNow,
            )
            when (val result = addDownload(request)) {
                is AddDownloadUseCase.Result.Success -> {
                    if (startNow) downloadRepository.resume(result.downloadId)
                    eventsInternal.emit(AddDownloadEvent.DownloadAdded(1))
                }

                AddDownloadUseCase.Result.DuplicateActive ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_duplicate))

                is AddDownloadUseCase.Result.InvalidUrl ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_invalid_url))

                is AddDownloadUseCase.Result.ProbeFailed ->
                    eventsInternal.emit(AddDownloadEvent.Error(R.string.add_failed))

                is AddDownloadUseCase.Result.FileExists -> {
                    stateInternal.update { it.copy(adding = false) }
                    eventsInternal.emit(AddDownloadEvent.ConfirmConflict(result.fileName))
                    return@launch
                }
            }
            stateInternal.update { it.copy(adding = false, conflictChoice = null) }
        }
    }

    /** User answered the file-exists dialog -> store choice and re-submit (or skip). */
    fun onConflictResolved(policy: ConflictPolicy) {
        stateInternal.update { it.copy(conflictChoice = policy) }
        proceedSubmit(pendingStartNow)
    }

    fun onConflictSkipped() {
        stateInternal.update { it.copy(conflictChoice = null, adding = false) }
    }

    fun onConflictDismissed() {
        stateInternal.update { it.copy(conflictChoice = null, adding = false) }
    }

    private fun submitBulk(state: AddDownloadUiState, startNow: Boolean) {
        stateInternal.update { it.copy(adding = true) }
        viewModelScope.launch {
            val requests = state.bulkValid.map { url ->
                buildRequest(url = url, fileName = null, state = state, startNow = startNow)
                    .copy(conflictPolicy = state.conflictChoice ?: ConflictPolicy.AUTO_RENAME)
            }
            val added = addDownload.invokeBulk(requests)
            if (startNow && added > 0) downloadRepository.resumeAll()
            eventsInternal.emit(AddDownloadEvent.DownloadAdded(added))
            stateInternal.update { it.copy(adding = false, conflictChoice = null) }
        }
    }

    private fun buildRequest(
        url: String,
        fileName: String?,
        state: AddDownloadUiState,
        startNow: Boolean,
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
        autoStart = startNow,
        queueId = state.selectedQueueId,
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
        digestAlgorithm = digestAlgorithm,
        digestValue = digestValue,
    )

    private fun readBoundedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes.toLong()) {
                throw IllegalArgumentException("Imported file exceeds safety limit")
            }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_TORRENT_IMPORT_BYTES = 16 * 1024 * 1024
        const val MAX_TXT_IMPORT_BYTES = 2 * 1024 * 1024
    }
}
