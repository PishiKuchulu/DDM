package com.vertex.dm.feature.adddownload

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.core.storage.FileIntegrityVerifier
import com.vertex.dm.core.common.R as CommonR

/**
 * Add-download sheet: single URL with live metadata preview, or bulk import
 * (paste / .txt file) with validation. Advanced options cover connections,
 * speed limit, identity headers, checksum and power/network constraints.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDownloadScreen(
    initialUrl: String? = null,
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

    // Clipboard suggestion: when enabled and the field is still empty,
    // offer the first URL found on the clipboard (foreground read only).
    var clipboardChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.clipboardSuggestionEnabled) {
        if (clipboardChecked || !state.clipboardSuggestionEnabled) return@LaunchedEffect
        clipboardChecked = true
        if (initialUrl.isNullOrBlank() && state.url.isBlank() && !state.bulkMode) {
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
                        if (event.count == 1) successMsg
                        else addedPattern.format(event.count),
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

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.onFolderPicked(uri)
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
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ModeToggle(
                bulkMode = state.bulkMode,
                onBulkModeChange = viewModel::onBulkModeChange,
            )

            DownloadHero(
                bulkMode = state.bulkMode,
                hasDefaultDestination = !state.defaultSaveLocationUri.isNullOrBlank(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = { torrentPicker.launch(arrayOf("application/x-bittorrent", "application/octet-stream")) },
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.add_import_torrent))
                }
            }

            if (state.importedTorrentFiles.isNotEmpty()) {
                ImportedTorrentFilesCard(
                    files = state.importedTorrentFiles,
                    selections = state.importedFileSelections,
                    onWantedChange = viewModel::setImportedFileWanted,
                    onPriorityChange = viewModel::setImportedFilePriority,
                    onDone = onDone,
                )
            }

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
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.add_http_warning),
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            } else {
                BulkSection(
                    state = state,
                    onBulkTextChange = viewModel::onBulkTextChange,
                    onImportFile = { txtPicker.launch(arrayOf("text/plain")) },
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
                onPickFolder = { folderPicker.launch(null) },
                onResetToDefault = {
                    viewModel.onSaveLocationChange(state.defaultSaveLocationUri)
                },
            )

            AdvancedSection(
                state = state,
                viewModel = viewModel,
            )

            ToggleRow(
                label = stringResource(R.string.add_start_now),
                checked = state.startImmediately,
                onChange = viewModel::onStartImmediatelyChange,
            )

            Button(
                onClick = { viewModel.submit() },
                enabled = if (state.bulkMode) state.canAddBulk else state.canAddSingle,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (state.adding) {
                    CircularProgressIndicator(
                        modifier = Modifier.width(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.add_to_queue),
                    )
                }
            }
            Spacer(Modifier.height(32.dp))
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
            onDismiss = {
                pendingConflict = null
                viewModel.onConflictDismissed()
            },
        )
    }
}

@Composable
private fun DownloadHero(
    bulkMode: Boolean,
    hasDefaultDestination: Boolean,
) {
    androidx.compose.material3.Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(
                    if (bulkMode) R.string.add_bulk_mode_title else R.string.add_quick_title,
                ),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(
                    if (hasDefaultDestination) R.string.add_destination_ready
                    else R.string.add_destination_setup,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun ModeToggle(bulkMode: Boolean, onBulkModeChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = !bulkMode,
            onClick = { onBulkModeChange(false) },
            label = { Text(stringResource(R.string.add_mode_single)) },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        )
        FilterChip(
            selected = bulkMode,
            onClick = { onBulkModeChange(true) },
            label = { Text(stringResource(R.string.add_mode_bulk)) },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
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
            placeholder = { Text(stringResource(R.string.add_url_placeholder)) },
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            singleLine = true,
            trailingIcon = {
                Row {
                    IconButton(onClick = onPaste) {
                        Icon(
                            Icons.Outlined.ContentPaste,
                            contentDescription = stringResource(R.string.add_paste),
                        )
                    }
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
            if (state.isUrlValid && !state.probing) {
                TextButton(onClick = onProbe) {
                    Text(stringResource(R.string.add_fetch_info))
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(preview: LinkPreview) {
    androidx.compose.material3.Surface(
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
                    text = preview.fileName
                        ?: stringResource(R.string.add_unknown_name),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOfNotNull(
                        if (preview.totalBytes > 0) TimeUtils.formatBytes(preview.totalBytes) else null,
                        preview.mimeType,
                        if (preview.supportsRange) {
                            stringResource(R.string.add_resumable)
                        } else {
                            stringResource(R.string.add_not_resumable)
                        },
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
            placeholder = { Text(stringResource(R.string.add_bulk_placeholder)) },
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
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
    onPickFolder: () -> Unit,
    onResetToDefault: () -> Unit,
) {
    val hasCustom = !treeUri.isNullOrBlank()
    val isCustomPick = hasCustom && treeUri != defaultTreeUri
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPickFolder),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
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
                    text = stringResource(R.string.add_destination_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(
                        if (hasCustom) R.string.add_destination_custom
                        else R.string.add_destination_app,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.add_destination_settings_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onPickFolder) {
                        Text(stringResource(R.string.add_choose_folder))
                    }
                    if (isCustomPick) {
                        TextButton(onClick = onResetToDefault) {
                            Text(stringResource(R.string.add_location_reset))
                        }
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
                Text(
                    stringResource(
                        if (state.showAdvanced) R.string.add_hide else R.string.add_show,
                    ),
                )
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
                valueRange = 1f..16f,
                steps = 14,
                onChange = { viewModel.onConnectionsChange(it.toInt()) },
            )

            var speedText by remember(state.speedLimitKbps) {
                mutableStateOf(
                    if (state.speedLimitKbps == 0) "" else state.speedLimitKbps.toString(),
                )
            }
            var speedError by remember { mutableStateOf(false) }
            val focusManager = LocalFocusManager.current
            val speedCommitted =
                if (state.speedLimitKbps == 0) "" else state.speedLimitKbps.toString()
            fun commitSpeed() {
                if (speedText.isBlank()) {
                    speedText = speedCommitted
                    speedError = false
                    return
                }
                val parsed = speedText.toIntOrNull()
                if (parsed == null || parsed < 0) {
                    speedError = true
                    return
                }
                speedError = false
                viewModel.onSpeedLimitChange(parsed)
                focusManager.clearFocus()
            }
            OutlinedTextField(
                value = speedText,
                onValueChange = {
                    speedText = it
                    speedError = false
                },
                label = { Text(stringResource(R.string.add_speed_limit)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (speedError) R.string.add_invalid_number
                            else R.string.add_speed_limit_hint,
                        ),
                    )
                },
                isError = speedError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { commitSpeed() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (!it.isFocused && speedText != speedCommitted) commitSpeed()
                    },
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
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.headersText,
                onValueChange = viewModel::onHeadersChange,
                label = { Text(stringResource(R.string.add_headers)) },
                supportingText = { Text(stringResource(R.string.add_headers_hint)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(100.dp),
            )

            var checksumAlgo by remember { mutableStateOf(state.checksumAlgorithm) }
            OutlinedTextField(
                value = checksumAlgo,
                onValueChange = {
                    checksumAlgo = it
                    viewModel.onChecksumAlgorithmChange(it)
                },
                label = { Text(stringResource(R.string.add_checksum_algo)) },
                supportingText = {
                    Text(FileIntegrityVerifier.supportedAlgorithms.joinToString(" / "))
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = state.expectedChecksum,
                onValueChange = viewModel::onExpectedChecksumChange,
                label = { Text(stringResource(R.string.add_checksum_expected)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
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
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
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
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = valueRange,
            steps = steps,
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val stateDescription = stringResource(
        if (checked) R.string.add_switch_on else R.string.add_switch_off,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onChange,
            )
            .semantics { this.stateDescription = stateDescription },
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun ConflictDialog(
    fileName: String,
    onOverwrite: () -> Unit,
    onKeepBoth: () -> Unit,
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
            TextButton(onClick = onKeepBoth) {
                Text(stringResource(R.string.add_conflict_keep_both))
            }
        },
    )
}

@Composable
private fun ImportedTorrentFilesCard(
    files: List<com.vertex.dm.core.torrent.model.TorrentFileDescriptor>,
    selections: Map<Int, com.vertex.dm.core.torrent.model.TorrentFilePriority>,
    onWantedChange: (Int, Boolean) -> Unit,
    onPriorityChange: (Int, com.vertex.dm.core.torrent.model.TorrentFilePriority) -> Unit,
    onDone: () -> Unit,
) {
    val shown = files.take(MAX_IMPORTED_FILES_SHOWN)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                stringResource(R.string.add_imported_torrent_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.add_imported_torrent_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (files.size > shown.size) {
                Text(
                    stringResource(R.string.add_imported_torrent_count, shown.size, files.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            shown.forEach { file ->
                val priority = selections[file.index]
                    ?: com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL
                val wanted = priority != com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = wanted,
                        onCheckedChange = { onWantedChange(file.index, it) },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = file.path.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = TimeUtils.formatBytes(file.sizeBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    ImportedPriorityMenu(
                        priority = priority,
                        enabled = wanted,
                        onPriorityChange = { onPriorityChange(file.index, it) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.add_imported_torrent_done))
            }
        }
    }
}

@Composable
private fun ImportedPriorityMenu(
    priority: com.vertex.dm.core.torrent.model.TorrentFilePriority,
    enabled: Boolean,
    onPriorityChange: (com.vertex.dm.core.torrent.model.TorrentFilePriority) -> Unit,
) {
    var expanded by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        androidx.compose.material3.OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text(
                text = stringResource(
                    when (priority) {
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP ->
                            R.string.add_priority_skip
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.LOW ->
                            R.string.add_priority_low
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL ->
                            R.string.add_priority_normal
                        com.vertex.dm.core.torrent.model.TorrentFilePriority.HIGH ->
                            R.string.add_priority_high
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            com.vertex.dm.core.torrent.model.TorrentFilePriority.entries.forEach { option ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when (option) {
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.SKIP ->
                                        R.string.add_priority_skip
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.LOW ->
                                        R.string.add_priority_low
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.NORMAL ->
                                        R.string.add_priority_normal
                                    com.vertex.dm.core.torrent.model.TorrentFilePriority.HIGH ->
                                        R.string.add_priority_high
                                },
                            ),
                        )
                    },
                    onClick = {
                        expanded = false
                        onPriorityChange(option)
                    },
                )
            }
        }
    }
}

private const val MAX_IMPORTED_FILES_SHOWN = 100
