package com.vertex.dm.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The file-exists AUTO_RENAME rule: extension must survive, numbering must be
 * human-style ("name (1).ext"), and extension-less names must still dedupe.
 */
class UniqueFileNameTest {

    @Test
    fun `appends counter before the extension`() {
        assertEquals("report (1).pdf", StorageManager.uniqueNameForAttempt("report.pdf", 1))
        // Multi-part extensions: counter goes before the final segment.
        assertEquals("archive.tar (7).gz", StorageManager.uniqueNameForAttempt("archive.tar.gz", 7))
    }

    @Test
    fun `handles names without extension`() {
        assertEquals("README (2)", StorageManager.uniqueNameForAttempt("README", 2))
    }

    @Test
    fun `handles dotfiles`() {
        assertEquals(".gitignore (1)", StorageManager.uniqueNameForAttempt(".gitignore", 1))
    }

    @Test
    fun `higher attempts keep incrementing`() {
        assertEquals("video (12).mp4", StorageManager.uniqueNameForAttempt("video.mp4", 12))
    }
}
