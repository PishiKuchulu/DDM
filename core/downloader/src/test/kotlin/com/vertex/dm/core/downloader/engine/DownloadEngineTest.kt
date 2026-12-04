package com.vertex.dm.core.downloader.engine

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.NetworkType
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.datastore.CookieStore
import com.vertex.dm.core.downloader.media.MediaManifestDownloader
import com.vertex.dm.core.downloader.model.EngineConditions
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.storage.model.DownloadTarget
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.core.torrent.engine.TorrentSessionManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

/**
 * AUD-575/RT-01/RT-05/RT-06/RT-13/RT-15 (closest achievable on the JVM):
 * DownloadEngine gates + full direct-download round trip against
 * MockWebServer.
 *
 * Sandbox trick, documented because it is load-bearing: the sandbox DNS
 * wildcard-resolves every hostname to a blocked 198.18/15 address, and
 * loopback hosts fail HostValidator — so the entity URL uses the public IP
 * literal 8.8.8.8 (which passes HostValidator) on the MockWebServer port,
 * and a custom SocketFactory rewrites every TCP connect to 127.0.0.1 on
 * the same port. The bytes really travel over HTTP to the local server;
 * only the destination address is rewritten.
 *
 * NOT covered here, with reasons: the mid-flight gate re-check (RT-15)
 * only fires on the engine's 30 s ticker, so a mid-flight park is
 * impractical in a unit test — the gate logic itself is covered at
 * pump/start level by the two parking tests below.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: VertexDatabase
    private lateinit var server: MockWebServer
    private lateinit var workDir: File
    private lateinit var storage: StorageManager
    private lateinit var configFlow: MutableStateFlow<EngineConfig>
    private lateinit var conditionsFlow: MutableStateFlow<EngineConditions>
    private lateinit var engine: DownloadEngine

    private val payload = ByteArray(100) { it.toByte() }

    /** Routes every TCP connect to 127.0.0.1 on the requested port. */
    private class LoopbackSocketFactory : SocketFactory() {
        private fun loopbackSocket() = object : Socket() {
            override fun connect(endpoint: SocketAddress, timeout: Int) {
                val port = (endpoint as InetSocketAddress).port
                super.connect(InetSocketAddress("127.0.0.1", port), timeout)
            }
        }

        override fun createSocket(): Socket = loopbackSocket()
        override fun createSocket(host: String, port: Int): Socket =
            loopbackSocket().also { it.connect(InetSocketAddress(host, port)) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            loopbackSocket().also { it.connect(InetSocketAddress(host, port)) }

        override fun createSocket(host: InetAddress, port: Int): Socket =
            loopbackSocket().also { it.connect(InetSocketAddress(host, port)) }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            loopbackSocket().also { it.connect(InetSocketAddress(address, port)) }
    }

    private fun rangeDispatcher(firstRequestCode: Int = 206) = object : Dispatcher() {
        private val count = AtomicInteger(0)
        override fun dispatch(request: RecordedRequest): MockResponse {
            val range = request.getHeader("Range")
            val n = count.incrementAndGet()
            if (range == null) {
                return MockResponse().setResponseCode(200)
                    .setHeader("Content-Length", "100")
                    .setBody(Buffer().write(payload))
            }
            if (n == 1 && firstRequestCode == 200) {
                return MockResponse().setResponseCode(200)
                    .setHeader("Content-Length", "100")
                    .setBody(Buffer().write(payload))
            }
            val match = Regex("bytes=(\\d+)-(\\d*)").find(range)
            val start = match?.groupValues?.get(1)?.toLong() ?: 0L
            val end = match?.groupValues?.get(2)
                ?.takeIf { it.isNotEmpty() }?.toLong() ?: 99L
            val slice = payload.sliceArray(start.toInt()..minOf(end, 99L).toInt())
            return MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes $start-${start + slice.size - 1}/100")
                .setHeader("Content-Length", slice.size.toString())
                .setBody(Buffer().write(slice))
        }
    }

    private fun entity(url: String, requiresUnmetered: Boolean = false, maxRetries: Int = 3) = DownloadEntity(
        url = url,
        finalFileName = "file.bin",
        displayName = "file.bin",
        mimeType = "application/octet-stream",
        category = "OTHER",
        status = "QUEUED",
        priority = "NORMAL",
        saveLocationUri = null,
        finalFileUri = null,
        totalBytes = 100,
        downloadedBytes = 0,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = null,
        lastError = null,
        retryCount = 0,
        maxRetries = maxRetries,
        connectionCount = 1,
        speedLimitBytesPerSec = 0,
        headersJson = null,
        userAgent = null,
        referrer = null,
        networkPolicy = "ANY",
        requiresCharging = false,
        requiresUnmeteredNetwork = requiresUnmetered,
        checksumAlgorithm = null,
        expectedChecksum = null,
        actualChecksum = null,
        supportsResume = true,
        serverSupportsRange = true,
        eTag = null,
        lastModified = null,
        autoResumeEnabled = true,
        isHidden = false,
        isDeleted = false,
        queueOrder = 5,
        errorLog = null,
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, VertexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().also {
            it.dispatcher = rangeDispatcher()
            it.start()
        }
        workDir = tmp.newFolder("work")
        storage = mockk<StorageManager>().apply {
            every { tempDirFor(any()) } answers {
                File(workDir, "parts-${firstArg<Long>()}").apply { mkdirs() }
            }
            every { freeBytesAtTree(any()) } returns Long.MAX_VALUE
            every { resolveTarget(any(), any(), any(), any()) } answers {
                DownloadTarget.AppPrivate(workDir, firstArg<String>())
            }
            every { prepareTarget(any(), any()) } answers {
                val target = firstArg<DownloadTarget.AppPrivate>()
                DownloadTarget.Prepared(
                    target = target,
                    uri = "file://${target.file.absolutePath}",
                    displayName = target.fileName,
                )
            }
            every { openOutput(any()) } answers {
                val uri = firstArg<DownloadTarget.Prepared>().uri
                FileOutputStream(File(Uri.parse(uri).path!!), false)
            }
        }
        configFlow = MutableStateFlow(
            EngineConfig(
                minFreeStorageBytes = 0,
                connectTimeoutSeconds = 5,
                readTimeoutSeconds = 5,
                autoExtractArchives = false,
                // Parked rows must stay parked in these tests: with
                // autoResume on, nextEligible re-admits a WAITING row whose
                // gate still fails, and the engine relaunches it in a tight
                // loop (see the regression test below).
                autoResume = false,
            ),
        )
        conditionsFlow = MutableStateFlow(
            EngineConditions(
                networkType = NetworkType.WIFI,
                networkMetered = false,
                networkRoaming = false,
                networkValidated = true,
                isCharging = true,
                batteryPercent = 100,
            ),
        )
        val client = OkHttpClient.Builder()
            .socketFactory(LoopbackSocketFactory())
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
        val dispatchers = object : com.vertex.dm.core.common.dispatchers.DispatchersProvider {
            override val io: CoroutineDispatcher = Dispatchers.IO
            override val default: CoroutineDispatcher = Dispatchers.Default
            override val main: CoroutineDispatcher = Dispatchers.Unconfined
        }
        engine = DownloadEngine(
            downloadDao = db.downloadDao(),
            chunkDao = db.downloadChunkDao(),
            historyDao = db.downloadHistoryDao(),
            torrentMetadataDao = db.torrentMetadataDao(),
            linkProber = LinkProber(client, urlCheck = { true }),
            mediaDownloader = mockk<MediaManifestDownloader>(relaxed = true),
            cookieStore = mockk<CookieStore>(relaxed = true),
            archiveExtractor = mockk(relaxed = true),
            torrentEngine = mockk<TorrentEngine>(relaxed = true),
            torrentSessionManager = TorrentSessionManager(),
            // The engine's init collects networkMonitor.status forever and
            // re-collects in a while loop when the flow completes. A relaxed
            // mockk Flow completes immediately, so the collector spins with
            // no suspension point — 500k+ mockk invocations and a dead 512 MB
            // test worker (observed 2026-12-03 via a heap histogram). The
            // stub below honors the interface contract: production's
            // callbackFlow never completes, so neither may the fake.
            networkMonitor = mockk<NetworkMonitor>().apply {
                every { status } returns MutableStateFlow(
                    NetworkStatus(
                        type = NetworkType.WIFI,
                        isMetered = false,
                        isRoaming = false,
                        isInternetValidated = true,
                    ),
                )
            },
            storageManager = storage,
            configSource = object : EngineConfigSource {
                override val config = configFlow
            },
            conditionsSource = object : EngineConditionsSource {
                override val conditions = conditionsFlow
            },
            client = client,
            dispatchers = dispatchers,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    private fun url() = "http://8.8.8.8:${server.port}/file.bin"

    private suspend fun waitForStatus(id: Long, status: String, timeoutMs: Long = 15_000) {
        withTimeout(timeoutMs) {
            while (db.downloadDao().getById(id)?.status != status) delay(100)
        }
    }

    @Test fun `storage gate parks download when no free bytes`() = runBlocking {
        every { storage.freeBytesAtTree(any()) } returns 0L
        val id = db.downloadDao().insert(entity(url()))
        engine.enqueue(id)
        waitForStatus(id, "WAITING_FOR_STORAGE")
        assertThat(File(workDir, "file.bin").exists()).isFalse()
    }

    /**
     * FIXED (DownloadEngine.kt conditionsNowAllow, storage gate): with
     * autoResume on, a storage-parked download must NOT be re-admitted by
     * nextEligible — the gate now refuses it, so pump parks it once and
     * the cycle stops. The 400 ms window proves the absence of the loop:
     * exactly 2 storage probes happen (the initial launch gate, then one
     * re-admission check that the gate refuses), instead of the 5+ the
     * tight loop produced before the fix. The other tests in this class
     * run with autoResume=false so a regression cannot poison the suite.
     */
    @Test fun `autoResume on storage parked download does not relaunch in a tight loop`() = runBlocking {
        every { storage.freeBytesAtTree(any()) } returns 0L
        configFlow.value = configFlow.value.copy(autoResume = true)
        val id = db.downloadDao().insert(entity(url()))
        engine.enqueue(id)
        waitForStatus(id, "WAITING_FOR_STORAGE")
        delay(400)
        verify(exactly = 2) { storage.freeBytesAtTree(any()) }
        // Stop the loop so the test worker can exit: offline conditions
        // make conditionsNowAllow refuse the row.
        conditionsFlow.value = conditionsFlow.value.copy(
            networkType = NetworkType.NONE,
            networkValidated = false,
        )
        delay(300)
    }

    @Test fun `network gate parks download on metered link when unmetered required`() = runBlocking {
        conditionsFlow.value = conditionsFlow.value.copy(networkMetered = true)
        val id = db.downloadDao().insert(entity(url(), requiresUnmetered = true))
        engine.enqueue(id)
        waitForStatus(id, "WAITING_FOR_WIFI")
    }

    @Test fun `end to end direct download completes byte exact`() = runBlocking {
        val id = db.downloadDao().insert(entity(url()))
        engine.enqueue(id)
        waitForStatus(id, "COMPLETED")
        val file = File(workDir, "file.bin")
        assertThat(file.exists()).isTrue()
        assertThat(file.readBytes()).isEqualTo(payload)
        assertThat(db.downloadDao().getById(id)?.downloadedBytes).isEqualTo(100L)
        assertThat(db.downloadHistoryDao().getByDownloadId(id)).isNotNull()
        assertThat(db.downloadChunkDao().getByDownloadId(id)).isEmpty()
    }

    @Test fun `resume after kill continues from the part file`() = runBlocking {
        val id = db.downloadDao().insert(entity(url()))
        val tempDir = File(workDir, "parts-$id").apply { mkdirs() }
        val part = File(tempDir, "d${id}_c0.part")
        part.writeBytes(payload.sliceArray(0 until 50))
        db.downloadChunkDao().insertAll(
            listOf(
                DownloadChunkEntity(
                    downloadId = id,
                    chunkIndex = 0,
                    startByte = 0,
                    endByte = 99,
                    downloadedBytes = 50,
                    status = "PENDING",
                    tempFilePath = part.absolutePath,
                    eTag = null,
                    lastUpdated = System.currentTimeMillis(),
                ),
            ),
        )
        engine.enqueue(id)
        waitForStatus(id, "COMPLETED")
        assertThat(File(workDir, "file.bin").readBytes()).isEqualTo(payload)
        val ranges = (0 until server.requestCount).mapNotNull {
            server.takeRequest(1, TimeUnit.SECONDS)?.getHeader("Range")
        }
        assertThat(ranges).contains("bytes=50-99")
    }

    @Test fun `source changed restarts from zero and completes`() = runBlocking {
        // A 200 to a range starting at zero is a normal full download, so
        // the source-change path needs a resume: seed 50 of 100 bytes, then
        // have the server answer the resume range with a full 200 body.
        server.dispatcher = rangeDispatcher(firstRequestCode = 200)
        val id = db.downloadDao().insert(entity(url()))
        val tempDir = File(workDir, "parts-$id").apply { mkdirs() }
        val part = File(tempDir, "d${id}_c0.part")
        part.writeBytes(payload.sliceArray(0 until 50))
        db.downloadChunkDao().insertAll(
            listOf(
                DownloadChunkEntity(
                    downloadId = id,
                    chunkIndex = 0,
                    startByte = 0,
                    endByte = 99,
                    downloadedBytes = 50,
                    status = "PENDING",
                    tempFilePath = part.absolutePath,
                    eTag = null,
                    lastUpdated = System.currentTimeMillis(),
                ),
            ),
        )
        engine.enqueue(id)
        waitForStatus(id, "COMPLETED", timeoutMs = 20_000)
        assertThat(File(workDir, "file.bin").readBytes()).isEqualTo(payload)
        // 200 to the resume range, then probe, then the fresh full-range fetch.
        assertThat(server.requestCount).isAtLeast(3)
    }

    @Test fun `cancel deletes part files and marks canceled`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                Thread.sleep(5_000)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-99/100")
                    .setHeader("Content-Length", "100")
                    .setBody(Buffer().write(payload))
            }
        }
        val id = db.downloadDao().insert(entity(url()))
        engine.enqueue(id)
        waitForStatus(id, "DOWNLOADING", timeoutMs = 10_000)
        engine.cancel(id)
        waitForStatus(id, "CANCELED")
        assertThat(File(workDir, "parts-$id").exists()).isFalse()
        assertThat(db.downloadChunkDao().getByDownloadId(id)).isEmpty()
    }

    @Test fun `mid-download network gate violation parks to WAITING_FOR_WIFI`() = runBlocking {
        // RT-15: the engine ticker re-checks gates mid-download. Its 30 s
        // cadence is measured from a zero epoch against System.nanoTime(),
        // so the first 500 ms tick always runs the check on a machine up
        // longer than 30 s — flipping the conditions while the chunk is
        // still in flight parks the download instead of letting it finish.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                Thread.sleep(3_000)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-99/100")
                    .setHeader("Content-Length", "100")
                    .setBody(Buffer().write(payload))
            }
        }
        val id = db.downloadDao().insert(entity(url(), requiresUnmetered = true))
        engine.enqueue(id)
        waitForStatus(id, "DOWNLOADING", timeoutMs = 10_000)
        conditionsFlow.value = conditionsFlow.value.copy(networkMetered = true)
        waitForStatus(id, "WAITING_FOR_WIFI", timeoutMs = 15_000)
        assertThat(File(workDir, "file.bin").exists()).isFalse()
    }

    @Test fun `mid-download network loss parks in WAITING_FOR_NETWORK`() = runBlocking {
        // AUD-598: the server drops the socket mid-body. The chunk read
        // throws IOException, ErrorMapper turns it into NetworkLost, and
        // runDownload parks the row as WAITING_FOR_NETWORK instead of
        // failing it. maxRetries=0 skips the retry backoff so the test
        // asserts the mapping, not the retry loop.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-99/100")
                    .setHeader("Content-Length", "100")
                    .setBody(Buffer().write(payload))
                    .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            }
        }
        val id = db.downloadDao().insert(entity(url(), maxRetries = 0))
        engine.enqueue(id)
        waitForStatus(id, "WAITING_FOR_NETWORK", timeoutMs = 15_000)
        assertThat(File(workDir, "file.bin").exists()).isFalse()
    }
}
