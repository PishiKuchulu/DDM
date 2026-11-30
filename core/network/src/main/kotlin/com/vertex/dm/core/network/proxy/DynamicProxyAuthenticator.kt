package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxyMode
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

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
