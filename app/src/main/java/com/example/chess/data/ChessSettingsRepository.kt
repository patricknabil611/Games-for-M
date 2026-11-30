package com.example.chess.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.AnimationSpeed
import com.example.data.FrameRateOption
import com.example.data.GraphicsPresetResolver
import com.example.data.GraphicsQuality
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.chessSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "games_for_m_chess_settings"
)

/**
 * Dedicated DataStore repository for all Chess settings:
 * - Chess-only options (board theme, piece set, coordinates, auto-flip)
 * - Independent Chess graphics, animation speed, effects, battery saver, FPS counter,
 *   sound effects (toggle + volume), and vibration — stored completely separately from Ludo.
 */
class ChessSettingsRepository(
    private val context: Context,
    private val defaultMaxRefreshRateHz: Int = 120,
    private val defaultSupportedFixedHz: Set<Int> = emptySet()
) {
    private object Keys {
        // Chess-only keys
        val BOARD_THEME = stringPreferencesKey("chess_board_theme")
        val PIECE_SET = stringPreferencesKey("chess_piece_set")
        val SHOW_COORDINATES = booleanPreferencesKey("chess_show_coordinates")
        val AUTO_FLIP_PASS_AND_PLAY = booleanPreferencesKey("chess_auto_flip_pass_and_play")

        // Chess independent audio & haptics keys
        val SOUND_EFFECTS = booleanPreferencesKey("chess_sound_effects_enabled")
        val SOUND_EFFECTS_VOLUME = floatPreferencesKey("chess_sound_effects_volume")
        val VIBRATION = booleanPreferencesKey("chess_vibration_enabled")

        // Chess independent graphics & animation keys
        val GRAPHICS_QUALITY = stringPreferencesKey("chess_graphics_quality")
        val FRAME_RATE = stringPreferencesKey("chess_graphics_frame_rate")
        val ANIMATION_SPEED = stringPreferencesKey("chess_animation_speed")
        val BOARD_DEPTH = booleanPreferencesKey("chess_graphics_board_depth")
        val TOKEN_GLOW = booleanPreferencesKey("chess_graphics_piece_glow")
        val PARTICLE_EFFECTS = booleanPreferencesKey("chess_graphics_particle_effects")
        val ANIMATED_BACKGROUND = booleanPreferencesKey("chess_graphics_animated_background")
        val BATTERY_SAVER = booleanPreferencesKey("chess_graphics_battery_saver")
        val SHOW_FPS_COUNTER = booleanPreferencesKey("chess_graphics_show_fps_counter")

        // Battery saver restore snapshot keys
        val BACKUP_QUALITY = stringPreferencesKey("chess_graphics_backup_quality")
        val BACKUP_FRAME_RATE = stringPreferencesKey("chess_graphics_backup_frame_rate")
        val BACKUP_BOARD_DEPTH = booleanPreferencesKey("chess_graphics_backup_board_depth")
        val BACKUP_TOKEN_GLOW = booleanPreferencesKey("chess_graphics_backup_piece_glow")
        val BACKUP_PARTICLE_EFFECTS = booleanPreferencesKey("chess_graphics_backup_particle_effects")
        val BACKUP_ANIMATED_BACKGROUND = booleanPreferencesKey("chess_graphics_backup_animated_background")
    }

    private val defaultFrameRate: FrameRateOption
        get() = FrameRateOption.highestSupported(defaultMaxRefreshRateHz, defaultSupportedFixedHz)

    val settingsFlow: Flow<ChessSettings> = context.chessSettingsDataStore.data.map { prefs ->
        val storedFrameRate = FrameRateOption.fromStorageKey(prefs[Keys.FRAME_RATE]) ?: defaultFrameRate
        val batterySaver = prefs[Keys.BATTERY_SAVER] ?: false
        val speed = AnimationSpeed.fromStorageOrLegacy(rawSpeed = prefs[Keys.ANIMATION_SPEED])

        ChessSettings(
            boardTheme = ChessBoardThemeId.fromStorageKey(prefs[Keys.BOARD_THEME]),
            pieceSet = ChessPieceSet.fromStorageKey(prefs[Keys.PIECE_SET]),
            showCoordinates = prefs[Keys.SHOW_COORDINATES] ?: true,
            autoFlipPassAndPlay = prefs[Keys.AUTO_FLIP_PASS_AND_PLAY] ?: true,
            graphicsQuality = GraphicsQuality.fromStorageKey(prefs[Keys.GRAPHICS_QUALITY]),
            frameRate = if (batterySaver) FrameRateOption.HZ_60 else storedFrameRate,
            animationSpeed = speed,
            boardDepthEnabled = if (batterySaver) false else (prefs[Keys.BOARD_DEPTH] ?: true),
            tokenGlowEnabled = if (batterySaver) false else (prefs[Keys.TOKEN_GLOW] ?: true),
            particleEffectsEnabled = if (batterySaver) true else (prefs[Keys.PARTICLE_EFFECTS] ?: true),
            animatedBackgroundEnabled = if (batterySaver) false else (prefs[Keys.ANIMATED_BACKGROUND] ?: true),
            batterySaverEnabled = batterySaver,
            showFpsCounter = prefs[Keys.SHOW_FPS_COUNTER] ?: false,
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
            soundEffectsVolume = (prefs[Keys.SOUND_EFFECTS_VOLUME] ?: 1f).coerceIn(0f, 1f),
            vibrationEnabled = prefs[Keys.VIBRATION] ?: true
        )
    }

    suspend fun setBoardTheme(theme: ChessBoardThemeId) {
        context.chessSettingsDataStore.edit { it[Keys.BOARD_THEME] = theme.name }
    }

    suspend fun setPieceSet(pieceSet: ChessPieceSet) {
        context.chessSettingsDataStore.edit { it[Keys.PIECE_SET] = pieceSet.name }
    }

    suspend fun setShowCoordinates(show: Boolean) {
        context.chessSettingsDataStore.edit { it[Keys.SHOW_COORDINATES] = show }
    }

    suspend fun setAutoFlipPassAndPlay(autoFlip: Boolean) {
        context.chessSettingsDataStore.edit { it[Keys.AUTO_FLIP_PASS_AND_PLAY] = autoFlip }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.chessSettingsDataStore.edit { prefs ->
            prefs[Keys.SOUND_EFFECTS] = enabled
            if (enabled && (prefs[Keys.SOUND_EFFECTS_VOLUME] ?: 1f) <= MIN_RESTORE_THRESHOLD) {
                prefs[Keys.SOUND_EFFECTS_VOLUME] = RESTORED_VOLUME_DEFAULT
            }
        }
    }

    suspend fun setSoundEffectsVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        context.chessSettingsDataStore.edit { prefs ->
            prefs[Keys.SOUND_EFFECTS_VOLUME] = clamped
            prefs[Keys.SOUND_EFFECTS] = clamped > 0f
        }
    }

    suspend fun setVibrationEnabled(enabled: Boolean) {
        context.chessSettingsDataStore.edit { it[Keys.VIBRATION] = enabled }
    }

    suspend fun setGraphicsQuality(
        preset: GraphicsQuality,
        maxSupportedHz: Int = defaultMaxRefreshRateHz,
        supportedFixedHz: Set<Int> = defaultSupportedFixedHz
    ) {
        val values = GraphicsPresetResolver.valuesForPreset(preset, maxSupportedHz, supportedFixedHz)
        context.chessSettingsDataStore.edit { prefs ->
            prefs[Keys.BATTERY_SAVER] = false
            clearBatterySaverBackup(prefs)
            prefs[Keys.GRAPHICS_QUALITY] = values.graphicsQuality.name
            prefs[Keys.FRAME_RATE] = values.frameRate.name
            prefs[Keys.BOARD_DEPTH] = values.boardDepthEnabled
            prefs[Keys.TOKEN_GLOW] = values.tokenGlowEnabled
            prefs[Keys.PARTICLE_EFFECTS] = values.particleEffectsEnabled
            prefs[Keys.ANIMATED_BACKGROUND] = values.animatedBackgroundEnabled
        }
    }

    suspend fun setFrameRate(option: FrameRateOption) {
        context.chessSettingsDataStore.edit { prefs ->
            if (prefs[Keys.BATTERY_SAVER] == true) {
                restoreBatterySaverIfPresent(prefs)
                prefs[Keys.BATTERY_SAVER] = false
            }
            prefs[Keys.FRAME_RATE] = option.name
        }
    }

    suspend fun setAnimationSpeed(speed: AnimationSpeed) {
        context.chessSettingsDataStore.edit { prefs ->
            prefs[Keys.ANIMATION_SPEED] = speed.name
        }
    }

    suspend fun setBoardDepthEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.BOARD_DEPTH, enabled)
    suspend fun setTokenGlowEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.TOKEN_GLOW, enabled)
    suspend fun setParticleEffectsEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.PARTICLE_EFFECTS, enabled)
    suspend fun setAnimatedBackgroundEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.ANIMATED_BACKGROUND, enabled)

    private suspend fun updateSingleEffectToggle(
        key: Preferences.Key<Boolean>,
        enabled: Boolean
    ) {
        context.chessSettingsDataStore.edit { prefs ->
            if (prefs[Keys.BATTERY_SAVER] == true) {
                prefs[Keys.BATTERY_SAVER] = false
                clearBatterySaverBackup(prefs)
                prefs[Keys.BOARD_DEPTH] = false
                prefs[Keys.TOKEN_GLOW] = false
                prefs[Keys.PARTICLE_EFFECTS] = true
                prefs[Keys.ANIMATED_BACKGROUND] = false
            }
            prefs[key] = enabled
            prefs[Keys.GRAPHICS_QUALITY] = GraphicsQuality.CUSTOM.name
        }
    }

    suspend fun setBatterySaverEnabled(enabled: Boolean) {
        context.chessSettingsDataStore.edit { prefs ->
            val wasEnabled = prefs[Keys.BATTERY_SAVER] ?: false
            if (enabled == wasEnabled) return@edit

            if (enabled) {
                prefs[Keys.BACKUP_QUALITY] = prefs[Keys.GRAPHICS_QUALITY] ?: GraphicsQuality.ULTRA.name
                prefs[Keys.BACKUP_FRAME_RATE] = prefs[Keys.FRAME_RATE] ?: defaultFrameRate.name
                prefs[Keys.BACKUP_BOARD_DEPTH] = prefs[Keys.BOARD_DEPTH] ?: true
                prefs[Keys.BACKUP_TOKEN_GLOW] = prefs[Keys.TOKEN_GLOW] ?: true
                prefs[Keys.BACKUP_PARTICLE_EFFECTS] = prefs[Keys.PARTICLE_EFFECTS] ?: true
                prefs[Keys.BACKUP_ANIMATED_BACKGROUND] = prefs[Keys.ANIMATED_BACKGROUND] ?: true

                prefs[Keys.BATTERY_SAVER] = true
                prefs[Keys.GRAPHICS_QUALITY] = GraphicsQuality.BALANCED.name
                prefs[Keys.FRAME_RATE] = FrameRateOption.HZ_60.name
                prefs[Keys.BOARD_DEPTH] = false
                prefs[Keys.TOKEN_GLOW] = false
                prefs[Keys.PARTICLE_EFFECTS] = true
                prefs[Keys.ANIMATED_BACKGROUND] = false
            } else {
                prefs[Keys.BATTERY_SAVER] = false
                restoreBatterySaverIfPresent(prefs)
            }
        }
    }

    suspend fun setShowFpsCounter(enabled: Boolean) {
        context.chessSettingsDataStore.edit { prefs ->
            prefs[Keys.SHOW_FPS_COUNTER] = enabled
        }
    }

    private fun restoreBatterySaverIfPresent(prefs: MutablePreferences) {
        prefs[Keys.BACKUP_QUALITY]?.let { prefs[Keys.GRAPHICS_QUALITY] = it }
        prefs[Keys.BACKUP_FRAME_RATE]?.let { prefs[Keys.FRAME_RATE] = it }
        prefs[Keys.BACKUP_BOARD_DEPTH]?.let { prefs[Keys.BOARD_DEPTH] = it }
        prefs[Keys.BACKUP_TOKEN_GLOW]?.let { prefs[Keys.TOKEN_GLOW] = it }
        prefs[Keys.BACKUP_PARTICLE_EFFECTS]?.let { prefs[Keys.PARTICLE_EFFECTS] = it }
        prefs[Keys.BACKUP_ANIMATED_BACKGROUND]?.let { prefs[Keys.ANIMATED_BACKGROUND] = it }
        clearBatterySaverBackup(prefs)
    }

    private fun clearBatterySaverBackup(prefs: MutablePreferences) {
        prefs.remove(Keys.BACKUP_QUALITY)
        prefs.remove(Keys.BACKUP_FRAME_RATE)
        prefs.remove(Keys.BACKUP_BOARD_DEPTH)
        prefs.remove(Keys.BACKUP_TOKEN_GLOW)
        prefs.remove(Keys.BACKUP_PARTICLE_EFFECTS)
        prefs.remove(Keys.BACKUP_ANIMATED_BACKGROUND)
    }

    companion object {
        private const val MIN_RESTORE_THRESHOLD = 0.01f
        private const val RESTORED_VOLUME_DEFAULT = 0.7f
    }
}
