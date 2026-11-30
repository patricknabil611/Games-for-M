package com.example.chess.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.chess.data.ChessBoardThemeSpec
import com.example.chess.data.ChessPieceSet
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessGameState
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessPiece
import com.example.chess.engine.PieceType
import com.example.chess.engine.Square
import com.example.data.LocalGraphicsConfig
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class ChessMoveAnimEvent(
    val id: Long,
    val from: Square,
    val to: Square,
    val piece: ChessPiece,
    val skipSlide: Boolean = false
)

data class ChessCaptureBurstEvent(
    val id: Long,
    val square: Square
)

data class ChessCheckFlashEvent(
    val id: Long,
    val kingSquare: Square
)

data class ChessCheckmateBurstEvent(
    val id: Long,
    val winner: ChessColor
)

private class DragSession {
    var originSquare: Square? by mutableStateOf(null)
    var piece: ChessPiece? by mutableStateOf(null)
    var pointerPos: Offset by mutableStateOf(Offset.Zero)
    var isDragging: Boolean by mutableStateOf(false)
}

/**
 * Interactive 8x8 Chess Board supporting:
 * - Tap-to-select & tap-to-move
 * - Drag-and-drop with magnified floating piece
 * - Legal move dots & capture rings
 * - Last-move highlight & checked king glow + check flash
 * - Chess animation-speed-scaled piece slides, capture bursts, check flash, and checkmate confetti
 * - Configurable board theme, piece set, coordinates, and flipped orientation
 */
@Composable
fun ChessBoardView(
    state: ChessGameState,
    themeSpec: ChessBoardThemeSpec,
    pieceSet: ChessPieceSet,
    showCoordinates: Boolean,
    isFlipped: Boolean,
    interactiveColor: ChessColor?, // null = no interaction allowed right now
    selectedSquare: Square?,
    legalMovesForSelected: List<ChessMove>,
    moveAnimEvent: ChessMoveAnimEvent?,
    captureBurstEvent: ChessCaptureBurstEvent?,
    checkFlashEvent: ChessCheckFlashEvent?,
    checkmateBurstEvent: ChessCheckmateBurstEvent?,
    onSquareTapped: (Square) -> Unit,
    onDragMoveAttempt: (from: Square, to: Square) -> Unit,
    onSelectForDrag: (Square) -> Unit,
    modifier: Modifier = Modifier
) {
    val appTheme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val textMeasurer = rememberTextMeasurer()
    val scratch = remember { ChessPieceDrawScratch() }
    val dragSession = remember { DragSession() }
    var boardPxSize by remember { mutableStateOf(IntSize.Zero) }

    // Keep latest callbacks/state accessible inside pointerInput without restarting gesture detector
    val latestState by rememberUpdatedState(state)
    val latestFlipped by rememberUpdatedState(isFlipped)
    val latestInteractiveColor by rememberUpdatedState(interactiveColor)
    val latestOnTap by rememberUpdatedState(onSquareTapped)
    val latestOnDragAttempt by rememberUpdatedState(onDragMoveAttempt)
    val latestOnSelectForDrag by rememberUpdatedState(onSelectForDrag)

    // Piece slide animation (time-based, scaled by Chess AnimationSpeed)
    val slideProgress = remember { Animatable(1f) }
    LaunchedEffect(moveAnimEvent?.id) {
        if (moveAnimEvent != null && !moveAnimEvent.skipSlide) {
            slideProgress.snapTo(0f)
            slideProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = graphics.scaleInt(220, minMs = 75),
                    easing = FastOutSlowInEasing
                )
            )
        } else {
            slideProgress.snapTo(1f)
        }
    }

    // Capture spark burst progress
    val captureProgress = remember { Animatable(1f) }
    LaunchedEffect(captureBurstEvent?.id) {
        if (captureBurstEvent != null && graphics.particleEffectsEnabled) {
            captureProgress.snapTo(0f)
            captureProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = graphics.scaleInt(420, minMs = 160),
                    easing = FastOutSlowInEasing
                )
            )
        } else {
            captureProgress.snapTo(1f)
        }
    }

    // Check flash wave progress (respects Chess effect toggles & animation speed)
    val checkFlashProgress = remember { Animatable(1f) }
    val checkFlashEffectsEnabled = graphics.particleEffectsEnabled || graphics.tokenGlowEnabled
    LaunchedEffect(checkFlashEvent?.id, checkFlashEffectsEnabled) {
        if (checkFlashEvent != null && checkFlashEffectsEnabled) {
            checkFlashProgress.snapTo(0f)
            checkFlashProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = graphics.scaleInt(520, minMs = 200),
                    easing = FastOutSlowInEasing
                )
            )
        } else {
            checkFlashProgress.snapTo(1f)
        }
    }

    // Checkmate celebration particles progress
    val checkmateProgress = remember { Animatable(1f) }
    LaunchedEffect(checkmateBurstEvent?.id) {
        if (checkmateBurstEvent != null && graphics.particleEffectsEnabled) {
            checkmateProgress.snapTo(0f)
            checkmateProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = graphics.scaleInt(1350, minMs = 520),
                    easing = LinearEasing
                )
            )
        } else {
            checkmateProgress.snapTo(1f)
        }
    }

    // Precomputed unit directions for capture sparks & checkmate confetti (zero allocation in draw)
    val sparkAngles = remember { FloatArray(14) { i -> (i * (2.0 * PI / 14.0)).toFloat() } }
    val confettiSeeds = remember {
        Array(36) { i ->
            val angle = (i * 137.5f) * (PI.toFloat() / 180f)
            val speed = 0.25f + (i % 7) * 0.11f
            val xStart = 0.12f + ((i * 29) % 76) / 100f
            Triple(angle, speed, xStart)
        }
    }

    val legalTargetMap = remember(legalMovesForSelected) {
        legalMovesForSelected.groupBy { it.to }
    }
    val checkedKingSquare = remember(state.board, state.inCheck, state.sideToMove) {
        if (state.inCheck) {
            for (idx in 0 until 64) {
                val p = state.board[idx]
                if (p != null && p.type == PieceType.KING && p.color == state.sideToMove) {
                    return@remember Square.fromIndex(idx)
                }
            }
        }
        null
    }

    val frameShape = RoundedCornerShape(20.dp)
    val innerShape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .ludoShadow(appTheme.cardShadow, 20.dp)
            .clip(frameShape)
            .background(themeSpec.boardFrame)
            .border(2.dp, themeSpec.frameBorder, frameShape)
            .padding(6.dp)
            .testTag("chess_board_view")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(innerShape)
                .onSizeChanged { boardPxSize = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val side = boardPxSize.width.toFloat()
                        if (side <= 0f) return@awaitEachGesture
                        val sqSize = side / 8f
                        val startPos = down.position
                        val downSq = offsetToSquare(startPos, sqSize, latestFlipped)

                        val allowed = latestInteractiveColor
                        val downPiece = if (downSq != null && allowed != null && !latestState.isFinished) {
                            latestState.pieceAt(downSq)?.takeIf { it.color == allowed }
                        } else {
                            null
                        }

                        var movedBeyondSlop = false
                        val dragSlopPx = 12f
                        var lastPos = startPos

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                lastPos = change.position
                                break
                            }
                            lastPos = change.position
                            if (downPiece != null && downSq != null) {
                                if (!movedBeyondSlop && hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) > dragSlopPx) {
                                    movedBeyondSlop = true
                                    dragSession.originSquare = downSq
                                    dragSession.piece = downPiece
                                    dragSession.isDragging = true
                                    latestOnSelectForDrag(downSq)
                                }
                                if (movedBeyondSlop) {
                                    dragSession.pointerPos = lastPos
                                    change.consume()
                                }
                            }
                        }

                        if (movedBeyondSlop && downSq != null) {
                            val dropSq = offsetToSquare(lastPos, sqSize, latestFlipped)
                            dragSession.isDragging = false
                            dragSession.originSquare = null
                            dragSession.piece = null
                            if (dropSq != null && dropSq != downSq) {
                                latestOnDragAttempt(downSq, dropSq)
                            }
                        } else if (downSq != null) {
                            latestOnTap(downSq)
                        }
                    }
                }
        ) {
            val sqSize = size.width / 8f

            // 1. Draw 64 squares + last-move + selection highlights
            for (rank in 0..7) {
                for (file in 0..7) {
                    val sq = Square(rank, file)
                    val topLeft = squareToTopLeft(sq, sqSize, isFlipped)
                    val isLight = sq.isLightSquare
                    val isLastMove = state.lastMove != null &&
                        (state.lastMove.from == sq || state.lastMove.to == sq)

                    val baseColor = when {
                        isLastMove && isLight -> themeSpec.lastMoveLight
                        isLastMove && !isLight -> themeSpec.lastMoveDark
                        isLight -> themeSpec.lightSquare
                        else -> themeSpec.darkSquare
                    }
                    drawRect(color = baseColor, topLeft = topLeft, size = Size(sqSize, sqSize))

                    if (selectedSquare == sq) {
                        drawRect(
                            color = themeSpec.selectedSquare.copy(alpha = 0.36f),
                            topLeft = topLeft,
                            size = Size(sqSize, sqSize)
                        )
                        drawRect(
                            color = themeSpec.selectedSquare.copy(alpha = 0.85f),
                            topLeft = topLeft + Offset(1.5f, 1.5f),
                            size = Size(sqSize - 3f, sqSize - 3f),
                            style = Stroke(width = 3f)
                        )
                    }
                }
            }

            // 2. Checked King radial glow & check flash ring
            if (checkedKingSquare != null) {
                val tl = squareToTopLeft(checkedKingSquare, sqSize, isFlipped)
                val center = Offset(tl.x + sqSize * 0.5f, tl.y + sqSize * 0.5f)
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to themeSpec.checkHighlight.copy(alpha = 0.78f),
                        0.68f to themeSpec.checkHighlight.copy(alpha = 0.34f),
                        1f to Color.Transparent
                    ),
                    radius = sqSize * 0.62f,
                    center = center
                )
            }
            if (checkFlashEvent != null && checkFlashProgress.value < 1f && checkFlashEffectsEnabled) {
                val p = checkFlashProgress.value
                val tl = squareToTopLeft(checkFlashEvent.kingSquare, sqSize, isFlipped)
                val center = Offset(tl.x + sqSize * 0.5f, tl.y + sqSize * 0.5f)
                drawCircle(
                    color = themeSpec.checkHighlight.copy(alpha = (1f - p) * 0.9f),
                    radius = sqSize * (0.45f + p * 0.85f),
                    center = center,
                    style = Stroke(width = (1f - p) * 7f + 2f)
                )
            }

            // 3. Coordinates (a-h along bottom row, 1-8 along left column)
            if (showCoordinates) {
                val labelStyle = TextStyle(
                    fontFamily = appTheme.font,
                    fontSize = (sqSize * 0.21f).coerceIn(8f, 13f).sp,
                    fontWeight = FontWeight.Bold
                )
                for (col in 0..7) {
                    val fileIdx = if (isFlipped) 7 - col else col
                    val bottomRank = if (isFlipped) 7 else 0
                    val sq = Square(bottomRank, fileIdx)
                    val tl = squareToTopLeft(sq, sqSize, isFlipped)
                    val colColor = if (sq.isLightSquare) themeSpec.coordinateOnLight else themeSpec.coordinateOnDark
                    val layout = textMeasurer.measure(('a' + fileIdx).toString(), labelStyle)
                    drawText(
                        textLayoutResult = layout,
                        color = colColor,
                        topLeft = Offset(
                            tl.x + sqSize - layout.size.width - sqSize * 0.08f,
                            tl.y + sqSize - layout.size.height - sqSize * 0.04f
                        )
                    )
                }
                for (row in 0..7) {
                    val rankIdx = if (isFlipped) row else 7 - row
                    val leftFile = if (isFlipped) 7 else 0
                    val sq = Square(rankIdx, leftFile)
                    val tl = squareToTopLeft(sq, sqSize, isFlipped)
                    val colColor = if (sq.isLightSquare) themeSpec.coordinateOnLight else themeSpec.coordinateOnDark
                    val layout = textMeasurer.measure(('1' + rankIdx).toString(), labelStyle)
                    drawText(
                        textLayoutResult = layout,
                        color = colColor,
                        topLeft = Offset(tl.x + sqSize * 0.08f, tl.y + sqSize * 0.05f)
                    )
                }
            }

            // 4. Legal move dots (empty squares) & rings (captures / en passant)
            legalTargetMap.forEach { (targetSq, moves) ->
                val tl = squareToTopLeft(targetSq, sqSize, isFlipped)
                val center = Offset(tl.x + sqSize * 0.5f, tl.y + sqSize * 0.5f)
                val isCaptureTarget = state.pieceAt(targetSq) != null || moves.any { it.isEnPassant }
                if (isCaptureTarget) {
                    drawCircle(
                        color = themeSpec.legalDot.copy(alpha = 0.55f),
                        radius = sqSize * 0.44f,
                        center = center,
                        style = Stroke(width = sqSize * 0.095f)
                    )
                } else {
                    drawCircle(
                        color = themeSpec.legalDot.copy(alpha = 0.42f),
                        radius = sqSize * 0.16f,
                        center = center
                    )
                }
            }

            // 5. Draw all stationary pieces (skip currently sliding destination or actively dragged origin)
            val activeSlide = moveAnimEvent?.takeIf { slideProgress.value < 1f && !it.skipSlide }
            val draggedOrigin = if (dragSession.isDragging) dragSession.originSquare else null

            for (idx in 0 until 64) {
                val piece = state.board[idx] ?: continue
                val sq = Square.fromIndex(idx)
                if (activeSlide != null && sq == activeSlide.to) continue
                if (draggedOrigin != null && sq == draggedOrigin) continue

                drawChessPiece(
                    piece = piece,
                    pieceSet = pieceSet,
                    topLeft = squareToTopLeft(sq, sqSize, isFlipped),
                    squareSize = sqSize,
                    showGlow = graphics.tokenGlowEnabled,
                    showShadow = graphics.boardDepthEnabled,
                    scratch = scratch
                )
            }

            // 6. Draw animated sliding piece on top
            if (activeSlide != null) {
                val fromTl = squareToTopLeft(activeSlide.from, sqSize, isFlipped)
                val toTl = squareToTopLeft(activeSlide.to, sqSize, isFlipped)
                val t = slideProgress.value
                val interp = Offset(
                    fromTl.x + (toTl.x - fromTl.x) * t,
                    fromTl.y + (toTl.y - fromTl.y) * t
                )
                drawChessPiece(
                    piece = activeSlide.piece,
                    pieceSet = pieceSet,
                    topLeft = interp,
                    squareSize = sqSize,
                    showGlow = graphics.tokenGlowEnabled,
                    showShadow = graphics.boardDepthEnabled,
                    scratch = scratch
                )
            }

            // 7. Capture spark burst effect
            if (captureBurstEvent != null && captureProgress.value < 1f && graphics.particleEffectsEnabled) {
                val p = captureProgress.value
                val tl = squareToTopLeft(captureBurstEvent.square, sqSize, isFlipped)
                val center = Offset(tl.x + sqSize * 0.5f, tl.y + sqSize * 0.5f)
                val alpha = (1f - p).coerceIn(0f, 1f)
                drawCircle(
                    color = appTheme.yellow.copy(alpha = alpha * 0.55f),
                    radius = sqSize * (0.22f + p * 0.52f),
                    center = center,
                    style = Stroke(width = (1f - p) * 5f + 1.5f)
                )
                for (i in sparkAngles.indices) {
                    val ang = sparkAngles[i]
                    val dist = sqSize * (0.14f + p * (0.58f + (i % 3) * 0.14f))
                    val sx = center.x + cos(ang) * dist
                    val sy = center.y + sin(ang) * dist
                    val sparkColor = when (i % 3) {
                        0 -> appTheme.yellow
                        1 -> appTheme.red
                        else -> appTheme.blue
                    }
                    drawCircle(
                        color = sparkColor.copy(alpha = alpha),
                        radius = (sqSize * 0.065f) * (1f - p * 0.55f),
                        center = Offset(sx, sy)
                    )
                }
            }

            // 8. Actively dragged floating piece (enlarged & lifted above finger)
            val draggedPiece = dragSession.piece
            if (dragSession.isDragging && draggedPiece != null) {
                val floatSize = sqSize * 1.18f
                val floatTopLeft = Offset(
                    dragSession.pointerPos.x - floatSize * 0.5f,
                    dragSession.pointerPos.y - floatSize * 0.68f
                )
                drawChessPiece(
                    piece = draggedPiece,
                    pieceSet = pieceSet,
                    topLeft = floatTopLeft,
                    squareSize = floatSize,
                    showGlow = graphics.tokenGlowEnabled,
                    showShadow = true,
                    scratch = scratch
                )
            }

            // 9. Checkmate celebration confetti particles
            if (checkmateBurstEvent != null && checkmateProgress.value < 1f && graphics.particleEffectsEnabled) {
                val p = checkmateProgress.value
                val alpha = (1f - p * 0.85f).coerceIn(0f, 1f)
                for (i in confettiSeeds.indices) {
                    val (ang, speed, xStart) = confettiSeeds[i]
                    val x = size.width * xStart + cos(ang) * size.width * 0.18f * p
                    val y = -12f + (size.height * 1.15f) * (p * speed * 1.45f)
                    if (y in -10f..size.height + 10f) {
                        val c = when (i % 4) {
                            0 -> appTheme.yellow
                            1 -> appTheme.blue
                            2 -> appTheme.green
                            else -> appTheme.red
                        }
                        drawCircle(
                            color = c.copy(alpha = alpha),
                            radius = (sqSize * 0.075f) * (1f - p * 0.3f),
                            center = Offset(x, y)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact non-interactive live board preview used inside ChessSettingsScreen.
 */
@Composable
fun ChessBoardMiniPreview(
    themeSpec: ChessBoardThemeSpec,
    pieceSet: ChessPieceSet,
    showCoordinates: Boolean,
    modifier: Modifier = Modifier
) {
    val appTheme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val textMeasurer = rememberTextMeasurer()
    val scratch = remember { ChessPieceDrawScratch() }

    // A scenic miniature 6x4 slice showing classic pieces, last-move highlight, and legal dot
    val samplePieces = remember {
        mapOf(
            Square(3, 0) to ChessPiece(ChessColor.BLACK, PieceType.ROOK),
            Square(3, 1) to ChessPiece(ChessColor.BLACK, PieceType.KNIGHT),
            Square(3, 2) to ChessPiece(ChessColor.BLACK, PieceType.BISHOP),
            Square(3, 3) to ChessPiece(ChessColor.BLACK, PieceType.QUEEN),
            Square(3, 4) to ChessPiece(ChessColor.BLACK, PieceType.KING),
            Square(2, 3) to ChessPiece(ChessColor.BLACK, PieceType.PAWN),
            Square(1, 2) to ChessPiece(ChessColor.WHITE, PieceType.PAWN),
            Square(1, 4) to ChessPiece(ChessColor.WHITE, PieceType.KNIGHT),
            Square(0, 0) to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
            Square(0, 2) to ChessPiece(ChessColor.WHITE, PieceType.BISHOP),
            Square(0, 3) to ChessPiece(ChessColor.WHITE, PieceType.QUEEN),
            Square(0, 4) to ChessPiece(ChessColor.WHITE, PieceType.KING)
        )
    }

    val frameShape = RoundedCornerShape(18.dp)
    val innerShape = RoundedCornerShape(11.dp)

    Box(
        modifier = modifier
            .ludoShadow(appTheme.cardShadow, 18.dp)
            .clip(frameShape)
            .background(themeSpec.boardFrame)
            .border(2.dp, themeSpec.frameBorder, frameShape)
            .padding(6.dp)
            .testTag("chess_settings_live_preview")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .clip(innerShape)
        ) {
            val cols = 6
            val rows = 4
            val cellW = size.width / cols
            val cellH = size.height / rows
            val sqSize = minOf(cellW, cellH)
            val xOffset = (size.width - sqSize * cols) / 2f
            val yOffset = (size.height - sqSize * rows) / 2f

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val boardRank = rows - 1 - r
                    val sq = Square(boardRank, c)
                    val tl = Offset(xOffset + c * sqSize, yOffset + r * sqSize)
                    val isLastMove = (boardRank == 1 && c == 4) || (boardRank == 0 && c == 5)
                    val bg = when {
                        isLastMove && sq.isLightSquare -> themeSpec.lastMoveLight
                        isLastMove && !sq.isLightSquare -> themeSpec.lastMoveDark
                        sq.isLightSquare -> themeSpec.lightSquare
                        else -> themeSpec.darkSquare
                    }
                    drawRect(color = bg, topLeft = tl, size = Size(sqSize, sqSize))

                    if (boardRank == 2 && c == 2) {
                        drawCircle(
                            color = themeSpec.legalDot.copy(alpha = 0.48f),
                            radius = sqSize * 0.17f,
                            center = Offset(tl.x + sqSize * 0.5f, tl.y + sqSize * 0.5f)
                        )
                    }

                    if (showCoordinates) {
                        val style = TextStyle(
                            fontFamily = appTheme.font,
                            fontSize = (sqSize * 0.20f).coerceIn(8f, 11f).sp,
                            fontWeight = FontWeight.Bold
                        )
                        val coordCol = if (sq.isLightSquare) themeSpec.coordinateOnLight else themeSpec.coordinateOnDark
                        if (r == rows - 1) {
                            val layout = textMeasurer.measure(('a' + c).toString(), style)
                            drawText(
                                textLayoutResult = layout,
                                color = coordCol,
                                topLeft = Offset(
                                    tl.x + sqSize - layout.size.width - 3f,
                                    tl.y + sqSize - layout.size.height - 2f
                                )
                            )
                        }
                        if (c == 0) {
                            val layout = textMeasurer.measure(('1' + boardRank).toString(), style)
                            drawText(
                                textLayoutResult = layout,
                                color = coordCol,
                                topLeft = Offset(tl.x + 3f, tl.y + 2f)
                            )
                        }
                    }

                    samplePieces[sq]?.let { piece ->
                        drawChessPiece(
                            piece = piece,
                            pieceSet = pieceSet,
                            topLeft = tl,
                            squareSize = sqSize,
                            showGlow = graphics.tokenGlowEnabled,
                            showShadow = graphics.boardDepthEnabled,
                            scratch = scratch
                        )
                    }
                }
            }
        }
    }
}

private fun squareToTopLeft(square: Square, sqSize: Float, isFlipped: Boolean): Offset {
    val col = if (isFlipped) 7 - square.file else square.file
    val row = if (isFlipped) square.rank else 7 - square.rank
    return Offset(col * sqSize, row * sqSize)
}

private fun offsetToSquare(offset: Offset, sqSize: Float, isFlipped: Boolean): Square? {
    if (sqSize <= 0f) return null
    val col = (offset.x / sqSize).toInt()
    val row = (offset.y / sqSize).toInt()
    if (col !in 0..7 || row !in 0..7) return null
    val file = if (isFlipped) 7 - col else col
    val rank = if (isFlipped) row else 7 - row
    return Square(rank = rank, file = file)
}
