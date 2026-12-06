package com.vertex.dm.feature.settings

import android.content.Context
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.update.AppUpdateController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties

/**
 * AUD-527/536/549/552/553: invalid numeric input keeps its typed value,
 * shows the inline error and never commits; seed limits commit on Done
 * with blanks restoring committed values; the accent row is inert while
 * dynamic color is on; switch rows expose Role.Switch with a
 * state description; weekday chips use the weekday strings.
 *
 * AUD-554 (imePadding) has no semantics surface: it is covered only by
 * the smoke test that the screen composes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun viewModel(
        prefs: UserPreferences,
        settings: SettingsRepository,
    ): SettingsViewModel {
        val updateController = mockk<AppUpdateController>().apply {
            every { state } returns MutableStateFlow(AppUpdateController.State.Idle)
        }
        return SettingsViewModel(
            settings = settings,
            downloadsRepository = mockk(relaxed = true),
            fileRepository = mockk(relaxed = true),
            safHelper = mockk(relaxed = true),
            cookieStore = mockk(relaxed = true),
            pinCredentialStore = mockk(relaxed = true),
            cacheLocation = mockk(relaxed = true),
            partStore = mockk(relaxed = true),
            appContext = context,
            updateController = updateController,
        )
    }

    private fun settings(prefs: UserPreferences): SettingsRepository =
        mockk<SettingsRepository>().apply {
            every { preferences } returns MutableStateFlow(prefs)
            io.mockk.coEvery { current() } returns prefs
        }

    private fun setContent(vm: SettingsViewModel) {
        composeRule.setContent {
            SettingsScreen(onAbout = {}, viewModel = vm)
        }
    }

    private fun expandSection(titleRes: Int) {
        // The sections live in a vertically scrolling Column and the
        // Robolectric window is short: a section header below the fold is
        // composed but its click lands outside the window and is dropped.
        // Scroll it into view before clicking.
        composeRule.onNodeWithText(context.getString(titleRes))
            .performScrollTo()
            .performClick()
    }

    @Test fun `invalid speed keeps typed value shows error and never commits`() {
        val s = settings(UserPreferences())
        setContent(viewModel(UserPreferences(), s))
        expandSection(R.string.settings_downloads)
        val label = context.getString(R.string.settings_global_limit)
        composeRule.onNodeWithText(label).performTextInput("abc")
        composeRule.onNodeWithText(label).performImeAction()
        composeRule.onNodeWithText("abc").assertExists()
        composeRule.onNodeWithText(context.getString(R.string.settings_invalid_number))
            .assertExists()
        coVerify(exactly = 0) { s.setGlobalSpeedLimit(any()) }
    }

    @Test fun `seed limits commit on Done and blank restores committed`() {
        val prefs = UserPreferences(seedRatioLimit = 1.5f, seedTimeLimitMinutes = 60L)
        val s = settings(prefs)
        setContent(viewModel(prefs, s))
        expandSection(R.string.settings_torrent)
        val ratioLabel = context.getString(R.string.settings_seed_ratio_limit)
        val timeLabel = context.getString(R.string.settings_seed_time_limit)
        composeRule.onNodeWithText(ratioLabel).performTextClearance()
        // The field shows the committed "60": clear it first, or the
        // typed digits append to it (120 typed over 60 commits 12060).
        composeRule.onNodeWithText(timeLabel).performTextClearance()
        composeRule.onNodeWithText(timeLabel).performTextInput("120")
        composeRule.onNodeWithText(timeLabel).performImeAction()
        coVerify(timeout = 2_000) { s.setSeedRatioLimit(1.5f) }
        coVerify(timeout = 2_000) { s.setSeedTimeLimitMinutes(120L) }
    }

    @Test fun `accent row disabled under dynamic color with hint`() {
        val prefs = UserPreferences(useDynamicColor = true)
        setContent(viewModel(prefs, settings(prefs)))
        composeRule.onNodeWithText(context.getString(R.string.settings_accent_dynamic_hint))
            .assertExists()
        val blueDesc = "${context.getString(R.string.settings_accent)}: " +
            context.getString(R.string.settings_accent_blue)
        composeRule.onNodeWithContentDescription(blueDesc).assertIsNotEnabled()
    }

    @Test fun `switch rows expose Role Switch with state description`() {
        val prefs = UserPreferences(useDynamicColor = true)
        setContent(viewModel(prefs, settings(prefs)))
        val onText = context.getString(R.string.settings_switch_on)
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) and hasStateDescription(onText))
            .fetchSemanticsNodes().let { nodes ->
                assertThat(nodes).isNotEmpty()
            }
    }

    @Test fun `weekday chips use the weekday strings`() {
        val prefs = UserPreferences()
        setContent(viewModel(prefs, settings(prefs)))
        expandSection(R.string.settings_scheduler)
        composeRule.onNodeWithText(context.getString(R.string.settings_weekday_mon))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.settings_weekday_sun))
            .assertExists()
    }

    @Test fun `screen composes smoke test`() {
        val prefs = UserPreferences()
        setContent(viewModel(prefs, settings(prefs)))
        composeRule.onNodeWithText(context.getString(R.string.settings_title)).assertExists()
    }

    @Test fun `battery section shows custom cache folder row`() {
        val prefs = UserPreferences()
        setContent(viewModel(prefs, settings(prefs)))
        expandSection(R.string.settings_battery)
        composeRule.onNodeWithText(context.getString(R.string.settings_cache_folder))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.settings_cache_folder_none))
            .assertExists()
        composeRule.onNodeWithText(context.getString(R.string.settings_cache_folder_choose))
            .assertExists()
    }

    @Test fun `battery section shows picked cache folder name`() {
        val prefs = UserPreferences(
            cacheLocationCustomFolderUri =
                "content://com.android.externalstorage.documents/tree/primary%3AMyCache",
        )
        setContent(viewModel(prefs, settings(prefs)))
        expandSection(R.string.settings_battery)
        composeRule.onNodeWithText("MyCache").assertExists()
        composeRule.onNodeWithText(context.getString(R.string.settings_cache_folder_remove))
            .assertExists()
    }
}
