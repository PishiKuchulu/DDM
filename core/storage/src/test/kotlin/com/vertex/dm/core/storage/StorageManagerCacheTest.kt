package com.vertex.dm.core.storage

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationSetting
import com.vertex.dm.core.common.cache.CacheLocationSource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** `tempDirFor` follows the injected cache location, including the legacy-dir rule. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageManagerCacheTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun fakeSource(cacheRoot: File, legacyRoot: File) = object : CacheLocationSource {
        override fun setting(): CacheLocationSetting = CacheLocationSetting()
        override fun cacheRoot(): File = cacheRoot
        override fun partsRoot(): File = File(cacheRoot, "parts")
        override fun torrentRoot(): File = File(cacheRoot, "torrents")
        override fun allPartsRoots(): List<File> =
            listOf(File(cacheRoot, "parts"), File(legacyRoot, "parts")).distinct()
        override fun allTorrentRoots(): List<File> =
            listOf(File(cacheRoot, "torrents"), File(legacyRoot, "torrents")).distinct()
    }

    @Test fun `tempDirFor lives under the chosen cache root`() {
        val custom = createTempDirectory(prefix = "ddm-custom-cache")
        val legacy = createTempDirectory(prefix = "ddm-legacy-cache")
        val source = fakeSource(custom, legacy)
        val manager = StorageManager(context, source, PartStores.create(context, source))
        val dir = manager.tempDirFor(42L)
        assertThat(dir).isEqualTo(File(custom, "parts/42"))
        assertThat(dir.exists()).isTrue()
        assertThat(manager.partsRoot()).isEqualTo(File(custom, "parts"))
    }

    @Test fun `tempDirFor returns the legacy dir when the entry already lives there`() {
        val custom = createTempDirectory(prefix = "ddm-custom2")
        val legacy = createTempDirectory(prefix = "ddm-legacy2")
        File(legacy, "parts/9").mkdirs()
        val source = fakeSource(custom, legacy)
        val manager = StorageManager(context, source, PartStores.create(context, source))
        assertThat(manager.tempDirFor(9L)).isEqualTo(File(legacy, "parts/9"))
    }
}

private fun createTempDirectory(prefix: String): File =
    java.nio.file.Files.createTempDirectory(prefix).toFile()
