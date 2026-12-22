package com.vertex.dm.core.network.di

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxyType
import com.vertex.dm.core.network.NetworkSecurityPolicyProvider
import com.vertex.dm.core.network.RedirectSecurityInterceptor
import com.vertex.dm.core.network.dns.DnsSettingsProvider
import com.vertex.dm.core.network.dns.DohDns
import com.vertex.dm.core.network.proxy.DynamicProxyAuthenticator
import com.vertex.dm.core.network.proxy.DynamicProxySelector
import com.vertex.dm.core.network.proxy.ProxySettingsProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.net.Authenticator
import java.net.PasswordAuthentication
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DownloadClient

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ProbeClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    @DownloadClient
    fun provideDownloadClient(
        proxySettings: ProxySettingsProvider,
        dnsSettings: DnsSettingsProvider,
        securityPolicy: NetworkSecurityPolicyProvider,
    ): OkHttpClient {
        installSocksAuthenticator(proxySettings)
        return baseBuilder(proxySettings, dnsSettings, securityPolicy)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @ProbeClient
    fun provideProbeClient(
        proxySettings: ProxySettingsProvider,
        dnsSettings: DnsSettingsProvider,
        securityPolicy: NetworkSecurityPolicyProvider,
    ): OkHttpClient =
        baseBuilder(proxySettings, dnsSettings, securityPolicy)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

    private fun baseBuilder(
        proxySettings: ProxySettingsProvider,
        dnsSettings: DnsSettingsProvider,
        securityPolicy: NetworkSecurityPolicyProvider,
    ): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(RedirectSecurityInterceptor(securityPolicy))
            .dns(DohDns(dnsSettings))
            .proxySelector(DynamicProxySelector(proxySettings))
            .proxyAuthenticator(DynamicProxyAuthenticator(proxySettings))

    /**
     * Scopes JVM SOCKS5 authentication strictly to the configured manual SOCKS5 proxy host/port (NET-01).
     */
    private fun installSocksAuthenticator(provider: ProxySettingsProvider) {
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication? {
                val cfg = provider.settings.value
                if (cfg.mode != ProxyMode.MANUAL || cfg.type != ProxyType.SOCKS5) return null
                val user = cfg.username?.takeIf { it.isNotBlank() } ?: return null
                if (!requestingHost.equals(cfg.host.trim(), ignoreCase = true) || requestingPort != cfg.port) {
                    return null
                }
                return PasswordAuthentication(user, (cfg.password ?: "").toCharArray())
            }
        })
    }
}
