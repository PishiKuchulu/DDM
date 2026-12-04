package com.vertex.dm.core.common.update

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * State-machine tests for [AppUpdateController] with a fake checker — no
 * network, no installer. The controller's scope runs on the test Main
 * dispatcher; [DdmUpdateChecker.fetchLatestNewerThan] still hops through
 * `Dispatchers.IO`, so state is awaited by polling with a short timeout.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateControllerTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeChecker(
        var result: UpdateCheckResult = UpdateCheckResult.NoUpdate,
        var failure: Exception? = null,
    ) : DdmUpdateChecker(
        httpGateway = UpdateHttpGateway { "[]" },
        abiProvider = DeviceAbiProvider { listOf("arm64-v8a") },
    ) {
        override suspend fun fetchLatestNewerThan(currentVersion: String): UpdateCheckResult {
            failure?.let { throw it }
            return result
        }
    }

    private fun controller(fake: FakeChecker): AppUpdateController {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return AppUpdateController(context, fake)
    }

    private fun awaitState(
        controller: AppUpdateController,
        timeoutMs: Long = 5_000,
        predicate: (AppUpdateController.State) -> Boolean,
    ): AppUpdateController.State {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = controller.state.value
            if (predicate(state)) return state
            Thread.sleep(25)
        }
        return controller.state.value
    }

    @Test
    fun `manual check surfaces Available with the release info`() {
        val info = AppUpdateInfo("1.12.2", "v1.12.2", "DDM-1.12.2-arm64-v8a-release.apk", "https://github.com/x", 1)
        val c = controller(FakeChecker(result = UpdateCheckResult.Available(info)))
        c.check()
        val state = awaitState(c) { it is AppUpdateController.State.Available }
        assertThat(state).isInstanceOf(AppUpdateController.State.Available::class.java)
        assertThat((state as AppUpdateController.State.Available).info.version).isEqualTo("1.12.2")
    }

    @Test
    fun `manual check surfaces UpToDate when there is no newer release`() {
        val c = controller(FakeChecker(result = UpdateCheckResult.NoUpdate))
        c.check()
        assertThat(awaitState(c) { it is AppUpdateController.State.UpToDate })
            .isEqualTo(AppUpdateController.State.UpToDate)
    }

    @Test
    fun `manual check surfaces a clear failure when no split matches this device`() {
        val c = controller(
            FakeChecker(
                result = UpdateCheckResult.NoAssetForDevice("1.12.2", "v1.12.2", listOf("arm64-v8a")),
            ),
        )
        c.check()
        val state = awaitState(c) { it is AppUpdateController.State.Failed }
        assertThat((state as AppUpdateController.State.Failed).message).contains("1.12.2")
        assertThat(state.message).contains("arm64-v8a")
    }

    @Test
    fun `manual check surfaces a failure when GitHub is unreachable`() {
        val c = controller(FakeChecker(failure = java.io.IOException("unreachable")))
        c.check()
        val state = awaitState(c) { it is AppUpdateController.State.Failed }
        assertThat((state as AppUpdateController.State.Failed).message).contains("unreachable")
    }

    @Test
    fun `silent auto-check stays idle on failure and never surfaces`() {
        val c = controller(FakeChecker(failure = java.io.IOException("unreachable")))
        c.checkSilent()
        Thread.sleep(500)
        assertThat(c.state.value).isEqualTo(AppUpdateController.State.Idle)
    }

    @Test
    fun `silent auto-check surfaces Available when an update exists`() {
        val info = AppUpdateInfo("1.12.2", "v1.12.2", "DDM-1.12.2-arm64-v8a-release.apk", "https://github.com/x", 1)
        val c = controller(FakeChecker(result = UpdateCheckResult.Available(info)))
        c.checkSilent()
        assertThat(awaitState(c) { it is AppUpdateController.State.Available })
            .isInstanceOf(AppUpdateController.State.Available::class.java)
    }

    @Test
    fun `dismiss returns an Available state to Idle`() {
        val info = AppUpdateInfo("1.12.2", "v1.12.2", "DDM-1.12.2-arm64-v8a-release.apk", "https://github.com/x", 1)
        val c = controller(FakeChecker(result = UpdateCheckResult.Available(info)))
        c.check()
        awaitState(c) { it is AppUpdateController.State.Available }
        c.dismiss()
        assertThat(c.state.value).isEqualTo(AppUpdateController.State.Idle)
    }

    @Test
    fun `sweep deletes stale update APKs and part leftovers, keeps fresh ones`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val stale = File(dir, "ddm-update-1.12.1.apk").apply {
            writeText("old")
            setLastModified(System.currentTimeMillis() - 25 * 60 * 60 * 1000L)
        }
        val fresh = File(dir, "ddm-update-1.12.2.apk").apply { writeText("new") }
        val part = File(dir, "ddm-update-1.12.2.apk.part").apply { writeText("partial") }
        val unrelated = File(dir, "other.txt").apply { writeText("keep") }
        controller(FakeChecker()).sweepStaleUpdateFiles()
        assertThat(stale.exists()).isFalse()
        assertThat(part.exists()).isFalse()
        assertThat(fresh.exists()).isTrue()
        assertThat(unrelated.exists()).isTrue()
    }
}
