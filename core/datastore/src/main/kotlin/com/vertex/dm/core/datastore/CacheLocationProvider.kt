package com.vertex.dm.core.datastore

import android.content.Context
import com.vertex.dm.core.common.cache.CacheLocationMode
import com.vertex.dm.core.common.cache.CacheLocationResolver
import com.vertex.dm.core.common.cache.CacheLocationSetting
import com.vertex.dm.core.common.cache.CacheLocationSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacheLocationSource] backed by [SettingsDataStore]. The setting is cached
 * in memory (refreshed from the preferences flow) so engine calls such as
 * `tempDirFor` stay synchronous and never block on DataStore reads.
 */
@Singleton
class CacheLocationProvider @Inject constructor(
    private val dataStore: SettingsDataStore,
    @ApplicationContext private val context: Context,
) : CacheLocationSource {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cached = AtomicReference(CacheLocationSetting())
    /** Released by the first preferences emission; gates the first read. */
    private val firstValue = java.util.concurrent.CountDownLatch(1)
    private val firstValueLoaded = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        scope.launch {
            dataStore.preferences
                .map {
                    CacheLocationSetting(
                        it.cacheLocationMode,
                        it.cacheLocationCustomPath,
                        it.cacheLocationCustomFolderUri,
                    )
                }
                .collect {
                    cached.set(it)
                    firstValueLoaded.set(true)
                    firstValue.countDown()
                }
        }
    }

    /** Re-reads the setting from DataStore now (e.g. right after a switch). */
    suspend fun refresh() {
        val prefs = dataStore.preferences.first()
        cached.set(
            CacheLocationSetting(
                prefs.cacheLocationMode,
                prefs.cacheLocationCustomPath,
                prefs.cacheLocationCustomFolderUri,
            ),
        )
        firstValueLoaded.set(true)
        firstValue.countDown()
    }

    /**
     * The stored setting, waiting briefly for the first DataStore value
     * when the caller is off the main thread. The provider previously
     * returned the INTERNAL default until the async collector's first
     * emission, so early engine calls silently used the wrong cache root.
     * Main-thread callers never block; they get the cached (possibly
     * default) value instead of risking an ANR.
     */
    override fun setting(): CacheLocationSetting {
        if (!firstValueLoaded.get() &&
            android.os.Looper.myLooper() != android.os.Looper.getMainLooper()
        ) {
            firstValue.await(2, java.util.concurrent.TimeUnit.SECONDS)
        }
        return cached.get()
    }

    override fun cacheRoot(): File = CacheLocationResolver.cacheRoot(context, setting())

    override fun partsRoot(): File = CacheLocationResolver.partsRoot(context, setting())

    override fun torrentRoot(): File = CacheLocationResolver.torrentRoot(context, setting())

    override fun customFolderUri(): String? = setting().customFolderUri

    override fun allPartsRoots(): List<File> =
        CacheLocationResolver.allPartsRoots(context, setting())

    override fun allTorrentRoots(): List<File> =
        CacheLocationResolver.allTorrentRoots(context, setting())

    /** True when the stored CUSTOM path is still a usable volume cache dir. */
    fun isCustomUsable(): Boolean {
        val current = setting()
        return current.mode != CacheLocationMode.CUSTOM ||
            CacheLocationResolver.isCustomPathUsable(context, current.customPath)
    }
}
