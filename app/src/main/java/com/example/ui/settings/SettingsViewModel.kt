package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AnimationSpeed
import com.example.data.AppSettings
import com.example.data.FrameRateOption
import com.example.data.GameId
import com.example.data.GraphicsQuality
import com.example.data.SettingsRepository
import com.example.engine.GameModeId
import com.example.ui.graphics.DisplayCapabilities
import com.example.ui.theme.LudoThemeId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: SettingsRepository,
    initialThemeId: LudoThemeId = LudoThemeId.DEFAULT,
    val displayCapabilities: DisplayCapabilities = DisplayCapabilities()
) : ViewModel() {

    val settings: StateFlow<AppSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AppSettings(
            themeId = initialThemeId,
            frameRate = displayCapabilities.defaultFrameRate
        )
    )

    fun setTheme(themeId: LudoThemeId) {
        viewModelScope.launch { repository.setThemeId(themeId) }
    }

    fun setSoundEffects(enabled: Boolean) {
        viewModelScope.launch { repository.setSoundEffectsEnabled(enabled) }
    }

    fun setSoundEffectsVolume(volume: Float) {
        viewModelScope.launch { repository.setSoundEffectsVolume(volume) }
    }

    fun setVibration(enabled: Boolean) {
        viewModelScope.launch { repository.setVibrationEnabled(enabled) }
    }

    fun setGraphicsQuality(preset: GraphicsQuality) {
        viewModelScope.launch {
            repository.setGraphicsQuality(
                preset = preset,
                maxSupportedHz = displayCapabilities.maxRefreshRateHz,
                supportedFixedHz = displayCapabilities.supportedFixedHz
            )
        }
    }

    fun setFrameRate(option: FrameRateOption) {
        viewModelScope.launch { repository.setFrameRate(option) }
    }

    fun setAnimationSpeed(speed: AnimationSpeed) {
        viewModelScope.launch { repository.setAnimationSpeed(speed) }
    }

    fun setBoardDepthEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setBoardDepthEnabled(enabled) }
    }

    fun setTokenGlowEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setTokenGlowEnabled(enabled) }
    }

    fun setParticleEffectsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setParticleEffectsEnabled(enabled) }
    }

    fun setDice3DEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setDice3DEnabled(enabled) }
    }

    fun setAnimatedBackgroundEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAnimatedBackgroundEnabled(enabled) }
    }

    fun setBatterySaverEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setBatterySaverEnabled(enabled) }
    }

    fun setShowFpsCounter(enabled: Boolean) {
        viewModelScope.launch { repository.setShowFpsCounter(enabled) }
    }

    fun markTutorialSeen() {
        viewModelScope.launch { repository.markTutorialSeen() }
    }

    fun markModeGuideSeen(mode: GameModeId) {
        viewModelScope.launch { repository.markModeGuideSeen(mode) }
    }

    fun markPowerUpGuideSeen() {
        viewModelScope.launch { repository.markPowerUpGuideSeen() }
    }

    fun setActiveOnlineRoomCode(roomCode: String) {
        viewModelScope.launch { repository.setActiveOnlineRoomCode(roomCode) }
    }

    fun setLastPlayedGame(game: GameId) {
        viewModelScope.launch { repository.setLastPlayedGame(game) }
    }

    class Factory(
        private val repository: SettingsRepository,
        private val initialThemeId: LudoThemeId = LudoThemeId.DEFAULT,
        private val displayCapabilities: DisplayCapabilities = DisplayCapabilities()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository, initialThemeId, displayCapabilities) as T
        }
    }
}
