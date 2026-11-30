package com.vertex.dm.core.database.di

import android.content.Context
import androidx.room.Room
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VertexDatabase =
        Room.databaseBuilder(context, VertexDatabase::class.java, VertexDatabase.NAME)
            .addMigrations(*VertexDatabase.ALL_MIGRATIONS)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides
    fun provideDownloadDao(db: VertexDatabase): DownloadDao = db.downloadDao()

    @Provides
    fun provideDownloadChunkDao(db: VertexDatabase): DownloadChunkDao = db.downloadChunkDao()

    @Provides
    fun provideDownloadHistoryDao(db: VertexDatabase): DownloadHistoryDao =
        db.downloadHistoryDao()

    @Provides
    fun provideTorrentMetadataDao(db: VertexDatabase): TorrentMetadataDao =
        db.torrentMetadataDao()
}
