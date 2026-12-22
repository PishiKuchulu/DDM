package com.vertex.dm.core.network

import com.vertex.dm.core.common.errors.VertexError
import kotlinx.coroutines.flow.StateFlow
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Provides live network-security toggles (cleartext policy) to OkHttp interceptors. */
interface NetworkSecurityPolicyProvider {
    val blockCleartextHttp: StateFlow<Boolean>
}

/**
 * Enforces redirect depth caps, blocks silent HTTPS→HTTP downgrades when configured,
 * and strips sensitive headers (`Cookie`, `Authorization`) when a redirect crosses
 * origins (CORE-16, SEC-04, DEF-021).
 */
class RedirectSecurityInterceptor(
    private val policyProvider: NetworkSecurityPolicyProvider? = null,
    private val maxRedirects: Int = MAX_REDIRECTS,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (policyProvider?.blockCleartextHttp?.value == true && !request.url.isHttps) {
            throw VertexError.CleartextDowngradeBlocked(request.url.toString())
        }
        var redirects = 0
        while (true) {
            val response = chain.proceed(request)
            if (response.code !in REDIRECT_CODES) return response
            val location = response.header("Location") ?: return response
            val nextUrl = request.url.resolve(location) ?: return response
            if (++redirects > maxRedirects) {
                response.close()
                throw IOException("Too many redirects (>$maxRedirects)")
            }
            val downgraded = request.url.isHttps && !nextUrl.isHttps
            if (downgraded && policyProvider?.blockCleartextHttp?.value == true) {
                response.close()
                throw VertexError.CleartextDowngradeBlocked(nextUrl.toString())
            }
            val crossOrigin = !sameOrigin(request.url, nextUrl)
            response.close()
            val builder = request.newBuilder().url(nextUrl)
            if (crossOrigin) {
                builder.removeHeader("Authorization")
                builder.removeHeader("Cookie")
                builder.removeHeader("Proxy-Authorization")
            }
            if (response.code == 303 || ((response.code == 301 || response.code == 302) && request.method == "POST")) {
                builder.method("GET", null)
            }
            request = builder.build()
        }
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme.equals(b.scheme, ignoreCase = true) &&
            a.host.equals(b.host, ignoreCase = true) &&
            a.port == b.port

    companion object {
        const val MAX_REDIRECTS = 10
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
