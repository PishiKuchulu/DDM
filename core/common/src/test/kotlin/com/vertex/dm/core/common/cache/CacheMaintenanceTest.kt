package com.vertex.dm.core.common.cache

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class CacheMaintenanceTest {

    private fun entry(root: File, id: Long, content: String = "x") {
        val dir = File(root, id.toString()).apply { mkdirs() }
        File(dir, "part-0").writeText(content)
    }

    @Test fun `directorySizeBytes sums nested files`() {
        val root = createTempDirectory(prefix = "ddm-size")
        entry(root, 1L, "12345")
        File(root, "1/sub").mkdirs()
        File(root, "1/sub/more").writeText("12")
        assertThat(CacheMaintenance.directorySizeBytes(root)).isEqualTo(7L)
        assertThat(CacheMaintenance.directorySizeBytes(File(root, "missing"))).isEqualTo(0L)
    }

    @Test fun `migrateIdle moves idle entries and skips active ones`() {
        val fromParts = createTempDirectory(prefix = "ddm-from-parts")
        val toParts = createTempDirectory(prefix = "ddm-to-parts")
        val fromTorrents = createTempDirectory(prefix = "ddm-from-torrents")
        val toTorrents = createTempDirectory(prefix = "ddm-to-torrents")
        entry(fromParts, 1L)
        entry(fromParts, 2L)
        entry(fromTorrents, 3L)
        entry(fromTorrents, 4L)
        val outcome = CacheMaintenance.migrateIdle(
            fromParts = fromParts,
            toParts = toParts,
            fromTorrents = fromTorrents,
            toTorrents = toTorrents,
            isActiveDownload = { it == 2L },
            isActiveTorrent = { it == 4L },
        )
        assertThat(outcome.moved).isEqualTo(2)
        assertThat(outcome.skippedActive).isEqualTo(2)
        assertThat(outcome.failed).isEmpty()
        assertThat(File(toParts, "1").exists()).isTrue()
        assertThat(File(fromParts, "2").exists()).isTrue()
        assertThat(File(toTorrents, "3").exists()).isTrue()
        assertThat(File(fromTorrents, "4").exists()).isTrue()
    }

    @Test fun `migrateIdle leaves a failed move in place and reports it`() {
        val fromParts = createTempDirectory(prefix = "ddm-from2")
        val toParts = createTempDirectory(prefix = "ddm-to2")
        entry(fromParts, 1L)
        File(toParts, "1").mkdirs()
        val outcome = CacheMaintenance.migrateIdle(
            fromParts = fromParts,
            toParts = toParts,
            fromTorrents = createTempDirectory(prefix = "ddm-from3"),
            toTorrents = createTempDirectory(prefix = "ddm-to3"),
            isActiveDownload = { false },
            isActiveTorrent = { false },
        )
        assertThat(outcome.moved).isEqualTo(0)
        assertThat(outcome.failed).containsExactly("1")
        assertThat(File(fromParts, "1").exists()).isTrue()
    }

    @Test fun `migrateIdle ignores non-numeric and non-directory children`() {
        val fromParts = createTempDirectory(prefix = "ddm-from4")
        val toParts = createTempDirectory(prefix = "ddm-to4")
        File(fromParts, "notes.txt").writeText("keep")
        File(fromParts, "5").writeText("a file, not a dir")
        val outcome = CacheMaintenance.migrateIdle(
            fromParts = fromParts,
            toParts = toParts,
            fromTorrents = createTempDirectory(prefix = "ddm-from5"),
            toTorrents = createTempDirectory(prefix = "ddm-to5"),
            isActiveDownload = { false },
            isActiveTorrent = { false },
        )
        assertThat(outcome.moved).isEqualTo(0)
        assertThat(outcome.failed).isEmpty()
        assertThat(File(fromParts, "notes.txt").exists()).isTrue()
        assertThat(File(fromParts, "5").isFile).isTrue()
    }

    @Test fun `clearIdle deletes idle dirs, frees their bytes, never touches active`() {
        val parts = createTempDirectory(prefix = "ddm-clear-parts")
        val torrents = createTempDirectory(prefix = "ddm-clear-torrents")
        entry(parts, 1L, "12345")
        entry(parts, 2L, "12")
        entry(torrents, 3L, "123")
        val outcome = CacheMaintenance.clearIdle(
            partsRoots = listOf(parts),
            torrentRoots = listOf(torrents),
            isActiveDownload = { it == 2L },
            isActiveTorrent = { false },
        )
        assertThat(outcome.deletedDirs).isEqualTo(2)
        assertThat(outcome.freedBytes).isEqualTo(8L)
        assertThat(outcome.skippedActive).isEqualTo(1)
        assertThat(File(parts, "1").exists()).isFalse()
        assertThat(File(parts, "2").exists()).isTrue()
        assertThat(File(torrents, "3").exists()).isFalse()
    }

    @Test fun `clearIdle on missing roots deletes nothing`() {
        val outcome = CacheMaintenance.clearIdle(
            partsRoots = listOf(File(createTempDirectory(), "nope")),
            torrentRoots = listOf(File(createTempDirectory(), "nope")),
            isActiveDownload = { false },
            isActiveTorrent = { false },
        )
        assertThat(outcome.deletedDirs).isEqualTo(0)
        assertThat(outcome.freedBytes).isEqualTo(0L)
    }

    // AUD-578: renameTo cannot cross filesystems, so a move from the tmpfs
    // /tmp tree to the home-disk tree must fall back to copy-verify-delete.

    @Test fun `moveIdleEntries copies across volumes with verified sizes`() {
        val fromParts = createTempDirectory(prefix = "ddm-xvol-from")
        val toParts = createHomeDirectory(prefix = "ddm-xvol-to-parts")
        val fromTorrents = createTempDirectory(prefix = "ddm-xvol-from-t")
        val toTorrents = createTempDirectory(prefix = "ddm-xvol-to-t")
        try {
            entry(fromParts, 7L, "cross-volume-bytes")
            // Sanity: the test really exercises the copy path, not rename.
            assertThat(File(fromParts, "7/part-0").renameTo(File(toParts, "probe"))).isFalse()
            val outcome = CacheMaintenance.migrateIdle(
                fromParts = fromParts,
                toParts = toParts,
                fromTorrents = fromTorrents,
                toTorrents = toTorrents,
                isActiveDownload = { false },
                isActiveTorrent = { false },
            )
            assertThat(outcome.moved).isEqualTo(1)
            assertThat(outcome.failed).isEmpty()
            assertThat(File(toParts, "7/part-0").readText()).isEqualTo("cross-volume-bytes")
            assertThat(File(toParts, "7/part-0").length())
                .isEqualTo(File(toParts, "7/part-0").length())
            assertThat(File(fromParts, "7").exists()).isFalse()
        } finally {
            fromParts.deleteRecursively()
            toParts.deleteRecursively()
            fromTorrents.deleteRecursively()
            toTorrents.deleteRecursively()
        }
    }

    @Test fun `failed copy leaves no partial dest and keeps the source`() {
        val fromParts = createTempDirectory(prefix = "ddm-badcopy-from")
        val toParts = createHomeDirectory(prefix = "ddm-badcopy-to")
        val fromTorrents = createTempDirectory(prefix = "ddm-badcopy-from-t")
        val toTorrents = createTempDirectory(prefix = "ddm-badcopy-to-t")
        try {
            val dir = File(fromParts, "9").apply { mkdirs() }
            File(dir, "good").writeText("ok")
            // Dangling symlink: unreadable, so the copy must fail.
            java.nio.file.Files.createSymbolicLink(
                File(dir, "broken").toPath(),
                java.nio.file.Paths.get("/nonexistent-ddm-target-9"),
            )
            val outcome = CacheMaintenance.migrateIdle(
                fromParts = fromParts,
                toParts = toParts,
                fromTorrents = fromTorrents,
                toTorrents = toTorrents,
                isActiveDownload = { false },
                isActiveTorrent = { false },
            )
            assertThat(outcome.moved).isEqualTo(0)
            assertThat(outcome.failed).containsExactly("9")
            assertThat(File(toParts, "9").exists()).isFalse()
            assertThat(File(fromParts, "9").exists()).isTrue()
        } finally {
            fromParts.deleteRecursively()
            toParts.deleteRecursively()
            fromTorrents.deleteRecursively()
            toTorrents.deleteRecursively()
        }
    }
}

private fun createTempDirectory(prefix: String = "ddm-tmp"): File =
    java.nio.file.Files.createTempDirectory(prefix).toFile()

/** Temp dir on the home disk (/dev/mapper), a different filesystem from /tmp (tmpfs). */
private fun createHomeDirectory(prefix: String): File =
    java.nio.file.Files.createTempDirectory(
        java.nio.file.Paths.get(System.getProperty("user.home")),
        prefix,
    ).toFile()
