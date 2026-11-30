package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.engine.GameModeId
import com.example.ui.theme.LudoThemeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ludoSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ludo_for_m_settings"
)

data class AppSettings(
    val soundEffectsEnabled: Boolean = true,
    val soundEffectsVolume: Float = 1f,
    val vibrationEnabled: Boolean = true,
    val themeId: LudoThemeId = LudoThemeId.DEFAULT,
    val hasSeenTutorial: Boolean = false,
    val seenModeGuides: Set<String> = emptySet(),
    val activeOnlineRoomCode: String = "",
    // Graphics settings (default = highest settings)
    val graphicsQuality: GraphicsQuality = GraphicsQuality.ULTRA,
    val frameRate: FrameRateOption = FrameRateOption.HZ_120,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val boardDepthEnabled: Boolean = true,
    val tokenGlowEnabled: Boolean = true,
    val particleEffectsEnabled: Boolean = true,
    val dice3DEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = false,
    val showFpsCounter: Boolean = false,
    val lastPlayedGame: GameId? = null,
    val isLoaded: Boolean = false
) {
    val hasSeenPowerUpGuide: Boolean
        get() = GameModeId.MAGIC.name in seenModeGuides

    fun hasSeenModeGuide(mode: GameModeId): Boolean = mode.name in seenModeGuides

    fun toGraphicsConfig(): GraphicsConfig = GraphicsConfig(
        boardDepthEnabled = if (batterySaverEnabled) false else boardDepthEnabled,
        tokenGlowEnabled = if (batterySaverEnabled) false else tokenGlowEnabled,
        particleEffectsEnabled = if (batterySaverEnabled) true else particleEffectsEnabled,
        dice3DEnabled = if (batterySaverEnabled) true else dice3DEnabled,
        animatedBackgroundEnabled = if (batterySaverEnabled) false else animatedBackgroundEnabled,
        animationSpeed = animationSpeed,
        showFpsCounter = showFpsCounter
    )

    fun toGraphicsSettingsState(): GraphicsSettingsState = GraphicsSettingsState(
        graphicsQuality = graphicsQuality,
        frameRate = frameRate,
        animationSpeed = animationSpeed,
        boardDepthEnabled = boardDepthEnabled,
        tokenGlowEnabled = tokenGlowEnabled,
        particleEffectsEnabled = particleEffectsEnabled,
        dice3DEnabled = dice3DEnabled,
        animatedBackgroundEnabled = animatedBackgroundEnabled,
        batterySaverEnabled = batterySaverEnabled,
        showFpsCounter = showFpsCounter
    )

    fun effectiveFrameRate(
        supportedOptions: List<FrameRateOption>,
        maxSupportedHz: Int
    ): FrameRateOption {
        if (batterySaverEnabled) return FrameRateOption.HZ_60
        return FrameRateOption.coerceToSupported(frameRate, supportedOptions, maxSupportedHz)
    }
}

class SettingsRepository(
    private val context: Context,
    private val defaultMaxRefreshRateHz: Int = 120,
    private val defaultSupportedFixedHz: Set<Int> = emptySet()
) {

    private object Keys {
        val SOUND_EFFECTS = booleanPreferencesKey("sound_effects_enabled")
        val SOUND_EFFECTS_VOLUME = floatPreferencesKey("sound_effects_volume")
        val VIBRATION = booleanPreferencesKey("vibration_enabled")
        val THEME_ID = stringPreferencesKey("app_theme_id")
        val SEEN_POWER_UP_GUIDE = booleanPreferencesKey("seen_power_up_guide")
        val SEEN_TUTORIAL = booleanPreferencesKey("seen_tutorial")
        val SEEN_MODE_GUIDES = stringSetPreferencesKey("seen_mode_guides")
        val ACTIVE_ONLINE_ROOM = stringPreferencesKey("active_online_room_code")
        val LAST_PLAYED_GAME = stringPreferencesKey("last_played_game")

        // New Graphics settings keys
        val GRAPHICS_QUALITY = stringPreferencesKey("graphics_quality")
        val FRAME_RATE = stringPreferencesKey("graphics_frame_rate")
        val ANIMATION_SPEED = stringPreferencesKey("animation_speed")
        val LEGACY_ANIMATION_MODE = stringPreferencesKey("animation_mode")
        val BOARD_DEPTH = booleanPreferencesKey("graphics_board_depth")
        val TOKEN_GLOW = booleanPreferencesKey("graphics_token_glow")
        val PARTICLE_EFFECTS = booleanPreferencesKey("graphics_particle_effects")
        val DICE_3D = booleanPreferencesKey("graphics_dice_3d")
        val ANIMATED_BACKGROUND = booleanPreferencesKey("graphics_animated_background")
        val BATTERY_SAVER = booleanPreferencesKey("graphics_battery_saver")
        val SHOW_FPS_COUNTER = booleanPreferencesKey("graphics_show_fps_counter")

        // Battery saver restore snapshot keys
        val BACKUP_QUALITY = stringPreferencesKey("graphics_backup_quality")
        val BACKUP_FRAME_RATE = stringPreferencesKey("graphics_backup_frame_rate")
        val BACKUP_BOARD_DEPTH = booleanPreferencesKey("graphics_backup_board_depth")
        val BACKUP_TOKEN_GLOW = booleanPreferencesKey("graphics_backup_token_glow")
        val BACKUP_PARTICLE_EFFECTS = booleanPreferencesKey("graphics_backup_particle_effects")
        val BACKUP_DICE_3D = booleanPreferencesKey("graphics_backup_dice_3d")
        val BACKUP_ANIMATED_BACKGROUND = booleanPreferencesKey("graphics_backup_animated_background")
    }

    private val defaultFrameRate: FrameRateOption
        get() = FrameRateOption.highestSupported(defaultMaxRefreshRateHz, defaultSupportedFixedHz)

    val settingsFlow: Flow<AppSettings> = context.ludoSettingsDataStore.data.map { prefs ->
        val legacyPowerUp = prefs[Keys.SEEN_POWER_UP_GUIDE] ?: false
        val seenSet = buildSet {
            for (raw in prefs[Keys.SEEN_MODE_GUIDES].orEmpty()) {
                add(GameModeId.fromLegacyName(raw).first.name)
            }
            if (legacyPowerUp) add(GameModeId.MAGIC.name)
        }
        val storedFrameRate = FrameRateOption.fromStorageKey(prefs[Keys.FRAME_RATE])
            ?: defaultFrameRate
        val batterySaver = prefs[Keys.BATTERY_SAVER] ?: false
        val speed = AnimationSpeed.fromStorageOrLegacy(
            rawSpeed = prefs[Keys.ANIMATION_SPEED],
            legacyAnimationMode = prefs[Keys.LEGACY_ANIMATION_MODE]
        )

        AppSettings(
            soundEffectsEnabled = prefs[Keys.SOUND_EFFECTS] ?: true,
            soundEffectsVolume = (prefs[Keys.SOUND_EFFECTS_VOLUME] ?: 1f).coerceIn(0f, 1f),
            vibrationEnabled = prefs[Keys.VIBRATION] ?: true,
            themeId = LudoThemeId.fromStorageKey(prefs[Keys.THEME_ID]),
            hasSeenTutorial = prefs[Keys.SEEN_TUTORIAL] ?: false,
            seenModeGuides = seenSet,
            activeOnlineRoomCode = prefs[Keys.ACTIVE_ONLINE_ROOM].orEmpty(),
            graphicsQuality = GraphicsQuality.fromStorageKey(prefs[Keys.GRAPHICS_QUALITY]),
            frameRate = if (batterySaver) FrameRateOption.HZ_60 else storedFrameRate,
            animationSpeed = speed,
            boardDepthEnabled = if (batterySaver) false else (prefs[Keys.BOARD_DEPTH] ?: true),
            tokenGlowEnabled = if (batterySaver) false else (prefs[Keys.TOKEN_GLOW] ?: true),
            particleEffectsEnabled = if (batterySaver) true else (prefs[Keys.PARTICLE_EFFECTS] ?: true),
            dice3DEnabled = if (batterySaver) true else (prefs[Keys.DICE_3D] ?: true),
            animatedBackgroundEnabled = if (batterySaver) false else (prefs[Keys.ANIMATED_BACKGROUND] ?: true),
            batterySaverEnabled = batterySaver,
            showFpsCounter = prefs[Keys.SHOW_FPS_COUNTER] ?: false,
            lastPlayedGame = GameId.fromStorageKey(prefs[Keys.LAST_PLAYED_GAME]),
            isLoaded = true
        )
    }

    suspend fun readInitialThemeId(): LudoThemeId {
        return runCatching {
            val prefs = context.ludoSettingsDataStore.data.first()
            LudoThemeId.fromStorageKey(prefs[Keys.THEME_ID])
        }.getOrDefault(LudoThemeId.DEFAULT)
    }

    suspend fun readInitialFrameRate(): FrameRateOption {
        return runCatching {
            val prefs = context.ludoSettingsDataStore.data.first()
            if (prefs[Keys.BATTERY_SAVER] == true) {
                FrameRateOption.HZ_60
            } else {
                FrameRateOption.fromStorageKey(prefs[Keys.FRAME_RATE]) ?: defaultFrameRate
            }
        }.getOrDefault(defaultFrameRate)
    }

    suspend fun setThemeId(themeId: LudoThemeId) {
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.THEME_ID] = themeId.name
        }
    }

    suspend fun setSoundEffectsEnabled(enabled: Boolean) {
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.SOUND_EFFECTS] = enabled
            if (enabled && (prefs[Keys.SOUND_EFFECTS_VOLUME] ?: 1f) <= MIN_RESTORE_THRESHOLD) {
                prefs[Keys.SOUND_EFFECTS_VOLUME] = RESTORED_VOLUME_DEFAULT
            }
        }
    }

    suspend fun setSoundEffectsVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.SOUND_EFFECTS_VOLUME] = clamped
            prefs[Keys.SOUND_EFFECTS] = clamped > 0f
        }
    }

    suspend fun setVibrationEnabled(enabled: Boolean) {
        context.ludoSettingsDataStore.edit { it[Keys.VIBRATION] = enabled }
    }

    suspend fun setGraphicsQuality(
        preset: GraphicsQuality,
        maxSupportedHz: Int = defaultMaxRefreshRateHz,
        supportedFixedHz: Set<Int> = defaultSupportedFixedHz
    ) {
        val values = GraphicsPresetResolver.valuesForPreset(preset, maxSupportedHz, supportedFixedHz)
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.BATTERY_SAVER] = false
            clearBatterySaverBackup(prefs)
            prefs[Keys.GRAPHICS_QUALITY] = values.graphicsQuality.name
            prefs[Keys.FRAME_RATE] = values.frameRate.name
            prefs[Keys.BOARD_DEPTH] = values.boardDepthEnabled
            prefs[Keys.TOKEN_GLOW] = values.tokenGlowEnabled
            prefs[Keys.PARTICLE_EFFECTS] = values.particleEffectsEnabled
            prefs[Keys.DICE_3D] = values.dice3DEnabled
            prefs[Keys.ANIMATED_BACKGROUND] = values.animatedBackgroundEnabled
        }
    }

    suspend fun setFrameRate(option: FrameRateOption) {
        context.ludoSettingsDataStore.edit { prefs ->
            if (prefs[Keys.BATTERY_SAVER] == true) {
                // Turning off battery saver when user explicitly overrides frame rate
                restoreBatterySaverIfPresent(prefs)
                prefs[Keys.BATTERY_SAVER] = false
            }
            prefs[Keys.FRAME_RATE] = option.name
        }
    }

    suspend fun setAnimationSpeed(speed: AnimationSpeed) {
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.ANIMATION_SPEED] = speed.name
            prefs.remove(Keys.LEGACY_ANIMATION_MODE)
        }
    }

    suspend fun setBoardDepthEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.BOARD_DEPTH, enabled)
    suspend fun setTokenGlowEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.TOKEN_GLOW, enabled)
    suspend fun setParticleEffectsEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.PARTICLE_EFFECTS, enabled)
    suspend fun setDice3DEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.DICE_3D, enabled)
    suspend fun setAnimatedBackgroundEnabled(enabled: Boolean) = updateSingleEffectToggle(Keys.ANIMATED_BACKGROUND, enabled)

    private suspend fun updateSingleEffectToggle(
        key: Preferences.Key<Boolean>,
        enabled: Boolean
    ) {
        context.ludoSettingsDataStore.edit { prefs ->
            if (prefs[Keys.BATTERY_SAVER] == true) {
                // Persist current Balanced values into active slots before disabling Battery Saver,
                // then apply the user's explicit toggle and mark CUSTOM.
                prefs[Keys.BATTERY_SAVER] = false
                clearBatterySaverBackup(prefs)
                prefs[Keys.BOARD_DEPTH] = false
                prefs[Keys.TOKEN_GLOW] = false
                prefs[Keys.PARTICLE_EFFECTS] = true
                prefs[Keys.DICE_3D] = true
                prefs[Keys.ANIMATED_BACKGROUND] = false
            }
            prefs[key] = enabled
            prefs[Keys.GRAPHICS_QUALITY] = GraphicsQuality.CUSTOM.name
        }
    }

    suspend fun setBatterySaverEnabled(enabled: Boolean) {
        context.ludoSettingsDataStore.edit { prefs ->
            val wasEnabled = prefs[Keys.BATTERY_SAVER] ?: false
            if (enabled == wasEnabled) return@edit

            if (enabled) {
                // Save user's pre-battery-saver settings so turning it OFF restores them exactly.
                prefs[Keys.BACKUP_QUALITY] = prefs[Keys.GRAPHICS_QUALITY] ?: GraphicsQuality.ULTRA.name
                prefs[Keys.BACKUP_FRAME_RATE] = prefs[Keys.FRAME_RATE] ?: defaultFrameRate.name
                prefs[Keys.BACKUP_BOARD_DEPTH] = prefs[Keys.BOARD_DEPTH] ?: true
                prefs[Keys.BACKUP_TOKEN_GLOW] = prefs[Keys.TOKEN_GLOW] ?: true
                prefs[Keys.BACKUP_PARTICLE_EFFECTS] = prefs[Keys.PARTICLE_EFFECTS] ?: true
                prefs[Keys.BACKUP_DICE_3D] = prefs[Keys.DICE_3D] ?: true
                prefs[Keys.BACKUP_ANIMATED_BACKGROUND] = prefs[Keys.ANIMATED_BACKGROUND] ?: true

                prefs[Keys.BATTERY_SAVER] = true
                prefs[Keys.GRAPHICS_QUALITY] = GraphicsQuality.BALANCED.name
                prefs[Keys.FRAME_RATE] = FrameRateOption.HZ_60.name
                prefs[Keys.BOARD_DEPTH] = false
                prefs[Keys.TOKEN_GLOW] = false
                prefs[Keys.PARTICLE_EFFECTS] = true
                prefs[Keys.DICE_3D] = true
                prefs[Keys.ANIMATED_BACKGROUND] = false
            } else {
                prefs[Keys.BATTERY_SAVER] = false
                restoreBatterySaverIfPresent(prefs)
            }
        }
    }

    suspend fun setShowFpsCounter(enabled: Boolean) {
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.SHOW_FPS_COUNTER] = enabled
        }
    }

    private fun restoreBatterySaverIfPresent(prefs: MutablePreferences) {
        prefs[Keys.BACKUP_QUALITY]?.let { prefs[Keys.GRAPHICS_QUALITY] = it }
        prefs[Keys.BACKUP_FRAME_RATE]?.let { prefs[Keys.FRAME_RATE] = it }
        prefs[Keys.BACKUP_BOARD_DEPTH]?.let { prefs[Keys.BOARD_DEPTH] = it }
        prefs[Keys.BACKUP_TOKEN_GLOW]?.let { prefs[Keys.TOKEN_GLOW] = it }
        prefs[Keys.BACKUP_PARTICLE_EFFECTS]?.let { prefs[Keys.PARTICLE_EFFECTS] = it }
        prefs[Keys.BACKUP_DICE_3D]?.let { prefs[Keys.DICE_3D] = it }
        prefs[Keys.BACKUP_ANIMATED_BACKGROUND]?.let { prefs[Keys.ANIMATED_BACKGROUND] = it }
        clearBatterySaverBackup(prefs)
    }

    private fun clearBatterySaverBackup(prefs: MutablePreferences) {
        prefs.remove(Keys.BACKUP_QUALITY)
        prefs.remove(Keys.BACKUP_FRAME_RATE)
        prefs.remove(Keys.BACKUP_BOARD_DEPTH)
        prefs.remove(Keys.BACKUP_TOKEN_GLOW)
        prefs.remove(Keys.BACKUP_PARTICLE_EFFECTS)
        prefs.remove(Keys.BACKUP_DICE_3D)
        prefs.remove(Keys.BACKUP_ANIMATED_BACKGROUND)
    }

    companion object {
        private const val MIN_RESTORE_THRESHOLD = 0.01f
        private const val RESTORED_VOLUME_DEFAULT = 0.7f
    }

    suspend fun markTutorialSeen() {
        context.ludoSettingsDataStore.edit { it[Keys.SEEN_TUTORIAL] = true }
    }

    suspend fun markModeGuideSeen(mode: GameModeId) {
        context.ludoSettingsDataStore.edit { prefs ->
            val current = prefs[Keys.SEEN_MODE_GUIDES].orEmpty()
                .map { GameModeId.fromLegacyName(it).first.name }
                .toSet()
            prefs[Keys.SEEN_MODE_GUIDES] = current + mode.name
            if (mode == GameModeId.MAGIC) {
                prefs[Keys.SEEN_POWER_UP_GUIDE] = true
            }
        }
    }

    suspend fun markPowerUpGuideSeen() {
        markModeGuideSeen(GameModeId.MAGIC)
    }

    suspend fun setActiveOnlineRoomCode(roomCode: String) {
        val clean = roomCode.trim().uppercase().take(6)
        context.ludoSettingsDataStore.edit { prefs ->
            if (clean.isBlank()) {
                prefs.remove(Keys.ACTIVE_ONLINE_ROOM)
            } else {
                prefs[Keys.ACTIVE_ONLINE_ROOM] = clean
            }
        }
    }

    suspend fun setLastPlayedGame(game: GameId) {
        context.ludoSettingsDataStore.edit { prefs ->
            prefs[Keys.LAST_PLAYED_GAME] = game.name
        }
    }
}
