package com.vertex.dm.core.storage.di

import android.content.Context
import com.vertex.dm.core.common.cache.CacheLocationSource
import com.vertex.dm.core.storage.DocumentFileSafTreeAccessor
import com.vertex.dm.core.storage.PartStore
import com.vertex.dm.core.storage.PartStores
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {

    @Provides
    @Singleton
    fun providePartStore(
        @ApplicationContext context: Context,
        cacheLocation: CacheLocationSource,
    ): PartStore = PartStores.create(
        context = context,
        cacheLocation = cacheLocation,
        accessor = DocumentFileSafTreeAccessor(context),
    )
}
