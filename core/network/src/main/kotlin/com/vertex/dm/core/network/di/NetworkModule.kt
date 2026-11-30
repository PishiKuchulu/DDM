package com.vertex.dm.core.network.di

import com.vertex.dm.core.network.proxy.DynamicProxyAuthenticator
import com.vertex.dm.core.network.proxy.DynamicProxySelector
import com.vertex.dm.core.network.proxy.ProxySettingsProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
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

    private fun baseBuilder(proxySettings: ProxySettingsProvider): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .proxySelector(DynamicProxySelector(proxySettings))
            .proxyAuthenticator(DynamicProxyAuthenticator(proxySettings))
}
