package com.vertex.dm.core.common.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of Anvex `VersionNumbersTest` — the updater's version logic. */
class VersionNumbersTest {

    @Test
    fun `parses release tags and plain versions`() {
        assertEquals(listOf(1, 12, 1), VersionNumbers.parse("v1.12.1"))
        assertEquals(listOf(1, 12, 1), VersionNumbers.parse("1.12.1"))
        assertEquals(listOf(2, 0, 0), VersionNumbers.parse("v2.0.0"))
        assertEquals(listOf(1, 12, 2), VersionNumbers.parse("v1.12.2-beta1"))
    }

    @Test
    fun `rejects non versions`() {
        assertNull(VersionNumbers.parse("latest"))
        assertNull(VersionNumbers.parse("v1.12"))
        assertNull(VersionNumbers.parse(""))
        assertNull(VersionNumbers.parse("release-1.12.1"))
    }

    @Test
    fun `newer detection across segments`() {
        assertTrue(VersionNumbers.isNewer("v1.12.2", "1.12.1"))
        assertTrue(VersionNumbers.isNewer("1.12.2", "1.12.1"))
        assertTrue(VersionNumbers.isNewer("2.0.0", "1.12.9"))
        assertFalse(VersionNumbers.isNewer("1.12.1", "1.12.1"))
        assertFalse(VersionNumbers.isNewer("1.12.0", "1.12.1"))
        assertFalse(VersionNumbers.isNewer("latest", "1.12.1"))
    }

    // AUD-581: overflow must not crash or wrap; it is not a version.

    @Test
    fun `parse overflow returns null`() {
        assertNull(VersionNumbers.parse("1.99999999999999999999.0"))
        assertNull(VersionNumbers.parse("v99999999999999999999.0.0"))
    }

    @Test
    fun `parse valid current version`() {
        assertEquals(listOf(1, 12, 4), VersionNumbers.parse("v1.12.4"))
        assertEquals(listOf(1, 12, 4), VersionNumbers.parse("1.12.4"))
    }
}
