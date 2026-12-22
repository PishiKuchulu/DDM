package com.vertex.dm.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vertex_settings",
)

/**
 * Single DataStore-backed owner of user preferences. All writes are suspend and
 * the [preferences] flow is the source of truth for settings UI and the engine.
 */
@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secretStore: EncryptedSecretStore,
) {

    private val migrationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        migrateLegacyProxyPassword()
        migrateLegacyAppLockCredentials()
    }

    private fun migrateLegacyProxyPassword() {
        migrationScope.launch {
            runCatching {
                context.settingsDataStore.edit { prefs ->
                    val raw = prefs[Keys.PROXY_PASSWORD] ?: return@edit
                    if (secretStore.isEncrypted(raw)) return@edit
                    if (raw.isBlank()) {
                        prefs.remove(Keys.PROXY_PASSWORD)
                        return@edit
                    }
                    runCatching { secretStore.encrypt(raw) }
                        .onSuccess { encrypted -> prefs[Keys.PROXY_PASSWORD] = encrypted }
                        .onFailure { prefs.remove(Keys.PROXY_PASSWORD) }
                }
            }
        }
    }


    private fun migrateLegacyAppLockCredentials() {
        migrationScope.launch {
            runCatching {
                context.settingsDataStore.edit { prefs ->
                    if (prefs[Keys.APP_LOCK_PIN_RECORD] != null) return@edit
                    val salt = prefs[Keys.APP_LOCK_PIN_SALT] ?: return@edit
                    val verifier = prefs[Keys.APP_LOCK_PIN_VERIFIER] ?: return@edit
                    val payload = salt + RECORD_SEPARATOR + verifier
                    runCatching { secretStore.encryptAppLock(payload) }
                        .onSuccess { encrypted ->
                            prefs[Keys.APP_LOCK_PIN_RECORD] = encrypted
                            prefs.remove(Keys.APP_LOCK_PIN_SALT)
                            prefs.remove(Keys.APP_LOCK_PIN_VERIFIER)
                        }
                }
            }
        }
    }
    private companion object {
        const val RECORD_SEPARATOR = "|"
    }

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        val SAVE_LOCATION = stringPreferencesKey("default_save_location_uri")
        val CONFLICT_POLICY = stringPreferencesKey("filename_conflict_policy")
        val LANGUAGE = stringPreferencesKey("language_tag")

        val MAX_ACTIVE = intPreferencesKey("max_active_downloads")
        val DEFAULT_CONNECTIONS = intPreferencesKey("default_connections")
        val MAX_CONNECTIONS_PER_SERVER = intPreferencesKey("max_connections_per_server")
        val GLOBAL_SPEED_LIMIT = longPreferencesKey("global_speed_limit_bps")
        val MOBILE_SPEED_LIMIT = longPreferencesKey("mobile_speed_limit_bps")
        val AUTO_RESUME = booleanPreferencesKey("auto_resume")
        val AUTO_RETRY = booleanPreferencesKey("auto_retry")
        val DEFAULT_MAX_RETRIES = intPreferencesKey("default_max_retries")
        val SHOW_COMPLETED_NOTIF = booleanPreferencesKey("show_completed_notification")
        val NOTIFY_SOUND = booleanPreferencesKey("notify_sound_on_complete")
        val NOTIFY_VIBRATE = booleanPreferencesKey("notify_vibrate_on_complete")
        val AUTO_DISMISS_SECONDS = intPreferencesKey("auto_dismiss_notification_seconds")
        val AUTO_REMOVE_DELETED = booleanPreferencesKey("auto_remove_deleted_files")
        val AUTO_REMOVE_COMPLETED = booleanPreferencesKey("auto_remove_completed_downloads")
        val DO_NOT_DOWNLOAD_WEB_PAGES = booleanPreferencesKey("do_not_download_web_pages")
        val USE_SERVER_TIME = booleanPreferencesKey("use_server_time_for_file_creation")
        val FOLDER_TEMPLATE = stringPreferencesKey("folder_template")
        val POST_COMPLETION_ACTION = stringPreferencesKey("post_completion_action")
        val SCHEDULE_START = intPreferencesKey("schedule_start_minutes")
        val SCHEDULE_END = intPreferencesKey("schedule_end_minutes")
        val SCHEDULE_DAYS = intPreferencesKey("schedule_days_mask")
        val SCHEDULE_WIFI_ONLY = booleanPreferencesKey("schedule_wifi_only")
        val AUTO_EXTRACT_ARCHIVES = booleanPreferencesKey("auto_extract_archives")

        val NETWORK_POLICY = stringPreferencesKey("network_policy")
        val HONOR_DATA_SAVER = booleanPreferencesKey("honor_data_saver")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val CUSTOM_DOH_URL = stringPreferencesKey("custom_doh_url")
        val BLOCK_CLEARTEXT_HTTP = booleanPreferencesKey("block_cleartext_http")

        val TORRENT_DHT = booleanPreferencesKey("torrent_dht")
        val TORRENT_PEX = booleanPreferencesKey("torrent_pex")
        val TORRENT_UPNP = booleanPreferencesKey("torrent_upnp")
        val TORRENT_UTP = booleanPreferencesKey("torrent_utp")
        val TORRENT_LSD = booleanPreferencesKey("torrent_lsd")
        val TORRENT_ENCRYPTION = stringPreferencesKey("torrent_encryption")
        val TORRENT_SEEDING = booleanPreferencesKey("torrent_seeding")
        val TORRENT_MAX_SEED_RATIO = stringPreferencesKey("torrent_max_seed_ratio")
        val TORRENT_MAX_SEED_MINUTES = intPreferencesKey("torrent_max_seed_minutes")
        val TORRENT_UPLOAD_LIMIT = longPreferencesKey("torrent_upload_limit_bps")
        val TORRENT_MAX_CONNECTIONS = intPreferencesKey("torrent_max_connections")
        val TORRENT_REQUIRE_VPN = booleanPreferencesKey("torrent_require_vpn")
        val TORRENT_BIND_INTERFACE = stringPreferencesKey("torrent_bind_interface")
        val TORRENT_LEGAL_ACCEPTED = booleanPreferencesKey("torrent_legal_accepted")

        val BROWSER_ADBLOCK = booleanPreferencesKey("browser_adblock")
        val BROWSER_SEARCH_ENGINE = stringPreferencesKey("browser_search_engine")
        val BROWSER_BOOKMARKS_JSON = stringPreferencesKey("browser_bookmarks_json")
        val BROWSER_HISTORY_JSON = stringPreferencesKey("browser_history_json")

        val PROXY_MODE = stringPreferencesKey("proxy_mode")
        val PROXY_TYPE = stringPreferencesKey("proxy_type")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val PROXY_USERNAME = stringPreferencesKey("proxy_username")
        val PROXY_PASSWORD = stringPreferencesKey("proxy_password")
        val COOKIE_PAYLOAD = stringPreferencesKey("encrypted_cookie_payload")
        val FLAG_SECURE = booleanPreferencesKey("flag_secure_enabled")
        val APP_LOCK_MODE = stringPreferencesKey("app_lock_mode")
        val APP_LOCK_PIN_RECORD = stringPreferencesKey("app_lock_pin_record")
        // Legacy plaintext-in-DataStore keys; read only for one-time migration.
        val APP_LOCK_PIN_SALT = stringPreferencesKey("app_lock_pin_salt")
        val APP_LOCK_PIN_VERIFIER = stringPreferencesKey("app_lock_pin_verifier")
        val APP_LOCK_BIOMETRIC = booleanPreferencesKey("app_lock_biometric")
        val AUTOMATION_API_ENABLED = booleanPreferencesKey("automation_api_enabled")
        val AUTOMATION_API_TOKEN = stringPreferencesKey("automation_api_token")

        val PAUSE_ON_LOW_BATTERY = booleanPreferencesKey("pause_on_low_battery")
        val LOW_BATTERY_THRESHOLD = intPreferencesKey("low_battery_threshold_percent")
        val ONLY_WHILE_CHARGING = booleanPreferencesKey("download_only_while_charging")
        val MIN_FREE_STORAGE_MB = longPreferencesKey("min_free_storage_mb")

        val CLIPBOARD_SUGGESTION = booleanPreferencesKey("clipboard_suggestion_enabled")
        val HISTORY_RETENTION_DAYS = intPreferencesKey("history_retention_days")
        val ANALYTICS_OPT_IN = booleanPreferencesKey("analytics_opt_in")
        val CRASH_OPT_IN = booleanPreferencesKey("crash_reporting_opt_in")

        val USER_AGENT = stringPreferencesKey("user_agent")
        val CONNECT_TIMEOUT = intPreferencesKey("connect_timeout_seconds")
        val READ_TIMEOUT = intPreferencesKey("read_timeout_seconds")
        val BUFFER_SIZE_KB = intPreferencesKey("buffer_size_kb")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    }

    private val defaults = UserPreferences()

    val preferences: Flow<UserPreferences> = context.settingsDataStore.data.map { p ->
        val appLockRecord = p[Keys.APP_LOCK_PIN_RECORD]
            ?.let(secretStore::decryptAppLock)
            ?.split(RECORD_SEPARATOR, limit = 2)
        UserPreferences(
            themeMode = enumOrDefault(p[Keys.THEME], defaults.themeMode),
            useDynamicColor = p[Keys.DYNAMIC_COLOR] ?: defaults.useDynamicColor,
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: defaults.onboardingCompleted,
            defaultSaveLocationUri = p[Keys.SAVE_LOCATION],
            filenameConflictPolicy = enumOrDefault(p[Keys.CONFLICT_POLICY], defaults.filenameConflictPolicy),
            languageTag = p[Keys.LANGUAGE] ?: defaults.languageTag,
            maxActiveDownloads = (p[Keys.MAX_ACTIVE] ?: defaults.maxActiveDownloads).coerceIn(1, 16),
            defaultConnections = (p[Keys.DEFAULT_CONNECTIONS] ?: defaults.defaultConnections).coerceIn(1, 32),
            maxConnectionsPerServer = (p[Keys.MAX_CONNECTIONS_PER_SERVER] ?: defaults.maxConnectionsPerServer).coerceIn(0, 64),
            globalSpeedLimitBps = p[Keys.GLOBAL_SPEED_LIMIT] ?: defaults.globalSpeedLimitBps,
            mobileSpeedLimitBps = p[Keys.MOBILE_SPEED_LIMIT] ?: defaults.mobileSpeedLimitBps,
            autoResume = p[Keys.AUTO_RESUME] ?: defaults.autoResume,
            autoRetry = p[Keys.AUTO_RETRY] ?: defaults.autoRetry,
            defaultMaxRetries = (p[Keys.DEFAULT_MAX_RETRIES] ?: defaults.defaultMaxRetries).coerceIn(0, 20),
            showCompletedNotification = p[Keys.SHOW_COMPLETED_NOTIF] ?: defaults.showCompletedNotification,
            notifySoundOnComplete = p[Keys.NOTIFY_SOUND] ?: defaults.notifySoundOnComplete,
            notifyVibrateOnComplete = p[Keys.NOTIFY_VIBRATE] ?: defaults.notifyVibrateOnComplete,
            autoDismissNotificationSeconds = p[Keys.AUTO_DISMISS_SECONDS] ?: defaults.autoDismissNotificationSeconds,
            autoRemoveDeletedFiles = p[Keys.AUTO_REMOVE_DELETED] ?: defaults.autoRemoveDeletedFiles,
            autoRemoveCompletedDownloads = p[Keys.AUTO_REMOVE_COMPLETED] ?: defaults.autoRemoveCompletedDownloads,
            doNotDownloadWebPages = p[Keys.DO_NOT_DOWNLOAD_WEB_PAGES] ?: defaults.doNotDownloadWebPages,
            useServerTimeForFileCreation = p[Keys.USE_SERVER_TIME] ?: defaults.useServerTimeForFileCreation,
            folderTemplate = p[Keys.FOLDER_TEMPLATE] ?: defaults.folderTemplate,
            postCompletionAction = enumOrDefault(p[Keys.POST_COMPLETION_ACTION], defaults.postCompletionAction),
            scheduleStartMinutes = (p[Keys.SCHEDULE_START] ?: defaults.scheduleStartMinutes).coerceIn(0, 1439),
            scheduleEndMinutes = (p[Keys.SCHEDULE_END] ?: defaults.scheduleEndMinutes).coerceIn(0, 1439),
            scheduleDaysMask = (p[Keys.SCHEDULE_DAYS] ?: defaults.scheduleDaysMask).coerceIn(0, 127),
            scheduleWifiOnly = p[Keys.SCHEDULE_WIFI_ONLY] ?: defaults.scheduleWifiOnly,
            autoExtractArchives = p[Keys.AUTO_EXTRACT_ARCHIVES] ?: defaults.autoExtractArchives,
            networkPolicy = enumOrDefault(p[Keys.NETWORK_POLICY], defaults.networkPolicy),
            honorDataSaver = p[Keys.HONOR_DATA_SAVER] ?: defaults.honorDataSaver,
            proxy = ProxySettings(
                mode = enumOrDefault(p[Keys.PROXY_MODE], defaults.proxy.mode),
                type = enumOrDefault(p[Keys.PROXY_TYPE], defaults.proxy.type),
                host = p[Keys.PROXY_HOST] ?: defaults.proxy.host,
                port = (p[Keys.PROXY_PORT] ?: defaults.proxy.port).coerceIn(1, 65535),
                username = p[Keys.PROXY_USERNAME]?.takeIf { it.isNotBlank() },
                password = p[Keys.PROXY_PASSWORD]
                    ?.takeIf { it.isNotBlank() }
                    ?.let(secretStore::decrypt),
            ),
            dnsMode = p[Keys.DNS_MODE] ?: defaults.dnsMode,
            customDohUrl = p[Keys.CUSTOM_DOH_URL] ?: defaults.customDohUrl,
            blockCleartextHttp = p[Keys.BLOCK_CLEARTEXT_HTTP] ?: defaults.blockCleartextHttp,
            torrentEnableDht = p[Keys.TORRENT_DHT] ?: defaults.torrentEnableDht,
            torrentEnablePex = p[Keys.TORRENT_PEX] ?: defaults.torrentEnablePex,
            torrentEnableUpnp = p[Keys.TORRENT_UPNP] ?: defaults.torrentEnableUpnp,
            torrentEnableUtp = p[Keys.TORRENT_UTP] ?: defaults.torrentEnableUtp,
            torrentEnableLsd = p[Keys.TORRENT_LSD] ?: defaults.torrentEnableLsd,
            torrentEncryptionMode = p[Keys.TORRENT_ENCRYPTION] ?: defaults.torrentEncryptionMode,
            torrentSeedingEnabled = p[Keys.TORRENT_SEEDING] ?: defaults.torrentSeedingEnabled,
            torrentMaxSeedRatio = p[Keys.TORRENT_MAX_SEED_RATIO]?.toFloatOrNull()?.coerceIn(0f, 50f) ?: defaults.torrentMaxSeedRatio,
            torrentMaxSeedMinutes = (p[Keys.TORRENT_MAX_SEED_MINUTES] ?: defaults.torrentMaxSeedMinutes).coerceIn(0, 1440),
            torrentUploadLimitBps = (p[Keys.TORRENT_UPLOAD_LIMIT] ?: defaults.torrentUploadLimitBps).coerceAtLeast(0L),
            torrentMaxConnections = (p[Keys.TORRENT_MAX_CONNECTIONS] ?: defaults.torrentMaxConnections).coerceIn(10, 500),
            torrentRequireVpn = p[Keys.TORRENT_REQUIRE_VPN] ?: defaults.torrentRequireVpn,
            torrentBindInterface = p[Keys.TORRENT_BIND_INTERFACE] ?: defaults.torrentBindInterface,
            torrentLegalAccepted = p[Keys.TORRENT_LEGAL_ACCEPTED] ?: defaults.torrentLegalAccepted,
            browserAdBlockEnabled = p[Keys.BROWSER_ADBLOCK] ?: defaults.browserAdBlockEnabled,
            browserSearchEngine = p[Keys.BROWSER_SEARCH_ENGINE] ?: defaults.browserSearchEngine,
            pauseOnLowBattery = p[Keys.PAUSE_ON_LOW_BATTERY] ?: defaults.pauseOnLowBattery,
            lowBatteryThresholdPercent = (p[Keys.LOW_BATTERY_THRESHOLD] ?: defaults.lowBatteryThresholdPercent).coerceIn(5, 50),
            downloadOnlyWhileCharging = p[Keys.ONLY_WHILE_CHARGING] ?: defaults.downloadOnlyWhileCharging,
            minFreeStorageMb = p[Keys.MIN_FREE_STORAGE_MB] ?: defaults.minFreeStorageMb,
            clipboardSuggestionEnabled = p[Keys.CLIPBOARD_SUGGESTION] ?: defaults.clipboardSuggestionEnabled,
            historyRetentionDays = p[Keys.HISTORY_RETENTION_DAYS] ?: defaults.historyRetentionDays,
            analyticsOptIn = p[Keys.ANALYTICS_OPT_IN] ?: defaults.analyticsOptIn,
            crashReportingOptIn = p[Keys.CRASH_OPT_IN] ?: defaults.crashReportingOptIn,
            flagSecureEnabled = p[Keys.FLAG_SECURE] ?: defaults.flagSecureEnabled,
            appLockMode = enumOrDefault(p[Keys.APP_LOCK_MODE], defaults.appLockMode),
            appLockPinSalt = appLockRecord?.getOrNull(0),
            appLockPinVerifier = appLockRecord?.getOrNull(1),
            appLockBiometric = p[Keys.APP_LOCK_BIOMETRIC] ?: defaults.appLockBiometric,
            automationApiEnabled = p[Keys.AUTOMATION_API_ENABLED] ?: defaults.automationApiEnabled,
            automationApiToken = p[Keys.AUTOMATION_API_TOKEN]
                ?.takeIf { it.isNotBlank() }
                ?.let(secretStore::decrypt),
            userAgent = p[Keys.USER_AGENT] ?: defaults.userAgent,
            connectTimeoutSeconds = (p[Keys.CONNECT_TIMEOUT] ?: defaults.connectTimeoutSeconds).coerceIn(5, 300),
            readTimeoutSeconds = (p[Keys.READ_TIMEOUT] ?: defaults.readTimeoutSeconds).coerceIn(5, 600),
            bufferSizeKb = (p[Keys.BUFFER_SIZE_KB] ?: defaults.bufferSizeKb).coerceIn(8, 1024),
            reduceMotion = p[Keys.REDUCE_MOTION] ?: defaults.reduceMotion,
        )
    }

    suspend fun setThemeMode(mode: ThemeModePref) = edit { it[Keys.THEME] = mode.name }
    suspend fun setDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun setOnboardingCompleted() = edit { it[Keys.ONBOARDING_DONE] = true }
    suspend fun setDefaultSaveLocation(uri: String?) = edit {
        if (uri == null) it.remove(Keys.SAVE_LOCATION) else it[Keys.SAVE_LOCATION] = uri
    }

    suspend fun setConflictPolicy(policy: ConflictPolicy) = edit { it[Keys.CONFLICT_POLICY] = policy.name }
    suspend fun setLanguageTag(tag: String) = edit { it[Keys.LANGUAGE] = tag }
    suspend fun setMaxActiveDownloads(count: Int) =
        edit { it[Keys.MAX_ACTIVE] = count.coerceIn(1, 16) }

    suspend fun setDefaultConnections(count: Int) =
        edit { it[Keys.DEFAULT_CONNECTIONS] = count.coerceIn(1, 32) }
    suspend fun setMaxConnectionsPerServer(count: Int) =
        edit { it[Keys.MAX_CONNECTIONS_PER_SERVER] = count.coerceIn(0, 64) }

    suspend fun setGlobalSpeedLimit(bps: Long) = edit { it[Keys.GLOBAL_SPEED_LIMIT] = bps.coerceAtLeast(0) }
    suspend fun setMobileSpeedLimit(bps: Long) = edit { it[Keys.MOBILE_SPEED_LIMIT] = bps.coerceAtLeast(0) }
    suspend fun setAutoResume(enabled: Boolean) = edit { it[Keys.AUTO_RESUME] = enabled }
    suspend fun setAutoRetry(enabled: Boolean) = edit { it[Keys.AUTO_RETRY] = enabled }
    suspend fun setDefaultMaxRetries(count: Int) =
        edit { it[Keys.DEFAULT_MAX_RETRIES] = count.coerceIn(0, 20) }

    suspend fun setShowCompletedNotification(enabled: Boolean) =
        edit { it[Keys.SHOW_COMPLETED_NOTIF] = enabled }
    suspend fun setNotifySoundOnComplete(enabled: Boolean) = edit { it[Keys.NOTIFY_SOUND] = enabled }
    suspend fun setNotifyVibrateOnComplete(enabled: Boolean) = edit { it[Keys.NOTIFY_VIBRATE] = enabled }
    suspend fun setFolderTemplate(template: String) = edit { it[Keys.FOLDER_TEMPLATE] = template.ifBlank { "category" } }
    suspend fun setPostCompletionAction(action: PostCompletionAction) = edit { it[Keys.POST_COMPLETION_ACTION] = action.name }
    suspend fun setHonorDataSaver(enabled: Boolean) = edit { it[Keys.HONOR_DATA_SAVER] = enabled }
    suspend fun setDnsMode(mode: String) = edit { it[Keys.DNS_MODE] = mode }
    suspend fun setCustomDohUrl(url: String) = edit { it[Keys.CUSTOM_DOH_URL] = url.trim() }
    suspend fun setBlockCleartextHttp(enabled: Boolean) = edit { it[Keys.BLOCK_CLEARTEXT_HTTP] = enabled }
    suspend fun setFlagSecureEnabled(enabled: Boolean) = edit { it[Keys.FLAG_SECURE] = enabled }

    // BitTorrent settings
    suspend fun setTorrentEnableDht(enabled: Boolean) = edit { it[Keys.TORRENT_DHT] = enabled }
    suspend fun setTorrentEnablePex(enabled: Boolean) = edit { it[Keys.TORRENT_PEX] = enabled }
    suspend fun setTorrentEnableUpnp(enabled: Boolean) = edit { it[Keys.TORRENT_UPNP] = enabled }
    suspend fun setTorrentEnableUtp(enabled: Boolean) = edit { it[Keys.TORRENT_UTP] = enabled }
    suspend fun setTorrentEnableLsd(enabled: Boolean) = edit { it[Keys.TORRENT_LSD] = enabled }
    suspend fun setTorrentEncryptionMode(mode: String) = edit { it[Keys.TORRENT_ENCRYPTION] = mode }
    suspend fun setTorrentSeedingEnabled(enabled: Boolean) = edit { it[Keys.TORRENT_SEEDING] = enabled }
    suspend fun setTorrentMaxSeedRatio(ratio: Float) = edit { it[Keys.TORRENT_MAX_SEED_RATIO] = ratio.coerceIn(0f, 50f).toString() }
    suspend fun setTorrentMaxSeedMinutes(minutes: Int) = edit { it[Keys.TORRENT_MAX_SEED_MINUTES] = minutes.coerceIn(0, 1440) }
    suspend fun setTorrentUploadLimit(bps: Long) = edit { it[Keys.TORRENT_UPLOAD_LIMIT] = bps.coerceAtLeast(0L) }
    suspend fun setTorrentMaxConnections(count: Int) = edit { it[Keys.TORRENT_MAX_CONNECTIONS] = count.coerceIn(10, 500) }
    suspend fun setTorrentRequireVpn(enabled: Boolean) = edit { it[Keys.TORRENT_REQUIRE_VPN] = enabled }
    suspend fun setTorrentBindInterface(iface: String) = edit { it[Keys.TORRENT_BIND_INTERFACE] = iface.trim() }
    suspend fun setTorrentLegalAccepted(accepted: Boolean) = edit { it[Keys.TORRENT_LEGAL_ACCEPTED] = accepted }

    // Browser settings & bookmarks/history JSON
    suspend fun setBrowserAdBlockEnabled(enabled: Boolean) = edit { it[Keys.BROWSER_ADBLOCK] = enabled }
    suspend fun setBrowserSearchEngine(urlPrefix: String) = edit { it[Keys.BROWSER_SEARCH_ENGINE] = urlPrefix.trim() }
    fun browserBookmarksJson(): Flow<String?> = context.settingsDataStore.data.map { it[Keys.BROWSER_BOOKMARKS_JSON] }
    suspend fun setBrowserBookmarksJson(json: String?) = edit {
        if (json.isNullOrBlank()) it.remove(Keys.BROWSER_BOOKMARKS_JSON) else it[Keys.BROWSER_BOOKMARKS_JSON] = json
    }
    fun browserHistoryJson(): Flow<String?> = context.settingsDataStore.data.map { it[Keys.BROWSER_HISTORY_JSON] }
    suspend fun setBrowserHistoryJson(json: String?) = edit {
        if (json.isNullOrBlank()) it.remove(Keys.BROWSER_HISTORY_JSON) else it[Keys.BROWSER_HISTORY_JSON] = json
    }

    // Automation Intent API (AUTO-02)
    suspend fun setAutomationApi(enabled: Boolean, rawToken: String?) = edit {
        it[Keys.AUTOMATION_API_ENABLED] = enabled
        if (rawToken.isNullOrBlank()) {
            it.remove(Keys.AUTOMATION_API_TOKEN)
        } else {
            it[Keys.AUTOMATION_API_TOKEN] = secretStore.encrypt(rawToken)
        }
    }

    /** Resets all non-onboarding settings back to documented defaults (SET-02). */
    suspend fun resetAllToDefaults() = edit { prefs ->
        val onboardingDone = prefs[Keys.ONBOARDING_DONE] ?: true
        prefs.clear()
        prefs[Keys.ONBOARDING_DONE] = onboardingDone
    }

    suspend fun setAutoDismissSeconds(seconds: Int) =
        edit { it[Keys.AUTO_DISMISS_SECONDS] = seconds.coerceIn(0, 60) }

    suspend fun setAutoRemoveDeletedFiles(enabled: Boolean) =
        edit { it[Keys.AUTO_REMOVE_DELETED] = enabled }
    suspend fun setAutoRemoveCompletedDownloads(enabled: Boolean) =
        edit { it[Keys.AUTO_REMOVE_COMPLETED] = enabled }
    suspend fun setDoNotDownloadWebPages(enabled: Boolean) =
        edit { it[Keys.DO_NOT_DOWNLOAD_WEB_PAGES] = enabled }
    suspend fun setUseServerTimeForFileCreation(enabled: Boolean) =
        edit { it[Keys.USE_SERVER_TIME] = enabled }

    suspend fun setSchedule(start: Int, end: Int, daysMask: Int, wifiOnly: Boolean) = edit {
        it[Keys.SCHEDULE_START] = start.coerceIn(0, 1439)
        it[Keys.SCHEDULE_END] = end.coerceIn(0, 1439)
        it[Keys.SCHEDULE_DAYS] = daysMask.coerceIn(0, 127)
        it[Keys.SCHEDULE_WIFI_ONLY] = wifiOnly
    }

    suspend fun setAutoExtractArchives(enabled: Boolean) = edit { it[Keys.AUTO_EXTRACT_ARCHIVES] = enabled }

    suspend fun setNetworkPolicy(policy: NetworkPolicy) = edit { it[Keys.NETWORK_POLICY] = policy.name }

    /** Persists the full proxy configuration (mode/type/host/port/credentials). */
    suspend fun setProxy(settings: ProxySettings) = edit {
        it[Keys.PROXY_MODE] = settings.mode.name
        it[Keys.PROXY_TYPE] = settings.type.name
        it[Keys.PROXY_HOST] = settings.host.trim()
        it[Keys.PROXY_PORT] = settings.port.coerceIn(1, 65535)
        val user = settings.username
        if (user.isNullOrBlank()) {
            it.remove(Keys.PROXY_USERNAME)
        } else {
            it[Keys.PROXY_USERNAME] = user
        }
        val pass = settings.password
        if (pass.isNullOrBlank()) {
            it.remove(Keys.PROXY_PASSWORD)
        } else {
            it[Keys.PROXY_PASSWORD] = secretStore.encrypt(pass)
        }
    }
    suspend fun setAppLockMode(mode: AppLockMode) = edit { it[Keys.APP_LOCK_MODE] = mode.name }

    suspend fun setAppLockPin(record: PinRecord) = edit {
        val payload = record.salt + RECORD_SEPARATOR + record.verifier
        it[Keys.APP_LOCK_PIN_RECORD] = secretStore.encryptAppLock(payload)
        it.remove(Keys.APP_LOCK_PIN_SALT)
        it.remove(Keys.APP_LOCK_PIN_VERIFIER)
        it[Keys.APP_LOCK_MODE] = AppLockMode.PIN.name
    }

    suspend fun clearAppLock() = edit {
        it.remove(Keys.APP_LOCK_MODE)
        it.remove(Keys.APP_LOCK_PIN_RECORD)
        it.remove(Keys.APP_LOCK_PIN_SALT)
        it.remove(Keys.APP_LOCK_PIN_VERIFIER)
        it[Keys.APP_LOCK_BIOMETRIC] = false
    }

    suspend fun setAppLockBiometric(enabled: Boolean) = edit { it[Keys.APP_LOCK_BIOMETRIC] = enabled }

    suspend fun setCookiePayload(payload: String?) = edit {
        if (payload.isNullOrBlank()) it.remove(Keys.COOKIE_PAYLOAD) else it[Keys.COOKIE_PAYLOAD] = payload
    }

    fun cookiePayload(): Flow<String?> = context.settingsDataStore.data.map { it[Keys.COOKIE_PAYLOAD] }

    suspend fun setPauseOnLowBattery(enabled: Boolean) =
        edit { it[Keys.PAUSE_ON_LOW_BATTERY] = enabled }

    suspend fun setLowBatteryThreshold(percent: Int) =
        edit { it[Keys.LOW_BATTERY_THRESHOLD] = percent.coerceIn(5, 50) }

    suspend fun setDownloadOnlyWhileCharging(enabled: Boolean) =
        edit { it[Keys.ONLY_WHILE_CHARGING] = enabled }

    suspend fun setMinFreeStorageMb(mb: Long) = edit { it[Keys.MIN_FREE_STORAGE_MB] = mb.coerceAtLeast(50) }
    suspend fun setClipboardSuggestion(enabled: Boolean) =
        edit { it[Keys.CLIPBOARD_SUGGESTION] = enabled }

    suspend fun setHistoryRetentionDays(days: Int) =
        edit { it[Keys.HISTORY_RETENTION_DAYS] = days.coerceAtLeast(0) }

    suspend fun setAnalyticsOptIn(enabled: Boolean) = edit { it[Keys.ANALYTICS_OPT_IN] = enabled }
    suspend fun setCrashReportingOptIn(enabled: Boolean) = edit { it[Keys.CRASH_OPT_IN] = enabled }
    suspend fun setUserAgent(agent: String) = edit { it[Keys.USER_AGENT] = agent.ifBlank { DEFAULT_USER_AGENT } }
    suspend fun setConnectTimeout(seconds: Int) =
        edit { it[Keys.CONNECT_TIMEOUT] = seconds.coerceIn(5, 300) }

    suspend fun setReadTimeout(seconds: Int) =
        edit { it[Keys.READ_TIMEOUT] = seconds.coerceIn(5, 600) }

    suspend fun setBufferSizeKb(kb: Int) = edit { it[Keys.BUFFER_SIZE_KB] = kb.coerceIn(8, 1024) }
    suspend fun setReduceMotion(enabled: Boolean) = edit { it[Keys.REDUCE_MOTION] = enabled }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(raw: String?, default: E): E =
        raw?.let { runCatching { enumValues<E>().first { e -> e.name == it } }.getOrNull() } ?: default
}
