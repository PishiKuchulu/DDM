package com.vertex.dm.feature.adddownload

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.R as CommonR
import com.vertex.dm.core.data.domain.usecase.AddDownloadUseCase
import com.vertex.dm.core.data.domain.usecase.AddTorrentFoundationUseCase
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.storage.SafHelper
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * AUD-540/554: the destination summary opens the system folder picker,
 * reset-to-default restores the default save location, and the category
 * chips live in a horizontally scrollable row.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AddDownloadScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(defaultSaveLocationUri: String? = "content://default/tree"): AddDownloadViewModel {
        val settings = mockk<SettingsRepository>().apply {
            coEvery { current() } returns UserPreferences(
                defaultSaveLocationUri = defaultSaveLocationUri,
            )
        }
        return AddDownloadViewModel(
            addDownload = mockk(relaxed = true),
            importLinks = mockk(relaxed = true),
            addTorrent = mockk(relaxed = true),
            downloadRepository = mockk(relaxed = true),
            control = mockk(relaxed = true),
            linkProber = mockk(relaxed = true),
            settings = settings,
            safHelper = mockk(relaxed = true),
        )
    }

    private fun setContent(vm: AddDownloadViewModel) {
        composeRule.setContent {
            AddDownloadScreen(initialUrl = null, onDone = {}, onBack = {}, viewModel = vm)
        }
    }

    @Test fun `destination summary opens the folder picker`() {
        val vm = viewModel()
        setContent(vm)
        // The destination card sits below the fold in the Robolectric
        // window: scroll it into view or the click lands outside the
        // window and is dropped.
        composeRule.onNodeWithText(context.getString(R.string.add_choose_folder))
            .performScrollTo()
            .performClick()
        val next = Shadows.shadowOf(composeRule.activity).nextStartedActivityForResult
        assertThat(next).isNotNull()
        assertThat(next.intent.action).isEqualTo(Intent.ACTION_OPEN_DOCUMENT_TREE)
    }

    @Test fun `reset to default restores the default save location`() {
        val vm = viewModel(defaultSaveLocationUri = "content://default/tree")
        vm.onSaveLocationChange("content://custom/tree")
        setContent(vm)
        // The "Use default" button lives inside the destination Surface,
        // which is itself clickable (opens the picker): in the merged
        // tree the click would hit the Surface, not the button. Scroll
        // into view, then click the button node via the unmerged tree.
        composeRule.onNodeWithText(
            context.getString(R.string.add_location_reset),
            useUnmergedTree = true,
        )
            .performScrollTo()
            .onParent()
            .performClick()
        assertThat(vm.uiState.value.saveLocationTreeUri).isEqualTo("content://default/tree")
    }

    @Test fun `category chips scroll horizontally`() {
        val vm = viewModel()
        setContent(vm)
        // The chips live in Advanced, collapsed by default: expand it
        // first (scrolling the toggle into view — it is below the fold).
        composeRule.onNodeWithText(context.getString(R.string.add_show))
            .performScrollTo()
            .performClick()
        // The chips are a LazyRow in a 320 dp window: only the first
        // few are composed, so scroll the row to the last entry (OTHER)
        // before looking the chip up.
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(6)
        composeRule.onNodeWithText(context.getString(CommonR.string.category_other))
            .performScrollTo()
            .assertExists()
    }
}
