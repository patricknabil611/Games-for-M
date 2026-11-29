package com.example.ui.graphics

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LocalGraphicsConfig
import com.example.ui.theme.LocalLudoTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Subtle, low-contrast drifting ambient color blobs behind the game board.
 *
 * Performance:
 * - When disabled, returns immediately without starting any transition or drawing anything.
 * - Each blob's radial brush is baked once per theme/size; movement & gentle breathing run purely
 *   on GPU-accelerated [graphicsLayer] transforms so the board never recomposes.
 */
@Composable
fun AnimatedAmbientBackground(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return

    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val cycleA = graphics.scaleInt(18_000, minMs = 6_000)
    val cycleB = graphics.scaleInt(22_000, minMs = 8_000)

    val transition = rememberInfiniteTransition(label = "ambientBgDrift")
    val phaseA by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = cycleA, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambientPhaseA"
    )
    val phaseB by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = cycleB, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ambientPhaseB"
    )

    // Keep opacity ultra-subtle on light mode so the borderless board stays effortlessly readable.
    val blobAlpha = if (theme.isDarkSurface) 0.11f else 0.065f

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("animated_ambient_background")
    ) {
        AmbientSoftBlob(
            color = theme.blue.copy(alpha = blobAlpha),
            blobSize = 280.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .graphicsLayer {
                    translationX = -70f + cos(phaseA) * 52f
                    translationY = -40f + sin(phaseA) * 44f
                    val s = 1f + sin(phaseB) * 0.08f
                    scaleX = s
                    scaleY = s
                }
        )

        AmbientSoftBlob(
            color = theme.red.copy(alpha = blobAlpha * 0.92f),
            blobSize = 260.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer {
                    translationX = 65f + sin(phaseB) * 48f
                    translationY = 40f + cos(phaseA) * 40f
                    val s = 1f + cos(phaseA) * 0.07f
                    scaleX = s
                    scaleY = s
                }
        )

        AmbientSoftBlob(
            color = theme.yellow.copy(alpha = blobAlpha * 0.95f),
            blobSize = 270.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .graphicsLayer {
                    translationX = 50f - cos(phaseA) * 56f
                    translationY = 55f - sin(phaseB) * 46f
                    val s = 1f + sin(phaseA + 1.2f) * 0.08f
                    scaleX = s
                    scaleY = s
                }
        )

        AmbientSoftBlob(
            color = theme.green.copy(alpha = blobAlpha * 0.88f),
            blobSize = 250.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .graphicsLayer {
                    translationX = -55f + sin(phaseA + 0.7f) * 44f
                    translationY = 45f - cos(phaseB) * 38f
                    val s = 1f + cos(phaseB + 0.9f) * 0.07f
                    scaleX = s
                    scaleY = s
                }
        )
    }
}

@Composable
private fun AmbientSoftBlob(
    color: Color,
    blobSize: Dp,
    modifier: Modifier = Modifier
) {
    val brush = remember(color) {
        Brush.radialGradient(
            0.0f to color,
            0.55f to color.copy(alpha = color.alpha * 0.42f),
            1.0f to Color.Transparent
        )
    }
    Canvas(modifier = modifier.size(blobSize)) {
        drawCircle(
            brush = brush,
            radius = size.minDimension * 0.5f,
            center = Offset(size.width * 0.5f, size.height * 0.5f)
        )
    }
}

/**
 * Lightweight, non-touch-blocking FPS readout averaged over ~500ms windows using [withFrameNanos].
 * When [enabled] is false, returns immediately with zero background frame callbacks.
 */
@Composable
fun FpsCounterOverlay(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    if (!enabled) return

    val theme = LocalLudoTheme.current
    var displayedFps by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        var windowStartNanos = withFrameNanos { it }
        var frameCount = 0
        while (true) {
            val nowNanos = withFrameNanos { it }
            frameCount++
            val elapsedNanos = nowNanos - windowStartNanos
            if (elapsedNanos >= 500_000_000L) {
                val fps = ((frameCount * 1_000_000_000.0) / elapsedNanos.toDouble())
                    .roundToInt()
                    .coerceIn(1, 240)
                displayedFps = fps
                frameCount = 0
                windowStartNanos = nowNanos
            }
        }
    }

    val pillBg = if (theme.isDarkSurface) {
        Color.Black.copy(alpha = 0.58f)
    } else {
        theme.text.copy(alpha = 0.72f)
    }
    val pillText = if (theme.isDarkSurface) theme.green else Color.White

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(pillBg)
            .padding(horizontal = 7.dp, vertical = 3.dp)
            .testTag("fps_counter_overlay")
    ) {
        Text(
            text = if (displayedFps > 0) "$displayedFps FPS" else "-- FPS",
            fontFamily = theme.font,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = pillText
        )
    }
}
