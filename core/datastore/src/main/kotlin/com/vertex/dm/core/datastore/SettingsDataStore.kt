package com.vertex.dm.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vertex.dm.core.common.AtelierAccent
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
        val ACCENT = stringPreferencesKey("atelier_accent")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        val SAVE_LOCATION = stringPreferencesKey("default_save_location_uri")
        val CONFLICT_POLICY = stringPreferencesKey("filename_conflict_policy")
        val LANGUAGE = stringPreferencesKey("language_tag")

        val MAX_ACTIVE = intPreferencesKey("max_active_downloads")
        val DEFAULT_CONNECTIONS = intPreferencesKey("default_connections")
        val MAX_CONNECTIONS_PER_SERVER = intPreferencesKey("max_connections_per_server")
        val GLOBAL_SPEED_LIMIT = longPreferencesKey("global_speed_limit_bps")
        val AUTO_RESUME = booleanPreferencesKey("auto_resume")
        val AUTO_RETRY = booleanPreferencesKey("auto_retry")
        val DEFAULT_MAX_RETRIES = intPreferencesKey("default_max_retries")
        val SHOW_COMPLETED_NOTIF = booleanPreferencesKey("show_completed_notification")
        val AUTO_DISMISS_SECONDS = intPreferencesKey("auto_dismiss_notification_seconds")
        val AUTO_REMOVE_DELETED = booleanPreferencesKey("auto_remove_deleted_files")
        val AUTO_REMOVE_COMPLETED = booleanPreferencesKey("auto_remove_completed_downloads")
        val DO_NOT_DOWNLOAD_WEB_PAGES = booleanPreferencesKey("do_not_download_web_pages")
        val USE_SERVER_TIME = booleanPreferencesKey("use_server_time_for_file_creation")
        val SCHEDULE_START = intPreferencesKey("schedule_start_minutes")
        val SCHEDULE_END = intPreferencesKey("schedule_end_minutes")
        val SCHEDULE_DAYS = intPreferencesKey("schedule_days_mask")
        val SCHEDULE_WIFI_ONLY = booleanPreferencesKey("schedule_wifi_only")
        val AUTO_EXTRACT_ARCHIVES = booleanPreferencesKey("auto_extract_archives")

        val NETWORK_POLICY = stringPreferencesKey("network_policy")

        val PROXY_MODE = stringPreferencesKey("proxy_mode")
        val PROXY_TYPE = stringPreferencesKey("proxy_type")
        val PROXY_HOST = stringPreferencesKey("proxy_host")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val PROXY_USERNAME = stringPreferencesKey("proxy_username")
        val PROXY_PASSWORD = stringPreferencesKey("proxy_password")
        val COOKIE_PAYLOAD = stringPreferencesKey("encrypted_cookie_payload")
        val APP_LOCK_MODE = stringPreferencesKey("app_lock_mode")
        val APP_LOCK_PIN_RECORD = stringPreferencesKey("app_lock_pin_record")
        // Legacy plaintext-in-DataStore keys; read only for one-time migration.
        val APP_LOCK_PIN_SALT = stringPreferencesKey("app_lock_pin_salt")
        val APP_LOCK_PIN_VERIFIER = stringPreferencesKey("app_lock_pin_verifier")
        val APP_LOCK_BIOMETRIC = booleanPreferencesKey("app_lock_biometric")
        val APP_LOCK_FAILED_ATTEMPTS = intPreferencesKey("app_lock_failed_attempts")
        val APP_LOCK_LOCKOUT_COUNT = intPreferencesKey("app_lock_lockout_count")
        val APP_LOCK_LOCKOUT_UNTIL_MS = longPreferencesKey("app_lock_lockout_until_ms")

        val PAUSE_ON_LOW_BATTERY = booleanPreferencesKey("pause_on_low_battery")
        val LOW_BATTERY_THRESHOLD = intPreferencesKey("low_battery_threshold_percent")
        val ONLY_WHILE_CHARGING = booleanPreferencesKey("download_only_while_charging")
        val MIN_FREE_STORAGE_MB = longPreferencesKey("min_free_storage_mb")
        val CACHE_LOCATION_MODE = stringPreferencesKey("cache_location_mode")
        val CACHE_LOCATION_CUSTOM_PATH = stringPreferencesKey("cache_location_custom_path")
        val CACHE_LOCATION_CUSTOM_FOLDER_URI =
            stringPreferencesKey("cache_location_custom_folder_uri")

        val CLIPBOARD_SUGGESTION = booleanPreferencesKey("clipboard_suggestion_enabled")
        val HISTORY_RETENTION_DAYS = intPreferencesKey("history_retention_days")
        val ANALYTICS_OPT_IN = booleanPreferencesKey("analytics_opt_in")
        val CRASH_OPT_IN = booleanPreferencesKey("crash_reporting_opt_in")

        val USER_AGENT = stringPreferencesKey("user_agent")
        val CONNECT_TIMEOUT = intPreferencesKey("connect_timeout_seconds")
        val READ_TIMEOUT = intPreferencesKey("read_timeout_seconds")
        val BUFFER_SIZE_KB = intPreferencesKey("buffer_size_kb")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
        val SEED_ENABLED = booleanPreferencesKey("seed_enabled")
        val SEED_RATIO_LIMIT = floatPreferencesKey("seed_ratio_limit")
        val SEED_TIME_LIMIT_MINUTES = longPreferencesKey("seed_time_limit_minutes")
        val TORRENT_DHT_ENABLED = booleanPreferencesKey("torrent_dht_enabled")
        val TORRENT_UPLOAD_LIMIT_BPS = longPreferencesKey("torrent_upload_limit_bps")
    }

    val preferences: Flow<UserPreferences> = context.settingsDataStore.data.map { p ->
        val appLockRecord = p[Keys.APP_LOCK_PIN_RECORD]
            ?.let(secretStore::decryptAppLock)
            ?.split(RECORD_SEPARATOR, limit = 2)
        UserPreferences(
            themeMode = enumOrDefault(p[Keys.THEME], ThemeModePref.SYSTEM),
            accent = enumOrDefault(p[Keys.ACCENT], AtelierAccent.ORANGE),
            useDynamicColor = p[Keys.DYNAMIC_COLOR] ?: true,
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false,
            defaultSaveLocationUri = p[Keys.SAVE_LOCATION],
            filenameConflictPolicy = enumOrDefault(p[Keys.CONFLICT_POLICY], ConflictPolicy.AUTO_RENAME),
            languageTag = p[Keys.LANGUAGE] ?: "system",
            maxActiveDownloads = (p[Keys.MAX_ACTIVE] ?: 3).coerceIn(1, 16),
            defaultConnections = (p[Keys.DEFAULT_CONNECTIONS] ?: 4).coerceIn(1, 16),
            maxConnectionsPerServer = (p[Keys.MAX_CONNECTIONS_PER_SERVER] ?: 0).coerceIn(0, 64),
            globalSpeedLimitBps = p[Keys.GLOBAL_SPEED_LIMIT] ?: 0L,
            autoResume = p[Keys.AUTO_RESUME] ?: true,
            autoRetry = p[Keys.AUTO_RETRY] ?: true,
            defaultMaxRetries = (p[Keys.DEFAULT_MAX_RETRIES] ?: 3).coerceIn(0, 20),
            showCompletedNotification = p[Keys.SHOW_COMPLETED_NOTIF] ?: true,
            autoDismissNotificationSeconds = p[Keys.AUTO_DISMISS_SECONDS] ?: 10,
            autoRemoveDeletedFiles = p[Keys.AUTO_REMOVE_DELETED] ?: false,
            autoRemoveCompletedDownloads = p[Keys.AUTO_REMOVE_COMPLETED] ?: false,
            doNotDownloadWebPages = p[Keys.DO_NOT_DOWNLOAD_WEB_PAGES] ?: true,
            useServerTimeForFileCreation = p[Keys.USE_SERVER_TIME] ?: false,
            scheduleStartMinutes = (p[Keys.SCHEDULE_START] ?: 0).coerceIn(0, 1439),
            scheduleEndMinutes = (p[Keys.SCHEDULE_END] ?: 0).coerceIn(0, 1439),
            scheduleDaysMask = (p[Keys.SCHEDULE_DAYS] ?: 0).coerceIn(0, 127),
            scheduleWifiOnly = p[Keys.SCHEDULE_WIFI_ONLY] ?: false,
            autoExtractArchives = p[Keys.AUTO_EXTRACT_ARCHIVES] ?: true,
            networkPolicy = enumOrDefault(p[Keys.NETWORK_POLICY], NetworkPolicy.ANY),
            proxy = ProxySettings(
                mode = enumOrDefault(p[Keys.PROXY_MODE], ProxyMode.SYSTEM),
                type = enumOrDefault(p[Keys.PROXY_TYPE], ProxyType.HTTP),
                host = p[Keys.PROXY_HOST] ?: "",
                port = (p[Keys.PROXY_PORT] ?: 8080).coerceIn(1, 65535),
                username = p[Keys.PROXY_USERNAME]?.takeIf { it.isNotBlank() },
                password = p[Keys.PROXY_PASSWORD]
                    ?.takeIf { it.isNotBlank() }
                    ?.let(secretStore::decrypt),
            ),
            pauseOnLowBattery = p[Keys.PAUSE_ON_LOW_BATTERY] ?: true,
            lowBatteryThresholdPercent = (p[Keys.LOW_BATTERY_THRESHOLD] ?: 15).coerceIn(5, 50),
            downloadOnlyWhileCharging = p[Keys.ONLY_WHILE_CHARGING] ?: false,
            minFreeStorageMb = p[Keys.MIN_FREE_STORAGE_MB] ?: 500L,
            cacheLocationMode = enumOrDefault(
                p[Keys.CACHE_LOCATION_MODE],
                com.vertex.dm.core.common.cache.CacheLocationMode.INTERNAL,
            ),
            cacheLocationCustomPath = p[Keys.CACHE_LOCATION_CUSTOM_PATH],
            cacheLocationCustomFolderUri = p[Keys.CACHE_LOCATION_CUSTOM_FOLDER_URI],
            clipboardSuggestionEnabled = p[Keys.CLIPBOARD_SUGGESTION] ?: true,
            historyRetentionDays = p[Keys.HISTORY_RETENTION_DAYS] ?: 0,
            analyticsOptIn = p[Keys.ANALYTICS_OPT_IN] ?: false,
            crashReportingOptIn = p[Keys.CRASH_OPT_IN] ?: false,
            appLockMode = enumOrDefault(p[Keys.APP_LOCK_MODE], AppLockMode.NONE),
            appLockPinSalt = appLockRecord?.getOrNull(0),
            appLockPinVerifier = appLockRecord?.getOrNull(1),
            appLockBiometric = p[Keys.APP_LOCK_BIOMETRIC] ?: false,
            appLockFailedAttempts = (p[Keys.APP_LOCK_FAILED_ATTEMPTS] ?: 0).coerceAtLeast(0),
            appLockLockoutCount = (p[Keys.APP_LOCK_LOCKOUT_COUNT] ?: 0).coerceAtLeast(0),
            appLockLockoutUntilMs = p[Keys.APP_LOCK_LOCKOUT_UNTIL_MS] ?: 0L,
            userAgent = p[Keys.USER_AGENT] ?: DEFAULT_USER_AGENT,
            connectTimeoutSeconds = (p[Keys.CONNECT_TIMEOUT] ?: 30).coerceIn(5, 300),
            readTimeoutSeconds = (p[Keys.READ_TIMEOUT] ?: 60).coerceIn(5, 600),
            bufferSizeKb = (p[Keys.BUFFER_SIZE_KB] ?: 64).coerceIn(8, 1024),
            reduceMotion = p[Keys.REDUCE_MOTION] ?: false,
            seedEnabled = p[Keys.SEED_ENABLED] ?: false,
            seedRatioLimit = (p[Keys.SEED_RATIO_LIMIT] ?: 0f).coerceAtLeast(0f),
            seedTimeLimitMinutes = (p[Keys.SEED_TIME_LIMIT_MINUTES] ?: 0L).coerceAtLeast(0L),
            torrentDhtEnabled = p[Keys.TORRENT_DHT_ENABLED] ?: true,
            torrentUploadLimitBps = (p[Keys.TORRENT_UPLOAD_LIMIT_BPS] ?: 0L).coerceAtLeast(0L),
        )
    }

    suspend fun setThemeMode(mode: ThemeModePref) = edit { it[Keys.THEME] = mode.name }
    suspend fun setAccent(accent: AtelierAccent) = edit { it[Keys.ACCENT] = accent.name }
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
        edit { it[Keys.DEFAULT_CONNECTIONS] = count.coerceIn(1, 16) }
    suspend fun setMaxConnectionsPerServer(count: Int) =
        edit { it[Keys.MAX_CONNECTIONS_PER_SERVER] = count.coerceIn(0, 64) }

    suspend fun setGlobalSpeedLimit(bps: Long) = edit { it[Keys.GLOBAL_SPEED_LIMIT] = bps.coerceAtLeast(0) }
    suspend fun setAutoResume(enabled: Boolean) = edit { it[Keys.AUTO_RESUME] = enabled }
    suspend fun setAutoRetry(enabled: Boolean) = edit { it[Keys.AUTO_RETRY] = enabled }
    suspend fun setDefaultMaxRetries(count: Int) =
        edit { it[Keys.DEFAULT_MAX_RETRIES] = count.coerceIn(0, 20) }

    suspend fun setShowCompletedNotification(enabled: Boolean) =
        edit { it[Keys.SHOW_COMPLETED_NOTIF] = enabled }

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

    /**
     * Atomically records one failed PIN attempt inside a single DataStore
     * edit, so rapid consecutive failures cannot lose increments. Returns
     * the new lockout deadline (wall-clock ms), or 0 when no lockout fired.
     */
    suspend fun recordFailedPinAttempt(
        maxAttempts: Int,
        baseLockoutSeconds: Long,
        maxLockoutSeconds: Long,
    ): Long {
        var lockoutUntilMs = 0L
        edit { prefs ->
            val attempts = (prefs[Keys.APP_LOCK_FAILED_ATTEMPTS] ?: 0) + 1
            val count = prefs[Keys.APP_LOCK_LOCKOUT_COUNT] ?: 0
            if (attempts >= maxAttempts) {
                val seconds = (baseLockoutSeconds shl count).coerceAtMost(maxLockoutSeconds)
                lockoutUntilMs = System.currentTimeMillis() + seconds * 1000
                prefs[Keys.APP_LOCK_FAILED_ATTEMPTS] = 0
                prefs[Keys.APP_LOCK_LOCKOUT_COUNT] = count + 1
                prefs[Keys.APP_LOCK_LOCKOUT_UNTIL_MS] = lockoutUntilMs
            } else {
                prefs[Keys.APP_LOCK_FAILED_ATTEMPTS] = attempts
            }
        }
        return lockoutUntilMs
    }

    /** Persists the PIN lockout budget (AUD-569): attempts, lockout count, deadline. */
    suspend fun setAppLockLockoutState(failedAttempts: Int, lockoutCount: Int, lockoutUntilMs: Long) =
        edit {
            it[Keys.APP_LOCK_FAILED_ATTEMPTS] = failedAttempts.coerceAtLeast(0)
            it[Keys.APP_LOCK_LOCKOUT_COUNT] = lockoutCount.coerceAtLeast(0)
            it[Keys.APP_LOCK_LOCKOUT_UNTIL_MS] = lockoutUntilMs.coerceAtLeast(0L)
        }

    /** Clears the lockout budget (successful unlock). */
    suspend fun clearAppLockLockout() = edit {
        it.remove(Keys.APP_LOCK_FAILED_ATTEMPTS)
        it.remove(Keys.APP_LOCK_LOCKOUT_COUNT)
        it.remove(Keys.APP_LOCK_LOCKOUT_UNTIL_MS)
    }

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

    suspend fun setCacheLocationMode(mode: com.vertex.dm.core.common.cache.CacheLocationMode) =
        edit { it[Keys.CACHE_LOCATION_MODE] = mode.name }

    suspend fun setCacheLocationCustomPath(path: String?) = edit {
        if (path == null) it.remove(Keys.CACHE_LOCATION_CUSTOM_PATH)
        else it[Keys.CACHE_LOCATION_CUSTOM_PATH] = path
    }

    suspend fun setCacheLocationCustomFolderUri(uri: String?) = edit {
        if (uri == null) it.remove(Keys.CACHE_LOCATION_CUSTOM_FOLDER_URI)
        else it[Keys.CACHE_LOCATION_CUSTOM_FOLDER_URI] = uri
    }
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
    suspend fun setSeedEnabled(enabled: Boolean) = edit { it[Keys.SEED_ENABLED] = enabled }
    suspend fun setSeedRatioLimit(ratio: Float) =
        edit { it[Keys.SEED_RATIO_LIMIT] = ratio.coerceAtLeast(0f) }
    suspend fun setSeedTimeLimitMinutes(minutes: Long) =
        edit { it[Keys.SEED_TIME_LIMIT_MINUTES] = minutes.coerceAtLeast(0L) }
    suspend fun setTorrentDhtEnabled(enabled: Boolean) =
        edit { it[Keys.TORRENT_DHT_ENABLED] = enabled }
    suspend fun setTorrentUploadLimitBps(bps: Long) =
        edit { it[Keys.TORRENT_UPLOAD_LIMIT_BPS] = bps.coerceAtLeast(0L) }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(raw: String?, default: E): E =
        raw?.let { runCatching { enumValues<E>().first { e -> e.name == it } }.getOrNull() } ?: default
}
