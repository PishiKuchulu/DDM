package com.vertex.dm.feature.browser

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.R as CommonR
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-543 (closest achievable) + AUD-511: a null initial URL composes
 * without crashing, and an error reported to the ViewModel shows the
 * banner whose Retry clears it.
 *
 * NOT covered, with reason: the WebViewClient is an anonymous object
 * created inside the screen's AndroidView factory — there is no reachable
 * instance to invoke onReceivedHttpError/onReceivedSslError on, and
 * Robolectric's ShadowWebView never calls the client. Driving a real 404
 * or SSL error needs a device/emulator with a live WebView. The
 * `handler.cancel()` + onPageError half of the SSL path is therefore
 * verified by code inspection only, and the error-state half by
 * BrowserViewModelTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `null initial url composes without crashing`() {
        // Pass the ViewModel explicitly: the screen's default
        // hiltViewModel() needs a Hilt activity, and this test runs under
        // plain ComponentActivity, so the default would throw
        // IllegalStateException instead of composing.
        composeRule.setContent {
            BrowserScreen(onCatchDownload = {}, initialUrl = null, viewModel = BrowserViewModel())
        }
        composeRule.onNodeWithText(context.getString(R.string.browser_title))
            .assertExists()
    }

    @Test fun `error banner shows the message and Retry clears it`() {
        val vm = BrowserViewModel()
        composeRule.setContent {
            BrowserScreen(onCatchDownload = {}, initialUrl = null, viewModel = vm)
        }
        vm.onPageError("HTTP error 404")
        composeRule.onNodeWithText("HTTP error 404").assertExists()
        composeRule.onNodeWithText(context.getString(CommonR.string.action_retry))
            .performClick()
        composeRule.onNodeWithText("HTTP error 404").assertDoesNotExist()
        assertThat(vm.uiState.value.lastError).isNull()
    }
}
