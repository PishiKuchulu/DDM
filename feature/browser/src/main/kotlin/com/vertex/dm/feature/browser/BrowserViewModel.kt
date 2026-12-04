package com.vertex.dm.feature.browser

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

data class BrowserUiState(
    val progress: Int = 100,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val lastError: String? = null,
)

@HiltViewModel
class BrowserViewModel @Inject constructor() : ViewModel() {

    private val stateInternal = MutableStateFlow(BrowserUiState())
    val uiState: StateFlow<BrowserUiState> = stateInternal.asStateFlow()

    fun onProgress(progress: Int) {
        stateInternal.update { it.copy(progress = progress) }
    }

    fun onNavigated(canGoBack: Boolean, canGoForward: Boolean) {
        stateInternal.update {
            it.copy(canGoBack = canGoBack, canGoForward = canGoForward, lastError = null)
        }
    }

    fun onPageError(message: String?) {
        stateInternal.update { it.copy(lastError = message) }
    }

    fun clearError() {
        stateInternal.update { it.copy(lastError = null) }
    }
}
