package com.vertex.dm.core.datastore

import com.vertex.dm.core.common.AtelierAccent
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType

/**
 * Immutable snapshot of every user preference. Exposed as a [kotlinx.coroutines.flow.Flow]
 * by [SettingsDataStore].
 */
data class UserPreferences(
    // General
    val themeMode: ThemeModePref = ThemeModePref.SYSTEM,
    val accent: AtelierAccent = AtelierAccent.ORANGE,
    val useDynamicColor: Boolean = true,
    val onboardingCompleted: Boolean = false,
    /** null → app-private default directory; otherwise a persisted SAF tree uri. */
    val defaultSaveLocationUri: String? = null,
    val filenameConflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    val languageTag: String = "system",

    // Downloads
    val maxActiveDownloads: Int = 3,
    val defaultConnections: Int = 4,
    /** Maximum simultaneous HTTP connections to one server; 0 = unlimited. */
    val maxConnectionsPerServer: Int = 0,
    /** Bytes per second, 0 = unlimited. */
    val globalSpeedLimitBps: Long = 0L,
    /** Resume eligible downloads automatically; defaults to true like the DataStore fallback. */
    val autoResume: Boolean = true,
    val autoRetry: Boolean = true,
    val defaultMaxRetries: Int = 3,
    val showCompletedNotification: Boolean = true,
    val autoDismissNotificationSeconds: Int = 10,
    /** Drop completed-download history rows whose file has vanished from disk. */
    val autoRemoveDeletedFiles: Boolean = false,
    /** Remove completed downloads from the active download list while retaining history/files. */
    val autoRemoveCompletedDownloads: Boolean = false,
    /** Reject links whose probed MIME type is HTML/web content. */
    val doNotDownloadWebPages: Boolean = true,
    /** Apply the server Last-Modified timestamp to filesystem targets when supported. */
    val useServerTimeForFileCreation: Boolean = false,
    // Scheduler: daily window; 0 = disabled. Days use ISO bit mask (Mon=1..Sun=64).
    val scheduleStartMinutes: Int = 0,
    val scheduleEndMinutes: Int = 0,
    val scheduleDaysMask: Int = 0,
    val scheduleWifiOnly: Boolean = false,
    /** Automatically extract completed ZIP archives into a sibling folder. */
    val autoExtractArchives: Boolean = true,

    // Network
    val networkPolicy: NetworkPolicy = NetworkPolicy.ANY,
    val proxy: ProxySettings = ProxySettings(),

    // Battery & storage
    val pauseOnLowBattery: Boolean = true,
    val lowBatteryThresholdPercent: Int = 15,
    val downloadOnlyWhileCharging: Boolean = false,
    val minFreeStorageMb: Long = 500L,
    /** Cache/temp location for chunk .part files and torrent work dirs. */
    val cacheLocationMode: com.vertex.dm.core.common.cache.CacheLocationMode =
        com.vertex.dm.core.common.cache.CacheLocationMode.INTERNAL,
    /** Absolute path of the chosen volume's app-private cache dir; only read for CUSTOM. */
    val cacheLocationCustomPath: String? = null,
    /** SAF tree Uri of a user-picked folder for direct-download chunk parts; null = volume mode. */
    val cacheLocationCustomFolderUri: String? = null,

    // Torrent / seeding. Seeding is off by default: a download manager
    // should not upload without the user opting in.
    val seedEnabled: Boolean = false,
    /** 0 = no ratio limit. */
    val seedRatioLimit: Float = 0f,
    /** 0 = no time limit, in minutes. */
    val seedTimeLimitMinutes: Long = 0L,
    /** DHT on by default; turning it off stops all DHT traffic. */
    val torrentDhtEnabled: Boolean = true,
    /** Session-wide torrent upload cap in bytes/sec; 0 = unlimited. */
    val torrentUploadLimitBps: Long = 0L,

    // Privacy
    val clipboardSuggestionEnabled: Boolean = true,
    val historyRetentionDays: Int = 0, // 0 = keep forever
    val analyticsOptIn: Boolean = false,
    val crashReportingOptIn: Boolean = false,
    val appLockMode: AppLockMode = AppLockMode.NONE,
    val appLockPinSalt: String? = null,
    val appLockPinVerifier: String? = null,
    val appLockBiometric: Boolean = false,
    // PIN lockout state (AUD-569): persisted, not in-memory, so killing the
    // app does not reset the attempt budget. Deadline is wall-clock epoch
    // ms so it survives a reboot (elapsedRealtime does not).
    val appLockFailedAttempts: Int = 0,
    val appLockLockoutCount: Int = 0,
    val appLockLockoutUntilMs: Long = 0L,

    // Advanced
    val userAgent: String = DEFAULT_USER_AGENT,
    val connectTimeoutSeconds: Int = 30,
    val readTimeoutSeconds: Int = 60,
    val bufferSizeKb: Int = 64,
    val reduceMotion: Boolean = false,
)

enum class ThemeModePref { SYSTEM, LIGHT, DARK, OLED }

val DEFAULT_USER_AGENT =
    "VertexDownloadManager (Android)"


enum class AppLockMode { NONE, PIN }
