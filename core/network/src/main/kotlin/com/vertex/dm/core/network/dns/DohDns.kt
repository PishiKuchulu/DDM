package com.vertex.dm.core.network.dns

import kotlinx.coroutines.flow.StateFlow
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** Supported DNS resolution modes (NET-02). */
enum class DnsMode(val dohEndpoint: String?) {
    SYSTEM(null),
    CLOUDFLARE("https://cloudflare-dns.com/dns-query"),
    GOOGLE("https://dns.google/resolve"),
    QUAD9("https://dns.quad9.net:5053/dns-query"),
    CUSTOM(null),
}

data class DnsSettings(
    val mode: DnsMode = DnsMode.SYSTEM,
    val customDohUrl: String = "",
) {
    fun activeEndpoint(): String? = when (mode) {
        DnsMode.SYSTEM -> null
        DnsMode.CUSTOM -> customDohUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }
        else -> mode.dohEndpoint
    }
}

interface DnsSettingsProvider {
    val settings: StateFlow<DnsSettings>
}

/**
 * Zero-dependency DNS-over-HTTPS (JSON DoH API) resolver implementing OkHttp [Dns]
 * with dual-stack A + AAAA queries and automatic fallback to [Dns.SYSTEM] so the
 * bootstrap endpoint host never loops or breaks connectivity (NET-02, NET-04).
 */
class DohDns(
    private val provider: DnsSettingsProvider,
    private val fallback: Dns = Dns.SYSTEM,
) : Dns {

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(fallback)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val endpoint = provider.settings.value.activeEndpoint() ?: return fallback.lookup(hostname)
        val endpointHost = endpoint.toHttpUrlOrNull()?.host ?: return fallback.lookup(hostname)
        if (hostname.equals(endpointHost, ignoreCase = true) || isIpLiteral(hostname)) {
            return fallback.lookup(hostname)
        }
        val resolved = runCatching {
            val v4 = queryRecord(endpoint, hostname, "A")
            val v6 = queryRecord(endpoint, hostname, "AAAA")
            (v4 + v6).distinct()
        }.getOrDefault(emptyList())
        return if (resolved.isNotEmpty()) resolved else fallback.lookup(hostname)
    }

    private fun queryRecord(endpoint: String, hostname: String, type: String): List<InetAddress> {
        val url = endpoint.toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("name", hostname)
            ?.addQueryParameter("type", type)
            ?.build() ?: return emptyList()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .get()
            .build()
        bootstrapClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            return parseAnswers(body)
        }
    }

    companion object {
        internal fun parseAnswers(jsonBody: String): List<InetAddress> {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return emptyList()
            val answers = root.optJSONArray("Answer") ?: return emptyList()
            val out = mutableListOf<InetAddress>()
            for (i in 0 until answers.length()) {
                val obj = answers.optJSONObject(i) ?: continue
                val type = obj.optInt("type", -1)
                if (type != 1 && type != 28) continue // A=1, AAAA=28
                val data = obj.optString("data").trim()
                if (data.isNotEmpty()) {
                    runCatching { InetAddress.getByName(data) }.onSuccess { out += it }
                }
            }
            return out
        }

        private fun isIpLiteral(host: String): Boolean =
            host.all { it.isDigit() || it == '.' } || host.contains(':')
    }
}
