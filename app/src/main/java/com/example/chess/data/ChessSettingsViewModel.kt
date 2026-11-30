package com.example.chess.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AnimationSpeed
import com.example.data.FrameRateOption
import com.example.data.GraphicsQuality
import com.example.ui.graphics.DisplayCapabilities
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChessSettingsViewModel(
    private val repository: ChessSettingsRepository,
    val displayCapabilities: DisplayCapabilities = DisplayCapabilities()
) : ViewModel() {

    val settings: StateFlow<ChessSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ChessSettings(frameRate = displayCapabilities.defaultFrameRate)
    )

    fun setBoardTheme(theme: ChessBoardThemeId) {
        viewModelScope.launch { repository.setBoardTheme(theme) }
    }

    fun setPieceSet(pieceSet: ChessPieceSet) {
        viewModelScope.launch { repository.setPieceSet(pieceSet) }
    }

    fun setShowCoordinates(show: Boolean) {
        viewModelScope.launch { repository.setShowCoordinates(show) }
    }

    fun setAutoFlipPassAndPlay(autoFlip: Boolean) {
        viewModelScope.launch { repository.setAutoFlipPassAndPlay(autoFlip) }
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

    fun setAnimatedBackgroundEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAnimatedBackgroundEnabled(enabled) }
    }

    fun setBatterySaverEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setBatterySaverEnabled(enabled) }
    }

    fun setShowFpsCounter(enabled: Boolean) {
        viewModelScope.launch { repository.setShowFpsCounter(enabled) }
    }

    class Factory(
        private val repository: ChessSettingsRepository,
        private val displayCapabilities: DisplayCapabilities = DisplayCapabilities()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChessSettingsViewModel(repository, displayCapabilities) as T
        }
    }
}
