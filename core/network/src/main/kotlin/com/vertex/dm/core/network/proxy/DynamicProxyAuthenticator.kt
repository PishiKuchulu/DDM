package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.net.PasswordAuthentication

/**
 * OkHttp proxy authenticator fed by the persisted proxy credentials.
 *
 * Answers the first 407 (Proxy Authentication Required) with a Basic
 * `Proxy-Authorization` header; never retries a second time after the
 * credential was already attached, so a bad password fails fast instead of
 * looping. Credentials are never logged.
 */
class DynamicProxyAuthenticator(
    private val provider: ProxySettingsProvider,
) : Authenticator {

    override fun authenticate(route: Route?, response: Response): Request? {
        // Already tried → give up (prevents 407 loops).
        if (response.request.header(HEADER) != null) return null

        val settings = provider.settings.value
        if (settings.mode != ProxyMode.MANUAL) return null
        val user = settings.username ?: return null
        val password = settings.password ?: ""

        return response.request.newBuilder()
            .header(HEADER, Credentials.basic(user, password))
            .build()
    }

    private companion object {
        const val HEADER = "Proxy-Authorization"
    }
}

/**
 * JVM socket authenticator for SOCKS5 proxies. OkHttp's [Authenticator]
 * above only answers HTTP 407s, so SOCKS5 credentials collected in Settings
 * would otherwise never be sent; the JVM consults this authenticator when
 * the SOCKS handshake asks for username/password auth.
 *
 * Scoped: answers only when the live settings describe a MANUAL SOCKS5
 * proxy and the requesting host/port match it; every other request gets
 * null, so non-proxy and HTTP-proxy traffic is untouched.
 */
class SocksProxyAuthenticator(
    private val provider: ProxySettingsProvider,
) : java.net.Authenticator() {

    override fun getPasswordAuthentication(): PasswordAuthentication? =
        credentialsFor(requestingHost, requestingPort, requestingProtocol)

    /** Pure decision logic, unit-testable without a live socket. */
    internal fun credentialsFor(
        host: String?,
        port: Int,
        protocol: String?,
    ): PasswordAuthentication? {
        val settings = provider.settings.value
        if (settings.mode != ProxyMode.MANUAL) return null
        if (settings.type != ProxyType.SOCKS5) return null
        val user = settings.username ?: return null
        if (host == null || !host.equals(settings.host.trim(), ignoreCase = true)) return null
        if (port != settings.port) return null
        // Only answer SOCKS handshakes, never HTTP proxy or server auth.
        if (protocol != null && !protocol.equals("SOCKS5", ignoreCase = true) &&
            !protocol.equals("SOCKS", ignoreCase = true)
        ) return null
        return PasswordAuthentication(user, (settings.password ?: "").toCharArray())
    }

    companion object {
        @Volatile
        private var installed = false

        /** Installs the authenticator as the JVM default once; later settings changes are read live. */
        fun install(provider: ProxySettingsProvider) {
            if (installed) return
            synchronized(this) {
                if (installed) return
                java.net.Authenticator.setDefault(SocksProxyAuthenticator(provider))
                installed = true
            }
        }
    }
}
