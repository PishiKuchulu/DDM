package com.vertex.dm

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.ThemeModePref
import com.vertex.dm.core.datastore.PinCredentialStore
import com.vertex.dm.core.datastore.PinRecord
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.designsystem.theme.VertexTheme
import com.vertex.dm.core.designsystem.theme.ThemeMode
import com.vertex.dm.service.download.DownloadServiceCommands
import com.vertex.dm.ui.VertexApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Single-activity host. AppCompatActivity (not ComponentActivity) so that
 * per-app locales via AppCompatDelegate work with the in-app language switch.
 *
 * Handles: launcher, ACTION_VIEW http(s) links, ACTION_SEND / SEND_MULTIPLE
 * shared text, notification deep links and app shortcuts.
 *
 * THEME: the persisted [ThemeModePref] is collected from DataStore here and
 * applied via [VertexTheme] around the whole app — selection takes effect
 * immediately (recomposition) and survives restarts/process death (DataStore).
 * The splash screen stays up until the first preference snapshot arrives so
 * the first frame already uses the correct Light/Dark/OLED scheme.
 *
 * Interrupted-download restoration happens in [VertexApplication] (once per
 * process), never here — this activity is recreated on config changes.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var pinStore: PinCredentialStore

    /** Pending nav target derived from the launching intent (observable by Compose). */
    private var pendingRoute by mutableStateOf<String?>(null)
    private var pendingDownloadId by mutableStateOf(-1L)
    private var pendingUrl by mutableStateOf<String?>(null)
    private var pendingTorrentUri by mutableStateOf<String?>(null)
    private var pendingBulkText by mutableStateOf<String?>(null)

    /** Keeps the splash visible until the persisted theme has been read. */
    private val uiReady = MutableStateFlow(false)
    private val locked = mutableStateOf(false)
    private var biometricError by mutableStateOf<String?>(null)
    private var appLockEnabled = false
    private var lockInitialized = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !uiReady.value }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyPersistedLanguage()
        handleIntent(intent)

        setContent {
            val prefs by settings.preferences
                .collectAsStateWithLifecycle(initialValue = null as UserPreferences?)

            // First frame(s) render nothing while the splash covers the window;
            // the loaded snapshot decides the theme before any UI is drawn.
            val loaded = prefs ?: return@setContent
            LaunchedEffect(loaded) { uiReady.value = true }

            appLockEnabled = loaded.appLockMode.name != "NONE"
            val shouldFlagSecure = appLockEnabled || loaded.flagSecureEnabled
            DisposableEffect(shouldFlagSecure) {
                if (shouldFlagSecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose { }
            }
            LaunchedEffect(appLockEnabled) {
                if (!lockInitialized) {
                    locked.value = appLockEnabled
                    lockInitialized = true
                }
            }

            VertexTheme(
                mode = loaded.themeMode.toThemeMode(),
                useDynamicColor = loaded.useDynamicColor,
                reduceMotion = loaded.reduceMotion,
            ) {
                if (locked.value && appLockEnabled) {
                    AppLockScreen(
                        biometricAvailable = biometricAvailable(),
                        biometricEnabled = loaded.appLockBiometric,
                        biometricError = biometricError,
                        onPinSubmit = { pin -> unlockWithPin(pin, loaded.appLockPinSalt, loaded.appLockPinVerifier) },
                        onBiometric = ::promptBiometric,
                    )
                } else VertexApp(
                    startRoute = pendingRoute,
                    startDownloadId = pendingDownloadId,
                    startUrl = pendingUrl,
                    startTorrentUri = pendingTorrentUri,
                    startBulkText = pendingBulkText,
                    onConsumedStart = {
                        pendingRoute = null
                        pendingDownloadId = -1L
                        pendingUrl = null
                        pendingTorrentUri = null
                        pendingBulkText = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data
                val url = intent.dataString
                val isTorrentFile = data != null && (
                    intent.type.equals("application/x-bittorrent", ignoreCase = true) ||
                        (data.scheme in setOf("content", "file") &&
                            data.toString().lowercase().contains(".torrent"))
                    )
                if (isTorrentFile) {
                    pendingRoute = "add"
                    pendingTorrentUri = data.toString()
                } else if (url != null && UrlValidator.isValid(url)) {
                    pendingRoute = "add"
                    pendingUrl = url
                }
            }

            Intent.ACTION_SEND -> {
                val streamUri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null && (
                        intent.type.equals("application/x-bittorrent", ignoreCase = true) ||
                            streamUri.toString().lowercase().contains(".torrent")
                        )
                ) {
                    pendingRoute = "add"
                    pendingTorrentUri = streamUri.toString()
                } else {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    val urls = UrlValidator.extractUrls(text ?: "")
                    when {
                        urls.size > 1 -> {
                            pendingRoute = "add"
                            pendingBulkText = urls.joinToString("\n")
                        }
                        urls.size == 1 -> {
                            pendingRoute = "add"
                            pendingUrl = urls.first()
                        }
                    }
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val texts = intent.getStringArrayListExtra(Intent.EXTRA_TEXT)
                val urls = texts?.flatMap { UrlValidator.extractUrls(it) }?.distinct().orEmpty()
                when {
                    urls.size > 1 -> {
                        pendingRoute = "add"
                        pendingBulkText = urls.joinToString("\n")
                    }
                    urls.size == 1 -> {
                        pendingRoute = "add"
                        pendingUrl = urls.first()
                    }
                }
            }
        }

        // Notification / shortcut deep link
        when (intent.getStringExtra(DownloadServiceCommands.EXTRA_ROUTE)) {
            DownloadServiceCommands.ROUTE_HOME -> pendingRoute = "home"
            DownloadServiceCommands.ROUTE_DETAILS -> {
                pendingRoute = "details"
                pendingDownloadId =
                    intent.getLongExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, -1L)
            }
        }
        when (intent.getStringExtra(EXTRA_SHORTCUT)) {
            SHORTCUT_ADD -> {
                pendingRoute = "add"
                pendingUrl = intent.getStringExtra(Intent.EXTRA_TEXT)
            }

            SHORTCUT_DOWNLOADS -> pendingRoute = "files"
            SHORTCUT_SETTINGS -> pendingRoute = "settings"
        }
    }

    private fun applyPersistedLanguage() {
        lifecycleScope.launch {
            val tag = settings.preferences.first().languageTag
            if (tag != "system") {
                AppCompatDelegate.setApplicationLocales(
                    androidx.core.os.LocaleListCompat.forLanguageTags(tag),
                )
            }
        }
    }

    private fun ThemeModePref.toThemeMode(): ThemeMode = when (this) {
        ThemeModePref.SYSTEM -> ThemeMode.SYSTEM
        ThemeModePref.LIGHT -> ThemeMode.LIGHT
        ThemeModePref.DARK -> ThemeMode.DARK
        ThemeModePref.OLED -> ThemeMode.OLED
    }

    private suspend fun unlockWithPin(pin: String, salt: String?, verifier: String?): Boolean {
        if (salt.isNullOrBlank() || verifier.isNullOrBlank()) return false
        val ok = withContext(Dispatchers.Default) {
            pinStore.verify(pin, PinRecord(salt, verifier))
        }
        if (ok) {
            biometricError = null
            locked.value = false
        }
        return ok
    }

    private fun biometricAvailable(): Boolean =
        BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
        ) == BiometricManager.BIOMETRIC_SUCCESS

    private fun promptBiometric() {
        biometricError = null
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                biometricError = null
                locked.value = false
            }

            override fun onAuthenticationFailed() {
                biometricError = getString(R.string.app_lock_biometric_failed)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val userCanceled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                if (!userCanceled) {
                    biometricError = errString.toString().ifBlank {
                        getString(R.string.app_lock_biometric_failed)
                    }
                }
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.biometric_prompt_title))
                .setSubtitle(getString(R.string.biometric_prompt_subtitle))
                .setNegativeButtonText(getString(R.string.biometric_prompt_negative))
                .build(),
        )
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && appLockEnabled) locked.value = true
    }

    companion object {
        const val EXTRA_SHORTCUT = "shortcut"
        const val SHORTCUT_ADD = "add"
        const val SHORTCUT_DOWNLOADS = "downloads"
        const val SHORTCUT_SETTINGS = "settings"
    }
}
