package com.vertex.dm.feature.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.designsystem.components.CategoryFilterChips
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.core.storage.FileNameParser
import com.vertex.dm.feature.files.components.StorageSummaryBar
import java.io.File

/**
 * Files / Library: category & favorite filters, Incomplete view, Recycle Bin,
 * search, sort, list/grid toggle, multi-select batch delete with confirmation,
 * rename, manual ZIP extract, and APK/executable launch warning.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    viewModel: FilesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    var confirmBatchDelete by remember { mutableStateOf(false) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CompletedFile?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var apkWarningTarget by remember { mutableStateOf<CompletedFile?>(null) }

    BackHandler(enabled = state.isSelecting) {
        viewModel.clearSelection()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is FilesEvent.Deleted ->
                    snackbar.showSnackbar(context.getString(R.string.files_deleted, event.count))

                is FilesEvent.Message ->
                    snackbar.showSnackbar(context.getString(event.messageRes))

                is FilesEvent.Extracted ->
                    snackbar.showSnackbar(context.getString(R.string.files_extracted, event.count))

                is FilesEvent.ShareFile -> {
                    runCatching {
                        val uri = shareableUri(context, event.file.filePath) ?: return@runCatching
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = event.file.mimeType ?: "application/octet-stream"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(share, event.file.fileName))
                    }
                }
            }
        }
    }

    val openWithGuard: (CompletedFile) -> Unit = { file ->
        if (FileNameParser.isExecutableOrScript(file.fileName)) {
            apkWarningTarget = file
        } else {
            viewModel.markOpened(file)
            openFile(context, file)
        }
    }

    val copySourceLink: (CompletedFile) -> Unit = { file ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("url", file.sourceUrl))
        viewModel.notifyCopied()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.files_title)) },
                actions = {
                    if (state.isSelecting) {
                        IconButton(onClick = { confirmBatchDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = stringResource(CommonR.string.action_delete))
                        }
                        TextButton(onClick = viewModel::clearSelection) {
                            Text(stringResource(CommonR.string.action_done))
                        }
                    } else {
                        if (state.filter == FilesFilter.TRASH && state.files.isNotEmpty()) {
                            TextButton(onClick = { confirmEmptyTrash = true }) {
                                Text(stringResource(R.string.files_empty_trash))
                            }
                        }
                        if (state.filter != FilesFilter.INCOMPLETE) {
                            IconButton(onClick = viewModel::toggleViewMode) {
                                Icon(
                                    if (state.viewMode == ViewMode.LIST) Icons.Outlined.GridView else Icons.Outlined.ViewList,
                                    contentDescription = stringResource(
                                        if (state.viewMode == ViewMode.LIST) R.string.files_grid_mode else R.string.files_list_mode,
                                    ),
                                )
                            }
                            SortMenu(
                                current = state.sort,
                                descending = state.sortDescending,
                                onSort = viewModel::setSort,
                                onToggleDirection = viewModel::toggleSortDirection,
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SearchField(state.search, viewModel::setSearch)
            CategoryFilterChips(
                selected = state.filter.id,
                options = FilesFilter.entries.map { it.id to filterLabel(it) },
                onSelect = { id ->
                    FilesFilter.entries.firstOrNull { it.id == id }?.let(viewModel::setFilter)
                },
            )
            StorageSummaryBar(
                usedBytes = state.storageSummary.totalDownloadedBytes,
                fileCount = state.storageSummary.fileCount,
                freeBytes = state.freeBytes,
            )

            if (state.isSelecting) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.files_selected, state.selection.size),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::selectAll) {
                        Text(stringResource(CommonR.string.action_select_all))
                    }
                }
            }

            when {
                state.isEmpty && state.filter == FilesFilter.INCOMPLETE -> EmptyState(
                    title = stringResource(R.string.files_no_incomplete),
                    message = stringResource(R.string.files_no_incomplete_msg),
                )

                state.isEmpty && state.filter == FilesFilter.TRASH -> EmptyState(
                    title = stringResource(R.string.files_trash_empty),
                    message = stringResource(R.string.files_trash_empty_msg),
                )

                state.isEmpty -> EmptyState(
                    title = stringResource(R.string.files_empty),
                    message = stringResource(R.string.files_empty_msg),
                )

                state.filter == FilesFilter.INCOMPLETE -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(16.dp),
                ) {
                    items(state.incompleteDownloads, key = { it.id }) { dl ->
                        IncompleteDownloadRow(dl)
                    }
                }

                state.viewMode == ViewMode.LIST -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(state.files, key = { it.downloadId }) { file ->
                        FileRow(
                            file = file,
                            isTrash = state.filter == FilesFilter.TRASH,
                            selected = file.downloadId in state.selection,
                            selecting = state.isSelecting,
                            onClick = {
                                if (state.isSelecting) {
                                    viewModel.toggleSelection(file.downloadId)
                                } else if (state.filter != FilesFilter.TRASH) {
                                    openWithGuard(file)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(file.downloadId) },
                            onShare = { viewModel.share(file) },
                            onToggleFavorite = { viewModel.toggleFavorite(file) },
                            onRename = {
                                renameTarget = file
                                renameInput = file.fileName
                            },
                            onCopyLink = { copySourceLink(file) },
                            onExtractZip = { viewModel.extractZip(file) },
                            onTrash = { viewModel.moveToTrash(file) },
                            onRemoveEntryOnly = { viewModel.removeEntryOnly(file) },
                            onRestore = { viewModel.restoreFromTrash(file) },
                            onDeleteForever = { viewModel.deletePermanently(file) },
                        )
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    gridItems(state.files, key = { it.downloadId }) { file ->
                        FileGridItem(
                            file = file,
                            selected = file.downloadId in state.selection,
                            onClick = {
                                if (state.isSelecting) {
                                    viewModel.toggleSelection(file.downloadId)
                                } else if (state.filter != FilesFilter.TRASH) {
                                    openWithGuard(file)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(file.downloadId) },
                            onShare = { viewModel.share(file) },
                        )
                    }
                }
            }
        }
    }

    if (confirmBatchDelete) {
        val isTrashView = state.filter == FilesFilter.TRASH
        AlertDialog(
            onDismissRequest = { confirmBatchDelete = false },
            title = { Text(stringResource(R.string.files_confirm_delete_title)) },
            text = { Text(stringResource(R.string.files_confirm_delete_body, state.selection.size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBatchDelete = false
                    viewModel.deleteSelected(moveToTrash = !isTrashView)
                }) {
                    Text(stringResource(if (isTrashView) CommonR.string.action_delete else R.string.files_move_to_trash))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmBatchDelete = false }) {
                        Text(stringResource(CommonR.string.action_cancel))
                    }
                    if (!isTrashView) {
                        TextButton(onClick = {
                            confirmBatchDelete = false
                            viewModel.deleteSelected(moveToTrash = false)
                        }) {
                            Text(stringResource(R.string.files_delete_forever))
                        }
                    }
                }
            },
        )
    }

    if (confirmEmptyTrash) {
        AlertDialog(
            onDismissRequest = { confirmEmptyTrash = false },
            title = { Text(stringResource(R.string.files_empty_trash)) },
            text = { Text(stringResource(R.string.files_empty_trash_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmptyTrash = false
                    viewModel.emptyTrash()
                }) {
                    Text(stringResource(CommonR.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmptyTrash = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.files_action_rename)) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameFile(target, renameInput)
                        renameTarget = null
                    },
                    enabled = renameInput.isNotBlank(),
                ) {
                    Text(stringResource(CommonR.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    apkWarningTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { apkWarningTarget = null },
            title = { Text(stringResource(R.string.files_executable_warning_title)) },
            text = { Text(stringResource(R.string.files_executable_warning_body, target.fileName)) },
            confirmButton = {
                TextButton(onClick = {
                    apkWarningTarget = null
                    viewModel.markOpened(target)
                    openFile(context, target)
                }) {
                    Text(stringResource(R.string.files_open_anyway))
                }
            },
            dismissButton = {
                TextButton(onClick = { apkWarningTarget = null }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun IncompleteDownloadRow(download: Download) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FileTypeIcon(category = download.category, size = 36.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(download.displayName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${download.status.name.lowercase().replace('_', ' ')} · ${TimeUtils.formatBytes(download.downloadedBytes)}" +
                            if (download.totalBytes > 0) " / ${TimeUtils.formatBytes(download.totalBytes)}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("${(download.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            LinearProgressIndicator(progress = { download.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun openFile(context: Context, file: CompletedFile) {
    runCatching {
        val uri = shareableUri(context, file.filePath) ?: return@runCatching
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, file.mimeType ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
        )
    }
}

private fun shareableUri(context: Context, storedPath: String): android.net.Uri? {
    val uri = android.net.Uri.parse(storedPath)
    if (uri.scheme != "file") return uri
    val path = uri.path ?: return null
    return runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
    }.getOrNull()
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        placeholder = { Text(stringResource(R.string.files_search)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
    )
}

@Composable
private fun SortMenu(
    current: FilesSort,
    descending: Boolean,
    onSort: (FilesSort) -> Unit,
    onToggleDirection: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val arrow = if (descending) " ↓" else " ↑"
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.Sort, contentDescription = stringResource(R.string.files_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                FilesSort.NAME to R.string.files_sort_name,
                FilesSort.DATE to R.string.files_sort_date,
                FilesSort.SIZE to R.string.files_sort_size,
                FilesSort.TYPE to R.string.files_sort_type,
            ).forEach { (sortKey, labelRes) ->
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes) + if (current == sortKey) arrow else "") },
                    onClick = {
                        if (current == sortKey) onToggleDirection() else onSort(sortKey)
                        open = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    file: CompletedFile,
    isTrash: Boolean,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRename: () -> Unit,
    onCopyLink: () -> Unit,
    onExtractZip: () -> Unit,
    onTrash: () -> Unit,
    onRemoveEntryOnly: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val isZip = file.fileName.endsWith(".zip", ignoreCase = true) ||
        file.mimeType.equals("application/zip", ignoreCase = true)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        }
        FileTypeIcon(category = file.category, size = 42.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.fileName,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    TimeUtils.formatBytes(file.fileSize),
                    TimeUtils.formatRelativeTime(file.completedAt),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isTrash) {
            IconButton(onClick = onRestore) {
                Icon(Icons.Outlined.RestoreFromTrash, contentDescription = stringResource(R.string.files_action_restore))
            }
            IconButton(onClick = onDeleteForever) {
                Icon(Icons.Outlined.DeleteForever, contentDescription = stringResource(R.string.files_delete_forever))
            }
        } else {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (file.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                    contentDescription = stringResource(R.string.files_action_favorite),
                    tint = if (file.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(CommonR.string.action_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(CommonR.string.action_share)) },
                        onClick = { menuOpen = false; onShare() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_action_rename)) },
                        onClick = { menuOpen = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(CommonR.string.action_copy_link)) },
                        onClick = { menuOpen = false; onCopyLink() },
                    )
                    if (isZip) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.files_action_extract_zip)) },
                            onClick = { menuOpen = false; onExtractZip() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_move_to_trash)) },
                        onClick = { menuOpen = false; onTrash() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.files_remove_entry_only)) },
                        onClick = { menuOpen = false; onRemoveEntryOnly() },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridItem(
    file: CompletedFile,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            ) {
                FileTypeIcon(category = file.category, size = 72.dp, modifier = Modifier.padding(12.dp))
            }
            IconButton(
                onClick = onShare,
                modifier = Modifier.align(Alignment.TopEnd).size(32.dp),
            ) {
                Icon(Icons.Outlined.Share, contentDescription = stringResource(CommonR.string.action_share), modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(text = file.fileName, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(text = TimeUtils.formatBytes(file.fileSize), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun filterLabel(filter: FilesFilter): String = stringResource(
    when (filter) {
        FilesFilter.ALL -> R.string.files_filter_all
        FilesFilter.FAVORITES -> R.string.files_filter_favorites
        FilesFilter.VIDEO -> CommonR.string.category_video
        FilesFilter.MUSIC -> CommonR.string.category_music
        FilesFilter.IMAGE -> CommonR.string.category_image
        FilesFilter.DOCUMENT -> CommonR.string.category_document
        FilesFilter.ARCHIVE -> CommonR.string.category_archive
        FilesFilter.APK -> CommonR.string.category_apk
        FilesFilter.OTHER -> CommonR.string.category_other
        FilesFilter.INCOMPLETE -> R.string.files_filter_incomplete
        FilesFilter.TRASH -> R.string.files_filter_trash
    },
)
