package com.vertex.dm.feature.browser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * BrowserViewModel: error state set by the WebViewClient callbacks and
 * cleared by Retry/Dismiss. The client itself is an anonymous object
 * inside the screen's AndroidView factory, so its onReceivedHttpError /
 * onReceivedSslError entry points cannot be invoked from a test — the
 * state transitions they drive are covered here instead.
 */
class BrowserViewModelTest {

    @Test fun `onPageError stores the message`() {
        val vm = BrowserViewModel()
        vm.onPageError("HTTP error 404")
        assertThat(vm.uiState.value.lastError).isEqualTo("HTTP error 404")
    }

    @Test fun `clearError clears the message`() {
        val vm = BrowserViewModel()
        vm.onPageError("HTTP error 404")
        vm.clearError()
        assertThat(vm.uiState.value.lastError).isNull()
    }

    @Test fun `onNavigated clears the error and records nav flags`() {
        val vm = BrowserViewModel()
        vm.onPageError("boom")
        vm.onNavigated(canGoBack = true, canGoForward = false)
        assertThat(vm.uiState.value.lastError).isNull()
        assertThat(vm.uiState.value.canGoBack).isTrue()
        assertThat(vm.uiState.value.canGoForward).isFalse()
    }

    @Test fun `onProgress records progress`() {
        val vm = BrowserViewModel()
        vm.onProgress(42)
        assertThat(vm.uiState.value.progress).isEqualTo(42)
    }
}
