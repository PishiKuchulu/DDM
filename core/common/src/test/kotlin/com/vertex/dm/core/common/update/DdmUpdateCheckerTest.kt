package com.vertex.dm.core.common.update

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Ports Anvex `AppUpdateCheckerHostTest` and adds the DDM rules: the
 * DDM release-URL guard, strict tag scan, per-ABI asset pick (no
 * universal fallback), mandatory `.sha256`, and fail-closed signer
 * verification. No test touches the network — the release list and the
 * checksum text come from a fake [UpdateHttpGateway]; the download
 * guards are asserted on inputs that throw before any connection opens.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DdmUpdateCheckerTest {

    private class FakeGateway(var body: String = "[]") : UpdateHttpGateway {
        var lastUrl: String? = null
        override fun get(url: String): String {
            lastUrl = url
            return body
        }
    }

    private fun checker(
        gateway: UpdateHttpGateway = FakeGateway(),
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a"),
    ) = DdmUpdateChecker(gateway, DeviceAbiProvider { abis })

    private fun releaseJson(
        tag: String,
        assets: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
    ) = """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"assets":[$assets]}"""

    private fun assetJson(name: String, url: String, size: Long = 1024) =
        """{"name":"$name","browser_download_url":"$url","size":$size}"""

    private fun ddmUrl(name: String) =
        "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.2/$name"

    // Redirect-host allowlist (Anvex host test, ported).

    @Test
    fun `allows github and its release asset CDN hosts`() {
        val c = checker()
        assertTrue(c.isAllowedUpdateRedirectHost("github.com"))
        assertTrue(c.isAllowedUpdateRedirectHost("objects.githubusercontent.com"))
        assertTrue(c.isAllowedUpdateRedirectHost("release-assets.githubusercontent.com"))
    }

    @Test
    fun `rejects lookalike and unrelated hosts`() {
        val c = checker()
        assertFalse(c.isAllowedUpdateRedirectHost("release-assets.githubusercontent.com.evil.example"))
        assertFalse(c.isAllowedUpdateRedirectHost("evil-release-assets.githubusercontent.com"))
        assertFalse(c.isAllowedUpdateRedirectHost("githubusercontent.com"))
        assertFalse(c.isAllowedUpdateRedirectHost("raw.githubusercontent.com"))
        assertFalse(c.isAllowedUpdateRedirectHost("github.com.evil.example"))
        assertFalse(c.isAllowedUpdateRedirectHost("example.com"))
        assertFalse(c.isAllowedUpdateRedirectHost(""))
        assertFalse(c.isAllowedUpdateRedirectHost(null))
    }

    // Release-URL guard.

    @Test
    fun `requireDdmReleaseUrl accepts this repo release download URLs`() {
        checker().requireDdmReleaseUrl(ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"))
    }

    @Test
    fun `requireDdmReleaseUrl rejects other repos, hosts and schemes`() {
        runBlocking {
        val c = checker()
        assertFailsWithIllegalArgument {
            c.requireDdmReleaseUrl("https://github.com/PishiKuchulu/Anvex/releases/download/v4.11.1/Anvex-4.11.1.apk")
        }
        assertFailsWithIllegalArgument {
            c.requireDdmReleaseUrl("http://github.com/PishiKuchulu/DDM/releases/download/v1.12.2/DDM-1.12.2-arm64-v8a-release.apk")
        }
        assertFailsWithIllegalArgument {
            c.requireDdmReleaseUrl("https://example.com/PishiKuchulu/DDM/releases/download/v1.12.2/x.apk")
        }
        assertFailsWithIllegalArgument {
            c.requireDdmReleaseUrl("https://github.com/PishiKuchulu/DDM/releases/tag/v1.12.2")
        }
        assertFailsWithIllegalArgument { c.requireDdmReleaseUrl("not a url") }
            }
    }

    // Release-list scan.

    @Test
    fun `picks highest strict-tag release with a matching ABI asset`() {
        runBlocking {
        val gateway = FakeGateway(
            "[" + listOf(
                releaseJson("latest", assetJson("DDM-1.12.2-arm64-v8a-release.apk", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"))),
                releaseJson("v1.12.2", assetJson("DDM-1.12.2-arm64-v8a-release.apk", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk")) + "," +
                    assetJson("DDM-1.12.2-arm64-v8a-release.apk.sha256", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"), 100)),
                releaseJson("v1.12.3", assetJson("DDM-1.12.3-arm64-v8a-release.apk", "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.3/DDM-1.12.3-arm64-v8a-release.apk"), draft = true),
                releaseJson("v1.12.4", assetJson("DDM-1.12.4-arm64-v8a-release.apk", "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.4/DDM-1.12.4-arm64-v8a-release.apk"), prerelease = true),
            ).joinToString(",") + "]",
        )
        val result = checker(gateway).fetchLatestNewerThan("1.12.1")
        assertThat(result).isInstanceOf(UpdateCheckResult.Available::class.java)
        val info = (result as UpdateCheckResult.Available).info
        assertThat(info.version).isEqualTo("1.12.2")
        assertThat(info.tag).isEqualTo("v1.12.2")
        assertThat(info.apkName).isEqualTo("DDM-1.12.2-arm64-v8a-release.apk")
        assertThat(info.downloadUrl).isEqualTo(ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"))
        assertThat(info.sha256Url).isEqualTo(ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"))
            }
    }

    @Test
    fun `no newer release reports NoUpdate`() {
        runBlocking {
        val gateway = FakeGateway(
            "[" + releaseJson("v1.12.1", assetJson("DDM-1.12.1-arm64-v8a-release.apk", ddmUrl("DDM-1.12.1-arm64-v8a-release.apk"))) + "]",
        )
        assertThat(checker(gateway).fetchLatestNewerThan("1.12.1"))
            .isEqualTo(UpdateCheckResult.NoUpdate)
            }
    }

    @Test
    fun `newer release without a matching ABI asset reports NoAssetForDevice`() {
        runBlocking {
        val gateway = FakeGateway(
            "[" + releaseJson("v1.12.2", assetJson("DDM-1.12.2-x86_64-release.apk", "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.2/DDM-1.12.2-x86_64-release.apk")) + "]",
        )
        val result = checker(gateway, abis = listOf("arm64-v8a")).fetchLatestNewerThan("1.12.1")
        assertThat(result).isInstanceOf(UpdateCheckResult.NoAssetForDevice::class.java)
        val noAsset = result as UpdateCheckResult.NoAssetForDevice
        assertThat(noAsset.version).isEqualTo("1.12.2")
        assertThat(noAsset.supportedAbis).containsExactly("arm64-v8a")
            }
    }

    @Test
    fun `picks the first ABI in SUPPORTED_ABIS order`() {
        runBlocking {
        val gateway = FakeGateway(
            "[" + releaseJson(
                "v1.12.2",
                assetJson("DDM-1.12.2-armeabi-v7a-release.apk", "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.2/DDM-1.12.2-armeabi-v7a-release.apk") + "," +
                    assetJson("DDM-1.12.2-arm64-v8a-release.apk", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk")),
            ) + "]",
        )
        val result = checker(gateway, abis = listOf("arm64-v8a", "armeabi-v7a")).fetchLatestNewerThan("1.12.1")
        val info = (result as UpdateCheckResult.Available).info
        assertThat(info.apkName).isEqualTo("DDM-1.12.2-arm64-v8a-release.apk")
            }
    }

    @Test
    fun `no universal APK fallback when only a bare version asset exists`() {
        runBlocking {
        val gateway = FakeGateway(
            "[" + releaseJson("v1.12.2", assetJson("DDM-1.12.2-release.apk", "https://github.com/PishiKuchulu/DDM/releases/download/v1.12.2/DDM-1.12.2-release.apk")) + "]",
        )
        assertThat(checker(gateway).fetchLatestNewerThan("1.12.1"))
            .isInstanceOf(UpdateCheckResult.NoAssetForDevice::class.java)
            }
    }

    // Checksum fetch.

    @Test
    fun `fetchExpectedSha256 parses hash plus filename`() {
        runBlocking {
        val hash = "a".repeat(64)
        val gateway = FakeGateway("$hash  DDM-1.12.2-arm64-v8a-release.apk\n")
        val info = AppUpdateInfo("1.12.2", "v1.12.2", "DDM-1.12.2-arm64-v8a-release.apk", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"), 1, ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"))
        assertThat(checker(gateway).fetchExpectedSha256(info)).isEqualTo(hash)
            }
    }

    @Test
    fun `fetchExpectedSha256 returns null for malformed or missing checksum`() {
        runBlocking {
        val c = checker(FakeGateway("not-a-hash\n"))
        val info = AppUpdateInfo("1.12.2", "v1.12.2", "DDM-1.12.2-arm64-v8a-release.apk", ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"), 1, ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"))
        assertThat(c.fetchExpectedSha256(info)).isNull()
        assertThat(c.fetchExpectedSha256(info.copy(sha256Url = null))).isNull()
        assertThat(c.fetchExpectedSha256(info.copy(sha256Url = "https://example.com/x.sha256"))).isNull()
            }
    }

    // Download pre-flight guards (throw before any connection opens).

    @Test
    fun `download refuses a missing checksum before connecting`() {
        runBlocking {
        val c = checker(FakeGateway())
        assertFailsWithIllegalArgument {
            c.download(ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"), File("/tmp/ddm-test.apk"), null) { _, _ -> }
        }
            }
    }

    @Test
    fun `download refuses non-DDM URLs before connecting`() {
        runBlocking {
        val c = checker(FakeGateway())
        assertFailsWithIllegalArgument {
            c.download(
                "https://example.com/DDM-1.12.2-arm64-v8a-release.apk",
                File("/tmp/ddm-test.apk"),
                ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"),
            ) { _, _ -> }
        }
        assertFailsWithIllegalArgument {
            c.download(
                ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"),
                File("/tmp/ddm-test.apk"),
                "https://example.com/x.sha256",
            ) { _, _ -> }
        }
            }
    }

    // Signer verification fails closed.

    @Test
    fun `verifySameSigner refuses an unreadable APK`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertFalse(checker().verifySameSigner(context, File("/tmp/does-not-exist-ddm.apk")))
    }

    // AUD-566: the prefetched checksum path (AUD-608 re-signing needs a
    // device/emulator: verifySameSigner against a real re-signed APK pair
    // cannot run in a unit test, so the fail-closed cases above are the
    // closest achievable variant here).

    @Test
    fun `fetchExpectedSha256 returns the normalized hash and hits the sidecar once`() {
        runBlocking {
            val gateway = FakeGateway("ABCDEF0123456789abcdef0123456789abcdef0123456789abcdef0123456789  DDM-1.12.2-arm64-v8a-release.apk\n")
            val info = AppUpdateInfo(
                version = "1.12.2",
                tag = "v1.12.2",
                apkName = "DDM-1.12.2-arm64-v8a-release.apk",
                downloadUrl = ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"),
                sizeBytes = 1024,
                sha256Url = ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"),
            )
            val hash = checker(gateway).fetchExpectedSha256(info)
            assertThat(hash).isEqualTo("abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789")
            assertThat(gateway.lastUrl).isEqualTo(ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"))
        }
    }

    @Test
    fun `fetchExpectedSha256 returns null without a sidecar url`() {
        runBlocking {
            val info = AppUpdateInfo(
                version = "1.12.2",
                tag = "v1.12.2",
                apkName = "DDM-1.12.2-arm64-v8a-release.apk",
                downloadUrl = ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"),
                sizeBytes = 1024,
                sha256Url = null,
            )
            assertThat(checker().fetchExpectedSha256(info)).isNull()
        }
    }

    @Test
    fun `fetchExpectedSha256 rejects a malformed hash`() {
        runBlocking {
            val gateway = FakeGateway("not-a-hash")
            val info = AppUpdateInfo(
                version = "1.12.2",
                tag = "v1.12.2",
                apkName = "DDM-1.12.2-arm64-v8a-release.apk",
                downloadUrl = ddmUrl("DDM-1.12.2-arm64-v8a-release.apk"),
                sizeBytes = 1024,
                sha256Url = ddmUrl("DDM-1.12.2-arm64-v8a-release.apk.sha256"),
            )
            assertThat(checker(gateway).fetchExpectedSha256(info)).isNull()
        }
    }

    private suspend inline fun assertFailsWithIllegalArgument(crossinline block: suspend () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected IllegalArgumentException")
    }
}
