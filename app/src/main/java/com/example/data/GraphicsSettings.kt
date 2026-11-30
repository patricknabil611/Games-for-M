package com.example.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class GraphicsQuality(val label: String, val description: String) {
    LOW("Low", "Basic visuals, best for older phones."),
    BALANCED("Balanced", "Key effects on, easy on battery."),
    HIGH("High", "Full effects at a smooth frame rate."),
    ULTRA("Ultra", "Everything on, including animated background."),
    CUSTOM("Custom", "Custom settings.");

    companion object {
        val selectablePresets: List<GraphicsQuality> = listOf(LOW, BALANCED, HIGH, ULTRA)

        fun fromStorageKey(raw: String?): GraphicsQuality =
            entries.firstOrNull { it.name == raw } ?: ULTRA
    }
}

enum class FrameRateOption(val targetHz: Int?, val label: String) {
    AUTO(null, "Auto"),
    HZ_60(60, "60"),
    HZ_90(90, "90"),
    HZ_120(120, "120");

    companion object {
        fun fromStorageKey(raw: String?): FrameRateOption? =
            entries.firstOrNull { it.name == raw }

        /**
         * Picks the highest fixed refresh rate supported by the display (up to 120Hz).
         */
        fun highestSupported(maxSupportedHz: Int, supportedFixedHz: Set<Int> = emptySet()): FrameRateOption {
            val has120 = 120 in supportedFixedHz || (supportedFixedHz.isEmpty() && maxSupportedHz >= 115)
            val has90 = 90 in supportedFixedHz || (supportedFixedHz.isEmpty() && maxSupportedHz >= 85)
            return when {
                has120 -> HZ_120
                has90 -> HZ_90
                else -> HZ_60
            }
        }

        /**
         * Clamps a requested fixed option to what the current display actually supports.
         */
        fun coerceToSupported(
            option: FrameRateOption,
            supportedOptions: List<FrameRateOption>,
            maxSupportedHz: Int
        ): FrameRateOption {
            if (option in supportedOptions) return option
            if (option == AUTO) return AUTO
            val fixedSupported = supportedOptions.mapNotNull { it.targetHz }.toSet()
            return highestSupported(maxSupportedHz, fixedSupported)
        }
    }
}

enum class AnimationSpeed(val durationMultiplier: Float, val label: String) {
    SLOW(1.4f, "Slow"),
    NORMAL(1.0f, "Normal"),
    FAST(0.6f, "Fast");

    fun scaleMs(baseMs: Long, minMs: Long = 16L): Long =
        (baseMs * durationMultiplier).roundToLong().coerceAtLeast(minMs)

    fun scaleInt(baseMs: Int, minMs: Int = 16): Int =
        (baseMs * durationMultiplier).roundToInt().coerceAtLeast(minMs)

    companion object {
        val orderedOptions: List<AnimationSpeed> = listOf(SLOW, NORMAL, FAST)

        /**
         * Parses stored AnimationSpeed and migrates any legacy `animationMode` values cleanly.
         */
        fun fromStorageOrLegacy(rawSpeed: String?, legacyAnimationMode: String? = null): AnimationSpeed {
            entries.firstOrNull { it.name.equals(rawSpeed, ignoreCase = true) }?.let { return it }
            return when (legacyAnimationMode?.trim()?.uppercase()) {
                "SLOW", "CINEMATIC" -> SLOW
                "FAST", "QUICK", "REDUCED", "MINIMAL", "OFF", "NONE" -> FAST
                "NORMAL", "STANDARD", "FULL", "DEFAULT" -> NORMAL
                else -> NORMAL
            }
        }
    }
}

/**
 * Snapshot of the user's graphics settings before Battery Saver was enabled,
 * persisted so turning Battery Saver OFF restores the exact previous state even across restarts.
 */
@Immutable
data class GraphicsBackupSnapshot(
    val graphicsQuality: GraphicsQuality = GraphicsQuality.ULTRA,
    val frameRate: FrameRateOption = FrameRateOption.HZ_120,
    val boardDepthEnabled: Boolean = true,
    val tokenGlowEnabled: Boolean = true,
    val particleEffectsEnabled: Boolean = true,
    val dice3DEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true
)

/**
 * Runtime graphics flags consumed by game board, dice, particles, and overlays via [LocalGraphicsConfig].
 */
@Immutable
data class GraphicsConfig(
    val boardDepthEnabled: Boolean = true,
    val tokenGlowEnabled: Boolean = true,
    val particleEffectsEnabled: Boolean = true,
    val dice3DEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val showFpsCounter: Boolean = false
) {
    val speedMultiplier: Float get() = animationSpeed.durationMultiplier

    fun scaleMs(baseMs: Long, minMs: Long = 16L): Long = animationSpeed.scaleMs(baseMs, minMs)
    fun scaleInt(baseMs: Int, minMs: Int = 16): Int = animationSpeed.scaleInt(baseMs, minMs)
}

/**
 * Shared UI state model consumed by [com.example.ui.settings.GraphicsSettingsSection]
 * so both Ludo Settings and Chess Settings share one consistent layout without duplicating UI code.
 */
@Immutable
data class GraphicsSettingsState(
    val graphicsQuality: GraphicsQuality = GraphicsQuality.ULTRA,
    val frameRate: FrameRateOption = FrameRateOption.HZ_120,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val boardDepthEnabled: Boolean = true,
    val tokenGlowEnabled: Boolean = true,
    val particleEffectsEnabled: Boolean = true,
    val dice3DEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = false,
    val showFpsCounter: Boolean = false
) {
    fun effectiveFrameRate(
        supportedOptions: List<FrameRateOption>,
        maxSupportedHz: Int
    ): FrameRateOption {
        if (batterySaverEnabled) return FrameRateOption.HZ_60
        return FrameRateOption.coerceToSupported(frameRate, supportedOptions, maxSupportedHz)
    }
}

val LocalGraphicsConfig = staticCompositionLocalOf { GraphicsConfig() }

/**
 * Pure preset & state transition logic for Graphics settings (unit-tested independently).
 */
object GraphicsPresetResolver {

    data class PresetValues(
        val graphicsQuality: GraphicsQuality,
        val frameRate: FrameRateOption,
        val boardDepthEnabled: Boolean,
        val tokenGlowEnabled: Boolean,
        val particleEffectsEnabled: Boolean,
        val dice3DEnabled: Boolean,
        val animatedBackgroundEnabled: Boolean
    )

    fun valuesForPreset(
        preset: GraphicsQuality,
        maxSupportedHz: Int,
        supportedFixedHz: Set<Int> = emptySet()
    ): PresetValues {
        val highestRate = FrameRateOption.highestSupported(maxSupportedHz, supportedFixedHz)
        return when (preset) {
            GraphicsQuality.LOW -> PresetValues(
                graphicsQuality = GraphicsQuality.LOW,
                frameRate = FrameRateOption.HZ_60,
                boardDepthEnabled = false,
                tokenGlowEnabled = false,
                particleEffectsEnabled = false,
                dice3DEnabled = false,
                animatedBackgroundEnabled = false
            )
            GraphicsQuality.BALANCED -> PresetValues(
                graphicsQuality = GraphicsQuality.BALANCED,
                frameRate = FrameRateOption.AUTO,
                boardDepthEnabled = false,
                tokenGlowEnabled = false,
                particleEffectsEnabled = true,
                dice3DEnabled = true,
                animatedBackgroundEnabled = false
            )
            GraphicsQuality.HIGH -> PresetValues(
                graphicsQuality = GraphicsQuality.HIGH,
                frameRate = highestRate,
                boardDepthEnabled = true,
                tokenGlowEnabled = true,
                particleEffectsEnabled = true,
                dice3DEnabled = true,
                animatedBackgroundEnabled = false
            )
            GraphicsQuality.ULTRA,
            GraphicsQuality.CUSTOM -> PresetValues(
                graphicsQuality = GraphicsQuality.ULTRA,
                frameRate = highestRate,
                boardDepthEnabled = true,
                tokenGlowEnabled = true,
                particleEffectsEnabled = true,
                dice3DEnabled = true,
                animatedBackgroundEnabled = true
            )
        }
    }
}
