package com.vertex.dm.core.common

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.util.HostValidator
import org.junit.Test

class HostValidatorTest {

    @Test
    fun `rejects loopback and private literal ips`() {
        listOf("127.0.0.1", "127.5.6.7", "::1", "10.0.0.5", "172.16.0.9", "192.168.1.1").forEach {
            assertThat(HostValidator.isPublicHost(it)).isFalse()
        }
    }

    @Test
    fun `rejects link-local and reserved ranges`() {
        listOf("169.254.10.20", "0.0.0.0", "100.64.0.1", "192.0.2.1", "198.51.100.7", "203.0.113.9", "198.18.0.1", "240.0.0.1").forEach {
            assertThat(HostValidator.isPublicHost(it)).isFalse()
        }
    }

    @Test
    fun `accepts public literal ips`() {
        listOf("8.8.8.8", "1.1.1.1", "93.184.216.34").forEach {
            assertThat(HostValidator.isPublicHost(it)).isTrue()
        }
    }

    @Test
    fun `validateUrl rejects private hosts and non-http urls`() {
        assertThat(HostValidator.validateUrl("http://192.168.0.1/file.zip")).isFalse()
        assertThat(HostValidator.validateUrl("http://127.0.0.1:8080/file.zip")).isFalse()
        assertThat(HostValidator.validateUrl("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")).isFalse()
        assertThat(HostValidator.validateUrl("not a url")).isFalse()
    }

    @Test
    fun `validateUrl accepts public http urls`() {
        // Literal public IPs: no DNS involved, so the result cannot depend
        // on the resolver (this sandbox's DNS answers public names from a
        // reserved range, which the validator correctly rejects).
        assertThat(HostValidator.validateUrl("https://93.184.216.34/file.zip")).isTrue()
        assertThat(HostValidator.validateUrl("https://8.8.8.8/file.zip")).isTrue()
    }
}
