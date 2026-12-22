package com.vertex.dm.core.common

/**
 * Proxy configuration applied to all HTTP traffic (downloads + link probes).
 *
 * Modes:
 * - [SYSTEM]: Android's default proxy resolution (Wi-Fi proxy settings, etc.).
 * - [NONE]: never use a proxy, even if the system advertises one.
 * - [MANUAL]: always use the configured host/port (and credentials).
 *
 * Types (for MANUAL):
 * - [HTTP]: classic HTTP proxy (also used for https:// downloads via CONNECT).
 * - [HTTPS]: HTTP proxy reached over TLS — implemented as HTTP CONNECT; note
 *   that OkHttp performs plain CONNECT tunneling to the proxy.
 * - [SOCKS5]: SOCKS5 proxy (credentials use the JVM socket authenticator).
 *
 * FTP proxy is intentionally not offered: the download engine is HTTP(S)-only,
 * so an FTP proxy setting could never affect real traffic.
 */
data class ProxySettings(
    val mode: ProxyMode = ProxyMode.SYSTEM,
    val type: ProxyType = ProxyType.HTTP,
    val host: String = "",
    val port: Int = 8080,
    val username: String? = null,
    val password: String? = null,
) {
    /** A MANUAL config is only usable when host and port look sane. */
    val isUsable: Boolean
        get() = mode != ProxyMode.MANUAL ||
            (host.isNotBlank() && port in 1..65535)
}

enum class ProxyMode { SYSTEM, NONE, MANUAL }

enum class ProxyType { HTTP, HTTPS, SOCKS5 }
