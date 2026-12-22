package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.downloader.model.EngineConditions
import com.vertex.dm.core.torrent.model.TorrentConfig
import kotlinx.coroutines.flow.StateFlow

/**
 * Runtime configuration the engine consumes. Implemented in the data layer on
 * top of DataStore so the downloader stays free of persistence dependencies.
 */
interface EngineConfigSource {
    val config: StateFlow<EngineConfig>
}

/**
 * Live device conditions (network snapshot, battery, charging) consumed by the
 * engine to gate downloads. Implemented in the data layer with receivers.
 */
interface EngineConditionsSource {
    val conditions: StateFlow<EngineConditions>
}

data class EngineConfig(
    val maxConcurrentDownloads: Int = 3,
    val maxConnectionsPerServer: Int = 0,
    /** 0 = unlimited. */
    val globalSpeedLimitBps: Long = 0L,
    /** Separate speed cap when on metered/mobile networks; 0 = fall back to global limit. */
    val mobileSpeedLimitBps: Long = 0L,
    val networkPolicy: NetworkPolicy = NetworkPolicy.ANY,
    val honorDataSaver: Boolean = true,
    val pauseOnLowBattery: Boolean = true,
    val lowBatteryThresholdPercent: Int = 15,
    val downloadOnlyWhileCharging: Boolean = false,
    val minFreeStorageBytes: Long = 500L * 1024 * 1024,
    /** When false, WAITING_* downloads stay parked until the user resumes. */
    val autoResume: Boolean = true,
    /** Gates the automatic per-chunk retry loop ("auto retry failed downloads"). */
    val autoRetry: Boolean = true,
    val autoRemoveCompletedDownloads: Boolean = false,
    val autoExtractArchives: Boolean = true,
    val useServerTimeForFileCreation: Boolean = false,
    val folderTemplate: String = "category",
    val doNotDownloadWebPages: Boolean = true,
    val scheduleStartMinutes: Int = 0,
    val scheduleEndMinutes: Int = 0,
    val scheduleDaysMask: Int = 0,
    val scheduleWifiOnly: Boolean = false,
    /** Default file-exists reaction (per-download values override it). */
    val conflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    val defaultBufferSizeKb: Int = 64,
    val defaultMaxRetries: Int = 3,
    val connectTimeoutSeconds: Int = 30,
    val readTimeoutSeconds: Int = 60,
    val torrentConfig: TorrentConfig = TorrentConfig(),
    val torrentRequireVpn: Boolean = false,
)
