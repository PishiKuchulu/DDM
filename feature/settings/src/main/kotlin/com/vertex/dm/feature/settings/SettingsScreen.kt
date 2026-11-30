package com.vertex.dm.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.biometric.BiometricManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.theme.VertexComponentSize
import com.vertex.dm.core.designsystem.theme.VertexSpacing
import com.vertex.dm.core.common.R as CommonR

/**
 * All settings sections: General, Downloads, Network, Battery & Storage,
 * Privacy and Advanced.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showClearDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    val cookiePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importCookies(uri) }

    val clearedMsg = stringResource(R.string.settings_history_cleared)
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                SettingsEvent.HistoryCleared -> snackbar.showSnackbar(clearedMsg)
                SettingsEvent.SettingsReset -> Unit
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.onDefaultFolderPicked(uri)
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GeneralSection(prefs, viewModel, onPickFolder = { folderPicker.launch(null) })
            DownloadsSection(prefs, viewModel)
            SchedulerSection(prefs, viewModel)
            CookieSection(viewModel, onPick = { cookiePicker.launch(arrayOf("text/plain", "text/*", "application/json")) })
            NetworkSection(prefs, viewModel)
            ProxySection(prefs, viewModel)
            BatteryStorageSection(prefs, viewModel)
            PrivacySection(
                prefs,
                viewModel,
                onClearHistory = { showClearDialog = true },
                onSetPin = { showPinDialog = true },
            )
            AdvancedSection(prefs, viewModel)
            TextButton(onClick = onAbout, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.settings_about))
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showPinDialog) {
        PinSetupDialog(
            onDismiss = { showPinDialog = false },
            onConfirm = { pin ->
                viewModel.setAppLockPin(pin)
                showPinDialog = false
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.settings_clear_history_title)) },
            text = { Text(stringResource(R.string.settings_clear_history_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    viewModel.clearHistory()
                }) { Text(stringResource(CommonR.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VertexSpacing.xxs)
            .heightIn(min = VertexComponentSize.minTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VertexSpacing.xxs),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}

@Composable
private fun GeneralSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    onPickFolder: () -> Unit,
) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_general))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        Text(
            stringResource(R.string.settings_theme),
            style = MaterialTheme.typography.bodyMedium,
        )
        LazyRow(
            contentPadding = PaddingValues(vertical = VertexSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(VertexSpacing.xs),
        ) {
            items(ThemeModePref.entries, key = { it.name }) { mode ->
                FilterChip(
                    selected = prefs.themeMode == mode,
                    onClick = { viewModel.setTheme(mode) },
                    label = { Text(themeLabel(mode)) },
                )
            }
        }

        SettingRow(
            title = stringResource(R.string.settings_dynamic_color),
            subtitle = stringResource(R.string.settings_dynamic_color_sub),
            trailing = {
                Switch(
                    checked = prefs.useDynamicColor,
                    onCheckedChange = viewModel::setDynamicColor,
                )
            },
        )

        SettingRow(
            title = stringResource(R.string.settings_language),
            subtitle = languageLabel(prefs.languageTag),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LanguageChip("system", "System", prefs, viewModel)
                    LanguageChip("en", "English", prefs, viewModel)
                    LanguageChip("fa", "فارسی", prefs, viewModel)
                }
            },
        )

        SettingRow(
            title = stringResource(R.string.settings_default_folder),
            subtitle = if (prefs.defaultSaveLocationUri == null) {
                stringResource(R.string.settings_folder_app)
            } else {
                stringResource(R.string.settings_folder_custom)
            },
            trailing = {
                Row {
                    TextButton(onClick = onPickFolder) {
                        Text(stringResource(R.string.settings_choose_folder))
                    }
                    if (prefs.defaultSaveLocationUri != null) {
                        TextButton(onClick = viewModel::resetDefaultFolder) {
                            Text(stringResource(R.string.settings_folder_reset))
                        }
                    }
                }
            },
        )

        Text(
            stringResource(R.string.settings_conflict_policy),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
            ConflictPolicy.entries.forEach { policy ->
                FilterChip(
                    selected = prefs.filenameConflictPolicy == policy,
                    onClick = { viewModel.setConflictPolicy(policy) },
                    label = { Text(conflictLabel(policy)) },
                )
            }
        }
    }
}

@Composable
private fun LanguageChip(
    tag: String,
    label: String,
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
) {
    FilterChip(
        selected = prefs.languageTag == tag,
        onClick = {
            viewModel.setLanguage(tag)
            // Apply immediately; MainActivity re-applies from DataStore on launch.
            if (tag == "system") {
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                    androidx.core.os.LocaleListCompat.getEmptyLocaleList(),
                )
            } else {
                androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(
                    androidx.core.os.LocaleListCompat.forLanguageTags(tag),
                )
            }
        },
        label = { Text(label) },
    )
}

@Composable
private fun DownloadsSection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_downloads))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        Column {
            Text(
                stringResource(R.string.settings_max_active, prefs.maxActiveDownloads),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = prefs.maxActiveDownloads.toFloat(),
                onValueChange = { viewModel.setMaxActive(it.toInt()) },
                valueRange = 1f..8f,
                steps = 6,
            )
        }
        Column {
            Text(
                stringResource(R.string.settings_connections, prefs.defaultConnections),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = prefs.defaultConnections.toFloat(),
                onValueChange = { viewModel.setDefaultConnections(it.toInt()) },
                valueRange = 1f..16f,
                steps = 14,
            )
        }
        Column {
            val perServer = if (prefs.maxConnectionsPerServer == 0) {
                stringResource(R.string.settings_unlimited)
            } else {
                prefs.maxConnectionsPerServer.toString()
            }
            Text(
                stringResource(R.string.settings_connections_per_server, perServer),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = prefs.maxConnectionsPerServer.toFloat(),
                onValueChange = { viewModel.setMaxConnectionsPerServer(it.toInt()) },
                valueRange = 0f..16f,
                steps = 15,
            )
        }

        var speedText by remember(prefs.globalSpeedLimitBps) {
            mutableStateOf(
                if (prefs.globalSpeedLimitBps == 0L) "" else (prefs.globalSpeedLimitBps / 1024).toString(),
            )
        }
        OutlinedTextField(
            value = speedText,
            onValueChange = {
                speedText = it
                it.toIntOrNull()?.let { kb -> viewModel.setGlobalSpeedLimit(kb) }
            },
            label = { Text(stringResource(R.string.settings_global_limit)) },
            supportingText = { Text(stringResource(R.string.settings_global_limit_sub)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        SettingRow(
            title = stringResource(R.string.settings_auto_resume),
            subtitle = stringResource(R.string.settings_auto_resume_sub),
            trailing = {
                Switch(checked = prefs.autoResume, onCheckedChange = viewModel::setAutoResume)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_retry),
            subtitle = stringResource(R.string.settings_auto_retry_sub, prefs.defaultMaxRetries),
            trailing = {
                Switch(checked = prefs.autoRetry, onCheckedChange = viewModel::setAutoRetry)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_completed_notif),
            trailing = {
                Switch(
                    checked = prefs.showCompletedNotification,
                    onCheckedChange = viewModel::setShowCompleted,
                )
            },
        )
        if (prefs.showCompletedNotification) {
            var dismissText by remember(prefs.autoDismissNotificationSeconds) {
                mutableStateOf(
                    if (prefs.autoDismissNotificationSeconds == 0) "" else prefs.autoDismissNotificationSeconds.toString(),
                )
            }
            OutlinedTextField(
                value = dismissText,
                onValueChange = {
                    dismissText = it
                    it.toIntOrNull()?.let(viewModel::setAutoDismissSeconds)
                },
                label = { Text(stringResource(R.string.settings_auto_dismiss)) },
                supportingText = { Text(stringResource(R.string.settings_auto_dismiss_sub)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_auto_remove_deleted),
            subtitle = stringResource(R.string.settings_auto_remove_deleted_sub),
            trailing = {
                Switch(
                    checked = prefs.autoRemoveDeletedFiles,
                    onCheckedChange = viewModel::setAutoRemoveDeletedFiles,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_remove_completed),
            subtitle = stringResource(R.string.settings_auto_remove_completed_sub),
            trailing = {
                Switch(
                    checked = prefs.autoRemoveCompletedDownloads,
                    onCheckedChange = viewModel::setAutoRemoveCompletedDownloads,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_do_not_download_web_pages),
            subtitle = stringResource(R.string.settings_do_not_download_web_pages_sub),
            trailing = {
                Switch(
                    checked = prefs.doNotDownloadWebPages,
                    onCheckedChange = viewModel::setDoNotDownloadWebPages,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_extract_archives),
            subtitle = stringResource(R.string.settings_auto_extract_archives_sub),
            trailing = {
                Switch(checked = prefs.autoExtractArchives, onCheckedChange = viewModel::setAutoExtractArchives)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_server_time),
            subtitle = stringResource(R.string.settings_server_time_sub),
            trailing = {
                Switch(
                    checked = prefs.useServerTimeForFileCreation,
                    onCheckedChange = viewModel::setUseServerTime,
                )
            },
        )
    }
}

@Composable
private fun CookieSection(viewModel: SettingsViewModel, onPick: () -> Unit) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_cookies))
        Text(
            stringResource(R.string.settings_cookies_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPick) { Text(stringResource(R.string.settings_import_cookies)) }
        }
        var domain by remember { mutableStateOf("") }
        var header by remember { mutableStateOf("") }
        OutlinedTextField(domain, { domain = it }, label = { Text(stringResource(R.string.settings_cookie_domain)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(header, { header = it }, label = { Text(stringResource(R.string.settings_cookie_header)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        TextButton(onClick = { viewModel.importCookieHeader(domain, header) }, enabled = domain.isNotBlank() && header.isNotBlank()) {
            Text(stringResource(R.string.settings_import_cookie_header))
        }
    }
}

@Composable
private fun SchedulerSection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_scheduler))
        Text(stringResource(R.string.settings_scheduler_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        var start by remember(prefs.scheduleStartMinutes) { mutableStateOf("%02d:%02d".format(prefs.scheduleStartMinutes / 60, prefs.scheduleStartMinutes % 60)) }
        var end by remember(prefs.scheduleEndMinutes) { mutableStateOf("%02d:%02d".format(prefs.scheduleEndMinutes / 60, prefs.scheduleEndMinutes % 60)) }
        val selectedMask = prefs.scheduleDaysMask
        val labels = listOf("M","T","W","T","F","S","S")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEachIndexed { index, label ->
                val selected = (selectedMask and (1 shl index)) != 0
                FilterChip(selected = selected, onClick = {
                    val next = if (selected) selectedMask and (1 shl index).inv() else selectedMask or (1 shl index)
                    val parseStart = parseTimeMinutes(start)
                    val parseEnd = parseTimeMinutes(end)
                    if (parseStart != null && parseEnd != null) viewModel.setSchedule(parseStart, parseEnd, next, prefs.scheduleWifiOnly)
                }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(start, { start = it }, label = { Text(stringResource(R.string.settings_schedule_start)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(end, { end = it }, label = { Text(stringResource(R.string.settings_schedule_end)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        SettingRow(
            title = stringResource(R.string.settings_schedule_wifi),
            subtitle = stringResource(R.string.settings_schedule_wifi_sub),
            trailing = { Switch(checked = prefs.scheduleWifiOnly, onCheckedChange = {
                val parseStart = parseTimeMinutes(start) ?: prefs.scheduleStartMinutes
                val parseEnd = parseTimeMinutes(end) ?: prefs.scheduleEndMinutes
                viewModel.setSchedule(parseStart, parseEnd, prefs.scheduleDaysMask, it)
            }) },
        )
        Button(onClick = {
            val a = parseTimeMinutes(start)
            val b = parseTimeMinutes(end)
            if (a != null && b != null) viewModel.setSchedule(a, b, prefs.scheduleDaysMask, prefs.scheduleWifiOnly)
        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_schedule_save)) }
    }
}

private fun parseTimeMinutes(value: String): Int? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
}

@Composable
private fun NetworkSection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_network))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        NetworkPolicy.entries.forEach { policy ->
            SettingRow(
                title = networkPolicyLabel(policy),
                subtitle = networkPolicySub(policy),
                trailing = {
                    Switch(
                        checked = prefs.networkPolicy == policy,
                        onCheckedChange = { enabled ->
                            if (enabled) viewModel.setNetworkPolicy(policy)
                        },
                    )
                },
            )
        }
    }
}

@Composable
private fun ProxySection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    val proxy = prefs.proxy
    VertexCard {
        SectionHeader(stringResource(R.string.settings_proxy))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp),
        ) {
            ProxyMode.entries.forEach { mode ->
                FilterChip(
                    selected = proxy.mode == mode,
                    onClick = { viewModel.setProxyMode(mode) },
                    label = { Text(proxyModeLabel(mode)) },
                )
            }
        }

        if (proxy.mode == ProxyMode.MANUAL) {
            Text(
                stringResource(R.string.settings_proxy_type),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 6.dp),
            ) {
                ProxyType.entries.forEach { type ->
                    FilterChip(
                        selected = proxy.type == type,
                        onClick = { viewModel.setProxyType(type) },
                        label = { Text(proxyTypeLabel(type)) },
                    )
                }
            }

            var host by remember(proxy.host) { mutableStateOf(proxy.host) }
            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    viewModel.setProxyHost(it)
                },
                label = { Text(stringResource(R.string.settings_proxy_host)) },
                supportingText = { Text(stringResource(R.string.settings_proxy_host_sub)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            var port by remember(proxy.port) { mutableStateOf(proxy.port.toString()) }
            OutlinedTextField(
                value = port,
                onValueChange = {
                    port = it
                    it.toIntOrNull()?.let(viewModel::setProxyPort)
                },
                label = { Text(stringResource(R.string.settings_proxy_port)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            var user by remember(proxy.username) { mutableStateOf(proxy.username.orEmpty()) }
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text(stringResource(R.string.settings_proxy_user)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            var pass by remember(proxy.password) { mutableStateOf(proxy.password.orEmpty()) }
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text(stringResource(R.string.settings_proxy_pass)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            TextButton(
                onClick = { viewModel.setProxyCredentials(user, pass) },
                enabled = host.isNotBlank() && port.toIntOrNull() != null && proxy.isUsable,
            ) {
                Text(stringResource(R.string.settings_proxy_apply))
            }
        } else {
            Text(
                stringResource(R.string.settings_proxy_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BatteryStorageSection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_battery))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        SettingRow(
            title = stringResource(R.string.settings_pause_low_battery),
            subtitle = stringResource(
                R.string.settings_pause_low_battery_sub,
                prefs.lowBatteryThresholdPercent,
            ),
            trailing = {
                Switch(
                    checked = prefs.pauseOnLowBattery,
                    onCheckedChange = viewModel::setPauseOnLowBattery,
                )
            },
        )
        if (prefs.pauseOnLowBattery) {
            Column {
                Text(
                    stringResource(
                        R.string.settings_battery_threshold,
                        prefs.lowBatteryThresholdPercent,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = prefs.lowBatteryThresholdPercent.toFloat(),
                    onValueChange = { viewModel.setLowBatteryThreshold(it.toInt()) },
                    valueRange = 5f..50f,
                )
            }
        }
        SettingRow(
            title = stringResource(R.string.settings_only_charging),
            subtitle = stringResource(R.string.settings_only_charging_sub),
            trailing = {
                Switch(
                    checked = prefs.downloadOnlyWhileCharging,
                    onCheckedChange = viewModel::setOnlyWhileCharging,
                )
            },
        )

        var storageText by remember(prefs.minFreeStorageMb) {
            mutableStateOf(prefs.minFreeStorageMb.toString())
        }
        OutlinedTextField(
            value = storageText,
            onValueChange = {
                storageText = it
                it.toLongOrNull()?.let { mb -> viewModel.setMinFreeStorage(mb) }
            },
            label = { Text(stringResource(R.string.settings_min_free_storage)) },
            supportingText = { Text(stringResource(R.string.settings_min_free_storage_sub)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
    }
}

@Composable
private fun PrivacySection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    onClearHistory: () -> Unit,
    onSetPin: () -> Unit,
) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_privacy))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        SettingRow(
            title = stringResource(R.string.settings_clipboard),
            subtitle = stringResource(R.string.settings_clipboard_sub),
            trailing = {
                Switch(
                    checked = prefs.clipboardSuggestionEnabled,
                    onCheckedChange = viewModel::setClipboardSuggestion,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_analytics),
            subtitle = stringResource(R.string.settings_analytics_sub),
            trailing = {
                Switch(checked = prefs.analyticsOptIn, onCheckedChange = viewModel::setAnalytics)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_crash),
            subtitle = stringResource(R.string.settings_crash_sub),
            trailing = {
                Switch(
                    checked = prefs.crashReportingOptIn,
                    onCheckedChange = viewModel::setCrashReporting,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_app_lock),
            subtitle = if (prefs.appLockMode.name == "NONE") stringResource(R.string.settings_app_lock_off) else stringResource(R.string.settings_app_lock_on),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onSetPin) { Text(stringResource(R.string.settings_set_pin)) }
                    if (prefs.appLockMode.name != "NONE") {
                        TextButton(onClick = viewModel::clearAppLock) { Text(stringResource(R.string.settings_disable_lock)) }
                    }
                }
            },
        )
        if (prefs.appLockMode.name != "NONE") {
            val biometricAvailable = BiometricManager.from(LocalContext.current).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
            ) == BiometricManager.BIOMETRIC_SUCCESS
            if (biometricAvailable) {
                SettingRow(
                    title = stringResource(R.string.settings_biometric),
                    subtitle = stringResource(R.string.settings_biometric_sub),
                    trailing = {
                        Switch(checked = prefs.appLockBiometric, onCheckedChange = viewModel::setAppLockBiometric)
                    },
                )
            }
        }

        HistoryRetentionSetting(prefs = prefs, viewModel = viewModel)

        SettingRow(
            title = stringResource(R.string.settings_clear_history),
            subtitle = stringResource(R.string.settings_clear_history_sub),
            trailing = {
                Button(onClick = onClearHistory) {
                    Text(stringResource(CommonR.string.action_confirm))
                }
            },
        )
    }
}

@Composable
private fun HistoryRetentionSetting(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
) {
    val options = listOf(
        0 to stringResource(R.string.settings_history_retention_forever),
        7 to stringResource(R.string.settings_history_retention_7),
        30 to stringResource(R.string.settings_history_retention_30),
        90 to stringResource(R.string.settings_history_retention_90),
        365 to stringResource(R.string.settings_history_retention_365),
    )
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(R.string.settings_history_retention), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.settings_history_retention_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(options.firstOrNull { it.first == prefs.historyRetentionDays }?.second ?: options.first().second)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (days, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            viewModel.setHistoryRetention(days)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PinSetupDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val valid = pin.length in 6..12 && pin.all(Char::isDigit) && pin == confirm
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_set_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.settings_pin_requirement),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = pin, onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) pin = it },
                    label = { Text(stringResource(R.string.settings_pin)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                )
                OutlinedTextField(
                    value = confirm, onValueChange = { if (it.length <= 12 && it.all(Char::isDigit)) confirm = it },
                    label = { Text(stringResource(R.string.settings_confirm_pin)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(pin) }, enabled = valid) { Text(stringResource(CommonR.string.action_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(CommonR.string.action_cancel)) } },
    )
}

@Composable
private fun AdvancedSection(prefs: UserPreferences, viewModel: SettingsViewModel) {
    VertexCard {
        SectionHeader(stringResource(R.string.settings_advanced))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        var userAgent by remember(prefs.userAgent) { mutableStateOf(prefs.userAgent) }
        OutlinedTextField(
            value = userAgent,
            onValueChange = {
                userAgent = it
                viewModel.setUserAgent(it)
            },
            label = { Text(stringResource(R.string.settings_user_agent)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        var connectTimeout by remember(prefs.connectTimeoutSeconds) {
            mutableStateOf(prefs.connectTimeoutSeconds.toString())
        }
        OutlinedTextField(
            value = connectTimeout,
            onValueChange = {
                connectTimeout = it
                it.toIntOrNull()?.let(viewModel::setConnectTimeout)
            },
            label = { Text(stringResource(R.string.settings_connect_timeout)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        var readTimeout by remember(prefs.readTimeoutSeconds) {
            mutableStateOf(prefs.readTimeoutSeconds.toString())
        }
        OutlinedTextField(
            value = readTimeout,
            onValueChange = {
                readTimeout = it
                it.toIntOrNull()?.let(viewModel::setReadTimeout)
            },
            label = { Text(stringResource(R.string.settings_read_timeout)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        var bufferKb by remember(prefs.bufferSizeKb) {
            mutableStateOf(prefs.bufferSizeKb.toString())
        }
        OutlinedTextField(
            value = bufferKb,
            onValueChange = {
                bufferKb = it
                it.toIntOrNull()?.let(viewModel::setBufferSize)
            },
            label = { Text(stringResource(R.string.settings_buffer)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        SettingRow(
            title = stringResource(R.string.settings_reduce_motion),
            subtitle = stringResource(R.string.settings_reduce_motion_sub),
            trailing = {
                Switch(
                    checked = prefs.reduceMotion,
                    onCheckedChange = viewModel::setReduceMotion,
                )
            },
        )
    }
}

@Composable
private fun themeLabel(mode: ThemeModePref): String = stringResource(
    when (mode) {
        ThemeModePref.SYSTEM -> R.string.settings_theme_system
        ThemeModePref.LIGHT -> R.string.settings_theme_light
        ThemeModePref.DARK -> R.string.settings_theme_dark
        ThemeModePref.OLED -> R.string.settings_theme_oled
    },
)

@Composable
private fun languageLabel(tag: String): String = when (tag) {
    "system" -> stringResource(R.string.settings_lang_system)
    "en" -> stringResource(R.string.settings_lang_en)
    "fa" -> stringResource(R.string.settings_lang_fa)
    else -> tag
}

@Composable
private fun conflictLabel(policy: ConflictPolicy): String = stringResource(
    when (policy) {
        ConflictPolicy.ASK -> R.string.settings_conflict_ask
        ConflictPolicy.AUTO_RENAME -> R.string.settings_conflict_rename
        ConflictPolicy.OVERWRITE -> R.string.settings_conflict_overwrite
    },
)

@Composable
private fun networkPolicyLabel(policy: NetworkPolicy): String = stringResource(
    when (policy) {
        NetworkPolicy.ANY -> R.string.settings_net_any
        NetworkPolicy.UNMETERED_ONLY -> R.string.settings_net_wifi
        NetworkPolicy.ANY_EXCEPT_ROAMING -> R.string.settings_net_roaming
    },
)

@Composable
private fun networkPolicySub(policy: NetworkPolicy): String = stringResource(
    when (policy) {
        NetworkPolicy.ANY -> R.string.settings_net_any_sub
        NetworkPolicy.UNMETERED_ONLY -> R.string.settings_net_wifi_sub
        NetworkPolicy.ANY_EXCEPT_ROAMING -> R.string.settings_net_roaming_sub
    },
)

@Composable
private fun proxyModeLabel(mode: ProxyMode): String = stringResource(
    when (mode) {
        ProxyMode.SYSTEM -> R.string.settings_proxy_system
        ProxyMode.NONE -> R.string.settings_proxy_none
        ProxyMode.MANUAL -> R.string.settings_proxy_manual
    },
)

@Composable
private fun proxyTypeLabel(type: ProxyType): String = stringResource(
    when (type) {
        ProxyType.HTTP -> R.string.settings_proxy_http
        ProxyType.HTTPS -> R.string.settings_proxy_https
        ProxyType.SOCKS5 -> R.string.settings_proxy_socks5
    },
)
