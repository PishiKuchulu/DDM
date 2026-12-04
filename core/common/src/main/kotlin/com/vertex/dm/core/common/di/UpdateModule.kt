package com.vertex.dm.core.common.di

import com.vertex.dm.core.common.update.DeviceAbiProvider
import com.vertex.dm.core.common.update.SystemDeviceAbiProvider
import com.vertex.dm.core.common.update.UpdateHttpGateway
import com.vertex.dm.core.common.update.UrlConnectionUpdateHttpGateway
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Wiring for the in-app updater ([com.vertex.dm.core.common.update] package). */
@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {

    @Binds
    @Singleton
    abstract fun bindUpdateHttpGateway(impl: UrlConnectionUpdateHttpGateway): UpdateHttpGateway

    @Binds
    @Singleton
    abstract fun bindDeviceAbiProvider(impl: SystemDeviceAbiProvider): DeviceAbiProvider
}
