package com.vertex.dm.feature.files

import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import com.vertex.dm.core.common.util.TimeUtils
import com.vertex.dm.core.data.repository.CompletedFile
import com.vertex.dm.core.designsystem.components.CategoryFilterChips
import com.vertex.dm.core.designsystem.components.EmptyState
import com.vertex.dm.core.designsystem.components.FileTypeIcon
import com.vertex.dm.feature.files.components.StorageSummaryBar
import com.vertex.dm.core.common.R as CommonR

/**
 * Files / Library: category chips, search, sort, list-grid toggle, multi-select
 * batch delete/share, storage usage summary.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(
    viewModel: FilesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val openErrorMsg = stringResource(CommonR.string.error_unknown)
    val showError: () -> Unit = { scope.launch { snackbar.showSnackbar(openErrorMsg) } }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var filePendingDelete by remember { mutableStateOf<CompletedFile?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is FilesEvent.Deleted ->
                    snackbar.showSnackbar(context.getString(R.string.files_deleted, event.count))

                is FilesEvent.Error ->
                    snackbar.showSnackbar(context.getString(event.messageRes))

                is FilesEvent.ShareFile -> {
                    runCatching {
                        val uri = shareableUri(context, event.file.filePath) ?: return@runCatching
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = event.file.mimeType ?: "application/octet-stream"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(share, event.file.fileName),
                        )
                    }.onFailure { showError() }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.files_title)) },
                actions = {
                    if (state.isSelecting) {
                        IconButton(onClick = { showBulkDeleteDialog = true }) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = stringResource(CommonR.string.action_delete),
                            )
                        }
                        TextButton(onClick = viewModel::clearSelection) {
                            Text(stringResource(CommonR.string.action_done))
                        }
                    } else {
                        IconButton(onClick = viewModel::toggleViewMode) {
                            if (state.viewMode == ViewMode.LIST) {
                                Icon(
                                    Icons.Outlined.GridView,
                                    contentDescription = stringResource(R.string.files_grid_mode),
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.ViewList,
                                    contentDescription = stringResource(R.string.files_list_mode),
                                )
                            }
                        }
                        SortMenu(
                            current = state.sort,
                            descending = state.sortDescending,
                            onSort = viewModel::setSort,
                            onToggleDirection = viewModel::toggleSortDirection,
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
                .imePadding(),
        ) {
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
            if (state.incompleteCount > 0) {
                Text(
                    text = stringResource(
                        R.string.files_incomplete_count,
                        state.incompleteCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            if (state.isSelecting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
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
                state.loading -> androidx.compose.foundation.layout.Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { androidx.compose.material3.CircularProgressIndicator() }

                state.isEmpty -> EmptyState(
                    title = stringResource(R.string.files_empty),
                    message = stringResource(R.string.files_empty_msg),
                )

                state.viewMode == ViewMode.LIST -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = 8.dp, bottom = 72.dp,
                    ),
                ) {
                    items(state.files, key = { it.downloadId }) { file ->
                        FileRow(
                            file = file,
                            selected = file.downloadId in state.selection,
                            selecting = state.isSelecting,
                            onClick = {
                                if (state.isSelecting) {
                                    viewModel.toggleSelection(file.downloadId)
                                } else {
                                    viewModel.markOpened(file)
                                    openFile(context, file, onError = showError)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(file.downloadId) },
                            onShare = { viewModel.share(file) },
                            onDelete = { filePendingDelete = file },
                        )
                    }
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 16.dp, bottom = 72.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    gridItems(state.files, key = { it.downloadId }) { file ->
                        FileGridItem(
                            file = file,
                            selected = file.downloadId in state.selection,
                            onClick = {
                                if (state.isSelecting) {
                                    viewModel.toggleSelection(file.downloadId)
                                } else {
                                    viewModel.markOpened(file)
                                    openFile(context, file, onError = showError)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(file.downloadId) },
                        )
                    }
                }
            }
        }
    }

    if (showBulkDeleteDialog) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text(stringResource(R.string.files_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.files_delete_confirm_msg,
                        state.selection.size,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBulkDeleteDialog = false
                    viewModel.deleteSelected()
                }) { Text(stringResource(CommonR.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    filePendingDelete?.let { file ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { filePendingDelete = null },
            title = { Text(stringResource(R.string.files_delete_single_title)) },
            text = {
                Text(stringResource(R.string.files_delete_single_msg, file.fileName))
            },
            confirmButton = {
                TextButton(onClick = {
                    filePendingDelete = null
                    viewModel.deleteFile(file)
                }) { Text(stringResource(CommonR.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { filePendingDelete = null }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }
}

private fun openFile(context: android.content.Context, file: CompletedFile, onError: () -> Unit) {
    val uri = shareableUri(context, file.filePath) ?: return onError()
    // Torrent results are directories: open the folder itself instead of
    // asking a viewer to open a directory as a file.
    val isDir = runCatching {
        val parsed = android.net.Uri.parse(file.filePath)
        val path = parsed.path
        parsed.scheme == "file" && path != null && File(path).isDirectory
    }.getOrDefault(false)
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                if (isDir) {
                    setDataAndType(uri, android.provider.DocumentsContract.Document.MIME_TYPE_DIR)
                } else {
                    setDataAndType(uri, file.mimeType ?: "*/*")
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
        )
    }.onFailure { onError() }
}

private fun shareableUri(context: android.content.Context, storedPath: String): android.net.Uri? {
    val uri = android.net.Uri.parse(storedPath)
    if (uri.scheme != "file") return uri
    val path = uri.path ?: return null
    return runCatching {
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            File(path),
        )
    }.getOrNull()
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = 16.dp),
        placeholder = { Text(stringResource(R.string.files_search)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onChange("") }) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.files_clear_search),
                    )
                }
            }
        } else null,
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
    Row {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Outlined.Sort, contentDescription = stringResource(R.string.files_sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.files_sort_name) +
                            if (current == FilesSort.NAME) {
                                if (descending) " ↓" else " ↑"
                            } else "",
                    )
                },
                onClick = {
                    if (current == FilesSort.NAME) onToggleDirection() else onSort(FilesSort.NAME)
                    open = false
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.files_sort_date) +
                            if (current == FilesSort.DATE) {
                                if (descending) " ↓" else " ↑"
                            } else "",
                    )
                },
                onClick = {
                    if (current == FilesSort.DATE) onToggleDirection() else onSort(FilesSort.DATE)
                    open = false
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.files_sort_size) +
                            if (current == FilesSort.SIZE) {
                                if (descending) " ↓" else " ↑"
                            } else "",
                    )
                },
                onClick = {
                    if (current == FilesSort.SIZE) onToggleDirection() else onSort(FilesSort.SIZE)
                    open = false
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.files_sort_type)) },
                onClick = {
                    onSort(FilesSort.TYPE)
                    open = false
                },
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    file: CompletedFile,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickableExtended(onClick, onLongClick)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = { onClick() })
        }
        FileTypeIcon(category = file.category, size = 36.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.fileName,
                style = MaterialTheme.typography.bodyMedium,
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
        IconButton(onClick = onShare) {
            Icon(
                Icons.Outlined.Share,
                contentDescription = stringResource(CommonR.string.action_share),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                Icons.Outlined.Delete,
                contentDescription = stringResource(CommonR.string.action_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FileGridItem(
    file: CompletedFile,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .combinedClickableExtended(onClick, onLongClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.Surface(
            shape = MaterialTheme.shapes.large,
            color = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ) {
            FileTypeIcon(
                category = file.category,
                size = 56.dp,
                modifier = Modifier.padding(10.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = file.fileName,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = TimeUtils.formatBytes(file.fileSize),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun filterLabel(filter: FilesFilter): String = stringResource(
    when (filter) {
        FilesFilter.ALL -> R.string.files_filter_all
        FilesFilter.VIDEO -> CommonR.string.category_video
        FilesFilter.MUSIC -> CommonR.string.category_music
        FilesFilter.IMAGE -> CommonR.string.category_image
        FilesFilter.DOCUMENT -> CommonR.string.category_document
        FilesFilter.ARCHIVE -> CommonR.string.category_archive
        FilesFilter.APK -> CommonR.string.category_apk
        FilesFilter.OTHER -> CommonR.string.category_other
    },
)

/** Click + long-press helper used for selection mode. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableExtended(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier = this.combinedClickable(
    onClick = onClick,
    onLongClick = onLongClick,
)
