package com.vertex.dm.core.common.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/** A newer signed release published on GitHub, with the APK for this device. */
data class AppUpdateInfo(
    val version: String,
    val tag: String,
    val apkName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Url: String? = null,
    val expectedSha256: String? = null,
)

/** Outcome of a release-list check. */
sealed interface UpdateCheckResult {
    data object NoUpdate : UpdateCheckResult
    data class Available(val info: AppUpdateInfo) : UpdateCheckResult
    /** A newer release exists, but no split matches this device's ABIs. */
    data class NoAssetForDevice(
        val version: String,
        val tag: String,
        val supportedAbis: List<String>,
    ) : UpdateCheckResult
}

/**
 * In-app update check against this app's own distribution channel — the
 * versioned GitHub releases of PishiKuchulu/DDM. Ported from Anvex
 * `AppUpdateChecker` (core/android), same rules: deliberately NOT the
 * `/releases/latest` endpoint (a rolling tag could shadow a versioned
 * release), the list is scanned for strict `vX.Y.Z` tags and the highest
 * wins, drafts and prereleases are skipped. No token needed (public repo);
 * no data leaves the device beyond the request itself.
 *
 * DDM adaptations (see also docs/RELEASE_NOTES.md, 1.12.2 note):
 * - Per-ABI splits, no universal APK: the asset must be named
 *   `DDM-<version>-<abi>-release.apk` for one of the device's ABIs, tried
 *   in [Build.SUPPORTED_ABIS] order. A newer release with no matching
 *   split reports [UpdateCheckResult.NoAssetForDevice] instead of silently
 *   looking up to date.
 * - Version comparison is by the release tag's semantic version against
 *   the installed versionName. The GitHub Releases API exposes no
 *   versionCode, so a versionCode comparison is impossible from the
 *   listing — and unnecessary: all splits of one release share one
 *   versionCode, so a newer tag implies a newer versionCode for every
 *   split. The installed versionCode is shown in Settings next to the
 *   versionName.
 */
@Singleton
open class DdmUpdateChecker @Inject constructor(
    private val httpGateway: UpdateHttpGateway,
    private val abiProvider: DeviceAbiProvider,
) {

    /** The newest release strictly newer than [currentVersion], or the reason there is none. */
    open suspend fun fetchLatestNewerThan(currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val releases = JSONArray(httpGateway.get(RELEASES_URL))
            val abis = abiProvider.supportedAbis()
            var best: AppUpdateInfo? = null
            var bestNoAsset: UpdateCheckResult.NoAssetForDevice? = null
            for (i in 0 until releases.length()) {
                val rel = releases.optJSONObject(i) ?: continue
                if (rel.optBoolean("draft") || rel.optBoolean("prerelease")) continue
                val tag = rel.optString("tag_name")
                val version = VersionNumbers.parse(tag)?.joinToString(".") ?: continue
                if (!VersionNumbers.isNewer(version, currentVersion)) continue
                val current = best
                if (current != null && !VersionNumbers.isNewer(version, current.version)) continue
                val assets = rel.optJSONArray("assets")
                val asset = pickAsset(assets, version, abis)
                if (asset == null) {
                    if (bestNoAsset == null || VersionNumbers.isNewer(version, bestNoAsset.version)) {
                        bestNoAsset = UpdateCheckResult.NoAssetForDevice(version, tag, abis)
                    }
                    continue
                }
                val shaAsset = pickShaAsset(assets, asset.optString("name"))
                best = AppUpdateInfo(
                    version = version,
                    tag = tag,
                    apkName = asset.optString("name"),
                    downloadUrl = asset.optString("browser_download_url"),
                    sizeBytes = asset.optLong("size"),
                    sha256Url = shaAsset?.optString("browser_download_url")?.takeIf { it.isNotBlank() },
                )
            }
            when {
                best != null -> UpdateCheckResult.Available(best)
                bestNoAsset != null -> bestNoAsset
                else -> UpdateCheckResult.NoUpdate
            }
        }

    /**
     * Fetch the expected SHA-256 text for [info] (best-effort; null on any
     * failure). The URL passes the same release-URL guard the download
     * itself uses, and the value is shape-validated.
     */
    suspend fun fetchExpectedSha256(info: AppUpdateInfo): String? = withContext(Dispatchers.IO) {
        val url = info.sha256Url?.takeIf { it.isNotBlank() } ?: return@withContext null
        runCatching {
            requireDdmReleaseUrl(url)
            httpGateway.get(url).trim().split(Regex("\\s+")).firstOrNull()?.lowercase()
                ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
        }.getOrNull()
    }

    /**
     * Downloads [url] to [dest] (via a `.part` sibling, renamed on success),
     * reporting (downloaded, total) progress. Cancellation lands between
     * chunks; a cancelled or failed attempt only leaves the `.part` file,
     * which the caller removes.
     *
     * The checksum is MANDATORY (a release without a published `.sha256`
     * asset is refused — every published DDM release ships one), both URLs
     * must be DDM release-download URLs, and the hash is computed in the
     * same pass as the download.
     */
    suspend fun download(
        url: String,
        dest: File,
        sha256Url: String? = null,
        expectedSha256: String? = null,
        /** Listing size from the release asset; 0/unknown falls back to the floor. */
        maxBytes: Long = 0L,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ) {
        requireDdmReleaseUrl(url)
        require(!sha256Url.isNullOrBlank()) { "Update has no published checksum — refusing to install." }
        requireDdmReleaseUrl(sha256Url)
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            try {
                val code = conn.responseCode
                check(code in 200..299) { "Download failed (HTTP $code)" }
                // Redirects from github.com release downloads land on
                // GitHub's asset CDN; anything outside the allowlist is suspect.
                val finalHost = conn.url.host
                check(isAllowedUpdateRedirectHost(finalHost)) {
                    "Update download redirected to an unexpected host: $finalHost"
                }
                val total = conn.contentLengthLong
                // A tampered listing must not stream gigabytes into cache:
                // the listing size bounds the download, with a floor for
                // listings that under-report, and the same cap applies when
                // Content-Length is absent or negative.
                val maxAllowed = maxOf(maxBytes, MIN_APK_MAX_BYTES)
                check(total <= 0 || total <= maxAllowed) {
                    "Update is larger than expected ($total bytes, limit $maxAllowed)."
                }
                dest.parentFile?.mkdirs()
                val part = File(dest.parentFile, dest.name + ".part")
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            downloaded += n
                            check(downloaded <= maxAllowed) {
                                "Update download exceeds the $maxAllowed byte limit."
                            }
                            onProgress(downloaded, if (total > 0) total else downloaded)
                        }
                        // A truncated download must never be renamed into
                        // place and handed to the installer.
                        if (total > 0) {
                            check(downloaded == total) { "Download incomplete ($downloaded of $total bytes)." }
                        }
                    }
                }
                // The checksum fetched at check time is the one displayed to
                // the user; verify against it when present so display and
                // verification cannot disagree. Re-fetch only when absent.
                val expected = expectedSha256?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    ?: httpGateway.get(sha256Url).trim().split(Regex("\\s+")).firstOrNull()?.lowercase()
                check(!expected.isNullOrBlank() && expected.matches(Regex("[0-9a-f]{64}"))) {
                    "Could not read a valid update checksum."
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                check(actual == expected) { "Update checksum mismatch — refusing to install a corrupted or tampered file." }
                if (dest.exists()) dest.delete()
                check(part.renameTo(dest)) { "Could not finalize the downloaded update" }
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Android itself verifies the installer signature, but only against the
     * INSTALLED app's key at install time — and for a debug build that
     * check is meaningless (public debug key). Compare the downloaded APK's
     * signers with the running app's signers BEFORE firing the installer,
     * so a mismatched APK never reaches it. Returns false (refuse) when
     * either side's signers cannot be read.
     */
    fun verifySameSigner(context: Context, apkFile: File): Boolean {
        return runCatching {
            val pm = context.packageManager
            // GET_SIGNING_CERTIFICATES exists only from API 28; older
            // devices use the (deprecated) GET_SIGNATURES path.
            @Suppress("DEPRECATION")
            val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flag)
                ?: return false
            val archiveCerts = signerCertBytes(archive)
            val installed = pm.getPackageInfo(context.packageName, flag)
            val installedCerts = signerCertBytes(installed)
            archiveCerts.isNotEmpty() && archiveCerts == installedCerts
        }.getOrDefault(false)
    }

    private fun signerCertBytes(info: android.content.pm.PackageInfo): Set<List<Byte>> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signers = info.signingInfo?.apkContentsSigners
            if (!signers.isNullOrEmpty()) return signers.map { it.toByteArray().toList() }.toSet()
        }
        @Suppress("DEPRECATION")
        val legacy = info.signatures
        if (!legacy.isNullOrEmpty()) return legacy.map { it.toByteArray().toList() }.toSet()
        return emptySet()
    }

    /**
     * The only hosts a release-download redirect may land on: github.com
     * itself (no redirect) and GitHub's release-asset CDN hosts.
     * `release-assets.githubusercontent.com` serves every release asset
     * today — Anvex's 4.11.x updater omitted it and so refused every real
     * download; `objects…` is the legacy host. Exact matches only, so
     * lookalike suffix domains fail. Pinned by DdmUpdateCheckerTest.
     */
    fun isAllowedUpdateRedirectHost(host: String?): Boolean =
        host == "github.com" ||
            host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com"

    /**
     * The download URL must be one of this app's own release assets. The
     * release list comes from api.github.com, but its
     * `browser_download_url` fields are data, not trust — a tampered or
     * mirrored listing must not redirect the updater to an arbitrary host.
     */
    fun requireDdmReleaseUrl(url: String) {
        val u = runCatching { URL(url) }.getOrNull()
        require(u != null && u.protocol == "https" && u.host == "github.com" &&
            u.path.startsWith("/PishiKuchulu/DDM/releases/download/")) {
            "Unexpected update URL host or path: $url"
        }
    }

    /**
     * Per-ABI pick: the first device ABI (in [Build.SUPPORTED_ABIS] order)
     * with an exact `DDM-<version>-<abi>-release.apk` asset wins. DDM
     * ships splits only, so there is no universal-APK fallback — unlike
     * Anvex, which falls back to `Anvex-<version>.apk`.
     */
    internal fun pickAsset(assets: JSONArray?, version: String, abis: List<String>): JSONObject? {
        if (assets == null) return null
        val byName = mutableMapOf<String, JSONObject>()
        for (j in 0 until assets.length()) {
            val asset = assets.optJSONObject(j) ?: continue
            byName[asset.optString("name")] = asset
        }
        for (abi in abis) {
            byName["DDM-$version-$abi-release.apk"]?.let { return it }
        }
        return null
    }

    internal fun pickShaAsset(assets: JSONArray?, apkName: String): JSONObject? {
        if (assets == null || apkName.isBlank()) return null
        for (j in 0 until assets.length()) {
            val asset = assets.optJSONObject(j) ?: continue
            if (asset.optString("name") == "$apkName.sha256") return asset
        }
        return null
    }

    companion object {
        internal const val RELEASES_URL =
            "https://api.github.com/repos/PishiKuchulu/DDM/releases?per_page=20"
        internal const val USER_AGENT = "DDM-Updater"
        /** Floor for the updater size cap: a per-ABI split is ~15-20 MB. */
        internal const val MIN_APK_MAX_BYTES = 256L * 1024 * 1024
        private const val TAG = "DdmUpdateChecker"

        internal fun logWarn(message: String) = Log.w(TAG, message)
        internal fun logError(message: String) = Log.e(TAG, message)
    }
}
