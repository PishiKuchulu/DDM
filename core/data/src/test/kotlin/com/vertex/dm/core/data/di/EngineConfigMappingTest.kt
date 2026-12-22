package com.vertex.dm.core.data.di

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.UserPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The settings -> engine mapping is the single source of truth for which
 * preferences actually drive download behavior. Any drift between a DataStore
 * key and the engine config breaks a user-visible setting silently, so the
 * mapping is pinned by these tests.
 */
class EngineConfigMappingTest {

    @Test
    fun `every download-behavior preference maps into the engine config`() {
        val prefs = UserPreferences(
            maxActiveDownloads = 5,
            globalSpeedLimitBps = 204_800L,
            networkPolicy = NetworkPolicy.UNMETERED_ONLY,
            pauseOnLowBattery = true,
            lowBatteryThresholdPercent = 20,
            downloadOnlyWhileCharging = true,
            minFreeStorageMb = 1024,
            autoResume = false,
            autoRetry = false,
            autoRemoveCompletedDownloads = true,
            useServerTimeForFileCreation = true,
            maxConnectionsPerServer = 6,
            filenameConflictPolicy = ConflictPolicy.OVERWRITE,
            bufferSizeKb = 128,
            defaultMaxRetries = 7,
            connectTimeoutSeconds = 45,
            readTimeoutSeconds = 90,
            mobileSpeedLimitBps = 51_200L,
            honorDataSaver = false,
            folderTemplate = "host",
            torrentSeedingEnabled = true,
            torrentMaxSeedRatio = 2.0f,
            torrentRequireVpn = true,
            torrentEncryptionMode = "FORCED",
        )

        val config = prefs.toEngineConfig()

        assertEquals(5, config.maxConcurrentDownloads)
        assertEquals(204_800L, config.globalSpeedLimitBps)
        assertEquals(51_200L, config.mobileSpeedLimitBps)
        assertEquals(false, config.honorDataSaver)
        assertEquals("host", config.folderTemplate)
        assertEquals(true, config.torrentConfig.seedingEnabled)
        assertEquals(2.0f, config.torrentConfig.maxSeedRatio)
        assertEquals(true, config.torrentRequireVpn)
        assertEquals(com.vertex.dm.core.torrent.model.TorrentEncryptionMode.FORCED, config.torrentConfig.encryptionMode)
        assertEquals(NetworkPolicy.UNMETERED_ONLY, config.networkPolicy)
        assertEquals(true, config.pauseOnLowBattery)
        assertEquals(20, config.lowBatteryThresholdPercent)
        assertEquals(true, config.downloadOnlyWhileCharging)
        assertEquals(1024L * 1024 * 1024, config.minFreeStorageBytes)
        assertEquals(false, config.autoResume)
        assertEquals(false, config.autoRetry)
        assertEquals(true, config.autoRemoveCompletedDownloads)
        assertEquals(true, config.useServerTimeForFileCreation)
        assertEquals(6, config.maxConnectionsPerServer)
        assertEquals(ConflictPolicy.OVERWRITE, config.conflictPolicy)
        assertEquals(128, config.defaultBufferSizeKb)
        assertEquals(7, config.defaultMaxRetries)
        assertEquals(45, config.connectTimeoutSeconds)
        assertEquals(90, config.readTimeoutSeconds)
    }

    @Test
    fun `defaults keep the engine running at documented values`() {
        val config = UserPreferences().toEngineConfig()

        assertEquals(3, config.maxConcurrentDownloads)
        assertEquals(0L, config.globalSpeedLimitBps)
        assertEquals(NetworkPolicy.ANY, config.networkPolicy)
        assertEquals(true, config.autoResume)
        assertEquals(true, config.autoRetry)
        assertEquals(ConflictPolicy.AUTO_RENAME, config.conflictPolicy)
        assertEquals(500L * 1024 * 1024, config.minFreeStorageBytes)
        assertEquals(30, config.connectTimeoutSeconds)
        assertEquals(60, config.readTimeoutSeconds)
    }

    @Test
    fun `theme and proxy preferences do not leak into engine config`() {
        val prefs = UserPreferences(
            themeMode = ThemeModePref.OLED,
            proxy = com.vertex.dm.core.common.ProxySettings(
                mode = ProxyMode.MANUAL,
                type = ProxyType.SOCKS5,
                host = "127.0.0.1",
                port = 1080,
            ),
        )
        // Mapping must succeed and keep engine defaults untouched.
        val config = prefs.toEngineConfig()
        assertEquals(3, config.maxConcurrentDownloads)
    }
}
