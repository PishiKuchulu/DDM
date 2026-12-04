package com.vertex.dm.core.common.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared state machine behind Settings → Update ("Check for update") and
 * the on-launch update popup. Ported from Anvex `AppUpdateController`
 * (app/ui/components/AppUpdate.kt). One controller lives at the app root
 * (application-scoped singleton) so both surfaces observe the same
 * check/download, and a download started from either place is visible
 * (and cancellable) in both.
 *
 * DDM differences from Anvex: state is a [StateFlow] (this module has no
 * Compose dependency) instead of Compose `mutableStateOf`; failures are
 * logged with `android.util.Log` (DDM has no reliability log); the
 * auto-check is silent — a failed or asset-less auto-check leaves the
 * state at [State.Idle] so launch is never interrupted.
 */
@Singleton
class AppUpdateController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val checker: DdmUpdateChecker,
) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: AppUpdateInfo) : State
        data class Downloading(val info: AppUpdateInfo, val downloaded: Long, val total: Long) : State
        data class Downloaded(val info: AppUpdateInfo, val file: File) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    val currentVersion: String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "?"

    val currentVersionCode: Long =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        }.getOrNull() ?: -1L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var downloadJob: Job? = null
    private var autoCheckDone = false

    init {
        // A 60–160 MB APK used to sit in cache/shared forever after
        // installation (the installer reads it via FileProvider, so it
        // cannot be deleted at install time). Sweep files older than a
        // day plus any leftover `.part` files on controller creation.
        scope.launch(Dispatchers.IO) { sweepStaleUpdateFiles() }
    }

    /** Silent launch check: surfaces nothing unless an update exists. */
    fun checkSilent() {
        if (autoCheckDone) return
        autoCheckDone = true
        if (_state.value is State.Checking || _state.value is State.Downloading) return
        scope.launch {
            runCatching { resolveUpdate() }.onSuccess { result ->
                if (result is UpdateCheckResult.Available) {
                    _state.value = State.Available(
                        result.info.copy(expectedSha256 = checker.fetchExpectedSha256(result.info)),
                    )
                }
                // NoUpdate / NoAssetForDevice stay silent on auto-check.
            }.onFailure { e ->
                if (e is CancellationException) throw e
                DdmUpdateChecker.logWarn("Silent update check failed: ${e.message ?: e::class.simpleName}")
            }
        }
    }

    /** Manual check from Settings: every outcome is shown. */
    fun check() {
        if (_state.value is State.Checking || _state.value is State.Downloading) return
        _state.value = State.Checking
        scope.launch {
            try {
                _state.value = when (val result = resolveUpdate()) {
                    is UpdateCheckResult.Available -> State.Available(
                        result.info.copy(expectedSha256 = checker.fetchExpectedSha256(result.info)),
                    )
                    UpdateCheckResult.NoUpdate -> State.UpToDate
                    is UpdateCheckResult.NoAssetForDevice -> State.Failed(
                        "Version ${result.version} has no update package for this device " +
                            "(ABIs: ${result.supportedAbis.joinToString(", ")}).",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DdmUpdateChecker.logWarn("Update check failed: ${e.message ?: e::class.simpleName}")
                _state.value = State.Failed(e.message ?: "Update check failed")
            }
        }
    }

    private suspend fun resolveUpdate(): UpdateCheckResult =
        checker.fetchLatestNewerThan(currentVersion)

    fun download(info: AppUpdateInfo) {
        if (_state.value is State.Downloading) return
        // Update APKs deliberately stay on internal cacheDir regardless of
        // the user's cache-location choice: the installer is served through
        // a FileProvider rooted at internal cache.
        val dest = File(File(context.cacheDir, "shared"), "ddm-update-${info.version}.apk")
        _state.value = State.Downloading(info, 0L, info.sizeBytes)
        downloadJob = scope.launch {
            try {
                checker.download(
                    info.downloadUrl,
                    dest,
                    info.sha256Url,
                    expectedSha256 = info.expectedSha256,
                    maxBytes = info.sizeBytes,
                ) { downloaded, total ->
                    _state.value = State.Downloading(info, downloaded, total)
                }
                _state.value = State.Downloaded(info, dest)
            } catch (e: CancellationException) {
                File(dest.parentFile, dest.name + ".part").delete()
                _state.value = State.Available(info)
            } catch (e: Exception) {
                File(dest.parentFile, dest.name + ".part").delete()
                DdmUpdateChecker.logError("Update download failed: ${e.message ?: e::class.simpleName}")
                _state.value = State.Failed(e.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** Back to idle after the user dismisses an Available/UpToDate/Failed surface. */
    fun dismiss() {
        if (_state.value is State.Available || _state.value is State.UpToDate || _state.value is State.Failed) {
            _state.value = State.Idle
        }
    }

    /** Opens the system installer; routes to the unknown-apps consent first when needed. */
    fun install(file: File) {
        // Never hand the installer an APK signed with a different key
        // than the running app.
        if (!checker.verifySameSigner(context, file)) {
            DdmUpdateChecker.logError("Refused to install an APK signed with a different key: ${file.name}")
            _state.value = State.Failed("The downloaded APK is not signed with this app's key — refusing to install.")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val consent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(consent) }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Deletes stale update APKs (older than 24h) and `.part` leftovers. */
    internal fun sweepStaleUpdateFiles(nowMillis: Long = System.currentTimeMillis()) {
        runCatching {
            val dir = File(context.cacheDir, "shared")
            val cutoff = nowMillis - 24 * 60 * 60 * 1000L
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith("ddm-update-") && f.lastModified() < cutoff) f.delete()
                if (f.name.endsWith(".part")) f.delete()
            }
        }
    }
}
