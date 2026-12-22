package com.vertex.dm.core.datastore

import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Secure, encrypted cookie jar used for authenticated HTTP(S) downloads. */
@Singleton
class CookieStore @Inject constructor(
    private val settings: SettingsDataStore,
    private val secretStore: EncryptedSecretStore,
) {
    data class Cookie(
        val name: String,
        val value: String,
        val domain: String,
        val path: String = "/",
        val expiresAtMillis: Long? = null,
        val secure: Boolean = false,
        val httpOnly: Boolean = false,
    )

    suspend fun cookiesFor(url: String): List<Cookie> {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return emptyList()
        val host = uri.host?.lowercase() ?: return emptyList()
        val secureRequest = uri.scheme.equals("https", true)
        val path = uri.path?.ifBlank { "/" } ?: "/"
        val now = System.currentTimeMillis()
        return storedCookies().filter { c ->
            // RFC 6265: a leading dot (Netscape format) marks a domain cookie
            // that also matches subdomains; without it the cookie is host-only.
            val rawDomain = c.domain.lowercase()
            val allowSubdomains = rawDomain.startsWith(".")
            val d = rawDomain.trimStart('.')
            val normalizedPath = if (c.path.startsWith("/")) c.path else "/${c.path}"
            val domainMatch = host == d || (allowSubdomains && host.endsWith(".$d"))
            val pathMatch = normalizedPath == "/" ||
                path == normalizedPath ||
                (path.startsWith(normalizedPath) && path.getOrNull(normalizedPath.length) == '/')
            val notExpired = c.expiresAtMillis == null || c.expiresAtMillis <= 0 || c.expiresAtMillis > now
            domainMatch && pathMatch && notExpired && (!c.secure || secureRequest)
        }
    }

    suspend fun cookieHeaderFor(url: String): String? = cookiesFor(url)
        .takeIf { it.isNotEmpty() }
        ?.joinToString("; ") { "${it.name}=${it.value}" }

    suspend fun importNetscape(text: String): Int {
        val incoming = text.lineSequence().mapNotNull(::parseNetscape).toList()
        if (incoming.isEmpty()) return 0
        return replaceAndPersist(incoming)
    }

    suspend fun importCookieHeader(domain: String, header: String): Int {
        val d = domain.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
        if (d.isBlank()) return 0
        val parsed = header.split(';').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else Cookie(part.substring(0, idx).trim(), part.substring(idx + 1).trim(), d)
        }
        if (parsed.isEmpty()) return 0
        return replaceAndPersist(parsed)
    }

    suspend fun count(): Int = storedCookies().size

    suspend fun listDomains(): List<String> =
        storedCookies().map { it.domain.trimStart('.').lowercase() }.distinct().sorted()

    suspend fun clearAll() {
        settings.setCookiePayload(null)
    }

    private suspend fun replaceAndPersist(incoming: List<Cookie>): Int {
        val current = storedCookies().toMutableList()
        incoming.forEach { cookie ->
            current.removeAll { it.name == cookie.name && it.domain.equals(cookie.domain, true) && it.path == cookie.path }
            current += cookie
        }
        val json = JSONArray().apply {
            current.forEach { c -> put(JSONObject().apply {
                put("n", c.name); put("v", c.value); put("d", c.domain); put("p", c.path)
                c.expiresAtMillis?.let { put("e", it) }; put("s", c.secure); put("h", c.httpOnly)
            }) }
        }.toString()
        settings.setCookiePayload(secretStore.encrypt(json))
        return incoming.size
    }

    private fun parseNetscape(line: String): Cookie? {
        if (line.isBlank()) return null
        val httpOnly = line.startsWith("#HttpOnly_")
        if (line.startsWith("#") && !httpOnly) return null
        val raw = if (httpOnly) line.removePrefix("#HttpOnly_") else line
        val p = raw.split('\t')
        if (p.size < 7) return null
        val domain = p[0].trim().removePrefix("#HttpOnly_")
        val path = p[2].trim().ifBlank { "/" }
        val expires = p[4].trim().toLongOrNull()?.let { it * 1000L }
        return Cookie(
            name = p[5].trim(),
            value = p[6].trim(),
            domain = domain,
            path = path,
            expiresAtMillis = expires,
            secure = p[3].equals("TRUE", true),
            httpOnly = httpOnly,
        )
    }

    /** Reads and decrypts the persisted cookie payload; empty when absent or undecryptable. */
    private suspend fun storedCookies(): List<Cookie> =
        decode(settings.cookiePayload().first()?.let(secretStore::decrypt))

    private fun decode(raw: String?): List<Cookie> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            buildList(a.length()) {
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    add(
                        Cookie(
                            name = o.getString("n"),
                            value = o.getString("v"),
                            domain = o.getString("d"),
                            path = o.optString("p", "/"),
                            expiresAtMillis = if (o.has("e")) o.getLong("e") else null,
                            secure = o.optBoolean("s", false),
                            httpOnly = o.optBoolean("h", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
