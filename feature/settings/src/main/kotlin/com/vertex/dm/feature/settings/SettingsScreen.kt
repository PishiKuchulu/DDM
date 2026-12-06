package com.vertex.dm.feature.settings

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.biometric.BiometricManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vertex.dm.core.common.AtelierAccent
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.common.cache.CacheLocationMode
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.update.AppUpdateController
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.designsystem.components.VertexCard
import com.vertex.dm.core.designsystem.theme.AtelierAccentPresets
import com.vertex.dm.core.designsystem.theme.VertexComponentSize
import com.vertex.dm.core.designsystem.theme.VertexSpacing
import com.vertex.dm.core.common.R as CommonR

/**
 * All settings sections: General, Downloads, Torrent, Scheduler, Cookies,
 * Network, Proxy, Battery & Storage, Privacy, Advanced, and Update.
 */
private const val SECTION_GENERAL = "general"
private const val SECTION_DOWNLOADS = "downloads"
private const val SECTION_TORRENT = "torrent"
private const val SECTION_SCHEDULER = "scheduler"
private const val SECTION_COOKIES = "cookies"
private const val SECTION_NETWORK = "network"
private const val SECTION_PROXY = "proxy"
private const val SECTION_BATTERY = "battery"
private const val SECTION_PRIVACY = "privacy"
private const val SECTION_ADVANCED = "advanced"
private const val SECTION_UPDATE = "update"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onAbout: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val cacheInfo by viewModel.cacheInfo.collectAsStateWithLifecycle()
    val cacheSizeBytes by viewModel.cacheSizeBytes.collectAsStateWithLifecycle()
    val cacheFolderFallbackActive by viewModel.cacheFolderFallbackActive.collectAsStateWithLifecycle()
    var expandedSections by rememberSaveable { mutableStateOf(listOf(SECTION_GENERAL)) }
    fun toggleSection(key: String) {
        expandedSections = if (key in expandedSections) expandedSections - key else expandedSections + key
    }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var showClearDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showVolumeDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    val cookiePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importCookies(uri) }

    val clearedMsg = stringResource(R.string.settings_history_cleared)
    val cookiesImportedPattern = stringResource(R.string.settings_cookies_imported)
    val cookiesNoneMsg = stringResource(R.string.settings_cookies_none)
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                SettingsEvent.HistoryCleared -> snackbar.showSnackbar(clearedMsg)
                is SettingsEvent.CookiesImported -> snackbar.showSnackbar(
                    if (event.count > 0) cookiesImportedPattern.format(event.count)
                    else cookiesNoneMsg,
                )
                is SettingsEvent.Error -> snackbar.showSnackbar(context.getString(event.messageRes))
                is SettingsEvent.CacheNotice -> snackbar.showSnackbar(event.message)
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.onDefaultFolderPicked(uri)
    }

    val cacheFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) viewModel.selectCustomCacheFolder(uri)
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
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GeneralSection(
                prefs,
                viewModel,
                onPickFolder = { folderPicker.launch(null) },
                expanded = SECTION_GENERAL in expandedSections,
                onToggle = { toggleSection(SECTION_GENERAL) },
            )
            DownloadsSection(
                prefs,
                viewModel,
                expanded = SECTION_DOWNLOADS in expandedSections,
                onToggle = { toggleSection(SECTION_DOWNLOADS) },
            )
            TorrentSection(
                prefs,
                viewModel,
                expanded = SECTION_TORRENT in expandedSections,
                onToggle = { toggleSection(SECTION_TORRENT) },
            )
            SchedulerSection(
                prefs,
                viewModel,
                expanded = SECTION_SCHEDULER in expandedSections,
                onToggle = { toggleSection(SECTION_SCHEDULER) },
            )
            CookieSection(
                viewModel,
                onPick = { cookiePicker.launch(arrayOf("text/plain", "text/*", "application/json")) },
                expanded = SECTION_COOKIES in expandedSections,
                onToggle = { toggleSection(SECTION_COOKIES) },
            )
            NetworkSection(
                prefs,
                viewModel,
                expanded = SECTION_NETWORK in expandedSections,
                onToggle = { toggleSection(SECTION_NETWORK) },
            )
            ProxySection(
                prefs,
                viewModel,
                expanded = SECTION_PROXY in expandedSections,
                onToggle = { toggleSection(SECTION_PROXY) },
            )
            BatteryStorageSection(
                prefs,
                viewModel,
                cacheInfo = cacheInfo,
                cacheSizeBytes = cacheSizeBytes,
                cacheFolderFallbackActive = cacheFolderFallbackActive,
                onChooseVolume = { showVolumeDialog = true },
                onChooseCacheFolder = { cacheFolderPicker.launch(null) },
                onClearCache = { showClearCacheDialog = true },
                expanded = SECTION_BATTERY in expandedSections,
                onToggle = { toggleSection(SECTION_BATTERY) },
            )
            PrivacySection(
                prefs,
                viewModel,
                onClearHistory = { showClearDialog = true },
                onSetPin = { showPinDialog = true },
                expanded = SECTION_PRIVACY in expandedSections,
                onToggle = { toggleSection(SECTION_PRIVACY) },
            )
            AdvancedSection(
                prefs,
                viewModel,
                expanded = SECTION_ADVANCED in expandedSections,
                onToggle = { toggleSection(SECTION_ADVANCED) },
            )
            UpdateSection(
                state = updateState,
                controller = viewModel.updateController,
                expanded = SECTION_UPDATE in expandedSections,
                onToggle = { toggleSection(SECTION_UPDATE) },
            )
            TextButton(onClick = onAbout, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.settings_about))
            }
            // Clears the shell FAB (End) above the bottom nav.
            Spacer(Modifier.height(88.dp))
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

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            title = { Text(stringResource(R.string.settings_cache_clear)) },
            text = { Text(stringResource(R.string.settings_cache_clear_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearCacheDialog = false
                    viewModel.clearCache()
                }) { Text(stringResource(CommonR.string.action_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }

    if (showVolumeDialog) {
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { showVolumeDialog = false },
            title = { Text(stringResource(R.string.settings_cache_volume_title)) },
            text = {
                Column {
                    if (cacheInfo.volumes.isEmpty()) {
                        Text(stringResource(R.string.settings_cache_no_volumes))
                    }
                    cacheInfo.volumes.forEach { volume ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectCustomCacheRoot(volume.path)
                                    showVolumeDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(volume.path, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    stringResource(
                                        R.string.settings_cache_free,
                                        Formatter.formatShortFileSize(context, volume.freeBytes),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVolumeDialog = false }) {
                    Text(stringResource(CommonR.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(top = 4.dp),
    )
}

@Composable
private fun AccordionCard(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "accordionChevron",
    )
    VertexCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = title, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionHeader(title, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.rotate(chevronRotation),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                content()
            }
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String? = null,
    toggleChecked: Boolean? = null,
    onToggleChange: ((Boolean) -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val switchOn = stringResource(R.string.settings_switch_on)
    val switchOff = stringResource(R.string.settings_switch_off)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VertexSpacing.xxs)
            .heightIn(min = VertexComponentSize.minTouchTarget)
            .then(
                if (toggleChecked != null && onToggleChange != null) {
                    Modifier
                        .toggleable(
                            value = toggleChecked,
                            role = Role.Switch,
                            onValueChange = onToggleChange,
                        )
                        .semantics {
                            stateDescription =
                                if (toggleChecked) switchOn else switchOff
                        }
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VertexSpacing.xxs),
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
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
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AccordionCard(
        title = stringResource(R.string.settings_general),
        expanded = expanded,
        onToggle = onToggle,
    ) {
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
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                )
            }
        }

        Text(
            stringResource(R.string.settings_accent),
            style = MaterialTheme.typography.bodyMedium,
        )
        // Accent is inert while dynamic color is on (the theme ignores it),
        // so grey the row out and say why instead of offering dead choices.
        val accentDisabled = prefs.useDynamicColor
        if (accentDisabled) {
            Text(
                stringResource(R.string.settings_accent_dynamic_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = VertexSpacing.xxs),
        ) {
            AtelierAccent.entries.forEach { accent ->
                val preset = AtelierAccentPresets[accent]
                // Same swatch as Anvex: the preset's light gradient start.
                val dot = preset?.gradStartLight ?: MaterialTheme.colorScheme.primary
                val selected = accent == prefs.accent
                val description = "${stringResource(R.string.settings_accent)}: ${accentLabel(accent)}"
                Box(
                    modifier = Modifier.size(40.dp).clip(CircleShape)
                        .then(
                            if (selected) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable(
                            enabled = !accentDisabled,
                            role = Role.RadioButton,
                        ) { viewModel.setAccent(accent) }
                        .semantics {
                            contentDescription = description
                            this.selected = selected
                        }
                        .then(if (accentDisabled) Modifier.alpha(0.4f) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.size(24.dp).clip(CircleShape).background(dot),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = androidx.compose.ui.graphics.Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        SettingRow(
            title = stringResource(R.string.settings_dynamic_color),
            subtitle = stringResource(R.string.settings_dynamic_color_sub),
            toggleChecked = prefs.useDynamicColor,
            onToggleChange = viewModel::setDynamicColor,
            trailing = {
                Switch(
                    checked = prefs.useDynamicColor,
                    onCheckedChange = null,
                )
            },
        )

        SettingRow(
            title = stringResource(R.string.settings_language),
            subtitle = languageLabel(prefs.languageTag),
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    LanguageChip("system", stringResource(R.string.settings_lang_system), prefs, viewModel)
                    LanguageChip("en", stringResource(R.string.settings_lang_en), prefs, viewModel)
                    LanguageChip("fa", stringResource(R.string.settings_lang_fa), prefs, viewModel)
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
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .padding(vertical = 6.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            ConflictPolicy.entries.forEach { policy ->
                FilterChip(
                    selected = prefs.filenameConflictPolicy == policy,
                    onClick = { viewModel.setConflictPolicy(policy) },
                    label = { Text(conflictLabel(policy)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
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
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
    )
}

@Composable
private fun DownloadsSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val speedCommitted =
        if (prefs.globalSpeedLimitBps == 0L) "" else (prefs.globalSpeedLimitBps / 1024).toString()
    var speedText by remember(prefs.globalSpeedLimitBps) { mutableStateOf(speedCommitted) }
    var speedError by remember { mutableStateOf(false) }
    val dismissCommitted =
        if (prefs.autoDismissNotificationSeconds == 0) "" else prefs.autoDismissNotificationSeconds.toString()
    var dismissText by remember(prefs.autoDismissNotificationSeconds) { mutableStateOf(dismissCommitted) }
    var dismissError by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Numeric fields commit on Done / focus loss only: a blank field restores
    // the committed value instead of mapping to 0, and invalid input shows
    // an inline error while the typed value is kept.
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
        viewModel.setGlobalSpeedLimit(parsed)
        focusManager.clearFocus()
    }
    fun commitDismiss() {
        if (dismissText.isBlank()) {
            dismissText = dismissCommitted
            dismissError = false
            return
        }
        val parsed = dismissText.toIntOrNull()
        if (parsed == null || parsed < 0) {
            dismissError = true
            return
        }
        dismissError = false
        viewModel.setAutoDismissSeconds(parsed)
        focusManager.clearFocus()
    }
    AccordionCard(
        title = stringResource(R.string.settings_downloads),
        expanded = expanded,
        onToggle = onToggle,
    ) {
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

        OutlinedTextField(
            value = speedText,
            onValueChange = {
                speedText = it
                speedError = false
            },
            label = { Text(stringResource(R.string.settings_global_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (speedError) R.string.settings_invalid_number
                        else R.string.settings_global_limit_sub,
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

        SettingRow(
            title = stringResource(R.string.settings_auto_resume),
            subtitle = stringResource(R.string.settings_auto_resume_sub),
            toggleChecked = prefs.autoResume,
            onToggleChange = viewModel::setAutoResume,
            trailing = {
                Switch(checked = prefs.autoResume, onCheckedChange = null)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_retry),
            subtitle = stringResource(R.string.settings_auto_retry_sub, prefs.defaultMaxRetries),
            toggleChecked = prefs.autoRetry,
            onToggleChange = viewModel::setAutoRetry,
            trailing = {
                Switch(checked = prefs.autoRetry, onCheckedChange = null)
            },
        )
        if (prefs.autoRetry) {
            Column {
                Text(
                    stringResource(R.string.settings_auto_retry_sub, prefs.defaultMaxRetries),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = prefs.defaultMaxRetries.toFloat(),
                    onValueChange = { viewModel.setDefaultMaxRetries(it.toInt()) },
                    valueRange = 0f..20f,
                    steps = 19,
                )
            }
        }
        SettingRow(
            title = stringResource(R.string.settings_completed_notif),
            toggleChecked = prefs.showCompletedNotification,
            onToggleChange = viewModel::setShowCompleted,
            trailing = {
                Switch(
                    checked = prefs.showCompletedNotification,
                    onCheckedChange = null,
                )
            },
        )
        if (prefs.showCompletedNotification) {
            OutlinedTextField(
                value = dismissText,
                onValueChange = {
                    dismissText = it
                    dismissError = false
                },
                label = { Text(stringResource(R.string.settings_auto_dismiss)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (dismissError) R.string.settings_invalid_number
                            else R.string.settings_auto_dismiss_sub,
                        ),
                    )
                },
                isError = dismissError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { commitDismiss() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (!it.isFocused && dismissText != dismissCommitted) commitDismiss()
                    },
                singleLine = true,
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_auto_remove_deleted),
            subtitle = stringResource(R.string.settings_auto_remove_deleted_sub),
            toggleChecked = prefs.autoRemoveDeletedFiles,
            onToggleChange = viewModel::setAutoRemoveDeletedFiles,
            trailing = {
                Switch(
                    checked = prefs.autoRemoveDeletedFiles,
                    onCheckedChange = null,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_remove_completed),
            subtitle = stringResource(R.string.settings_auto_remove_completed_sub),
            toggleChecked = prefs.autoRemoveCompletedDownloads,
            onToggleChange = viewModel::setAutoRemoveCompletedDownloads,
            trailing = {
                Switch(
                    checked = prefs.autoRemoveCompletedDownloads,
                    onCheckedChange = null,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_do_not_download_web_pages),
            subtitle = stringResource(R.string.settings_do_not_download_web_pages_sub),
            toggleChecked = prefs.doNotDownloadWebPages,
            onToggleChange = viewModel::setDoNotDownloadWebPages,
            trailing = {
                Switch(
                    checked = prefs.doNotDownloadWebPages,
                    onCheckedChange = null,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_auto_extract_archives),
            subtitle = stringResource(R.string.settings_auto_extract_archives_sub),
            toggleChecked = prefs.autoExtractArchives,
            onToggleChange = viewModel::setAutoExtractArchives,
            trailing = {
                Switch(checked = prefs.autoExtractArchives, onCheckedChange = null)
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_server_time),
            subtitle = stringResource(R.string.settings_server_time_sub),
            toggleChecked = prefs.useServerTimeForFileCreation,
            onToggleChange = viewModel::setUseServerTime,
            trailing = {
                Switch(
                    checked = prefs.useServerTimeForFileCreation,
                    onCheckedChange = null,
                )
            },
        )
    }
}

@Composable
private fun CookieSection(
    viewModel: SettingsViewModel,
    onPick: () -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    var domain by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }
    AccordionCard(
        title = stringResource(R.string.settings_cookies),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Text(
            stringResource(R.string.settings_cookies_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onPick) { Text(stringResource(R.string.settings_import_cookies)) }
        }
        OutlinedTextField(domain, { domain = it }, label = { Text(stringResource(R.string.settings_cookie_domain)) }, textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr), modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(header, { header = it }, label = { Text(stringResource(R.string.settings_cookie_header)) }, textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr), modifier = Modifier.fillMaxWidth(), singleLine = true)
        TextButton(onClick = { viewModel.importCookieHeader(domain, header) }, enabled = domain.isNotBlank() && header.isNotBlank()) {
            Text(stringResource(R.string.settings_import_cookie_header))
        }
    }
}

@Composable
private fun TorrentSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val ratioCommitted =
        if (prefs.seedRatioLimit > 0f) prefs.seedRatioLimit.toString() else ""
    val timeCommitted =
        if (prefs.seedTimeLimitMinutes > 0L) prefs.seedTimeLimitMinutes.toString() else ""
    var ratioText by remember(prefs.seedRatioLimit) { mutableStateOf(ratioCommitted) }
    var timeText by remember(prefs.seedTimeLimitMinutes) { mutableStateOf(timeCommitted) }
    var seedError by remember { mutableStateOf(false) }
    val uploadCommitted =
        if (prefs.torrentUploadLimitBps > 0L) (prefs.torrentUploadLimitBps / 1024).toString() else ""
    var uploadText by remember(prefs.torrentUploadLimitBps) { mutableStateOf(uploadCommitted) }
    var uploadError by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    fun commitSeedLimits() {
        val ratio = if (ratioText.isBlank()) prefs.seedRatioLimit else ratioText.toFloatOrNull()
        val time = if (timeText.isBlank()) prefs.seedTimeLimitMinutes else timeText.toLongOrNull()
        if (ratio == null || ratio < 0f || time == null || time < 0L) {
            seedError = true
            return
        }
        seedError = false
        viewModel.setSeedRatioLimit(ratio)
        viewModel.setSeedTimeLimitMinutes(time)
        focusManager.clearFocus()
    }
    fun commitUploadLimit() {
        val kbps = if (uploadText.isBlank()) prefs.torrentUploadLimitBps / 1024
            else uploadText.toLongOrNull()
        if (kbps == null || kbps < 0L) {
            uploadError = true
            return
        }
        uploadError = false
        viewModel.setTorrentUploadLimitBps(kbps * 1024)
        focusManager.clearFocus()
    }
    AccordionCard(
        title = stringResource(R.string.settings_torrent),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        SettingRow(
            title = stringResource(R.string.settings_seed_enabled),
            subtitle = stringResource(R.string.settings_seed_enabled_sub),
            toggleChecked = prefs.seedEnabled,
            onToggleChange = viewModel::setSeedEnabled,
            trailing = {
                Switch(
                    checked = prefs.seedEnabled,
                    onCheckedChange = null,
                )
            },
        )
        SettingRow(
            title = stringResource(R.string.settings_torrent_dht_enabled),
            subtitle = stringResource(R.string.settings_torrent_dht_enabled_sub),
            toggleChecked = prefs.torrentDhtEnabled,
            onToggleChange = viewModel::setTorrentDhtEnabled,
            trailing = {
                Switch(
                    checked = prefs.torrentDhtEnabled,
                    onCheckedChange = null,
                )
            },
        )
        OutlinedTextField(
            value = ratioText,
            onValueChange = {
                ratioText = it
                seedError = false
            },
            label = { Text(stringResource(R.string.settings_seed_ratio_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (seedError) R.string.settings_invalid_number
                        else R.string.settings_seed_ratio_hint,
                    ),
                )
            },
            isError = seedError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitSeedLimits() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused &&
                        (ratioText != ratioCommitted || timeText != timeCommitted)
                    ) commitSeedLimits()
                },
            singleLine = true,
        )
        OutlinedTextField(
            value = timeText,
            onValueChange = {
                timeText = it
                seedError = false
            },
            label = { Text(stringResource(R.string.settings_seed_time_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (seedError) R.string.settings_invalid_number
                        else R.string.settings_seed_time_hint,
                    ),
                )
            },
            isError = seedError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitSeedLimits() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused &&
                        (ratioText != ratioCommitted || timeText != timeCommitted)
                    ) commitSeedLimits()
                },
            singleLine = true,
        )
        OutlinedTextField(
            value = uploadText,
            onValueChange = {
                uploadText = it
                uploadError = false
            },
            label = { Text(stringResource(R.string.settings_torrent_upload_limit)) },
            supportingText = {
                Text(
                    stringResource(
                        if (uploadError) R.string.settings_invalid_number
                        else R.string.settings_torrent_upload_limit_hint,
                    ),
                )
            },
            isError = uploadError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitUploadLimit() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused && uploadText != uploadCommitted) commitUploadLimit()
                },
            singleLine = true,
        )
    }
}

@Composable
private fun SchedulerSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    var start by remember(prefs.scheduleStartMinutes) { mutableStateOf("%02d:%02d".format(prefs.scheduleStartMinutes / 60, prefs.scheduleStartMinutes % 60)) }
    var end by remember(prefs.scheduleEndMinutes) { mutableStateOf("%02d:%02d".format(prefs.scheduleEndMinutes / 60, prefs.scheduleEndMinutes % 60)) }
    var timeError by remember { mutableStateOf(false) }
    AccordionCard(
        title = stringResource(R.string.settings_scheduler),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Text(stringResource(R.string.settings_scheduler_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        val selectedMask = prefs.scheduleDaysMask
        val labels = listOf(
            stringResource(R.string.settings_weekday_mon),
            stringResource(R.string.settings_weekday_tue),
            stringResource(R.string.settings_weekday_wed),
            stringResource(R.string.settings_weekday_thu),
            stringResource(R.string.settings_weekday_fri),
            stringResource(R.string.settings_weekday_sat),
            stringResource(R.string.settings_weekday_sun),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            labels.forEachIndexed { index, label ->
                val selected = (selectedMask and (1 shl index)) != 0
                FilterChip(
                    selected = selected,
                    onClick = {
                        val next = if (selected) selectedMask and (1 shl index).inv() else selectedMask or (1 shl index)
                        val parseStart = parseTimeMinutes(start)
                        val parseEnd = parseTimeMinutes(end)
                        if (parseStart != null && parseEnd != null) {
                            timeError = false
                            viewModel.setSchedule(parseStart, parseEnd, next, prefs.scheduleWifiOnly)
                        } else {
                            timeError = true
                        }
                    },
                    label = { Text(label) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                start,
                {
                    start = it
                    timeError = false
                },
                label = { Text(stringResource(R.string.settings_schedule_start)) },
                isError = timeError,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                end,
                {
                    end = it
                    timeError = false
                },
                label = { Text(stringResource(R.string.settings_schedule_end)) },
                isError = timeError,
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        if (timeError) {
            Text(
                stringResource(R.string.settings_invalid_time),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        SettingRow(
            title = stringResource(R.string.settings_schedule_wifi),
            subtitle = stringResource(R.string.settings_schedule_wifi_sub),
            toggleChecked = prefs.scheduleWifiOnly,
            onToggleChange = {
                val parseStart = parseTimeMinutes(start) ?: prefs.scheduleStartMinutes
                val parseEnd = parseTimeMinutes(end) ?: prefs.scheduleEndMinutes
                viewModel.setSchedule(parseStart, parseEnd, prefs.scheduleDaysMask, it)
            },
            trailing = { Switch(checked = prefs.scheduleWifiOnly, onCheckedChange = null) },
        )
        Button(onClick = {
            val a = parseTimeMinutes(start)
            val b = parseTimeMinutes(end)
            if (a != null && b != null) {
                timeError = false
                viewModel.setSchedule(a, b, prefs.scheduleDaysMask, prefs.scheduleWifiOnly)
            } else {
                timeError = true
            }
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
private fun NetworkSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AccordionCard(
        title = stringResource(R.string.settings_network),
        expanded = expanded,
        onToggle = onToggle,
    ) {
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
private fun ProxySection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val proxy = prefs.proxy
    var host by remember(proxy.host) { mutableStateOf(proxy.host) }
    var port by remember(proxy.port) { mutableStateOf(proxy.port.toString()) }
    var portError by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val portCommitted = proxy.port.toString()
    fun commitPort() {
        if (port.isBlank()) {
            port = portCommitted
            portError = false
            return
        }
        val parsed = port.toIntOrNull()
        if (parsed == null || parsed !in 1..65535) {
            portError = true
            return
        }
        portError = false
        viewModel.setProxyPort(parsed)
        focusManager.clearFocus()
    }
    var user by remember(proxy.username) { mutableStateOf(proxy.username.orEmpty()) }
    var pass by remember(proxy.password) { mutableStateOf(proxy.password.orEmpty()) }
    AccordionCard(
        title = stringResource(R.string.settings_proxy),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .padding(vertical = 6.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            ProxyMode.entries.forEach { mode ->
                FilterChip(
                    selected = proxy.mode == mode,
                    onClick = { viewModel.setProxyMode(mode) },
                    label = { Text(proxyModeLabel(mode)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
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
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
            ) {
                ProxyType.entries.forEach { type ->
                    FilterChip(
                        selected = proxy.type == type,
                        onClick = { viewModel.setProxyType(type) },
                        label = { Text(proxyTypeLabel(type)) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    )
                }
            }

            OutlinedTextField(
                value = host,
                onValueChange = {
                    host = it
                    viewModel.setProxyHost(it)
                },
                label = { Text(stringResource(R.string.settings_proxy_host)) },
                supportingText = { Text(stringResource(R.string.settings_proxy_host_sub)) },
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            OutlinedTextField(
                value = port,
                onValueChange = {
                    port = it
                    portError = false
                },
                label = { Text(stringResource(R.string.settings_proxy_port)) },
                supportingText = {
                    if (portError) {
                        Text(stringResource(R.string.settings_invalid_number))
                    }
                },
                isError = portError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { commitPort() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged {
                        if (!it.isFocused && port != portCommitted) commitPort()
                    },
                singleLine = true,
            )

            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text(stringResource(R.string.settings_proxy_user)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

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
private fun BatteryStorageSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    cacheInfo: CacheInfo,
    cacheSizeBytes: Long,
    cacheFolderFallbackActive: Boolean,
    onChooseVolume: () -> Unit,
    onChooseCacheFolder: () -> Unit,
    onClearCache: () -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    var storageText by remember(prefs.minFreeStorageMb) {
        mutableStateOf(prefs.minFreeStorageMb.toString())
    }
    var storageError by remember { mutableStateOf(false) }
    val storageCommitted = prefs.minFreeStorageMb.toString()
    val focusManager = LocalFocusManager.current
    fun commitStorage() {
        if (storageText.isBlank()) {
            storageText = storageCommitted
            storageError = false
            return
        }
        val parsed = storageText.toLongOrNull()
        if (parsed == null || parsed < 0L) {
            storageError = true
            return
        }
        storageError = false
        viewModel.setMinFreeStorage(parsed)
        focusManager.clearFocus()
    }
    val context = LocalContext.current
    LaunchedEffect(expanded) {
        if (expanded) {
            viewModel.refreshCacheSize()
            viewModel.refreshCacheFolderState()
        }
    }
    AccordionCard(
        title = stringResource(R.string.settings_battery),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        SettingRow(
            title = stringResource(R.string.settings_pause_low_battery),
            subtitle = stringResource(
                R.string.settings_pause_low_battery_sub,
                prefs.lowBatteryThresholdPercent,
            ),
            toggleChecked = prefs.pauseOnLowBattery,
            onToggleChange = viewModel::setPauseOnLowBattery,
            trailing = {
                Switch(
                    checked = prefs.pauseOnLowBattery,
                    onCheckedChange = null,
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
            toggleChecked = prefs.downloadOnlyWhileCharging,
            onToggleChange = viewModel::setOnlyWhileCharging,
            trailing = {
                Switch(
                    checked = prefs.downloadOnlyWhileCharging,
                    onCheckedChange = null,
                )
            },
        )

        OutlinedTextField(
            value = storageText,
            onValueChange = {
                storageText = it
                storageError = false
            },
            label = { Text(stringResource(R.string.settings_min_free_storage)) },
            supportingText = {
                Text(
                    stringResource(
                        if (storageError) R.string.settings_invalid_number
                        else R.string.settings_min_free_storage_sub,
                    ),
                )
            },
            isError = storageError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commitStorage() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused && storageText != storageCommitted) commitStorage()
                },
            singleLine = true,
        )

        Text(
            stringResource(R.string.settings_cache_location),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            stringResource(R.string.settings_cache_location_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingRow(
            title = cacheInfo.rootPath,
            subtitle = stringResource(
                R.string.settings_cache_free,
                Formatter.formatShortFileSize(context, cacheInfo.rootFreeBytes),
            ),
        )
        if (cacheInfo.mode == CacheLocationMode.CUSTOM && !cacheInfo.customUsable) {
            Text(
                stringResource(R.string.settings_cache_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            CacheLocationMode.entries.forEach { mode ->
                FilterChip(
                    selected = cacheInfo.mode == mode,
                    onClick = {
                        if (mode == CacheLocationMode.CUSTOM) onChooseVolume()
                        else viewModel.setCacheLocation(mode)
                    },
                    label = { Text(cacheModeLabel(mode)) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                )
            }
        }
        if (cacheInfo.mode == CacheLocationMode.CUSTOM) {
            SettingRow(
                title = cacheInfo.customPath
                    ?: stringResource(R.string.settings_cache_no_volume),
                subtitle = stringResource(R.string.settings_cache_custom_sub),
                trailing = {
                    TextButton(onClick = onChooseVolume) {
                        Text(stringResource(R.string.settings_cache_choose_volume))
                    }
                },
            )
        }
        Text(
            stringResource(R.string.settings_cache_folder),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            stringResource(R.string.settings_cache_folder_sub),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingRow(
            title = cacheInfo.customFolderDisplayName
                ?: stringResource(R.string.settings_cache_folder_none),
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onChooseCacheFolder) {
                        Text(stringResource(R.string.settings_cache_folder_choose))
                    }
                    if (cacheInfo.customFolderUri != null) {
                        TextButton(onClick = { viewModel.clearCustomCacheFolder() }) {
                            Text(stringResource(R.string.settings_cache_folder_remove))
                        }
                    }
                }
            },
        )
        if (cacheInfo.customFolderUri != null && cacheFolderFallbackActive) {
            Text(
                stringResource(R.string.settings_cache_folder_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        SettingRow(
            title = stringResource(
                R.string.settings_cache_size,
                Formatter.formatShortFileSize(context, cacheSizeBytes),
            ),
            subtitle = stringResource(R.string.settings_cache_size_sub),
            trailing = {
                Button(onClick = onClearCache) {
                    Text(stringResource(R.string.settings_cache_clear))
                }
            },
        )
    }
}

@Composable
private fun PrivacySection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    onClearHistory: () -> Unit,
    onSetPin: () -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AccordionCard(
        title = stringResource(R.string.settings_privacy),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        SettingRow(
            title = stringResource(R.string.settings_clipboard),
            subtitle = stringResource(R.string.settings_clipboard_sub),
            toggleChecked = prefs.clipboardSuggestionEnabled,
            onToggleChange = viewModel::setClipboardSuggestion,
            trailing = {
                Switch(
                    checked = prefs.clipboardSuggestionEnabled,
                    onCheckedChange = null,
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
                    toggleChecked = prefs.appLockBiometric,
                    onToggleChange = viewModel::setAppLockBiometric,
                    trailing = {
                        Switch(checked = prefs.appLockBiometric, onCheckedChange = null)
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
private fun AdvancedSection(
    prefs: UserPreferences,
    viewModel: SettingsViewModel,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    var userAgent by remember(prefs.userAgent) { mutableStateOf(prefs.userAgent) }
    var connectTimeout by remember(prefs.connectTimeoutSeconds) {
        mutableStateOf(prefs.connectTimeoutSeconds.toString())
    }
    var connectError by remember { mutableStateOf(false) }
    val connectCommitted = prefs.connectTimeoutSeconds.toString()
    var readTimeout by remember(prefs.readTimeoutSeconds) {
        mutableStateOf(prefs.readTimeoutSeconds.toString())
    }
    var readError by remember { mutableStateOf(false) }
    val readCommitted = prefs.readTimeoutSeconds.toString()
    var bufferKb by remember(prefs.bufferSizeKb) {
        mutableStateOf(prefs.bufferSizeKb.toString())
    }
    var bufferError by remember { mutableStateOf(false) }
    val bufferCommitted = prefs.bufferSizeKb.toString()
    val focusManager = LocalFocusManager.current
    fun commitInt(
        text: String,
        committed: String,
        setError: (Boolean) -> Unit,
        onValid: (Int) -> Unit,
        reset: (String) -> Unit,
    ) {
        if (text.isBlank()) {
            reset(committed)
            setError(false)
            return
        }
        val parsed = text.toIntOrNull()
        if (parsed == null || parsed < 0) {
            setError(true)
            return
        }
        setError(false)
        onValid(parsed)
        focusManager.clearFocus()
    }
    AccordionCard(
        title = stringResource(R.string.settings_advanced),
        expanded = expanded,
        onToggle = onToggle,
    ) {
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

        OutlinedTextField(
            value = connectTimeout,
            onValueChange = {
                connectTimeout = it
                connectError = false
            },
            label = { Text(stringResource(R.string.settings_connect_timeout)) },
            supportingText = {
                if (connectError) Text(stringResource(R.string.settings_invalid_number))
            },
            isError = connectError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                commitInt(
                    connectTimeout,
                    connectCommitted,
                    { connectError = it },
                    viewModel::setConnectTimeout,
                ) { connectTimeout = it }
            }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused && connectTimeout != connectCommitted) {
                        commitInt(
                            connectTimeout,
                            connectCommitted,
                            { connectError = it },
                            viewModel::setConnectTimeout,
                        ) { connectTimeout = it }
                    }
                },
            singleLine = true,
        )

        OutlinedTextField(
            value = readTimeout,
            onValueChange = {
                readTimeout = it
                readError = false
            },
            label = { Text(stringResource(R.string.settings_read_timeout)) },
            supportingText = {
                if (readError) Text(stringResource(R.string.settings_invalid_number))
            },
            isError = readError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                commitInt(
                    readTimeout,
                    readCommitted,
                    { readError = it },
                    viewModel::setReadTimeout,
                ) { readTimeout = it }
            }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused && readTimeout != readCommitted) {
                        commitInt(
                            readTimeout,
                            readCommitted,
                            { readError = it },
                            viewModel::setReadTimeout,
                        ) { readTimeout = it }
                    }
                },
            singleLine = true,
        )

        OutlinedTextField(
            value = bufferKb,
            onValueChange = {
                bufferKb = it
                bufferError = false
            },
            label = { Text(stringResource(R.string.settings_buffer)) },
            supportingText = {
                if (bufferError) Text(stringResource(R.string.settings_invalid_number))
            },
            isError = bufferError,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = {
                commitInt(
                    bufferKb,
                    bufferCommitted,
                    { bufferError = it },
                    viewModel::setBufferSize,
                ) { bufferKb = it }
            }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (!it.isFocused && bufferKb != bufferCommitted) {
                        commitInt(
                            bufferKb,
                            bufferCommitted,
                            { bufferError = it },
                            viewModel::setBufferSize,
                        ) { bufferKb = it }
                    }
                },
            singleLine = true,
        )

        SettingRow(
            title = stringResource(R.string.settings_reduce_motion),
            subtitle = stringResource(R.string.settings_reduce_motion_sub),
            toggleChecked = prefs.reduceMotion,
            onToggleChange = viewModel::setReduceMotion,
            trailing = {
                Switch(
                    checked = prefs.reduceMotion,
                    onCheckedChange = null,
                )
            },
        )
    }
}

/**
 * 10th section (11th with the torrent section): manual update check.
 * No text fields here, so the accordion hoist rule is trivially met.
 * Shares the [AppUpdateController] state machine with the launch dialog —
 * a download started here is visible (and cancellable) there and vice
 * versa.
 */
@Composable
private fun UpdateSection(
    state: AppUpdateController.State,
    controller: AppUpdateController,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    AccordionCard(
        title = stringResource(R.string.settings_update),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        Text(
            stringResource(
                R.string.settings_update_current,
                controller.currentVersion,
                controller.currentVersionCode,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        when (state) {
            AppUpdateController.State.Idle -> {
                Button(onClick = { controller.check() }) {
                    Text(stringResource(R.string.settings_update_check))
                }
            }
            AppUpdateController.State.Checking -> {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.settings_update_checking),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppUpdateController.State.UpToDate -> {
                Text(
                    stringResource(R.string.settings_update_up_to_date),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { controller.check() }) {
                    Text(stringResource(R.string.settings_update_check))
                }
            }
            is AppUpdateController.State.Available -> {
                Text(
                    stringResource(R.string.settings_update_available, state.info.version),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { controller.download(state.info) }) {
                    Text(stringResource(R.string.settings_update_download))
                }
            }
            is AppUpdateController.State.Downloading -> {
                val fraction = if (state.total > 0) {
                    (state.downloaded.toFloat() / state.total).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.settings_update_downloading, (fraction * 100).toInt()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { controller.cancelDownload() }) {
                    Text(stringResource(R.string.settings_update_cancel))
                }
            }
            is AppUpdateController.State.Downloaded -> {
                Text(
                    stringResource(R.string.settings_update_downloaded),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = { controller.install(state.file) }) {
                    Text(stringResource(R.string.settings_update_install))
                }
            }
            is AppUpdateController.State.Failed -> {
                Text(
                    stringResource(R.string.settings_update_failed, state.message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { controller.check() }) {
                    Text(stringResource(R.string.settings_update_check))
                }
            }
        }
    }
}

@Composable
private fun cacheModeLabel(mode: CacheLocationMode): String = stringResource(
    when (mode) {
        CacheLocationMode.INTERNAL -> R.string.settings_cache_internal
        CacheLocationMode.EXTERNAL -> R.string.settings_cache_external
        CacheLocationMode.CUSTOM -> R.string.settings_cache_custom
    },
)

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
private fun accentLabel(accent: AtelierAccent): String = stringResource(
    when (accent) {
        AtelierAccent.ORANGE -> R.string.settings_accent_orange
        AtelierAccent.BLUE -> R.string.settings_accent_blue
        AtelierAccent.GREEN -> R.string.settings_accent_green
        AtelierAccent.VIOLET -> R.string.settings_accent_violet
        AtelierAccent.ROSE -> R.string.settings_accent_rose
        AtelierAccent.TEAL -> R.string.settings_accent_teal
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
