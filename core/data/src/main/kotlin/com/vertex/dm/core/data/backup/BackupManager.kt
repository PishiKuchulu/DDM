package com.vertex.dm.core.data.backup

import java.util.Base64
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.util.SecretRedactor
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadQueueDao
import com.vertex.dm.core.database.entity.DownloadQueueEntity
import com.vertex.dm.core.datastore.SettingsDataStore
import com.vertex.dm.core.datastore.ThemeModePref
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Portable JSON backup/restore for settings, queues, download list, and browser bookmarks (AUTO-01).
 *
 * Credentials (PIN verifier, proxy password, automation token, cookies) are NEVER exported
 * in plaintext backups. When a passphrase is supplied, the entire JSON payload is encrypted
 * with PBKDF2-HMAC-SHA256 + AES-256-GCM.
 */
@Singleton
class BackupManager @Inject constructor(
    private val settings: SettingsRepository,
    private val dataStore: SettingsDataStore,
    private val downloadDao: DownloadDao,
    private val queueDao: DownloadQueueDao,
    private val downloadRepository: DownloadRepository,
) {
    data class RestoreSummary(
        val restoredDownloads: Int,
        val restoredQueues: Int,
        val restoredSettings: Boolean,
    )

    suspend fun exportJson(passphrase: String? = null): String {
        val prefs = settings.current()
        val downloads = downloadDao.observeAll().first()
        val queues = queueDao.getAll()
        val bookmarks = dataStore.browserBookmarksJson().first().orEmpty()

        val root = JSONObject().apply {
            put("schemaVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("settings", JSONObject().apply {
                put("themeMode", prefs.themeMode.name)
                put("useDynamicColor", prefs.useDynamicColor)
                put("languageTag", prefs.languageTag)
                put("conflictPolicy", prefs.filenameConflictPolicy.name)
                put("maxActiveDownloads", prefs.maxActiveDownloads)
                put("defaultConnections", prefs.defaultConnections)
                put("maxConnectionsPerServer", prefs.maxConnectionsPerServer)
                put("globalSpeedLimitBps", prefs.globalSpeedLimitBps)
                put("mobileSpeedLimitBps", prefs.mobileSpeedLimitBps)
                put("autoResume", prefs.autoResume)
                put("autoRetry", prefs.autoRetry)
                put("defaultMaxRetries", prefs.defaultMaxRetries)
                put("folderTemplate", prefs.folderTemplate)
                put("networkPolicy", prefs.networkPolicy.name)
                put("honorDataSaver", prefs.honorDataSaver)
                put("dnsMode", prefs.dnsMode)
                put("customDohUrl", prefs.customDohUrl)
                put("blockCleartextHttp", prefs.blockCleartextHttp)
                put("torrentEnableDht", prefs.torrentEnableDht)
                put("torrentEnablePex", prefs.torrentEnablePex)
                put("torrentEnableUpnp", prefs.torrentEnableUpnp)
                put("torrentEnableUtp", prefs.torrentEnableUtp)
                put("torrentEnableLsd", prefs.torrentEnableLsd)
                put("torrentEncryptionMode", prefs.torrentEncryptionMode)
                put("torrentSeedingEnabled", prefs.torrentSeedingEnabled)
                put("torrentMaxSeedRatio", prefs.torrentMaxSeedRatio.toDouble())
                put("torrentMaxSeedMinutes", prefs.torrentMaxSeedMinutes)
                put("torrentUploadLimitBps", prefs.torrentUploadLimitBps)
                put("torrentRequireVpn", prefs.torrentRequireVpn)
                put("browserAdBlockEnabled", prefs.browserAdBlockEnabled)
                put("flagSecureEnabled", prefs.flagSecureEnabled)
            })
            put("queues", JSONArray().apply {
                queues.forEach { q ->
                    put(JSONObject().apply {
                        put("name", q.name)
                        put("maxConcurrent", q.maxConcurrent)
                        put("speedLimitBps", q.speedLimitBps)
                        put("wifiOnly", q.wifiOnly)
                        put("isDefault", q.isDefault)
                    })
                }
            })
            put("downloads", JSONArray().apply {
                downloads.forEach { d ->
                    put(JSONObject().apply {
                        put("url", SecretRedactor.redactUrl(d.url))
                        put("fileName", d.finalFileName)
                        put("connections", d.connectionCount)
                        put("speedLimitBps", d.speedLimitBytesPerSec)
                        put("requiresCharging", d.requiresCharging)
                        put("requiresUnmetered", d.requiresUnmeteredNetwork)
                    })
                }
            })
            if (bookmarks.isNotBlank()) put("bookmarksJson", bookmarks)
        }

        val plainJson = root.toString(2)
        return if (!passphrase.isNullOrEmpty()) {
            encryptBackup(plainJson, passphrase)
        } else {
            plainJson
        }
    }

    suspend fun importJson(raw: String, passphrase: String? = null): RestoreSummary {
        val decoded = if (raw.trimStart().startsWith(ENCRYPTED_PREFIX)) {
            require(!passphrase.isNullOrEmpty()) { "Passphrase required for encrypted backup" }
            decryptBackup(raw.trim(), passphrase)
        } else {
            raw
        }
        val root = JSONObject(decoded)
        var restoredSettings = false
        root.optJSONObject("settings")?.let { s ->
            runCatching { ThemeModePref.valueOf(s.optString("themeMode")) }.onSuccess { settings.setThemeMode(it) }
            if (s.has("useDynamicColor")) settings.setDynamicColor(s.optBoolean("useDynamicColor"))
            if (s.has("languageTag")) settings.setLanguageTag(s.optString("languageTag", "system"))
            runCatching { ConflictPolicy.valueOf(s.optString("conflictPolicy")) }.onSuccess { settings.setConflictPolicy(it) }
            if (s.has("maxActiveDownloads")) settings.setMaxActiveDownloads(s.optInt("maxActiveDownloads", 3))
            if (s.has("defaultConnections")) settings.setDefaultConnections(s.optInt("defaultConnections", 8))
            if (s.has("globalSpeedLimitBps")) settings.setGlobalSpeedLimit(s.optLong("globalSpeedLimitBps", 0L))
            if (s.has("mobileSpeedLimitBps")) settings.setMobileSpeedLimit(s.optLong("mobileSpeedLimitBps", 0L))
            if (s.has("autoResume")) settings.setAutoResume(s.optBoolean("autoResume", true))
            if (s.has("autoRetry")) settings.setAutoRetry(s.optBoolean("autoRetry", true))
            if (s.has("defaultMaxRetries")) settings.setDefaultMaxRetries(s.optInt("defaultMaxRetries", 3))
            if (s.has("folderTemplate")) settings.setFolderTemplate(s.optString("folderTemplate", "category"))
            runCatching { NetworkPolicy.valueOf(s.optString("networkPolicy")) }.onSuccess { settings.setNetworkPolicy(it) }
            if (s.has("honorDataSaver")) settings.setHonorDataSaver(s.optBoolean("honorDataSaver", true))
            if (s.has("dnsMode")) settings.setDnsMode(s.optString("dnsMode", "SYSTEM"))
            if (s.has("customDohUrl")) settings.setCustomDohUrl(s.optString("customDohUrl", ""))
            if (s.has("blockCleartextHttp")) settings.setBlockCleartextHttp(s.optBoolean("blockCleartextHttp", false))
            if (s.has("torrentEnableDht")) settings.setTorrentEnableDht(s.optBoolean("torrentEnableDht", true))
            if (s.has("torrentEnablePex")) settings.setTorrentEnablePex(s.optBoolean("torrentEnablePex", true))
            if (s.has("torrentEnableUpnp")) settings.setTorrentEnableUpnp(s.optBoolean("torrentEnableUpnp", true))
            if (s.has("torrentEnableUtp")) settings.setTorrentEnableUtp(s.optBoolean("torrentEnableUtp", true))
            if (s.has("torrentEnableLsd")) settings.setTorrentEnableLsd(s.optBoolean("torrentEnableLsd", false))
            if (s.has("torrentEncryptionMode")) settings.setTorrentEncryptionMode(s.optString("torrentEncryptionMode", "PREFERRED"))
            if (s.has("torrentSeedingEnabled")) settings.setTorrentSeedingEnabled(s.optBoolean("torrentSeedingEnabled", false))
            if (s.has("torrentMaxSeedRatio")) settings.setTorrentMaxSeedRatio(s.optDouble("torrentMaxSeedRatio", 1.0).toFloat())
            if (s.has("torrentMaxSeedMinutes")) settings.setTorrentMaxSeedMinutes(s.optInt("torrentMaxSeedMinutes", 30))
            if (s.has("torrentUploadLimitBps")) settings.setTorrentUploadLimit(s.optLong("torrentUploadLimitBps", 0L))
            if (s.has("torrentRequireVpn")) settings.setTorrentRequireVpn(s.optBoolean("torrentRequireVpn", false))
            if (s.has("browserAdBlockEnabled")) settings.setBrowserAdBlockEnabled(s.optBoolean("browserAdBlockEnabled", true))
            if (s.has("flagSecureEnabled")) settings.setFlagSecureEnabled(s.optBoolean("flagSecureEnabled", false))
            restoredSettings = true
        }

        var restoredQueues = 0
        root.optJSONArray("queues")?.let { arr ->
            val existingNames = queueDao.getAll().map { it.name.lowercase() }.toSet()
            for (i in 0 until arr.length()) {
                val q = arr.optJSONObject(i) ?: continue
                val name = q.optString("name").trim()
                if (name.isBlank() || name.lowercase() in existingNames) continue
                queueDao.insert(
                    DownloadQueueEntity(
                        name = name,
                        maxConcurrent = q.optInt("maxConcurrent", 3).coerceIn(1, 16),
                        speedLimitBps = q.optLong("speedLimitBps", 0L).coerceAtLeast(0L),
                        wifiOnly = q.optBoolean("wifiOnly", false),
                        isDefault = false,
                    ),
                )
                restoredQueues++
            }
        }

        var restoredDownloads = 0
        root.optJSONArray("downloads")?.let { arr ->
            val batch = mutableListOf<AddDownloadRequest>()
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val url = d.optString("url").trim()
                if (url.isBlank() || url.contains("***")) continue
                batch += AddDownloadRequest(
                    url = url,
                    fileName = d.optString("fileName").takeIf { it.isNotBlank() },
                    connections = d.optInt("connections", 8),
                    speedLimitBps = d.optLong("speedLimitBps", 0L),
                    requiresCharging = d.optBoolean("requiresCharging", false),
                    requiresUnmeteredNetwork = d.optBoolean("requiresUnmetered", false),
                    autoStart = false,
                )
            }
            if (batch.isNotEmpty()) {
                restoredDownloads = downloadRepository.addBulk(batch).size
            }
        }

        root.optString("bookmarksJson").takeIf { it.isNotBlank() }?.let {
            dataStore.setBrowserBookmarksJson(it)
        }
        return RestoreSummary(restoredDownloads, restoredQueues, restoredSettings)
    }

    companion object {
        private const val ENCRYPTED_PREFIX = "VERTEX_BACKUP_ENC_V1:"
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 12
        private const val ITERATIONS = 100_000

        internal fun encryptBackup(plain: String, passphrase: String): String {
            val rng = SecureRandom()
            val salt = ByteArray(SALT_BYTES).also(rng::nextBytes)
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val payload = ByteBuffer.allocate(SALT_BYTES + IV_BYTES + ct.size)
                .put(salt).put(cipher.iv).put(ct).array()
            return ENCRYPTED_PREFIX + Base64.getEncoder().encodeToString(payload)
        }

        internal fun decryptBackup(encoded: String, passphrase: String): String {
            val bytes = Base64.getDecoder().decode(encoded.removePrefix(ENCRYPTED_PREFIX))
            require(bytes.size > SALT_BYTES + IV_BYTES) { "Corrupt encrypted backup" }
            val salt = bytes.copyOfRange(0, SALT_BYTES)
            val iv = bytes.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
            val ct = bytes.copyOfRange(SALT_BYTES + IV_BYTES, bytes.size)
            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(ct).toString(Charsets.UTF_8)
        }

        private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
            val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, 256)
            return try {
                val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                SecretKeySpec(raw, "AES")
            } finally {
                spec.clearPassword()
            }
        }
    }
}
