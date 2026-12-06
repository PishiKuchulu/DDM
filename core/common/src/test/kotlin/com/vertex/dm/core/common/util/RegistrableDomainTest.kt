package com.vertex.dm.core.common.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * The redirect credential decision rests on this: same owner keeps its
 * headers, a different owner loses them. The security-critical cases are
 * the shared-suffix ones — two different sites under one public suffix
 * must never look like one owner.
 */
class RegistrableDomainTest {

    @Test
    fun `plain domain is its last two labels`() {
        assertThat(RegistrableDomain.of("dl.example.com")).isEqualTo("example.com")
        assertThat(RegistrableDomain.of("example.com")).isEqualTo("example.com")
    }

    @Test
    fun `same registrable domain across different subdomains`() {
        assertThat(
            RegistrableDomain.sameRegistrableDomain("dl.example.com", "cdn.example.com"),
        ).isTrue()
        assertThat(
            RegistrableDomain.sameRegistrableDomain("example.com", "cdn.example.com"),
        ).isTrue()
    }

    @Test
    fun `different registrable domains are different owners`() {
        assertThat(
            RegistrableDomain.sameRegistrableDomain("dl.example.com", "cdn.example.net"),
        ).isFalse()
        assertThat(
            RegistrableDomain.sameRegistrableDomain("example.com", "example.org"),
        ).isFalse()
    }

    @Test
    fun `two sites under co uk are different owners`() {
        assertThat(RegistrableDomain.of("files.victim.co.uk")).isEqualTo("victim.co.uk")
        assertThat(RegistrableDomain.of("cdn.evil.co.uk")).isEqualTo("evil.co.uk")
        assertThat(
            RegistrableDomain.sameRegistrableDomain("files.victim.co.uk", "cdn.evil.co.uk"),
        ).isFalse()
    }

    @Test
    fun `same site under co uk keeps its domain`() {
        assertThat(
            RegistrableDomain.sameRegistrableDomain("dl.victim.co.uk", "cdn.victim.co.uk"),
        ).isTrue()
    }

    @Test
    fun `two users under github io are different owners`() {
        assertThat(RegistrableDomain.of("alice.github.io")).isEqualTo("alice.github.io")
        assertThat(
            RegistrableDomain.sameRegistrableDomain("alice.github.io", "mallory.github.io"),
        ).isFalse()
    }

    @Test
    fun `same user under github io keeps its domain`() {
        assertThat(
            RegistrableDomain.sameRegistrableDomain("alice.github.io", "cdn.alice.github.io"),
        ).isTrue()
    }

    @Test
    fun `com au and co jp split the same way`() {
        assertThat(RegistrableDomain.of("dl.shop.com.au")).isEqualTo("shop.com.au")
        assertThat(RegistrableDomain.of("cdn.shop.co.jp")).isEqualTo("shop.co.jp")
        assertThat(
            RegistrableDomain.sameRegistrableDomain("a.shop.com.au", "b.other.com.au"),
        ).isFalse()
    }

    @Test
    fun `ip literals and localhost are only ever themselves`() {
        assertThat(RegistrableDomain.of("127.0.0.1")).isEqualTo("127.0.0.1")
        assertThat(RegistrableDomain.of("10.0.0.5")).isEqualTo("10.0.0.5")
        assertThat(RegistrableDomain.of("localhost")).isEqualTo("localhost")
        assertThat(
            RegistrableDomain.sameRegistrableDomain("127.0.0.1", "localhost"),
        ).isFalse()
        assertThat(
            RegistrableDomain.sameRegistrableDomain("127.0.0.1", "127.0.0.1"),
        ).isTrue()
    }

    @Test
    fun `host comparison is case insensitive and ignores a trailing dot`() {
        assertThat(
            RegistrableDomain.sameRegistrableDomain("DL.Example.COM", "cdn.example.com."),
        ).isTrue()
    }

    @Test
    fun `single label host is itself`() {
        assertThat(RegistrableDomain.of("intranet")).isEqualTo("intranet")
    }
}
