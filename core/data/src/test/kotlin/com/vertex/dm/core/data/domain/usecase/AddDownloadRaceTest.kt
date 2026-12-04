package com.vertex.dm.core.data.domain.usecase

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepositoryImpl
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.storage.StorageManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * AUD-575/RT-12 and AUD-601: two concurrent adds of the same URL against
 * the real Room database (v7, partial unique index) plus a real LinkProber
 * against MockWebServer — exactly one Success and one DuplicateActive.
 * The check-then-insert in the use case cannot serialize the pair; the
 * unique index is the backstop that decides the loser.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddDownloadRaceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: VertexDatabase
    private lateinit var server: MockWebServer
    private lateinit var useCase: AddDownloadUseCase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, VertexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().also { it.start() }
        val repository = DownloadRepositoryImpl(
            context = context,
            downloadDao = db.downloadDao(),
            historyDao = db.downloadHistoryDao(),
            engine = mockk<DownloadEngine>(relaxed = true),
            torrentRepository = mockk(relaxed = true),
            serviceController = mockk<DownloadServiceController>(relaxed = true),
        )
        val prober = LinkProber(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build(),
            urlCheck = { true },
        )
        val prefs = MutableStateFlow(UserPreferences())
        val settings = mockk<SettingsRepository>().apply {
            every { preferences } returns prefs
            coEvery { current() } answers { prefs.value }
        }
        useCase = AddDownloadUseCase(
            repository = repository,
            linkProber = prober,
            serviceController = mockk(relaxed = true),
            settings = settings,
            storageManager = mockk<StorageManager>(relaxed = true),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test fun `two concurrent adds of one url yield one success and one duplicate`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/100")
                .setHeader("Content-Type", "application/octet-stream")
                .setBody("x"),
        )
        server.enqueue(
            MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-0/100")
                .setHeader("Content-Type", "application/octet-stream")
                .setBody("x"),
        )
        val url = server.url("/race.bin").toString()
        val request = AddDownloadRequest(url = url, autoStart = false)
        // Warm Room up single-threaded first: the first SQLite native call
        // must not race the two concurrent invokes, or Robolectric's
        // native runtime fails to link (UnsatisfiedLinkError on nativeOpen).
        assertThat(db.downloadDao().getById(-1)).isNull()
        val results = listOf(async { useCase(request) }, async { useCase(request) })
            .map { it.await() }
        assertThat(results.count { it is AddDownloadUseCase.Result.Success }).isEqualTo(1)
        assertThat(results.count { it is AddDownloadUseCase.Result.DuplicateActive }).isEqualTo(1)
        assertThat(db.downloadDao().findAnyByUrl(url)).isNotNull()
    }
}
