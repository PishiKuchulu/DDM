package com.vertex.dm.core.common.update

import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

/**
 * Narrow seam for the updater's plain-text GETs (release list, `.sha256`
 * sidecar). The production implementation is plain [HttpURLConnection];
 * tests substitute a fake so no unit test touches the network. The APK
 * download itself still streams through [HttpURLConnection] directly in
 * [DdmUpdateChecker.download], as in Anvex — its pre-flight guards
 * (release-URL check, mandatory checksum) throw before any connection is
 * opened, which is what the unit tests pin.
 */
fun interface UpdateHttpGateway {
    fun get(url: String): String
}

class UrlConnectionUpdateHttpGateway @Inject constructor() : UpdateHttpGateway {
    override fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", DdmUpdateChecker.USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = conn.responseCode
            check(code in 200..299) { "Update check failed (HTTP $code)" }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
