package com.example.ui.graphics

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import com.example.engine.TokenRef
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Reusable pre-allocated scratch buffers for [com.example.ui.game.LudoBoardCanvas] so the Canvas
 * draw loop performs zero Path, Paint, BlurMaskFilter, or particle-list allocations per frame.
 */
internal class BoardDrawScratch {
    val path1: Path = Path()
    val path2: Path = Path()

    private val shadowPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var lastShadowBlurInt: Int = -1

    private val glowStrokePaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private var lastGlowBlurInt: Int = -1

    private val glowFillPaint: Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private var lastGlowFillBlurInt: Int = -1

    /**
     * Capped ring buffer of recent view-space board positions (row, col) for the active moving token's light trail.
     */
    var moveTrailOwner: TokenRef? = null
    val moveTrailPoints: ArrayDeque<Offset> = ArrayDeque(MAX_MOVE_TRAIL_POINTS + 1)

    /**
     * Capped ring buffers for streaks behind captured tokens flying back to base.
     */
    val flyingTrails: MutableMap<TokenRef, ArrayDeque<Offset>> = HashMap(4)

    fun recordMoveTrail(owner: TokenRef, viewRow: Float, viewCol: Float) {
        if (moveTrailOwner != owner) {
            moveTrailOwner = owner
            moveTrailPoints.clear()
        }
        val pt = Offset(viewCol, viewRow)
        val last = moveTrailPoints.lastOrNull()
        if (last != null) {
            val dx = pt.x - last.x
            val dy = pt.y - last.y
            if (dx * dx + dy * dy < 0.0004f) return
        }
        if (moveTrailPoints.size >= MAX_MOVE_TRAIL_POINTS) {
            moveTrailPoints.removeFirst()
        }
        moveTrailPoints.addLast(pt)
    }

    fun clearMoveTrail() {
        if (moveTrailOwner != null || moveTrailPoints.isNotEmpty()) {
            moveTrailOwner = null
            moveTrailPoints.clear()
        }
    }

    fun recordFlyingTrail(ref: TokenRef, viewRow: Float, viewCol: Float) {
        val queue = flyingTrails.getOrPut(ref) { ArrayDeque(MAX_FLYING_TRAIL_POINTS + 1) }
        val pt = Offset(viewCol, viewRow)
        val last = queue.lastOrNull()
        if (last != null) {
            val dx = pt.x - last.x
            val dy = pt.y - last.y
            if (dx * dx + dy * dy < 0.0006f) return
        }
        if (queue.size >= MAX_FLYING_TRAIL_POINTS) {
            queue.removeFirst()
        }
        queue.addLast(pt)
    }

    fun clearFlyingTrails() {
        if (flyingTrails.isNotEmpty()) {
            flyingTrails.clear()
        }
    }

    fun prepareShadowPaint(color: Color, blurPx: Float): Paint {
        shadowPaint.color = color.toArgb()
        val blurInt = blurPx.roundToInt().coerceAtLeast(1)
        if (blurInt != lastShadowBlurInt) {
            lastShadowBlurInt = blurInt
            shadowPaint.maskFilter = BlurMaskFilter(blurInt.toFloat(), BlurMaskFilter.Blur.NORMAL)
        }
        return shadowPaint
    }

    fun prepareGlowStrokePaint(color: Color, strokeWidthPx: Float, blurPx: Float): Paint {
        glowStrokePaint.color = color.toArgb()
        glowStrokePaint.strokeWidth = strokeWidthPx
        val blurInt = blurPx.roundToInt().coerceAtLeast(1)
        if (blurInt != lastGlowBlurInt) {
            lastGlowBlurInt = blurInt
            glowStrokePaint.maskFilter = BlurMaskFilter(blurInt.toFloat(), BlurMaskFilter.Blur.NORMAL)
        }
        return glowStrokePaint
    }

    fun prepareGlowFillPaint(color: Color, blurPx: Float): Paint {
        glowFillPaint.color = color.toArgb()
        val blurInt = blurPx.roundToInt().coerceAtLeast(1)
        if (blurInt != lastGlowFillBlurInt) {
            lastGlowFillBlurInt = blurInt
            glowFillPaint.maskFilter = BlurMaskFilter(blurInt.toFloat(), BlurMaskFilter.Blur.NORMAL)
        }
        return glowFillPaint
    }

    data class SparkVector(
        val dirX: Float,
        val dirY: Float,
        val speedScale: Float,
        val tailLengthScale: Float,
        val dotScale: Float,
        val isSecondaryAccent: Boolean
    )

    companion object {
        const val MAX_MOVE_TRAIL_POINTS = 10
        const val MAX_FLYING_TRAIL_POINTS = 8
        const val CAPTURE_SPARK_COUNT = 20

        /**
         * Pre-computed radial spark directions & speed tiers (capped at 20 live sparks per burst).
         */
        val CAPTURE_SPARKS: List<SparkVector> = List(CAPTURE_SPARK_COUNT) { idx ->
            val baseAngle = (2.0 * PI * idx) / CAPTURE_SPARK_COUNT
            val jitter = ((idx * 37) % 11 - 5) * 0.022
            val angle = baseAngle + jitter
            val tier = idx % 3
            val speed = when (tier) {
                0 -> 1.18f
                1 -> 0.88f
                else -> 0.64f
            }
            SparkVector(
                dirX = cos(angle).toFloat(),
                dirY = sin(angle).toFloat(),
                speedScale = speed,
                tailLengthScale = if (tier == 0) 0.42f else 0.28f,
                dotScale = if (tier == 0) 1.25f else 0.90f,
                isSecondaryAccent = (idx % 4 == 2)
            )
        }
    }
}
