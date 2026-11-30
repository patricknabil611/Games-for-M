package com.example.data

import com.example.chess.data.ChessSettings
import com.example.ui.game.DiceCube3DEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicsSettingsTest {

    @Test
    fun appSettings_defaultsToHighestGraphicsSettings() {
        val defaults = AppSettings()
        assertEquals(GraphicsQuality.ULTRA, defaults.graphicsQuality)
        assertEquals(FrameRateOption.HZ_120, defaults.frameRate)
        assertEquals(AnimationSpeed.NORMAL, defaults.animationSpeed)
        assertTrue(defaults.boardDepthEnabled)
        assertTrue(defaults.tokenGlowEnabled)
        assertTrue(defaults.particleEffectsEnabled)
        assertTrue(defaults.dice3DEnabled)
        assertTrue(defaults.animatedBackgroundEnabled)
        assertFalse(defaults.batterySaverEnabled)
        assertFalse(defaults.showFpsCounter)
    }

    @Test
    fun presetResolver_lowPresetDisablesAllEffectsAndCaps60Hz() {
        val low = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.LOW,
            maxSupportedHz = 120,
            supportedFixedHz = setOf(60, 90, 120)
        )
        assertEquals(GraphicsQuality.LOW, low.graphicsQuality)
        assertEquals(FrameRateOption.HZ_60, low.frameRate)
        assertFalse(low.boardDepthEnabled)
        assertFalse(low.tokenGlowEnabled)
        assertFalse(low.particleEffectsEnabled)
        assertFalse(low.dice3DEnabled)
        assertFalse(low.animatedBackgroundEnabled)
    }

    @Test
    fun presetResolver_balancedPresetUsesAutoAndOnly3DDiceAndParticles() {
        val balanced = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.BALANCED,
            maxSupportedHz = 120,
            supportedFixedHz = setOf(60, 90, 120)
        )
        assertEquals(GraphicsQuality.BALANCED, balanced.graphicsQuality)
        assertEquals(FrameRateOption.AUTO, balanced.frameRate)
        assertFalse(balanced.boardDepthEnabled)
        assertFalse(balanced.tokenGlowEnabled)
        assertTrue(balanced.particleEffectsEnabled)
        assertTrue(balanced.dice3DEnabled)
        assertFalse(balanced.animatedBackgroundEnabled)
    }

    @Test
    fun presetResolver_highPresetEnablesAllExceptAnimatedBackgroundAtMaxHz() {
        val high120 = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.HIGH,
            maxSupportedHz = 120,
            supportedFixedHz = setOf(60, 90, 120)
        )
        assertEquals(GraphicsQuality.HIGH, high120.graphicsQuality)
        assertEquals(FrameRateOption.HZ_120, high120.frameRate)
        assertTrue(high120.boardDepthEnabled)
        assertTrue(high120.tokenGlowEnabled)
        assertTrue(high120.particleEffectsEnabled)
        assertTrue(high120.dice3DEnabled)
        assertFalse(high120.animatedBackgroundEnabled)

        val high90 = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.HIGH,
            maxSupportedHz = 90,
            supportedFixedHz = setOf(60, 90)
        )
        assertEquals(FrameRateOption.HZ_90, high90.frameRate)

        val high60 = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.HIGH,
            maxSupportedHz = 60,
            supportedFixedHz = setOf(60)
        )
        assertEquals(FrameRateOption.HZ_60, high60.frameRate)
    }

    @Test
    fun presetResolver_ultraPresetEnablesAllEffectsAtMaxSupportedHz() {
        val ultra120 = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.ULTRA,
            maxSupportedHz = 120,
            supportedFixedHz = setOf(60, 90, 120)
        )
        assertEquals(GraphicsQuality.ULTRA, ultra120.graphicsQuality)
        assertEquals(FrameRateOption.HZ_120, ultra120.frameRate)
        assertTrue(ultra120.boardDepthEnabled)
        assertTrue(ultra120.tokenGlowEnabled)
        assertTrue(ultra120.particleEffectsEnabled)
        assertTrue(ultra120.dice3DEnabled)
        assertTrue(ultra120.animatedBackgroundEnabled)

        val ultra60 = GraphicsPresetResolver.valuesForPreset(
            preset = GraphicsQuality.ULTRA,
            maxSupportedHz = 60,
            supportedFixedHz = setOf(60)
        )
        assertEquals(FrameRateOption.HZ_60, ultra60.frameRate)
    }

    @Test
    fun frameRateOption_highestSupportedAndCoerceClampSafelyOn60And90HzScreens() {
        assertEquals(FrameRateOption.HZ_60, FrameRateOption.highestSupported(60, setOf(60)))
        assertEquals(FrameRateOption.HZ_90, FrameRateOption.highestSupported(90, setOf(60, 90)))
        assertEquals(FrameRateOption.HZ_120, FrameRateOption.highestSupported(120, setOf(60, 90, 120)))

        val opts60 = listOf(FrameRateOption.AUTO, FrameRateOption.HZ_60)
        assertEquals(
            FrameRateOption.HZ_60,
            FrameRateOption.coerceToSupported(FrameRateOption.HZ_120, opts60, 60)
        )
        assertEquals(
            FrameRateOption.AUTO,
            FrameRateOption.coerceToSupported(FrameRateOption.AUTO, opts60, 60)
        )

        val opts90 = listOf(FrameRateOption.AUTO, FrameRateOption.HZ_60, FrameRateOption.HZ_90)
        assertEquals(
            FrameRateOption.HZ_90,
            FrameRateOption.coerceToSupported(FrameRateOption.HZ_120, opts90, 90)
        )
    }

    @Test
    fun animationSpeed_multipliersAndLegacyMigrationWork() {
        assertEquals(1.4f, AnimationSpeed.SLOW.durationMultiplier, 0.0001f)
        assertEquals(1.0f, AnimationSpeed.NORMAL.durationMultiplier, 0.0001f)
        assertEquals(0.6f, AnimationSpeed.FAST.durationMultiplier, 0.0001f)

        assertEquals(1400L, AnimationSpeed.SLOW.scaleMs(1000L))
        assertEquals(1000L, AnimationSpeed.NORMAL.scaleMs(1000L))
        assertEquals(600L, AnimationSpeed.FAST.scaleMs(1000L))

        assertEquals(AnimationSpeed.FAST, AnimationSpeed.fromStorageOrLegacy(null, "REDUCED"))
        assertEquals(AnimationSpeed.FAST, AnimationSpeed.fromStorageOrLegacy(null, "OFF"))
        assertEquals(AnimationSpeed.SLOW, AnimationSpeed.fromStorageOrLegacy(null, "CINEMATIC"))
        assertEquals(AnimationSpeed.NORMAL, AnimationSpeed.fromStorageOrLegacy(null, "FULL"))
        assertEquals(AnimationSpeed.SLOW, AnimationSpeed.fromStorageOrLegacy("SLOW", "FAST"))
    }

    @Test
    fun batterySaver_forces60HzAndBalancedEffectsWithoutDroppingFpsOrSpeed() {
        val opts120 = listOf(
            FrameRateOption.AUTO,
            FrameRateOption.HZ_60,
            FrameRateOption.HZ_90,
            FrameRateOption.HZ_120
        )
        val settings = AppSettings(
            graphicsQuality = GraphicsQuality.ULTRA,
            frameRate = FrameRateOption.HZ_120,
            animationSpeed = AnimationSpeed.FAST,
            boardDepthEnabled = true,
            tokenGlowEnabled = true,
            particleEffectsEnabled = true,
            dice3DEnabled = true,
            animatedBackgroundEnabled = true,
            batterySaverEnabled = true,
            showFpsCounter = true
        )

        assertEquals(FrameRateOption.HZ_60, settings.effectiveFrameRate(opts120, 120))
        val cfg = settings.toGraphicsConfig()
        assertFalse(cfg.boardDepthEnabled)
        assertFalse(cfg.tokenGlowEnabled)
        assertTrue(cfg.particleEffectsEnabled)
        assertTrue(cfg.dice3DEnabled)
        assertFalse(cfg.animatedBackgroundEnabled)
        assertEquals(AnimationSpeed.FAST, cfg.animationSpeed)
        assertTrue(cfg.showFpsCounter)
    }

    @Test
    fun dice3DScaledRollDuration_scalesWithAnimationSpeed() {
        val slow = DiceCube3DEngine.scaledRollDurationMs(AnimationSpeed.SLOW.durationMultiplier)
        val normal = DiceCube3DEngine.scaledRollDurationMs(AnimationSpeed.NORMAL.durationMultiplier)
        val fast = DiceCube3DEngine.scaledRollDurationMs(AnimationSpeed.FAST.durationMultiplier)

        assertEquals(DiceCube3DEngine.ROLL_DURATION_MS, normal)
        assertTrue("SLOW ($slow) should exceed NORMAL ($normal)", slow > normal)
        assertTrue("FAST ($fast) should be shorter than NORMAL ($normal)", fast < normal)
    }

    @Test
    fun graphicsQuality_customDescriptionMatchesSpec() {
        assertEquals("Custom settings.", GraphicsQuality.CUSTOM.description)
        assertEquals(
            listOf(GraphicsQuality.LOW, GraphicsQuality.BALANCED, GraphicsQuality.HIGH, GraphicsQuality.ULTRA),
            GraphicsQuality.selectablePresets
        )
    }

    @Test
    fun chessSettings_defaultsMatchLudoAppSettingsDefaults() {
        val ludo = AppSettings()
        val chess = ChessSettings()

        assertEquals(ludo.graphicsQuality, chess.graphicsQuality)
        assertEquals(ludo.frameRate, chess.frameRate)
        assertEquals(ludo.animationSpeed, chess.animationSpeed)
        assertEquals(ludo.boardDepthEnabled, chess.boardDepthEnabled)
        assertEquals(ludo.tokenGlowEnabled, chess.tokenGlowEnabled)
        assertEquals(ludo.particleEffectsEnabled, chess.particleEffectsEnabled)
        assertEquals(ludo.animatedBackgroundEnabled, chess.animatedBackgroundEnabled)
        assertEquals(ludo.batterySaverEnabled, chess.batterySaverEnabled)
        assertEquals(ludo.showFpsCounter, chess.showFpsCounter)
        assertEquals(ludo.soundEffectsEnabled, chess.soundEffectsEnabled)
        assertEquals(ludo.soundEffectsVolume, chess.soundEffectsVolume, 0.0001f)
        assertEquals(ludo.vibrationEnabled, chess.vibrationEnabled)
    }

    @Test
    fun chessSettings_graphicsConfigAndBatterySaverOperateIndependently() {
        val opts120 = listOf(
            FrameRateOption.AUTO,
            FrameRateOption.HZ_60,
            FrameRateOption.HZ_90,
            FrameRateOption.HZ_120
        )
        val chess = ChessSettings(
            graphicsQuality = GraphicsQuality.ULTRA,
            frameRate = FrameRateOption.HZ_120,
            animationSpeed = AnimationSpeed.SLOW,
            boardDepthEnabled = true,
            tokenGlowEnabled = true,
            particleEffectsEnabled = true,
            animatedBackgroundEnabled = true,
            batterySaverEnabled = true,
            showFpsCounter = true
        )

        assertEquals(FrameRateOption.HZ_60, chess.effectiveFrameRate(opts120, 120))
        val cfg = chess.toGraphicsConfig()
        assertFalse(cfg.boardDepthEnabled)
        assertFalse(cfg.tokenGlowEnabled)
        assertTrue(cfg.particleEffectsEnabled)
        assertFalse(cfg.animatedBackgroundEnabled)
        assertEquals(AnimationSpeed.SLOW, cfg.animationSpeed)
        assertTrue(cfg.showFpsCounter)

        val uiState = chess.toGraphicsSettingsState()
        assertEquals(FrameRateOption.HZ_60, uiState.effectiveFrameRate(opts120, 120))
        assertEquals(AnimationSpeed.SLOW, uiState.animationSpeed)
    }
}
