package com.vertex.dm.core.common.util

import java.net.InetAddress
import java.net.URI

/**
 * SSRF guard for remote downloads: a download host must resolve to a public
 * address. Literal private/loopback/link-local/reserved IPs, and hostnames
 * resolving to one, are rejected.
 *
 * A hostname that fails to resolve is allowed through here — the connection
 * itself then fails with a retryable DNS error instead of a permanent
 * rejection, so a transient DNS outage does not poison the download.
 */
object HostValidator {

    fun isPublicHost(host: String): Boolean {
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull()
            ?: return true
        return addresses.all(::isPublicAddress)
    }

    /** False for non-HTTP(S) URLs (no host) and for private hosts. */
    fun validateUrl(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull() ?: return false
        if (host.isNullOrBlank()) return false
        return isPublicHost(host)
    }

    fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress ||
            address.isAnyLocalAddress
        ) return false
        val raw = address.address
        if (raw.size == 4) {
            val b0 = raw[0].toInt() and 0xff
            val b1 = raw[1].toInt() and 0xff
            val b2 = raw[2].toInt() and 0xff
            // 0.0.0.0/8, 100.64/10 (CGNAT), 192.0.0/24, 192.0.2/24,
            // 198.51.100/24, 203.0.113/24 (documentation), 198.18/15
            // (benchmarking), 240/4 (reserved).
            if (b0 == 0 || b0 >= 240) return false
            if (b0 == 100 && b1 in 64..127) return false
            if (b0 == 192 && b1 == 0 && b2 == 0) return false
            if (b0 == 192 && b1 == 0 && b2 == 2) return false
            if (b0 == 198 && b1 == 51 && b2 == 100) return false
            if (b0 == 203 && b1 == 0 && b2 == 113) return false
            if (b0 == 198 && b1 in 18..19) return false
        } else if (raw.size == 16) {
            // 2001:db8::/32 documentation range.
            if (raw[0] == 0x20.toByte() && raw[1] == 0x01.toByte() &&
                raw[2] == 0x0d.toByte() && raw[3] == 0xb8.toByte()
            ) return false
        }
        return true
    }
}
