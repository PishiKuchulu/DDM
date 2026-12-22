package com.vertex.dm.feature.adddownload

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Queue
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.core.storage.FileIntegrityVerifier

/**
 * Add-download screen: single URL with live metadata preview, bulk import
 * (paste / `.txt` / `.ef2` / numeric range patterns), or local `.torrent`
 * pre-start file picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDownloadScreen(
    initialUrl: String? = null,
    initialTorrentUri: String? = null,
    initialBulkText: String? = null,
    onDone: () -> Unit,
    onBack: () -> Unit,
    viewModel: AddDownloadViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var pendingConflict by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank()) {
            viewModel.onPasteFromClipboard(initialUrl)
            viewModel.probeLink()
        }
    }

    LaunchedEffect(initialTorrentUri) {
        if (!initialTorrentUri.isNullOrBlank()) {
            viewModel.onTorrentImported(Uri.parse(initialTorrentUri))
        }
    }

    LaunchedEffect(initialBulkText) {
        if (!initialBulkText.isNullOrBlank()) {
            viewModel.onBulkModeChange(true)
            viewModel.onBulkTextChange(initialBulkText)
        }
    }

    var clipboardChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.clipboardSuggestionEnabled) {
        if (clipboardChecked || !state.clipboardSuggestionEnabled) return@LaunchedEffect
        clipboardChecked = true
        if (initialUrl.isNullOrBlank() && initialTorrentUri.isNullOrBlank() &&
            initialBulkText.isNullOrBlank() && state.url.isBlank() && !state.bulkMode
        ) {
            val text = clipboard.getText()?.text
            if (text != null && UrlValidator.extractUrls(text).isNotEmpty()) {
                viewModel.onPasteFromClipboard(text)
            }
        }
    }

    val successMsg = stringResource(R.string.add_added, 1)
    val addedPattern = stringResource(R.string.add_added_count)
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is AddDownloadEvent.DownloadAdded -> {
                    snackbar.showSnackbar(
                        if (event.count == 1) successMsg else addedPattern.format(event.count),
                    )
                    onDone()
                }
                is AddDownloadEvent.Error -> {
                    snackbar.showSnackbar(context.getString(event.messageRes))
                }
                is AddDownloadEvent.ConfirmConflict -> {
                    pendingConflict = event.fileName
                }
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.onFolderPicked(uri)
    }

    val txtPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onTxtImported(uri)
    }

    val torrentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onTorrentImported(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.add_back),
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            torrentPicker.launch(arrayOf("application/x-bittorrent", "application/octet-stream"))
                        },
                    ) {
                        Icon(Icons.Outlined.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.add_import_torrent))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ModeToggle(
                bulkMode = state.bulkMode,
                onBulkModeChange = viewModel::onBulkModeChange,
            )

            if (!state.bulkMode) {
                SingleUrlSection(
                    state = state,
                    onUrlChange = viewModel::onUrlChange,
                    onPaste = {
                        val text = clipboard.getText()?.text
                        if (!text.isNullOrBlank()) {
                            viewModel.onPasteFromClipboard(text)
                            viewModel.probeLink()
                        }
                    },
                    onProbe = viewModel::probeLink,
                )
                if (state.url.trimStart().startsWith("http://", ignoreCase = true)) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Text(
                            text = stringResource(R.string.add_http_warning),
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (state.fat32Warning) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Text(
                                text = stringResource(R.string.add_fat32_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            } else {
                BulkSection(
                    state = state,
                    onBulkTextChange = viewModel::onBulkTextChange,
                    onImportFile = { txtPicker.launch(arrayOf("text/plain", "application/octet-stream")) },
                    onPaste = {
                        val text = clipboard.getText()?.text
                        if (!text.isNullOrBlank()) {
                            viewModel.onPasteFromClipboard(text)
                        }
                    },
                )
            }

            DestinationSummary(
                treeUri = state.saveLocationTreeUri,
                defaultTreeUri = state.defaultSaveLocationUri,
                onChooseFolder = { folderPicker.launch(null) },
                onResetDefault = viewModel::onResetFolderToDefault,
            )

            if (state.queues.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.add_queue_label), style = MaterialTheme.typography.titleSmall)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.queues, key = { it.id }) { q ->
                            FilterChip(
                                selected = state.selectedQueueId == q.id,
                                onClick = { viewModel.onQueueSelected(q.id) },
                                label = { Text(q.name) },
                            )
                        }
                    }
                }
            }

            AdvancedSection(state = state, viewModel = viewModel)

            val canSubmit = if (state.bulkMode) state.canAddBulk else state.canAddSingle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.submit(startNow = false) },
                    enabled = canSubmit,
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    Icon(Icons.Outlined.Queue, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.add_to_queue), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = { viewModel.submit(startNow = true) },
                    enabled = canSubmit,
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    if (state.adding) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(22.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.add_start_now), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingConflict?.let { fileName ->
        ConflictDialog(
            fileName = fileName,
            onOverwrite = {
                pendingConflict = null
                viewModel.onConflictResolved(ConflictPolicy.OVERWRITE)
            },
            onKeepBoth = {
                pendingConflict = null
                viewModel.onConflictResolved(ConflictPolicy.AUTO_RENAME)
            },
            onSkip = {
                pendingConflict = null
                viewModel.onConflictSkipped()
            },
            onDismiss = {
                pendingConflict = null
                viewModel.onConflictDismissed()
            },
        )
    }

    if (state.showTorrentLegalNotice) {
        AlertDialog(
            onDismissRequest = viewModel::dismissTorrentLegalNotice,
            title = { Text(stringResource(R.string.add_torrent_legal_title)) },
            text = { Text(stringResource(R.string.add_torrent_legal_body)) },
            confirmButton = {
                Button(onClick = viewModel::acceptTorrentLegalNotice) {
                    Text(stringResource(R.string.add_torrent_legal_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissTorrentLegalNotice) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    state.pendingTorrentImport?.let { pending ->
        TorrentFileSelectionDialog(
            pending = pending,
            onToggleIndex = viewModel::toggleTorrentFileSelection,
            onSelectAll = viewModel::selectAllTorrentFiles,
            onConfirmQueue = { viewModel.confirmTorrentImport(startNow = false) },
            onConfirmStart = { viewModel.confirmTorrentImport(startNow = true) },
            onDismiss = viewModel::dismissTorrentPreview,
        )
    }
}

@Composable
private fun TorrentFileSelectionDialog(
    pending: PendingTorrentImport,
    onToggleIndex: (Int) -> Unit,
    onSelectAll: (Boolean) -> Unit,
    onConfirmQueue: () -> Unit,
    onConfirmStart: () -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedBytes = pending.metadata.files
        .filterIndexed { idx, _ -> idx in pending.selectedIndices }
        .sumOf { it.sizeBytes }
    val allSelected = pending.selectedIndices.size == pending.metadata.files.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(pending.metadata.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(
                        R.string.add_torrent_selected_summary,
                        pending.selectedIndices.size,
                        pending.metadata.files.size,
                        TimeUtils.formatBytes(selectedBytes),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pending.metadata.isPrivate) {
                    Text(
                        stringResource(R.string.add_torrent_private_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onSelectAll(!allSelected) }) {
                        Text(
                            stringResource(
                                if (allSelected) R.string.add_torrent_deselect_all else R.string.add_torrent_select_all,
                            ),
                        )
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    itemsIndexed(pending.metadata.files) { index, file ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = index in pending.selectedIndices,
                                onCheckedChange = { onToggleIndex(index) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    file.path,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    TimeUtils.formatBytes(file.sizeBytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmStart,
                enabled = pending.metadata.files.isEmpty() || pending.selectedIndices.isNotEmpty(),
            ) {
                Text(stringResource(R.string.add_start_now))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_cancel)) }
                TextButton(
                    onClick = onConfirmQueue,
                    enabled = pending.metadata.files.isEmpty() || pending.selectedIndices.isNotEmpty(),
                ) {
                    Text(stringResource(R.string.add_to_queue))
                }
            }
        },
    )
}

@Composable
private fun ModeToggle(bulkMode: Boolean, onBulkModeChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !bulkMode,
            onClick = { onBulkModeChange(false) },
            label = { Text(stringResource(R.string.add_mode_single)) },
        )
        FilterChip(
            selected = bulkMode,
            onClick = { onBulkModeChange(true) },
            label = { Text(stringResource(R.string.add_mode_bulk)) },
        )
    }
}

@Composable
private fun SingleUrlSection(
    state: AddDownloadUiState,
    onUrlChange: (String) -> Unit,
    onPaste: () -> Unit,
    onProbe: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.url,
            onValueChange = onUrlChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.add_url_label)) },
            placeholder = { Text("https://example.com/file.zip") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = onPaste) {
                    Icon(
                        Icons.Outlined.ContentPaste,
                        contentDescription = stringResource(R.string.add_paste),
                    )
                }
            },
            isError = state.url.isNotBlank() && !state.isUrlValid,
            supportingText = {
                if (state.url.isNotBlank() && !state.isUrlValid) {
                    Text(stringResource(R.string.add_invalid_url))
                }
            },
        )

        if (state.probing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.width(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.add_probing), style = MaterialTheme.typography.bodySmall)
            }
        }

        state.preview?.let { preview ->
            PreviewCard(preview)
        } ?: run {
            if (state.isUrlValid && !state.probing &&
                !state.url.trimStart().startsWith("magnet:", ignoreCase = true)
            ) {
                TextButton(onClick = onProbe) {
                    Text(stringResource(R.string.add_fetch_info))
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(preview: LinkPreview) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FileTypeIcon(category = preview.category, size = 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preview.fileName ?: stringResource(R.string.add_unknown_name),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        if (preview.totalBytes > 0) TimeUtils.formatBytes(preview.totalBytes) else null,
                        preview.mimeType,
                        if (preview.supportsRange) stringResource(R.string.add_resumable)
                        else stringResource(R.string.add_not_resumable),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BulkSection(
    state: AddDownloadUiState,
    onBulkTextChange: (String) -> Unit,
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.bulkText,
            onValueChange = onBulkTextChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            label = { Text(stringResource(R.string.add_bulk_label)) },
            placeholder = { Text("https://example.com/file_[001-010].zip") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onPaste) {
                Icon(Icons.Outlined.ContentPaste, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.add_paste_all))
            }
            TextButton(onClick = onImportFile) {
                Icon(Icons.Outlined.UploadFile, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.add_import_txt))
            }
        }
        if (state.bulkValid.isNotEmpty()) {
            Text(
                text = stringResource(R.string.add_bulk_valid, state.bulkValid.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (state.bulkInvalid.isNotEmpty()) {
            Text(
                text = stringResource(R.string.add_bulk_invalid, state.bulkInvalid.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun DestinationSummary(
    treeUri: String?,
    defaultTreeUri: String?,
    onChooseFolder: () -> Unit,
    onResetDefault: () -> Unit,
) {
    val hasCustom = !treeUri.isNullOrBlank()
    val differsFromDefault = treeUri != defaultTreeUri
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.add_save_location),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(
                            if (hasCustom) R.string.add_location_custom else R.string.add_location_default,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onChooseFolder) {
                    Text(stringResource(R.string.add_choose_folder))
                }
                if (differsFromDefault) {
                    TextButton(onClick = onResetDefault) {
                        Text(stringResource(R.string.add_location_reset))
                    }
                }
            }
        }
    }
}

@Composable
private fun AdvancedSection(
    state: AddDownloadUiState,
    viewModel: AddDownloadViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.add_advanced),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { viewModel.onShowAdvancedChange(!state.showAdvanced) }) {
                Icon(Icons.Outlined.ExpandMore, contentDescription = null)
                Text(stringResource(if (state.showAdvanced) R.string.add_hide else R.string.add_show))
            }
        }

        if (state.showAdvanced) {
            OutlinedTextField(
                value = state.customFileName,
                onValueChange = viewModel::onCustomFileNameChange,
                label = { Text(stringResource(R.string.add_filename)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            CategoryChips(
                selected = state.category,
                onSelect = viewModel::onCategoryChange,
            )

            LabeledSlider(
                label = stringResource(R.string.add_connections, state.connections),
                value = state.connections.toFloat(),
                valueRange = 1f..32f,
                steps = 30,
                onChange = { viewModel.onConnectionsChange(it.toInt()) },
            )

            OutlinedTextField(
                value = if (state.speedLimitKbps == 0) "" else state.speedLimitKbps.toString(),
                onValueChange = { viewModel.onSpeedLimitChange(it.toIntOrNull() ?: 0) },
                label = { Text(stringResource(R.string.add_speed_limit)) },
                supportingText = { Text(stringResource(R.string.add_speed_limit_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.userAgent,
                onValueChange = viewModel::onUserAgentChange,
                label = { Text(stringResource(R.string.add_user_agent)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.referrer,
                onValueChange = viewModel::onReferrerChange,
                label = { Text(stringResource(R.string.add_referrer)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.headersText,
                onValueChange = viewModel::onHeadersChange,
                label = { Text(stringResource(R.string.add_headers)) },
                supportingText = { Text(stringResource(R.string.add_headers_hint)) },
                modifier = Modifier.fillMaxWidth().height(100.dp),
            )

            OutlinedTextField(
                value = state.checksumAlgorithm,
                onValueChange = viewModel::onChecksumAlgorithmChange,
                label = { Text(stringResource(R.string.add_checksum_algo)) },
                supportingText = { Text(FileIntegrityVerifier.supportedAlgorithms.joinToString(" / ")) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.expectedChecksum,
                onValueChange = viewModel::onExpectedChecksumChange,
                label = { Text(stringResource(R.string.add_checksum_expected)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            ToggleRow(
                label = stringResource(R.string.add_require_charging),
                checked = state.requiresCharging,
                onChange = viewModel::onRequiresChargingChange,
            )
            ToggleRow(
                label = stringResource(R.string.add_require_wifi),
                checked = state.requiresUnmeteredNetwork,
                onChange = viewModel::onRequiresUnmeteredChange,
            )
        }
    }
}

@Composable
private fun CategoryChips(
    selected: DownloadCategory?,
    onSelect: (DownloadCategory?) -> Unit,
) {
    Column {
        Text(
            text = stringResource(R.string.add_category),
            style = MaterialTheme.typography.titleSmall,
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 8.dp),
        ) {
            items(DownloadCategory.entries, key = { it.name }) { category ->
                FilterChip(
                    selected = selected == category,
                    onClick = { onSelect(if (selected == category) null else category) },
                    label = { Text(categoryLabel(category)) },
                )
            }
        }
    }
}

@Composable
private fun categoryLabel(category: DownloadCategory): String = stringResource(
    when (category) {
        DownloadCategory.VIDEO -> CommonR.string.category_video
        DownloadCategory.MUSIC -> CommonR.string.category_music
        DownloadCategory.IMAGE -> CommonR.string.category_image
        DownloadCategory.DOCUMENT -> CommonR.string.category_document
        DownloadCategory.ARCHIVE -> CommonR.string.category_archive
        DownloadCategory.APK -> CommonR.string.category_apk
        DownloadCategory.OTHER -> CommonR.string.category_other
    },
)

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Slider(value = value, onValueChange = onChange, valueRange = valueRange, steps = steps)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ConflictDialog(
    fileName: String,
    onOverwrite: () -> Unit,
    onKeepBoth: () -> Unit,
    onSkip: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_conflict_title)) },
        text = { Text(stringResource(R.string.add_conflict_text, fileName)) },
        confirmButton = {
            TextButton(onClick = onOverwrite) {
                Text(stringResource(R.string.add_conflict_overwrite))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSkip) {
                    Text(stringResource(R.string.add_conflict_skip))
                }
                TextButton(onClick = onKeepBoth) {
                    Text(stringResource(R.string.add_conflict_keep_both))
                }
            }
        },
    )
}
