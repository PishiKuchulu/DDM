package com.vertex.dm.core.datastore

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Phase B1 runtime verification of cookie semantics with a faked
 * EncryptedSecretStore (identity cipher): Netscape parsing, domain, path,
 * expiry and Secure rules — including the required "/foo must NOT match
 * /foobar" case.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CookieStoreTest {

    private val payload = MutableStateFlow<String?>(null)
    private lateinit var store: CookieStore

    /** Identity "cipher": the crypto layer is verified separately; here we
     *  verify that every other rule of the cookie pipeline works. */
    private val secretStore = mockk<EncryptedSecretStore>().apply {
        every { encrypt(any()) } answers { "enc:v1:" + firstArg<String>() }
        every { decrypt(any()) } answers {
            val raw: String = firstArg()
            if (raw.startsWith("enc:v1:")) raw.removePrefix("enc:v1:") else null
        }
        every { isEncrypted(any()) } answers { firstArg<String>().startsWith("enc:v1:") }
    }

    private val settings = mockk<SettingsDataStore>().apply {
        every { cookiePayload() } returns payload
        coEvery { setCookiePayload(any()) } answers {
            payload.value = firstArg()
        }
    }

    @Before
    fun setUp() {
        payload.value = null
        store = CookieStore(settings, secretStore)
    }

    private suspend fun import(vararg lines: String): Int =
        store.importNetscape(lines.joinToString("\n"))

    private suspend fun headerFor(url: String): String? = store.cookieHeaderFor(url)

    private fun netscape(
        domain: String,
        path: String,
        secure: Boolean,
        expires: Long,
        name: String,
        value: String,
    ) = listOf(domain, "TRUE", path, if (secure) "TRUE" else "FALSE", expires.toString(), name, value)
        .joinToString("\t")

    @Test fun `valid netscape cookie imports and attaches to matching url`() = runTest {
        val n = import(netscape("example.com", "/", false, 2000000000L, "session", "abc123"))
        assertEquals(1, n)
        assertEquals("session=abc123", headerFor("https://example.com/private/file.zip"))
        assertEquals("session=abc123", headerFor("http://example.com/"))
    }

    @Test fun `path foo does not match foobar`() = runTest {
        import(netscape("example.com", "/foo", false, 2000000000L, "k", "v"))
        assertEquals("k=v", headerFor("https://example.com/foo"))
        assertEquals("k=v", headerFor("https://example.com/foo/bar"))
        assertNull("path-prefix /foo must NOT match /foobar", headerFor("https://example.com/foobar"))
        assertNull(headerFor("https://example.com/"))
    }

    @Test fun `root path matches everything`() = runTest {
        import(netscape("example.com", "/", false, 2000000000L, "k", "v"))
        assertEquals("k=v", headerFor("https://example.com/anything"))
        assertEquals("k=v", headerFor("https://example.com/foo/foobar"))
    }

    @Test fun `subdomain matching follows rfc6265 rules`() = runTest {
        import(netscape(".example.com", "/", false, 2000000000L, "k", "v"))
        assertEquals("k=v", headerFor("https://example.com/"))
        assertEquals("k=v", headerFor("https://www.example.com/file"))
        assertEquals("k=v", headerFor("https://a.b.example.com/x"))
        // Sibling/other domains must NOT receive the cookie.
        assertNull(headerFor("https://notexample.com/"))
        assertNull(headerFor("https://example.org/"))
    }

    @Test fun `host-only domain does not leak to subdomains`() = runTest {
        import(netscape("example.com", "/", false, 2000000000L, "k", "v"))
        assertEquals("k=v", headerFor("https://example.com/"))
        assertNull("exact host must not match subdomain", headerFor("https://www.example.com/"))
    }

    @Test fun `expired cookies are filtered out`() = runTest {
        import(
            netscape("example.com", "/", false, 1000L, "old", "x"),
            netscape("example.com", "/", false, 2000000000L, "new", "y"),
        )
        assertEquals("new=y", headerFor("https://example.com/"))
    }

    @Test fun `secure cookies only attach to https`() = runTest {
        import(netscape("example.com", "/", true, 2000000000L, "sec", "1"))
        assertEquals("sec=1", headerFor("https://example.com/file"))
        assertNull("Secure cookie over http must not be sent", headerFor("http://example.com/file"))
    }

    @Test fun `multiple cookies are joined into one header`() = runTest {
        import(
            netscape("example.com", "/", false, 2000000000L, "a", "1"),
            netscape("example.com", "/", false, 2000000000L, "b", "2"),
        )
        val header = headerFor("https://example.com/x")!!
        assertEquals(setOf("a=1", "b=2"), header.split("; ").toSet())
    }

    @Test fun `malformed lines are skipped without failing the import`() = runTest {
        val n = import(
            "this is not a cookie line",
            "#comment line",
            netscape("example.com", "/", false, 2000000000L, "good", "1"),
            "only\tthree\tfields",
            "",
        )
        assertEquals(1, n)
        assertEquals("good=1", headerFor("https://example.com/"))
    }

    @Test fun `httponly prefixed lines import correctly`() = runTest {
        import("#HttpOnly_" + netscape("example.com", "/", false, 2000000000L, "h", "1"))
        assertEquals("h=1", headerFor("https://example.com/"))
        val cookies = store.cookiesFor("https://example.com/")
        assertEquals(1, cookies.size)
        assertTrue(cookies.first().httpOnly)
    }

    @Test fun `re-import replaces same cookie name domain and path`() = runTest {
        import(netscape("example.com", "/", false, 2000000000L, "k", "old"))
        import(netscape("example.com", "/", false, 2000000000L, "k", "new"))
        assertEquals("k=new", headerFor("https://example.com/"))
    }

    @Test fun `cookie header import parses name value pairs`() = runTest {
        val n = store.importCookieHeader("example.com", "a=1; b=2")
        assertEquals(2, n)
        val header = store.cookieHeaderFor("https://example.com/")!!
        assertEquals(setOf("a=1", "b=2"), header.split("; ").toSet())
    }

    @Test fun `count reflects stored cookies`() = runTest {
        import(
            netscape("example.com", "/", false, 2000000000L, "a", "1"),
            netscape("other.com", "/", false, 2000000000L, "b", "2"),
        )
        assertEquals(2, store.count())
    }

    @Test fun `undecryptable payload yields no cookies`() = runTest {
        payload.value = "enc:v1:not-valid-json{{{" // decrypts but is not JSON
        assertEquals(0, store.count())
        assertNull(store.cookieHeaderFor("https://example.com/"))
    }

    @Test fun `persisted payload round-trips through the store`() = runTest {
        import(netscape("example.com", "/app", false, 2000000000L, "s", "token"))
        // Payload written is encrypted (via fake) and re-importable.
        assertTrue(payload.value!!.startsWith("enc:v1:"))
        assertEquals("s=token", headerFor("https://example.com/app/download"))
    }
}
