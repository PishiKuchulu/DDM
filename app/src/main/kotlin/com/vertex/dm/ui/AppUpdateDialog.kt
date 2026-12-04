package com.vertex.dm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.R
import com.vertex.dm.core.common.update.AppUpdateController
import com.vertex.dm.core.common.util.TimeUtils

/**
 * The update popup (launch prompt and Settings share it), ported from
 * Anvex `AppUpdateDialog` but in DDM's plain AlertDialog style — no
 * glass/shimmer presentation, same state machine and actions. Shown only
 * for states that carry an update or a manual-check failure; the silent
 * auto-check never produces a dialog on its own.
 */
@Composable
fun AppUpdateDialog(controller: AppUpdateController, onDismiss: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    when (val s = state) {
        is AppUpdateController.State.Failed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.update_failed_title)) },
                text = { Text(s.message) },
                confirmButton = {
                    TextButton(onClick = { controller.check() }) {
                        Text(stringResource(R.string.update_retry))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.update_close))
                    }
                },
            )
        }
        is AppUpdateController.State.Available,
        is AppUpdateController.State.Downloading,
        is AppUpdateController.State.Downloaded,
        -> {
            val info = when (s) {
                is AppUpdateController.State.Available -> s.info
                is AppUpdateController.State.Downloading -> s.info
                is AppUpdateController.State.Downloaded -> s.info
                else -> return
            }
            val downloading = s as? AppUpdateController.State.Downloading
            AlertDialog(
                onDismissRequest = { if (downloading == null) onDismiss() },
                title = { Text(stringResource(R.string.update_available_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.update_available_sub))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "${stringResource(R.string.update_current)}: v${controller.currentVersion}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "${stringResource(R.string.update_new)}: v${info.version}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            "${info.apkName} · ${TimeUtils.formatBytes(info.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        info.expectedSha256?.let { sha ->
                            Text(
                                "SHA-256: $sha",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (downloading != null) {
                            val total = if (downloading.total > 0) downloading.total else info.sizeBytes
                            val fraction = if (total > 0) {
                                (downloading.downloaded.toFloat() / total).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    stringResource(R.string.update_downloading, (fraction * 100).toInt()),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    "${TimeUtils.formatBytes(downloading.downloaded)} / ${TimeUtils.formatBytes(total)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (s is AppUpdateController.State.Downloaded) {
                            Text(
                                stringResource(R.string.update_downloaded),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                confirmButton = {
                    when (s) {
                        is AppUpdateController.State.Available -> {
                            Button(onClick = { controller.download(s.info) }) {
                                Text(stringResource(R.string.update_download))
                            }
                        }
                        is AppUpdateController.State.Downloading -> {
                            TextButton(onClick = { controller.cancelDownload() }) {
                                Text(stringResource(R.string.update_cancel))
                            }
                        }
                        is AppUpdateController.State.Downloaded -> {
                            Button(onClick = {
                                controller.install(s.file)
                                onDismiss()
                            }) {
                                Text(stringResource(R.string.update_install))
                            }
                        }
                        else -> {}
                    }
                },
                dismissButton = {
                    if (downloading == null) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.update_later))
                        }
                    }
                },
            )
        }
        else -> {}
    }
}
