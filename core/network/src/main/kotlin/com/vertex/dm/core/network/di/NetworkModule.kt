package com.vertex.dm.core.network.di

import com.vertex.dm.core.network.proxy.DynamicProxyAuthenticator
import com.vertex.dm.core.network.proxy.DynamicProxySelector
import com.vertex.dm.core.network.proxy.ProxySettingsProvider
import com.vertex.dm.core.network.proxy.SocksProxyAuthenticator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ProbeClient

/**
 * Strips credential and custom headers when OkHttp follows a redirect to a
 * different registrable domain, or downgrades https to http. OkHttp itself
 * only strips Authorization on cross-host redirects; Cookie and
 * per-download custom headers would otherwise leak to the redirect target.
 *
 * A redirect to another host under the SAME registrable domain keeps its
 * headers: file hosts 302 to their own CDN (`dl.example.com` →
 * `cdn.example.com`), and stripping the cookie there makes the CDN answer
 * 403, which the engine reads as an expired link. The comparison is on
 * the registrable domain (eTLD+1), not the raw host, so `evil.co.uk` and
 * `victim.co.uk` still count as different owners.
 *
 * This must be a *network* interceptor: application interceptors run once
 * per call, before redirects are followed, so they never see a follow-up.
 * The origin of the first request is keyed by the [Call] — one object per
 * logical call, including all its follow-ups. Request tags cannot do this:
 * the redirector rebuilds follow-ups from its own untagged copy.
 */
class RedirectHeaderStripInterceptor(
    /** Validates each redirect target host as public; null disables the check (tests). */
    private val redirectHostCheck: ((String) -> Boolean)? = null,
) : Interceptor {
    // Weak keys so finished calls drop out on their own.
    private val origins: MutableMap<Call, Origin> =
        Collections.synchronizedMap(WeakHashMap())

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val origin = origins.getOrPut(chain.call()) {
            Origin(request.url.host, request.url.scheme)
        }
        val url = request.url
        val crossHost = !url.host.equals(origin.host, ignoreCase = true)
        val downgrade = origin.scheme.equals("https", ignoreCase = true) &&
            url.scheme.equals("http", ignoreCase = true)
        if (crossHost || downgrade) {
            // A redirect hop is a new trust decision: the origin URL was
            // validated at input time, the target never was. Refuse a hop
            // to a private/loopback host instead of issuing the request.
            val check = redirectHostCheck
            if (check != null && !check(request.url.toString())) {
                throw java.io.IOException(
                    "Redirect target host is not public: ${request.url.host}",
                )
            }
        }
        if (!crossHost && !downgrade) return chain.proceed(request)
        // Same registrable domain and no downgrade: the redirect target is
        // the same owner (typically the host's own CDN), so the cookie and
        // custom headers it needs stay. Anything else is stripped below.
        val sameOwner = com.vertex.dm.core.common.util.RegistrableDomain
            .sameRegistrableDomain(url.host, origin.host)
        if (sameOwner && !downgrade) return chain.proceed(request)
        val stripped = request.newBuilder()
        for (name in request.headers.names()) {
            if (name.lowercase() !in SAFE_ON_REDIRECT) stripped.removeHeader(name)
        }
        return chain.proceed(stripped.build())
    }

    private data class Origin(val host: String, val scheme: String)

    companion object {
        // Headers a redirected chunk/probe request still needs. Everything
        // else (Cookie, Authorization, per-download custom headers) stays
        // with the original host.
        private val SAFE_ON_REDIRECT = setOf(
            "user-agent", "range", "if-range",
            "accept", "accept-encoding", "accept-language",
            "content-type", "content-length",
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * Client used by the download engine. Read timeout is generous because a
     * throttled connection may legitimately be silent for a long time; the
     * engine derives per-download clients with the user's timeout settings.
     *
     * Proxying is delegated to [DynamicProxySelector] so Settings changes apply
     * to new connections immediately — no restart, no client rebuild.
     */
    @Provides
    @Singleton
    @DownloadClient
    fun provideDownloadClient(proxySettings: ProxySettingsProvider): OkHttpClient =
        baseBuilder(proxySettings)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    /**
     * Client for metadata probing (HEAD / small GET). Short timeouts keep the
     * add-download preview snappy.
     */
    @Provides
    @Singleton
    @ProbeClient
    fun provideProbeClient(proxySettings: ProxySettingsProvider): OkHttpClient =
        baseBuilder(proxySettings)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

    private fun baseBuilder(proxySettings: ProxySettingsProvider): OkHttpClient.Builder {
        SocksProxyAuthenticator.install(proxySettings)
        return OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .addNetworkInterceptor(
                RedirectHeaderStripInterceptor(
                    com.vertex.dm.core.common.util.HostValidator::validateUrl,
                ),
            )
            .proxySelector(DynamicProxySelector(proxySettings))
            .proxyAuthenticator(DynamicProxyAuthenticator(proxySettings))
    }
}
