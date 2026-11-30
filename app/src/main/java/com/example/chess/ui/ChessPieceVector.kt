package com.example.chess.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.chess.data.ChessPieceSet
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessPiece
import com.example.chess.engine.PieceType

/**
 * Reusable scratch paths so drawing 32 pieces at 120Hz allocates zero Path objects inside draw loops.
 */
class ChessPieceDrawScratch {
    val bodyPath = Path()
    val detailPath = Path()
}

@Composable
fun ChessPieceIcon(
    piece: ChessPiece,
    pieceSet: ChessPieceSet,
    showGlow: Boolean = false,
    showShadow: Boolean = false,
    modifier: Modifier = Modifier
) {
    val scratch = androidx.compose.runtime.remember { ChessPieceDrawScratch() }
    Canvas(modifier = modifier) {
        drawChessPiece(
            piece = piece,
            pieceSet = pieceSet,
            topLeft = Offset.Zero,
            squareSize = size.minDimension,
            showGlow = showGlow,
            showShadow = showShadow,
            scratch = scratch
        )
    }
}

private data class PiecePalette(
    val fill: Color,
    val stroke: Color,
    val detail: Color,
    val glow: Color
)

private fun paletteFor(color: ChessColor, pieceSet: ChessPieceSet): PiecePalette = when (pieceSet) {
    ChessPieceSet.CLASSIC -> if (color == ChessColor.WHITE) {
        PiecePalette(
            fill = Color(0xFFFFFDF7),
            stroke = Color(0xFF1F2430),
            detail = Color(0xFFD8CCB8),
            glow = Color(0xFF4D9BFF)
        )
    } else {
        PiecePalette(
            fill = Color(0xFF202531),
            stroke = Color(0xFFF3F5FC),
            detail = Color(0xFF566078),
            glow = Color(0xFFFF3B6B)
        )
    }

    ChessPieceSet.MODERN_FLAT -> if (color == ChessColor.WHITE) {
        PiecePalette(
            fill = Color(0xFFFFFFFF),
            stroke = Color(0xFF1D2B45),
            detail = Color(0xFF4F8CFF),
            glow = Color(0xFF2F80FF)
        )
    } else {
        PiecePalette(
            fill = Color(0xFF18223A),
            stroke = Color(0xFFEAF1FF),
            detail = Color(0xFF7FA6FF),
            glow = Color(0xFF8B6CFF)
        )
    }

    ChessPieceSet.NEON -> if (color == ChessColor.WHITE) {
        PiecePalette(
            fill = Color(0xFFF0F9FF),
            stroke = Color(0xFF1D6BFF),
            detail = Color(0xFF38BDF8),
            glow = Color(0xFF38BDF8)
        )
    } else {
        PiecePalette(
            fill = Color(0xFF1C1338),
            stroke = Color(0xFFFF4D8D),
            detail = Color(0xFFFFC633),
            glow = Color(0xFFFF3B6B)
        )
    }
}

fun DrawScope.drawChessPiece(
    piece: ChessPiece,
    pieceSet: ChessPieceSet,
    topLeft: Offset,
    squareSize: Float,
    showGlow: Boolean,
    showShadow: Boolean,
    scratch: ChessPieceDrawScratch,
    alpha: Float = 1f
) {
    val palette = paletteFor(piece.color, pieceSet)
    val pad = squareSize * 0.11f
    val x0 = topLeft.x + pad
    val y0 = topLeft.y + pad
    val s = squareSize - pad * 2f
    val cx = x0 + s * 0.5f

    // Optional soft ground shadow
    if (showShadow && alpha > 0.2f) {
        drawOval(
            color = Color.Black.copy(alpha = 0.20f * alpha),
            topLeft = Offset(x0 + s * 0.14f, y0 + s * 0.84f),
            size = Size(s * 0.72f, s * 0.14f)
        )
    }

    // Optional neon aura (stronger for Neon piece set, subtle for Classic/Modern when glow is ON)
    if (showGlow && alpha > 0.2f) {
        val glowAlpha = if (pieceSet == ChessPieceSet.NEON) 0.34f else 0.14f
        drawCircle(
            brush = Brush.radialGradient(
                0f to palette.glow.copy(alpha = glowAlpha * alpha),
                1f to Color.Transparent
            ),
            radius = s * 0.54f,
            center = Offset(cx, y0 + s * 0.52f)
        )
    }

    val strokeWidth = when (pieceSet) {
        ChessPieceSet.CLASSIC -> (s * 0.048f).coerceIn(1.3f, 3.6f)
        ChessPieceSet.MODERN_FLAT -> (s * 0.055f).coerceIn(1.5f, 4.0f)
        ChessPieceSet.NEON -> (s * 0.062f).coerceIn(1.7f, 4.4f)
    }
    val strokeStyle = Stroke(
        width = strokeWidth,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round
    )

    val fillCol = palette.fill.copy(alpha = alpha)
    val strokeCol = palette.stroke.copy(alpha = alpha)
    val detailCol = palette.detail.copy(alpha = alpha)

    val body = scratch.bodyPath
    val detail = scratch.detailPath
    body.reset()
    detail.reset()

    when (piece.type) {
        PieceType.PAWN -> drawPawn(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body)
        PieceType.ROOK -> drawRook(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body)
        PieceType.KNIGHT -> drawKnight(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body, detail)
        PieceType.BISHOP -> drawBishop(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body, detail)
        PieceType.QUEEN -> drawQueen(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body)
        PieceType.KING -> drawKing(x0, y0, s, cx, pieceSet, fillCol, strokeCol, detailCol, strokeStyle, body)
    }
}

private fun DrawScope.drawPawn(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path
) {
    // Base & stem
    body.moveTo(cx - s * 0.28f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.28f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.24f, y0 + s * 0.76f)
    body.lineTo(cx + s * 0.13f, y0 + s * 0.48f)
    body.lineTo(cx - s * 0.13f, y0 + s * 0.48f)
    body.lineTo(cx - s * 0.24f, y0 + s * 0.76f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Collar
    if (pieceSet != ChessPieceSet.MODERN_FLAT) {
        drawRoundRect(
            color = detail,
            topLeft = Offset(cx - s * 0.19f, y0 + s * 0.44f),
            size = Size(s * 0.38f, s * 0.08f),
            cornerRadius = CornerRadius(s * 0.04f)
        )
        drawRoundRect(
            color = stroke,
            topLeft = Offset(cx - s * 0.19f, y0 + s * 0.44f),
            size = Size(s * 0.38f, s * 0.08f),
            cornerRadius = CornerRadius(s * 0.04f),
            style = strokeStyle
        )
    }

    // Head circle
    val headR = if (pieceSet == ChessPieceSet.MODERN_FLAT) s * 0.17f else s * 0.16f
    val headCenter = Offset(cx, y0 + s * 0.29f)
    drawCircle(color = fill, radius = headR, center = headCenter)
    drawCircle(color = stroke, radius = headR, center = headCenter, style = strokeStyle)
}

private fun DrawScope.drawRook(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path
) {
    // Battlements + tower + flared base
    body.moveTo(cx - s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.27f, y0 + s * 0.74f)
    body.lineTo(cx + s * 0.20f, y0 + s * 0.72f)
    body.lineTo(cx + s * 0.18f, y0 + s * 0.36f)
    body.lineTo(cx + s * 0.28f, y0 + s * 0.31f)
    body.lineTo(cx + s * 0.28f, y0 + s * 0.15f)
    body.lineTo(cx + s * 0.16f, y0 + s * 0.15f)
    body.lineTo(cx + s * 0.16f, y0 + s * 0.23f)
    body.lineTo(cx + s * 0.06f, y0 + s * 0.23f)
    body.lineTo(cx + s * 0.06f, y0 + s * 0.15f)
    body.lineTo(cx - s * 0.06f, y0 + s * 0.15f)
    body.lineTo(cx - s * 0.06f, y0 + s * 0.23f)
    body.lineTo(cx - s * 0.16f, y0 + s * 0.23f)
    body.lineTo(cx - s * 0.16f, y0 + s * 0.15f)
    body.lineTo(cx - s * 0.28f, y0 + s * 0.15f)
    body.lineTo(cx - s * 0.28f, y0 + s * 0.31f)
    body.lineTo(cx - s * 0.18f, y0 + s * 0.36f)
    body.lineTo(cx - s * 0.20f, y0 + s * 0.72f)
    body.lineTo(cx - s * 0.27f, y0 + s * 0.74f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Accent belt
    if (pieceSet != ChessPieceSet.MODERN_FLAT) {
        drawLine(
            color = detail,
            start = Offset(cx - s * 0.17f, y0 + s * 0.37f),
            end = Offset(cx + s * 0.17f, y0 + s * 0.37f),
            strokeWidth = strokeStyle.width * 1.15f,
            cap = StrokeCap.Round
        )
    }
    drawLine(
        color = detail,
        start = Offset(cx - s * 0.22f, y0 + s * 0.74f),
        end = Offset(cx + s * 0.22f, y0 + s * 0.74f),
        strokeWidth = strokeStyle.width,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawKnight(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path, detailPath: Path
) {
    // Classic horse profile facing left
    body.moveTo(cx - s * 0.31f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.31f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.27f, y0 + s * 0.74f)
    // Back of arched neck & mane
    body.quadraticTo(cx + s * 0.30f, y0 + s * 0.36f, cx + s * 0.10f, y0 + s * 0.18f)
    // Pointed ear
    body.lineTo(cx + s * 0.02f, y0 + s * 0.10f)
    body.lineTo(cx - s * 0.05f, y0 + s * 0.20f)
    // Forehead & snout
    body.lineTo(cx - s * 0.28f, y0 + s * 0.38f)
    body.lineTo(cx - s * 0.26f, y0 + s * 0.50f)
    body.lineTo(cx - s * 0.14f, y0 + s * 0.51f)
    // Jaw tuck & chest
    body.lineTo(cx - s * 0.04f, y0 + s * 0.44f)
    body.quadraticTo(cx - s * 0.16f, y0 + s * 0.60f, cx - s * 0.25f, y0 + s * 0.74f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Eye dot
    drawCircle(
        color = if (pieceSet == ChessPieceSet.NEON) detail else stroke,
        radius = s * 0.038f,
        center = Offset(cx - s * 0.10f, y0 + s * 0.31f)
    )

    // Mane highlight curve
    if (pieceSet != ChessPieceSet.MODERN_FLAT) {
        detailPath.moveTo(cx + s * 0.08f, y0 + s * 0.26f)
        detailPath.quadraticTo(cx + s * 0.20f, y0 + s * 0.42f, cx + s * 0.16f, y0 + s * 0.68f)
        drawPath(detailPath, color = detail, style = strokeStyle)
    }
}

private fun DrawScope.drawBishop(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path, detailPath: Path
) {
    // Miter + stem + base
    body.moveTo(cx - s * 0.30f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.30f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.24f, y0 + s * 0.74f)
    body.lineTo(cx + s * 0.13f, y0 + s * 0.58f)
    body.quadraticTo(cx + s * 0.26f, y0 + s * 0.40f, cx, y0 + s * 0.18f)
    body.quadraticTo(cx - s * 0.26f, y0 + s * 0.40f, cx - s * 0.13f, y0 + s * 0.58f)
    body.lineTo(cx - s * 0.24f, y0 + s * 0.74f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Finial dot on top
    drawCircle(
        color = if (pieceSet == ChessPieceSet.CLASSIC) fill else detail,
        radius = s * 0.065f,
        center = Offset(cx, y0 + s * 0.13f)
    )
    drawCircle(
        color = stroke,
        radius = s * 0.065f,
        center = Offset(cx, y0 + s * 0.13f),
        style = strokeStyle
    )

    // Diagonal miter slash
    drawLine(
        color = if (pieceSet == ChessPieceSet.NEON) detail else stroke,
        start = Offset(cx - s * 0.06f, y0 + s * 0.44f),
        end = Offset(cx + s * 0.09f, y0 + s * 0.30f),
        strokeWidth = strokeStyle.width * 1.1f,
        cap = StrokeCap.Round
    )

    // Collar band
    drawLine(
        color = detail,
        start = Offset(cx - s * 0.14f, y0 + s * 0.59f),
        end = Offset(cx + s * 0.14f, y0 + s * 0.59f),
        strokeWidth = strokeStyle.width * 1.15f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawQueen(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path
) {
    // 5-point royal coronet + base
    body.moveTo(cx - s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.26f, y0 + s * 0.72f)
    body.lineTo(cx + s * 0.34f, y0 + s * 0.30f)
    body.lineTo(cx + s * 0.17f, y0 + s * 0.50f)
    body.lineTo(cx + s * 0.15f, y0 + s * 0.22f)
    body.lineTo(cx, y0 + s * 0.46f)
    body.lineTo(cx - s * 0.15f, y0 + s * 0.22f)
    body.lineTo(cx - s * 0.17f, y0 + s * 0.50f)
    body.lineTo(cx - s * 0.34f, y0 + s * 0.30f)
    body.lineTo(cx - s * 0.26f, y0 + s * 0.72f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Crown tip pearls
    val tipR = s * 0.048f
    val tips = listOf(
        Offset(cx - s * 0.34f, y0 + s * 0.26f),
        Offset(cx - s * 0.15f, y0 + s * 0.18f),
        Offset(cx, y0 + s * 0.15f),
        Offset(cx + s * 0.15f, y0 + s * 0.18f),
        Offset(cx + s * 0.34f, y0 + s * 0.26f)
    )
    tips.forEach { tip ->
        drawCircle(
            color = if (pieceSet == ChessPieceSet.NEON) detail else fill,
            radius = tipR,
            center = tip
        )
        drawCircle(color = stroke, radius = tipR, center = tip, style = strokeStyle)
    }

    // Center accent band
    drawLine(
        color = detail,
        start = Offset(cx - s * 0.24f, y0 + s * 0.73f),
        end = Offset(cx + s * 0.24f, y0 + s * 0.73f),
        strokeWidth = strokeStyle.width * 1.15f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawKing(
    x0: Float, y0: Float, s: Float, cx: Float,
    pieceSet: ChessPieceSet,
    fill: Color, stroke: Color, detail: Color,
    strokeStyle: Stroke, body: Path
) {
    // Top cross
    val crossColor = if (pieceSet == ChessPieceSet.CLASSIC) stroke else detail
    drawLine(
        color = crossColor,
        start = Offset(cx, y0 + s * 0.07f),
        end = Offset(cx, y0 + s * 0.26f),
        strokeWidth = strokeStyle.width * 1.35f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = crossColor,
        start = Offset(cx - s * 0.09f, y0 + s * 0.14f),
        end = Offset(cx + s * 0.09f, y0 + s * 0.14f),
        strokeWidth = strokeStyle.width * 1.35f,
        cap = StrokeCap.Round
    )

    // Crown lobes & regal tapered body
    body.moveTo(cx - s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.32f, y0 + s * 0.88f)
    body.lineTo(cx + s * 0.26f, y0 + s * 0.72f)
    body.quadraticTo(cx + s * 0.36f, y0 + s * 0.42f, cx + s * 0.22f, y0 + s * 0.30f)
    body.quadraticTo(cx + s * 0.10f, y0 + s * 0.24f, cx, y0 + s * 0.32f)
    body.quadraticTo(cx - s * 0.10f, y0 + s * 0.24f, cx - s * 0.22f, y0 + s * 0.30f)
    body.quadraticTo(cx - s * 0.36f, y0 + s * 0.42f, cx - s * 0.26f, y0 + s * 0.72f)
    body.close()

    drawPath(body, color = fill)
    drawPath(body, color = stroke, style = strokeStyle)

    // Center vertical seam + base band
    drawLine(
        color = detail,
        start = Offset(cx, y0 + s * 0.33f),
        end = Offset(cx, y0 + s * 0.66f),
        strokeWidth = strokeStyle.width,
        cap = StrokeCap.Round
    )
    drawLine(
        color = detail,
        start = Offset(cx - s * 0.25f, y0 + s * 0.73f),
        end = Offset(cx + s * 0.25f, y0 + s * 0.73f),
        strokeWidth = strokeStyle.width * 1.2f,
        cap = StrokeCap.Round
    )
}
