package com.vertex.dm.service.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.service.download.notifications.DownloadNotifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Foreground service keeping the process alive while downloads run.
 *
 * The engine is a singleton independent of the service; the service mirrors
 * engine progress into notifications and stops itself after a grace period
 * once nothing is active. All commands arrive as intent actions, which also
 * serve notification buttons and the Quick Settings tile.
 */
@AndroidEntryPoint
class DownloadService : Service() {

    @Inject lateinit var engine: DownloadEngine
    @Inject lateinit var notifications: DownloadNotifications
    @Inject lateinit var downloadDao: DownloadDao
    @Inject lateinit var settingsRepository: SettingsRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Last moment at least one download was alive. */
    private var lastActiveAt = System.currentTimeMillis()

    /** Display-name cache so the 2 Hz progress loop never hits Room. */
    private val nameCache = ConcurrentHashMap<Long, String>()

    /** Scoped CPU/Wi-Fi locks held strictly while active downloads run (BG-08). */
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        notifications.ensureChannels()
        startAsForeground()
        observeProgress()
        observeOutcomes()
        watchIdle()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val downloadId = intent?.getLongExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, -1) ?: -1
        when (intent?.action) {
            DownloadServiceCommands.ACTION_START, null -> {
                lastActiveAt = System.currentTimeMillis()
                startAsForeground()
            }

            DownloadServiceCommands.ACTION_PAUSE ->
                if (downloadId > 0) serviceScope.launch { engine.pause(downloadId) }

            DownloadServiceCommands.ACTION_RESUME ->
                if (downloadId > 0) serviceScope.launch { engine.resume(downloadId) }

            DownloadServiceCommands.ACTION_CANCEL ->
                if (downloadId > 0) {
                    serviceScope.launch {
                        engine.cancel(downloadId)
                        nameCache.remove(downloadId)
                        notifications.dismissForDownload(downloadId)
                    }
                }

            DownloadServiceCommands.ACTION_RETRY ->
                if (downloadId > 0) serviceScope.launch { engine.retry(downloadId) }

            DownloadServiceCommands.ACTION_PAUSE_ALL ->
                serviceScope.launch { engine.pauseAll() }

            DownloadServiceCommands.ACTION_RESUME_ALL ->
                serviceScope.launch { engine.resumeAll() }

            DownloadServiceCommands.ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseTransferLocks()
        notifications.dismiss(DownloadNotifications.Tags.ACTIVE, notifications.groupSummaryId())
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Android 14+ caps dataSync foreground services (~6 h/day). On timeout we
     * persist progress (engine pause flushes chunk state), notify the user with
     * a one-tap Resume action, and stop cleanly (BG-03).
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTimeout(startId: Int) {
        handleForegroundTimeout()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleForegroundTimeout()
    }

    private fun handleForegroundTimeout() {
        serviceScope.launch {
            runCatching { engine.pauseAll() }
            releaseTransferLocks()
            notifications.postImportant(
                DownloadNotifications.Tags.SYSTEM,
                notifications.timeoutId(),
                notifications.timeoutNotification(),
            )
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun updateTransferLocks(active: Boolean) {
        if (active) {
            if (wakeLock?.isHeld != true) {
                runCatching {
                    val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vertex:download_transfer")?.apply {
                        setReferenceCounted(false)
                        acquire(30 * 60 * 1_000L) // bounded 30-min lease refreshed while active
                    }
                }
            }
            if (wifiLock?.isHeld != true) {
                runCatching {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    wifiLock = wm?.createWifiLock(mode, "vertex:download_wifi")?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                }
            }
        } else {
            releaseTransferLocks()
        }
    }

    private fun releaseTransferLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wifiLock = null
    }

    // ------------------------------------------------------------------

    private fun startAsForeground() {
        val notification = notifications.serviceNotification(engine.activeCount)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                notifications.serviceId(),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(notifications.serviceId(), notification)
        }
    }

    private fun observeProgress() {
        serviceScope.launch {
            var lastRefresh = 0L
            engine.progress.collect { snapshot ->
                val activeList = snapshot.values.filter {
                    it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PREPARING
                }
                if (snapshot.isNotEmpty()) lastActiveAt = System.currentTimeMillis()
                updateTransferLocks(activeList.isNotEmpty())
                if (activeList.size > 1) {
                    notifications.post(
                        DownloadNotifications.Tags.ACTIVE,
                        notifications.groupSummaryId(),
                        notifications.activeSummaryNotification(
                            activeCount = activeList.size,
                            totalSpeedBps = activeList.sumOf { it.speedBps },
                        ),
                    )
                } else {
                    notifications.dismiss(DownloadNotifications.Tags.ACTIVE, notifications.groupSummaryId())
                }

                snapshot.values.forEach { progress ->
                    val name = nameCache[progress.downloadId]
                        ?: downloadDao.getById(progress.downloadId)?.displayName
                            ?.also { nameCache[progress.downloadId] = it }
                        ?: progress.downloadId.toString()
                    when (progress.status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.PREPARING ->
                            notifications.post(
                                DownloadNotifications.Tags.ACTIVE,
                                notifications.activeIdFor(progress.downloadId),
                                notifications.activeNotification(progress, name),
                            )

                        DownloadStatus.PAUSED ->
                            notifications.postImportant(
                                DownloadNotifications.Tags.ACTIVE,
                                notifications.activeIdFor(progress.downloadId),
                                notifications.pausedNotification(
                                    progress.downloadId,
                                    name,
                                    progress.downloadedBytes,
                                    progress.totalBytes,
                                ),
                            )

                        else -> Unit
                    }
                }

                // Throttle keeper-notification refresh to ~1/5 s.
                val now = System.currentTimeMillis()
                if (snapshot.isNotEmpty() && now - lastRefresh > 5_000) {
                    sendBroadcast(Intent("com.vertex.dm.action.WIDGET_REFRESH").setPackage(packageName))
                    lastRefresh = now
                    startAsForeground()
                }
            }
        }
    }

    /**
     * Completion and failure notifications are driven by Room status
     * transitions — the live progress map drops entries when they finish, so
     * the DB is the reliable signal.
     */
    private fun observeOutcomes() {
        serviceScope.launch {
            val seen = HashMap<Long, String>()
            var seeded = false
            downloadDao.observeAll().collect { entities ->
                sendBroadcast(Intent("com.vertex.dm.action.WIDGET_REFRESH").setPackage(packageName))
                val liveIds = entities.mapTo(HashSet(entities.size)) { it.id }
                nameCache.keys.retainAll(liveIds)
                seen.keys.retainAll(liveIds)
                // Seed quietly so pre-existing rows do not re-notify on restart.
                if (!seeded) {
                    seeded = true
                    entities.forEach { seen[it.id] = it.status }
                    return@collect
                }
                val prefsNow = settingsRepository.preferences.first()
                val showCompleted = prefsNow.showCompletedNotification
                val autoDismissSeconds = prefsNow.autoDismissNotificationSeconds
                entities.forEach { entity ->
                    val previous = seen.put(entity.id, entity.status)
                    if (previous == entity.status) return@forEach
                    when (entity.status) {
                        DownloadStatus.COMPLETED.name -> {
                            notifications.dismissForDownload(entity.id)
                            nameCache.remove(entity.id)
                            if (showCompleted) {
                                notifications.postImportant(
                                    DownloadNotifications.Tags.COMPLETED,
                                    notifications.completedIdFor(entity.id),
                                    notifications.completedNotification(
                                        downloadId = entity.id,
                                        fileName = entity.displayName,
                                        sizeBytes = entity.totalBytes,
                                        autoDismissSeconds = autoDismissSeconds,
                                        fileUri = entity.finalFileUri,
                                        mimeType = entity.mimeType,
                                        playSound = prefsNow.notifySoundOnComplete,
                                        vibrate = prefsNow.notifyVibrateOnComplete,
                                    ),
                                )
                            }
                        }

                        DownloadStatus.CANCELED.name -> {
                            notifications.dismissForDownload(entity.id)
                            nameCache.remove(entity.id)
                        }

                        DownloadStatus.FAILED.name, DownloadStatus.EXPIRED.name -> {
                            notifications.dismissForDownload(entity.id)
                            nameCache.remove(entity.id)
                            notifications.postImportant(
                                DownloadNotifications.Tags.FAILED,
                                notifications.failedIdFor(entity.id),
                                notifications.failedNotification(
                                    entity.id,
                                    entity.displayName,
                                    entity.lastError,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun watchIdle() {
        serviceScope.launch {
            while (isActive) {
                delay(5_000)
                val snapshot = engine.progress.value
                val anyActive = snapshot.values.any {
                    it.status == DownloadStatus.DOWNLOADING ||
                        it.status == DownloadStatus.PREPARING
                }
                val anyPending = snapshot.values.any { it.status.isWaiting }
                val idleFor = System.currentTimeMillis() - lastActiveAt
                if (!anyActive && !anyPending && idleFor > IDLE_GRACE_MS) {
                    stopSelf()
                    break
                }
            }
        }
    }

    companion object {
        private const val IDLE_GRACE_MS = 15_000L

        fun startIntent(context: android.content.Context): Intent =
            Intent(context, DownloadService::class.java)
                .setAction(DownloadServiceCommands.ACTION_START)
    }
}
