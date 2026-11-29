package com.example.ui.graphics

import android.app.Activity
import android.os.Build
import android.view.Display
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Immutable
import com.example.data.FrameRateOption
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class DisplayCapabilities(
    val maxRefreshRateHz: Int = 60,
    val supportedFixedHz: Set<Int> = setOf(60),
    val supportedOptions: List<FrameRateOption> = listOf(FrameRateOption.AUTO, FrameRateOption.HZ_60)
) {
    val defaultFrameRate: FrameRateOption
        get() = FrameRateOption.highestSupported(maxRefreshRateHz, supportedFixedHz)
}

/**
 * Inspects the device display's supported refresh rates at the active resolution
 * and applies 60 / 90 / 120Hz (or AUTO) cleanly to the Activity window without crashing on 60Hz devices.
 */
object DisplayRefreshRateHelper {

    private const val HZ_MATCH_TOLERANCE = 3.5f

    fun readCapabilities(activity: Activity): DisplayCapabilities {
        return runCatching {
            val display = resolveDisplay(activity) ?: return DisplayCapabilities()
            val modes = sameResolutionModes(display)
            if (modes.isEmpty()) return DisplayCapabilities()

            val rates = modes.map { it.refreshRate }
            val maxHz = (rates.maxOrNull() ?: 60f).roundToInt().coerceAtLeast(60)

            val supportedFixed = linkedSetOf<Int>()
            if (modes.any { abs(it.refreshRate - 60f) <= HZ_MATCH_TOLERANCE } || maxHz >= 58) {
                supportedFixed += 60
            }
            if (modes.any { abs(it.refreshRate - 90f) <= HZ_MATCH_TOLERANCE }) {
                supportedFixed += 90
            }
            if (modes.any { abs(it.refreshRate - 120f) <= HZ_MATCH_TOLERANCE }) {
                supportedFixed += 120
            }
            if (supportedFixed.isEmpty()) {
                supportedFixed += 60
            }

            val options = buildList {
                add(FrameRateOption.AUTO)
                if (60 in supportedFixed) add(FrameRateOption.HZ_60)
                if (90 in supportedFixed) add(FrameRateOption.HZ_90)
                if (120 in supportedFixed) add(FrameRateOption.HZ_120)
            }

            DisplayCapabilities(
                maxRefreshRateHz = maxHz,
                supportedFixedHz = supportedFixed,
                supportedOptions = options
            )
        }.getOrDefault(DisplayCapabilities())
    }

    fun applyFrameRate(activity: Activity, option: FrameRateOption) {
        runCatching {
            val window = activity.window ?: return
            val lp = window.attributes ?: return

            if (option == FrameRateOption.AUTO) {
                if (lp.preferredDisplayModeId != 0 || lp.preferredRefreshRate != 0f) {
                    lp.preferredDisplayModeId = 0
                    lp.preferredRefreshRate = 0f
                    window.attributes = lp
                }
                return
            }

            val targetHz = option.targetHz?.toFloat() ?: 60f
            val display = resolveDisplay(activity)
            val modes = if (display != null) sameResolutionModes(display) else emptyList()

            val bestMode = pickBestModeForTarget(modes, targetHz)
            if (bestMode != null) {
                if (lp.preferredDisplayModeId != bestMode.modeId ||
                    abs(lp.preferredRefreshRate - bestMode.refreshRate) > 0.1f
                ) {
                    lp.preferredDisplayModeId = bestMode.modeId
                    lp.preferredRefreshRate = bestMode.refreshRate
                    window.attributes = lp
                }
            } else {
                lp.preferredDisplayModeId = 0
                lp.preferredRefreshRate = targetHz
                window.attributes = lp
            }
        }
    }

    /**
     * Optional Android 11+ (API 30+) Surface.setFrameRate helper for any Surface-backed view.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun applySurfaceFrameRate(surface: Surface?, option: FrameRateOption) {
        if (surface == null || !surface.isValid) return
        runCatching {
            val rate = option.targetHz?.toFloat() ?: 0f
            val compatibility = if (rate == 0f) {
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
            } else {
                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(
                    rate,
                    compatibility,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS
                )
            } else {
                surface.setFrameRate(rate, compatibility)
            }
        }
    }

    internal fun pickBestModeForTarget(
        modes: List<Display.Mode>,
        targetHz: Float
    ): Display.Mode? {
        if (modes.isEmpty()) return null
        val closeMatch = modes
            .filter { abs(it.refreshRate - targetHz) <= HZ_MATCH_TOLERANCE }
            .minByOrNull { abs(it.refreshRate - targetHz) }
        if (closeMatch != null) return closeMatch
        // Fallback: highest refresh rate not exceeding target, or closest available mode
        return modes
            .filter { it.refreshRate <= targetHz + HZ_MATCH_TOLERANCE }
            .maxByOrNull { it.refreshRate }
            ?: modes.minByOrNull { abs(it.refreshRate - targetHz) }
    }

    @Suppress("DEPRECATION")
    private fun resolveDisplay(activity: Activity): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display ?: activity.windowManager?.defaultDisplay
        } else {
            activity.windowManager?.defaultDisplay
        }
    }

    private fun sameResolutionModes(display: Display): List<Display.Mode> {
        val current = display.mode
        val allModes = display.supportedModes?.toList().orEmpty()
        val matching = allModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        return matching.ifEmpty { allModes }
    }
}
