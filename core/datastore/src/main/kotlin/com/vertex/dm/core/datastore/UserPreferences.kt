package com.vertex.dm.core.datastore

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
    val useDynamicColor: Boolean = false,
    val onboardingCompleted: Boolean = false,
    /** null → app-private default directory; otherwise a persisted SAF tree uri. */
    val defaultSaveLocationUri: String? = null,
    val filenameConflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    val languageTag: String = "system",

    // Downloads
    val maxActiveDownloads: Int = 3,
    val defaultConnections: Int = 8,
    /** Maximum simultaneous HTTP connections to one server; 0 = unlimited. */
    val maxConnectionsPerServer: Int = 0,
    /** Bytes per second, 0 = unlimited. */
    val globalSpeedLimitBps: Long = 0L,
    /** Separate speed cap when on metered/cellular networks; 0 = use global limit. */
    val mobileSpeedLimitBps: Long = 0L,
    /** Auto-resume downloads parked in WAITING_* when conditions return; startup never auto-resumes. */
    val autoResume: Boolean = true,
    val autoRetry: Boolean = true,
    val defaultMaxRetries: Int = 3,
    val showCompletedNotification: Boolean = true,
    val notifySoundOnComplete: Boolean = true,
    val notifyVibrateOnComplete: Boolean = true,
    val autoDismissNotificationSeconds: Int = 10,
    /** Drop completed-download history rows whose file has vanished from disk. */
    val autoRemoveDeletedFiles: Boolean = false,
    /** Remove completed downloads from the active download list while retaining history/files. */
    val autoRemoveCompletedDownloads: Boolean = false,
    /** Reject links whose probed MIME type is HTML/web content. */
    val doNotDownloadWebPages: Boolean = true,
    /** Apply the server Last-Modified timestamp to filesystem targets when supported. */
    val useServerTimeForFileCreation: Boolean = false,
    /** App-private folder organization template: category | domain | date | category_domain | category_date | flat. */
    val folderTemplate: String = "category",
    /** Action triggered after all active/queued downloads finish. */
    val postCompletionAction: PostCompletionAction = PostCompletionAction.NONE,
    // Scheduler: daily window; 0 = disabled. Days use ISO bit mask (Mon=1..Sun=64).
    val scheduleStartMinutes: Int = 0,
    val scheduleEndMinutes: Int = 0,
    val scheduleDaysMask: Int = 0,
    val scheduleWifiOnly: Boolean = false,
    /** Automatically extract completed ZIP archives into a sibling folder. */
    val autoExtractArchives: Boolean = true,

    // Network
    val networkPolicy: NetworkPolicy = NetworkPolicy.ANY,
    val honorDataSaver: Boolean = true,
    val proxy: ProxySettings = ProxySettings(),
    /** SYSTEM | CLOUDFLARE | GOOGLE | QUAD9 | CUSTOM */
    val dnsMode: String = "SYSTEM",
    val customDohUrl: String = "",
    val blockCleartextHttp: Boolean = false,

    // BitTorrent
    val torrentEnableDht: Boolean = true,
    val torrentEnablePex: Boolean = true,
    val torrentEnableUpnp: Boolean = true,
    val torrentEnableUtp: Boolean = true,
    val torrentEnableLsd: Boolean = false,
    /** DISABLED | PREFERRED | FORCED (obfuscation only, not anonymity). */
    val torrentEncryptionMode: String = "PREFERRED",
    val torrentSeedingEnabled: Boolean = false,
    val torrentMaxSeedRatio: Float = 1.0f,
    val torrentMaxSeedMinutes: Int = 30,
    val torrentUploadLimitBps: Long = 0L,
    val torrentMaxConnections: Int = 120,
    val torrentRequireVpn: Boolean = false,
    val torrentBindInterface: String = "",
    val torrentLegalAccepted: Boolean = false,

    // Browser
    val browserAdBlockEnabled: Boolean = true,
    val browserSearchEngine: String = "https://duckduckgo.com/?q=",

    // Battery & storage
    val pauseOnLowBattery: Boolean = true,
    val lowBatteryThresholdPercent: Int = 15,
    val downloadOnlyWhileCharging: Boolean = false,
    val minFreeStorageMb: Long = 500L,

    // Privacy & automation
    val clipboardSuggestionEnabled: Boolean = true,
    val historyRetentionDays: Int = 0, // 0 = keep forever
    val analyticsOptIn: Boolean = false,
    val crashReportingOptIn: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val appLockMode: AppLockMode = AppLockMode.NONE,
    val appLockPinSalt: String? = null,
    val appLockPinVerifier: String? = null,
    val appLockBiometric: Boolean = false,
    val automationApiEnabled: Boolean = false,
    val automationApiToken: String? = null,

    // Advanced
    val userAgent: String = DEFAULT_USER_AGENT,
    val connectTimeoutSeconds: Int = 30,
    val readTimeoutSeconds: Int = 60,
    val bufferSizeKb: Int = 64,
    val reduceMotion: Boolean = false,
)

enum class ThemeModePref { SYSTEM, LIGHT, DARK, OLED }

val DEFAULT_USER_AGENT =
    "DragonDownloadManager/1.12.11 (Android)"


enum class AppLockMode { NONE, PIN }

enum class PostCompletionAction { NONE, STOP_SERVICE, LOCK_APP }
