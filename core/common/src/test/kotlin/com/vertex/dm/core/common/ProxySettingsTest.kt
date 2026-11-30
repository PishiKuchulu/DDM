package com.vertex.dm.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Proxy configuration model rules: MANUAL configs must be usable before the
 * network layer routes traffic through them.
 */
class ProxySettingsTest {

    @Test
    fun `system mode is always usable`() {
        assertTrue(ProxySettings(mode = ProxyMode.SYSTEM).isUsable)
    }

    @Test
    fun `none mode is always usable`() {
        assertTrue(ProxySettings(mode = ProxyMode.NONE).isUsable)
    }

    @Test
    fun `manual mode requires host and port`() {
        assertTrue(
            ProxySettings(mode = ProxyMode.MANUAL, host = "proxy.local", port = 8080).isUsable,
        )
        assertFalse(ProxySettings(mode = ProxyMode.MANUAL, host = "", port = 8080).isUsable)
        assertFalse(ProxySettings(mode = ProxyMode.MANUAL, host = "   ", port = 8080).isUsable)
        assertFalse(ProxySettings(mode = ProxyMode.MANUAL, host = "proxy.local", port = 0).isUsable)
        assertFalse(
            ProxySettings(mode = ProxyMode.MANUAL, host = "proxy.local", port = 65_536).isUsable,
        )
    }

    @Test
    fun `defaults are system proxy`() {
        val defaults = ProxySettings()
        assertEquals(ProxyMode.SYSTEM, defaults.mode)
        assertEquals(ProxyType.HTTP, defaults.type)
        assertEquals("", defaults.host)
        assertEquals(8080, defaults.port)
    }
}
