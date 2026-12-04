package com.vertex.dm.service.download

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.core.torrent.engine.TorrentSessionManager
import com.vertex.dm.service.download.notifications.DownloadNotifications
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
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
    @Inject lateinit var torrentSessionManager: TorrentSessionManager
    @Inject lateinit var notifications: DownloadNotifications
    @Inject lateinit var downloadDao: DownloadDao
    @Inject lateinit var settingsRepository: SettingsRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Last moment at least one download was alive. */
    private var lastActiveAt = System.currentTimeMillis()

    /** Display-name cache so the 2 Hz progress loop never hits Room. */
    private val nameCache = ConcurrentHashMap<Long, String>()

    /**
     * A throw in a serviceScope child would otherwise reach the default
     * uncaught-exception handler and crash the process. Action launches
     * surface the failure as a per-download failure notification (the
     * durable error state lives on the download row's status/lastError).
     */
    private fun actionLaunch(downloadId: Long, block: suspend () -> Unit) {
        serviceScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.w(TAG, "Download action failed for $downloadId: ${t.message}")
                val name = nameCache[downloadId]
                    ?: runCatching { downloadDao.getById(downloadId)?.displayName }.getOrNull()
                    ?: downloadId.toString()
                runCatching {
                    notifications.postImportant(
                        notifications.failedIdFor(downloadId),
                        notifications.failedNotification(downloadId, name, t.message),
                    )
                }
            }
        }
    }

    /** Long-lived observers restart after a failure instead of dying silently. */
    private fun observingLaunch(block: suspend CoroutineScope.() -> Unit) {
        serviceScope.launch {
            while (isActive) {
                try {
                    block()
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    android.util.Log.w(TAG, "Service observer failed, retrying: ${t.message}")
                    delay(5_000)
                }
            }
        }
    }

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
                if (downloadId > 0) actionLaunch(downloadId) { engine.pause(downloadId) }

            DownloadServiceCommands.ACTION_RESUME ->
                if (downloadId > 0) actionLaunch(downloadId) { engine.resume(downloadId) }

            DownloadServiceCommands.ACTION_CANCEL ->
                if (downloadId > 0) {
                    actionLaunch(downloadId) {
                        engine.cancel(downloadId)
                        notifications.dismissForDownload(downloadId)
                    }
                }

            DownloadServiceCommands.ACTION_RETRY ->
                if (downloadId > 0) actionLaunch(downloadId) { engine.retry(downloadId) }

            DownloadServiceCommands.ACTION_PAUSE_ALL ->
                serviceScope.launch {
                    try { engine.pauseAll() } catch (e: CancellationException) { throw e }
                    catch (t: Throwable) { android.util.Log.w(TAG, "Pause-all failed: ${t.message}") }
                }

            DownloadServiceCommands.ACTION_RESUME_ALL ->
                serviceScope.launch {
                    try { engine.resumeAll() } catch (e: CancellationException) { throw e }
                    catch (t: Throwable) { android.util.Log.w(TAG, "Resume-all failed: ${t.message}") }
                }

            DownloadServiceCommands.ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        // serviceScope is cancelled below, so stop the torrent session on a
        // fresh scope: a lingering DHT session would keep peer traffic alive
        // after the service is gone. Seeding stops too, but working
        // directories are kept so seeding can resume after a restart.
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { engine.stopAllSeeding(deleteWorkDir = false) }
            runCatching { torrentSessionManager.stopIfIdle() }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Android 14+ caps dataSync foreground services (~6 h/day). On timeout we
     * persist progress (engine pause flushes chunk state) and stop cleanly so
     * nothing is lost and the app never crashes with ForegroundServiceDidNotStop.
     */
    override fun onTimeout(startId: Int) {
        serviceScope.launch {
            runCatching { engine.pauseAll() }
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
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
        observingLaunch {
            var lastRefresh = 0L
            engine.progress.collect { snapshot ->
                if (snapshot.isNotEmpty()) lastActiveAt = System.currentTimeMillis()

                snapshot.values.forEach { progress ->
                    val name = nameCache[progress.downloadId]
                        ?: downloadDao.getById(progress.downloadId)?.displayName
                            ?.also { nameCache[progress.downloadId] = it }
                        ?: progress.downloadId.toString()
                    when (progress.status) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.PREPARING ->
                            notifications.post(
                                notifications.activeIdFor(progress.downloadId),
                                notifications.activeNotification(progress, name),
                            )

                        DownloadStatus.PAUSED ->
                            notifications.postImportant(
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
        observingLaunch {
            val seen = HashMap<Long, String>()
            var seeded = false
            downloadDao.observeAll().collect { entities ->
                sendBroadcast(Intent("com.vertex.dm.action.WIDGET_REFRESH").setPackage(packageName))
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
                                    notifications.completedIdFor(entity.id),
                                    notifications.completedNotification(
                                        entity.id,
                                        entity.displayName,
                                        entity.totalBytes,
                                        autoDismissSeconds,
                                    ),
                                )
                            }
                        }

                        DownloadStatus.FAILED.name, DownloadStatus.EXPIRED.name -> {
                            notifications.dismissForDownload(entity.id)
                            nameCache.remove(entity.id)
                            notifications.postImportant(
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
        observingLaunch {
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
        private const val TAG = "DownloadService"
        private const val IDLE_GRACE_MS = 15_000L

        fun startIntent(context: android.content.Context): Intent =
            Intent(context, DownloadService::class.java)
                .setAction(DownloadServiceCommands.ACTION_START)
    }
}
