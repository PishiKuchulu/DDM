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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.vertex.dm.core.common.update.AppUpdateController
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    @Inject lateinit var updateController: AppUpdateController

    /** Pending nav target derived from the launching intent. */
    private var pendingRoute: String? = null
    private var pendingDownloadId: Long = -1L
    private var pendingUrl: String? = null

    /** Keeps the splash visible until the persisted theme has been read. */
    private val uiReady = MutableStateFlow(false)
    private val locked = mutableStateOf(false)
    private var appLockEnabled = false
    private var lockInitialized = false
    /** Latest preferences snapshot, so unlock logic can read lockout state. */
    private var latestPrefs: UserPreferences? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !uiReady.value }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyPersistedLanguage()
        handleIntent(intent)
        // Silent launch update check: surfaces nothing unless a newer
        // release exists (then the dialog appears once the app unlocks).
        // Guarded inside the controller to run once per process.
        updateController.checkSilent()

        setContent {
            val prefs by settings.preferences
                .collectAsStateWithLifecycle(initialValue = null as UserPreferences?)

            // First frame(s) render nothing while the splash covers the window;
            // the loaded snapshot decides the theme before any UI is drawn.
            val loaded = prefs ?: return@setContent
            latestPrefs = loaded
            LaunchedEffect(loaded) { uiReady.value = true }

            appLockEnabled = loaded.appLockMode.name != "NONE"
            if (appLockEnabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            if (!lockInitialized) {
                locked.value = appLockEnabled
                lockInitialized = true
            }

            VertexTheme(
                mode = loaded.themeMode.toThemeMode(),
                useDynamicColor = loaded.useDynamicColor,
                reduceMotion = loaded.reduceMotion,
                accent = loaded.accent,
            ) {
                if (locked.value && appLockEnabled) {
                    AppLockScreen(
                        biometricAvailable = biometricAvailable(),
                        biometricEnabled = loaded.appLockBiometric,
                        lockoutUntilMs = loaded.appLockLockoutUntilMs,
                        onPinSubmit = { pin -> unlockWithPin(pin, loaded.appLockPinSalt, loaded.appLockPinVerifier) },
                        onBiometric = ::promptBiometric,
                    )
                } else VertexApp(
                    startRoute = pendingRoute,
                    startDownloadId = pendingDownloadId,
                    startUrl = pendingUrl,
                    updateController = updateController,
                    onConsumedStart = {
                        pendingRoute = null
                        pendingDownloadId = -1L
                        pendingUrl = null
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val url = intent.dataString
                if (url != null && UrlValidator.isValid(url)) {
                    pendingRoute = "add"
                    pendingUrl = url
                }
            }

            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val url = UrlValidator.extractUrls(text ?: "").firstOrNull()
                if (url != null) {
                    pendingRoute = "add"
                    pendingUrl = url
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val texts = intent.getStringArrayListExtra(Intent.EXTRA_TEXT)
                val url = texts?.flatMap { UrlValidator.extractUrls(it) }?.firstOrNull()
                if (url != null) {
                    pendingRoute = "add"
                    pendingUrl = url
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

    /**
     * Verifies the PIN against the persisted lockout budget. The budget lives
     * in DataStore (not in-memory composable state), so killing the app does
     * not reset it. Five consecutive wrong PINs lock the form for 30 s,
     * doubling each time, capped at 5 minutes.
     */
    private fun unlockWithPin(pin: String, salt: String?, verifier: String?): Boolean {
        if (salt.isNullOrBlank() || verifier.isNullOrBlank()) return false
        val prefs = latestPrefs
        if (prefs != null && prefs.appLockLockoutUntilMs > System.currentTimeMillis()) {
            return false
        }
        val ok = pinStore.verify(pin, PinRecord(salt, verifier))
        if (ok) {
            locked.value = false
            lifecycleScope.launch { runCatching { settings.clearAppLockLockout() } }
        } else {
            // Atomic increment in DataStore: rapid consecutive failures
            // cannot lose increments to a stale read.
            lifecycleScope.launch {
                runCatching {
                    settings.recordFailedPinAttempt(
                        MAX_FAILED_ATTEMPTS,
                        BASE_LOCKOUT_SECONDS,
                        MAX_LOCKOUT_SECONDS,
                    )
                }
            }
        }
        return ok
    }

    private fun biometricAvailable(): Boolean =
        BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
        ) == BiometricManager.BIOMETRIC_SUCCESS

    private fun promptBiometric() {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                locked.value = false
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

        private const val MAX_FAILED_ATTEMPTS = 5
        private const val BASE_LOCKOUT_SECONDS = 30L
        private const val MAX_LOCKOUT_SECONDS = 300L
    }
}
