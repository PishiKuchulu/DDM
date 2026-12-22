package com.vertex.dm.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.security.MessageDigest
import javax.inject.Inject

/**
 * Opt-in Intent API for Tasker / Automate / MacroDroid (AUTO-02).
 *
 * Disabled by default (`automationApiEnabled == false`). When enabled in Settings,
 * every broadcast MUST present the user-generated high-entropy token (`extra_token`),
 * verified in constant time via [MessageDigest.isEqual].
 */
@AndroidEntryPoint
class AutomationReceiver : BroadcastReceiver() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var addDownload: AddDownloadUseCase
    @Inject lateinit var downloadRepository: DownloadRepository

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return
        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                val prefs = settingsRepository.current()
                val expected = prefs.automationApiToken
                val supplied = intent.getStringExtra(EXTRA_TOKEN)
                if (!prefs.automationApiEnabled || expected.isNullOrBlank() || supplied.isNullOrBlank()) {
                    return@launch
                }
                if (!MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), supplied.toByteArray(Charsets.UTF_8))) {
                    return@launch
                }
                when (action) {
                    ACTION_ADD -> {
                        val url = intent.getStringExtra(EXTRA_URL)?.let(UrlValidator::normalize) ?: return@launch
                        val startNow = intent.getBooleanExtra(EXTRA_START_NOW, false)
                        addDownload(
                            AddDownloadRequest(
                                url = url,
                                fileName = intent.getStringExtra(EXTRA_FILENAME),
                                autoStart = startNow,
                            ),
                        )
                    }

                    ACTION_PAUSE_ALL -> downloadRepository.pauseAll()
                    ACTION_RESUME_ALL -> downloadRepository.resumeAll()
                }
            } finally {
                pending.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        const val ACTION_ADD = "com.vertex.dm.action.AUTOMATION_ADD"
        const val ACTION_PAUSE_ALL = "com.vertex.dm.action.AUTOMATION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.vertex.dm.action.AUTOMATION_RESUME_ALL"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_URL = "url"
        const val EXTRA_FILENAME = "filename"
        const val EXTRA_START_NOW = "start_now"

        private val ALLOWED_ACTIONS = setOf(ACTION_ADD, ACTION_PAUSE_ALL, ACTION_RESUME_ALL)
    }
}
