package com.vertex.dm.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.ThemeModePref
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingState(
    val completed: Boolean = false,
    val themeMode: ThemeModePref = ThemeModePref.SYSTEM,
    val dynamicColor: Boolean = true,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<OnboardingState> = settings.preferences
        .map { prefs ->
            OnboardingState(
                completed = prefs.onboardingCompleted,
                themeMode = prefs.themeMode,
                dynamicColor = prefs.useDynamicColor,
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, OnboardingState())

    fun setTheme(mode: ThemeModePref) = viewModelScope.launch { settings.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) =
        viewModelScope.launch { settings.setDynamicColor(enabled) }

    fun finish() = viewModelScope.launch { settings.setOnboardingCompleted() }
}
