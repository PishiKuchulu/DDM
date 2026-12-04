package com.vertex.dm.core.common.cache

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CacheLocationResolverTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test fun `internal root is cacheDir`() {
        val root = CacheLocationResolver.cacheRoot(
            context,
            CacheLocationSetting(CacheLocationMode.INTERNAL),
        )
        assertThat(root).isEqualTo(context.cacheDir)
        assertThat(CacheLocationResolver.partsRoot(context, CacheLocationSetting()))
            .isEqualTo(File(context.cacheDir, "parts"))
    }

    @Test fun `internal torrent root keeps the legacy location`() {
        assertThat(
            CacheLocationResolver.torrentRoot(context, CacheLocationSetting()),
        ).isEqualTo(CacheLocationResolver.legacyTorrentRoot(context))
        assertThat(CacheLocationResolver.legacyTorrentRoot(context).absolutePath)
            .contains("downloads/torrents")
    }

    @Test fun `external root uses externalCacheDir when present`() {
        val root = CacheLocationResolver.cacheRoot(
            context,
            CacheLocationSetting(CacheLocationMode.EXTERNAL),
        )
        val expected = context.externalCacheDir
            ?: File(context.getExternalFilesDir(null) ?: context.filesDir, "cache")
        assertThat(root).isEqualTo(expected)
    }

    @Test fun `external torrent root lives under the external cache root`() {
        val setting = CacheLocationSetting(CacheLocationMode.EXTERNAL)
        assertThat(CacheLocationResolver.torrentRoot(context, setting))
            .isEqualTo(File(CacheLocationResolver.cacheRoot(context, setting), "torrents"))
    }

    @Test fun `custom root is used when it is an available volume dir`() {
        val volumes = CacheLocationResolver.availableCustomRoots(context)
        assertThat(volumes).isNotEmpty()
        val chosen = volumes.first()
        assertThat(
            CacheLocationResolver.cacheRoot(
                context,
                CacheLocationSetting(CacheLocationMode.CUSTOM, chosen.absolutePath),
            ),
        ).isEqualTo(chosen)
        assertThat(CacheLocationResolver.isCustomPathUsable(context, chosen.absolutePath)).isTrue()
    }

    @Test fun `custom falls back to internal when the path is gone or unknown`() {
        listOf<String?>(null, "", "/nonexistent/volume/cache", "/tmp").forEach { path ->
            val setting = CacheLocationSetting(CacheLocationMode.CUSTOM, path)
            assertThat(CacheLocationResolver.cacheRoot(context, setting))
                .isEqualTo(context.cacheDir)
            assertThat(CacheLocationResolver.isCustomPathUsable(context, path)).isFalse()
        }
    }

    @Test fun `allPartsRoots and allTorrentRoots always include the legacy roots`() {
        val setting = CacheLocationSetting(CacheLocationMode.EXTERNAL)
        assertThat(CacheLocationResolver.allPartsRoots(context, setting))
            .contains(CacheLocationResolver.legacyPartsRoot(context))
        assertThat(CacheLocationResolver.allTorrentRoots(context, setting))
            .contains(CacheLocationResolver.legacyTorrentRoot(context))
    }

    @Test fun `entryDir prefers the current root, then a legacy dir, then the current root`() {
        val current = createTempDirectory(prefix = "ddm-cur")
        val legacy = createTempDirectory(prefix = "ddm-leg")
        assertThat(CacheLocationResolver.entryDir(current, listOf(legacy), 7L))
            .isEqualTo(File(current, "7"))
        File(legacy, "7").mkdirs()
        assertThat(CacheLocationResolver.entryDir(current, listOf(legacy), 7L))
            .isEqualTo(File(legacy, "7"))
        File(current, "7").mkdirs()
        assertThat(CacheLocationResolver.entryDir(current, listOf(legacy), 7L))
            .isEqualTo(File(current, "7"))
    }
}

private fun createTempDirectory(prefix: String): File =
    java.nio.file.Files.createTempDirectory(prefix).toFile()
