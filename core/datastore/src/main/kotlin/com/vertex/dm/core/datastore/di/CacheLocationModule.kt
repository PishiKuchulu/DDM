package com.vertex.dm.core.datastore.di

import com.vertex.dm.core.common.cache.CacheLocationSource
import com.vertex.dm.core.datastore.CacheLocationProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class CacheLocationModule {

    @Binds
    @Singleton
    abstract fun bindCacheLocationSource(impl: CacheLocationProvider): CacheLocationSource
}
