package com.example.chess.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chess.data.ChessPieceSet
import com.example.chess.data.ChessSettings
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessGameState
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessTimeControl
import com.example.chess.engine.MoveRecord
import com.example.chess.engine.PieceType
import com.example.chess.engine.Square
import com.example.data.LocalGraphicsConfig
import com.example.online.RoomStatus
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonIconButton
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.theme.LocalLudoTheme
import java.util.Locale

@Composable
fun ChessLocalGameScreen(
    viewModel: ChessLocalViewModel,
    chessSettings: ChessSettings,
    onToggleAutoFlip: (Boolean) -> Unit,
    onOpenChessSettings: () -> Unit,
    onBackToMenu: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val state = uiState.gameState
    var manualFlip by remember { mutableStateOf(false) }

    val isFlipped = when (uiState.mode) {
        ChessLocalMode.VS_BOT -> uiState.humanColor == ChessColor.BLACK
        ChessLocalMode.PASS_AND_PLAY -> {
            if (chessSettings.autoFlipPassAndPlay) {
                state.sideToMove == ChessColor.BLACK
            } else {
                manualFlip
            }
        }
    }

    val statusText = when {
        state.status is ChessGameStatus.Finished -> {
            val fin = state.status
            when (fin.winner) {
                ChessColor.WHITE -> "${uiState.whitePlayerName} wins"
                ChessColor.BLACK -> "${uiState.blackPlayerName} wins"
                null -> "Draw"
            }
        }
        uiState.isBotThinking -> "${uiState.botDifficulty.displayName} Bot thinking..."
        state.inCheck -> "${state.sideToMove.displayName} in Check!"
        else -> "${state.sideToMove.displayName}'s Turn"
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        viewModel.setClockPaused(false)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.setClockPaused(true)
                Lifecycle.Event.ON_RESUME -> viewModel.setClockPaused(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setClockPaused(true)
        }
    }

    BackHandler(onBack = onBackToMenu)

    ChessMatchScaffold(
        state = state,
        chessSettings = chessSettings,
        timeControl = uiState.timeControl,
        whiteName = uiState.whitePlayerName,
        blackName = uiState.blackPlayerName,
        whiteTimeMs = uiState.whiteTimeMs,
        blackTimeMs = uiState.blackTimeMs,
        isFlipped = isFlipped,
        interactiveColor = uiState.interactiveColor,
        selectedSquare = uiState.selectedSquare,
        legalMovesForSelected = uiState.legalMovesForSelected,
        moveAnimEvent = uiState.moveAnimEvent,
        captureBurstEvent = uiState.captureBurstEvent,
        checkFlashEvent = uiState.checkFlashEvent,
        checkmateBurstEvent = uiState.checkmateBurstEvent,
        statusPillText = statusText,
        isStatusUrgent = state.inCheck && !state.isFinished,
        isThinkingIndicator = uiState.isBotThinking,
        infoBannerText = uiState.statusBanner,
        warningBannerText = null,
        showAutoFlipButton = uiState.mode == ChessLocalMode.PASS_AND_PLAY,
        autoFlipEnabled = chessSettings.autoFlipPassAndPlay,
        onToggleFlipOrAutoFlip = {
            if (chessSettings.autoFlipPassAndPlay) {
                onToggleAutoFlip(false)
                manualFlip = false
            } else {
                onToggleAutoFlip(true)
            }
        },
        allowUndo = true,
        canUndo = uiState.canUndo,
        drawButtonLabel = "Draw",
        drawButtonEnabled = !state.isFinished && !uiState.isBotThinking,
        resignEnabled = !state.isFinished,
        whiteOnlineDot = null,
        blackOnlineDot = null,
        onSquareTapped = viewModel::onSquareTapped,
        onDragMoveAttempt = viewModel::onDragMoveAttempt,
        onSelectForDrag = viewModel::onSelectForDrag,
        onUndoClick = viewModel::undoMove,
        onOfferDrawClick = viewModel::requestDrawOffer,
        onResignClick = viewModel::requestResign,
        onOpenChessSettings = onOpenChessSettings,
        onBackClick = onBackToMenu,
        onReopenResultClick = viewModel::reopenGameOverDialog
    )

    uiState.pendingPromotion?.let { promo ->
        PawnPromotionDialog(
            color = promo.color,
            pieceSet = chessSettings.pieceSet,
            onSelectPiece = viewModel::onPromotionPieceSelected,
            onDismiss = viewModel::dismissPromotionDialog
        )
    }

    uiState.drawOfferFrom?.let { offerer ->
        val name = if (offerer == ChessColor.WHITE) uiState.whitePlayerName else uiState.blackPlayerName
        ChessDrawOfferDialog(
            offeringPlayerName = name,
            onAccept = { viewModel.respondDrawOffer(true) },
            onDecline = { viewModel.respondDrawOffer(false) }
        )
    }

    uiState.resignConfirmFor?.let { resigner ->
        val name = if (resigner == ChessColor.WHITE) uiState.whitePlayerName else uiState.blackPlayerName
        ChessResignConfirmDialog(
            playerName = name,
            onConfirmResign = viewModel::confirmResign,
            onCancel = viewModel::cancelResign
        )
    }

    val finished = state.status as? ChessGameStatus.Finished
    if (finished != null && uiState.showGameOverDialog) {
        ChessGameOverDialog(
            status = finished,
            whiteName = uiState.whitePlayerName,
            blackName = uiState.blackPlayerName,
            totalMoves = (state.moveHistory.size + 1) / 2,
            onRematchClick = viewModel::rematch,
            onBackToMenuClick = onBackToMenu,
            onInspectBoardClick = viewModel::dismissGameOverDialog
        )
    }
}

@Composable
fun ChessOnlineGameScreen(
    viewModel: ChessOnlineGameViewModel,
    chessSettings: ChessSettings,
    onOpenChessSettings: () -> Unit,
    onExitMatch: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val room = uiState.room
    val state = uiState.gameState
    val myColor = uiState.myColor
    val isFlipped = myColor == ChessColor.BLACK

    val statusText = when {
        room == null -> "Connecting..."
        state.status is ChessGameStatus.Finished -> {
            val fin = state.status
            when (fin.winner) {
                ChessColor.WHITE -> "${uiState.whiteName} wins"
                ChessColor.BLACK -> "${uiState.blackName} wins"
                null -> "Draw"
            }
        }
        state.inCheck -> "${state.sideToMove.displayName} in Check!"
        myColor != null && state.sideToMove == myColor -> "Your Turn (${myColor.displayName})"
        else -> "Opponent's Turn"
    }

    val disconnectBanner = uiState.opponentReconnectSecondsLeft?.let { secs ->
        "Opponent disconnected • Win awarded in ${secs}s if they don't return"
    }

    val exitAction = {
        viewModel.leaveRoom(onExitMatch)
    }
    BackHandler(onBack = exitAction)

    ChessMatchScaffold(
        state = state,
        chessSettings = chessSettings,
        timeControl = room?.timeControl ?: ChessTimeControl.NO_TIMER,
        whiteName = uiState.whiteName,
        blackName = uiState.blackName,
        whiteTimeMs = uiState.whiteTimeMs,
        blackTimeMs = uiState.blackTimeMs,
        isFlipped = isFlipped,
        interactiveColor = uiState.interactiveColor,
        selectedSquare = uiState.selectedSquare,
        legalMovesForSelected = uiState.legalMovesForSelected,
        moveAnimEvent = uiState.moveAnimEvent,
        captureBurstEvent = uiState.captureBurstEvent,
        checkFlashEvent = uiState.checkFlashEvent,
        checkmateBurstEvent = uiState.checkmateBurstEvent,
        statusPillText = statusText,
        isStatusUrgent = state.inCheck && !state.isFinished,
        isThinkingIndicator = uiState.isSubmittingMove,
        infoBannerText = uiState.errorMessage ?: if (uiState.myDrawOfferPending) "Draw offer sent — waiting for opponent" else null,
        warningBannerText = disconnectBanner,
        showAutoFlipButton = false,
        autoFlipEnabled = false,
        onToggleFlipOrAutoFlip = {},
        allowUndo = false, // Strictly NO undo in online games
        canUndo = false,
        drawButtonLabel = if (uiState.myDrawOfferPending) "Draw Sent" else "Draw",
        drawButtonEnabled = room?.status == RoomStatus.PLAYING && !uiState.myDrawOfferPending && !state.isFinished,
        resignEnabled = room?.status == RoomStatus.PLAYING && !state.isFinished,
        whiteOnlineDot = room?.whiteConnected,
        blackOnlineDot = room?.blackConnected,
        onSquareTapped = viewModel::onSquareTapped,
        onDragMoveAttempt = viewModel::onDragMoveAttempt,
        onSelectForDrag = viewModel::onSelectForDrag,
        onUndoClick = {},
        onOfferDrawClick = viewModel::offerDraw,
        onResignClick = viewModel::requestResign,
        onOpenChessSettings = onOpenChessSettings,
        onBackClick = exitAction,
        onReopenResultClick = viewModel::reopenGameOverDialog
    )

    uiState.pendingPromotion?.let { promo ->
        PawnPromotionDialog(
            color = promo.color,
            pieceSet = chessSettings.pieceSet,
            onSelectPiece = viewModel::onPromotionPieceSelected,
            onDismiss = viewModel::dismissPromotionDialog
        )
    }

    uiState.incomingDrawOfferFrom?.let { offerer ->
        val name = if (offerer == ChessColor.WHITE) uiState.whiteName else uiState.blackName
        ChessDrawOfferDialog(
            offeringPlayerName = name,
            onAccept = { viewModel.respondDrawOffer(true) },
            onDecline = { viewModel.respondDrawOffer(false) }
        )
    }

    if (uiState.resignConfirmVisible && myColor != null) {
        val myName = if (myColor == ChessColor.WHITE) uiState.whiteName else uiState.blackName
        ChessResignConfirmDialog(
            playerName = myName,
            onConfirmResign = viewModel::confirmResign,
            onCancel = viewModel::cancelResign
        )
    }

    val finished = state.status as? ChessGameStatus.Finished
    if (finished != null && uiState.showGameOverDialog) {
        val rematchLabel = if (uiState.myRematchVoted) "Waiting for Opponent..." else "Rematch"
        ChessGameOverDialog(
            status = finished,
            whiteName = uiState.whiteName,
            blackName = uiState.blackName,
            totalMoves = (state.moveHistory.size + 1) / 2,
            rematchButtonLabel = rematchLabel,
            rematchEnabled = !uiState.myRematchVoted,
            onRematchClick = viewModel::voteRematch,
            onBackToMenuClick = exitAction,
            onInspectBoardClick = viewModel::dismissGameOverDialog
        )
    }
}

@Composable
private fun ChessMatchScaffold(
    state: ChessGameState,
    chessSettings: ChessSettings,
    timeControl: ChessTimeControl,
    whiteName: String,
    blackName: String,
    whiteTimeMs: Long,
    blackTimeMs: Long,
    isFlipped: Boolean,
    interactiveColor: ChessColor?,
    selectedSquare: Square?,
    legalMovesForSelected: List<ChessMove>,
    moveAnimEvent: ChessMoveAnimEvent?,
    captureBurstEvent: ChessCaptureBurstEvent?,
    checkFlashEvent: ChessCheckFlashEvent?,
    checkmateBurstEvent: ChessCheckmateBurstEvent?,
    statusPillText: String,
    isStatusUrgent: Boolean,
    isThinkingIndicator: Boolean,
    infoBannerText: String?,
    warningBannerText: String?,
    showAutoFlipButton: Boolean,
    autoFlipEnabled: Boolean,
    onToggleFlipOrAutoFlip: () -> Unit,
    allowUndo: Boolean,
    canUndo: Boolean,
    drawButtonLabel: String,
    drawButtonEnabled: Boolean,
    resignEnabled: Boolean,
    whiteOnlineDot: Boolean?,
    blackOnlineDot: Boolean?,
    onSquareTapped: (Square) -> Unit,
    onDragMoveAttempt: (Square, Square) -> Unit,
    onSelectForDrag: (Square) -> Unit,
    onUndoClick: () -> Unit,
    onOfferDrawClick: () -> Unit,
    onResignClick: () -> Unit,
    onOpenChessSettings: () -> Unit,
    onBackClick: () -> Unit,
    onReopenResultClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current

    val topColor = if (isFlipped) ChessColor.WHITE else ChessColor.BLACK
    val bottomColor = topColor.opposite()

    val topName = if (topColor == ChessColor.WHITE) whiteName else blackName
    val bottomName = if (bottomColor == ChessColor.WHITE) whiteName else blackName
    val topTimeMs = if (topColor == ChessColor.WHITE) whiteTimeMs else blackTimeMs
    val bottomTimeMs = if (bottomColor == ChessColor.WHITE) whiteTimeMs else blackTimeMs
    val topCaptured = if (topColor == ChessColor.WHITE) state.capturedByWhite else state.capturedByBlack
    val bottomCaptured = if (bottomColor == ChessColor.WHITE) state.capturedByWhite else state.capturedByBlack
    val topAdvantage = state.materialBalanceFor(topColor).coerceAtLeast(0)
    val bottomAdvantage = state.materialBalanceFor(bottomColor).coerceAtLeast(0)
    val topOnlineDot = if (topColor == ChessColor.WHITE) whiteOnlineDot else blackOnlineDot
    val bottomOnlineDot = if (bottomColor == ChessColor.WHITE) whiteOnlineDot else blackOnlineDot

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("chess_game_screen")
    ) {
        AnimatedAmbientBackground(enabled = graphics.animatedBackgroundEnabled)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // 1. Top Header Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    CartoonIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onBackClick,
                        size = 48.dp,
                        modifier = Modifier.testTag("chess_game_back_button")
                    )

                    // Status Pill
                    val pillAccent = if (isStatusUrgent) theme.red else theme.blue
                    val pillBg = lerp(theme.surface, pillAccent, if (theme.isDarkSurface) 0.24f else 0.14f)
                    val pillFg = theme.accessibleAccentOn(pillAccent, pillBg)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = pillBg,
                        border = BorderStroke(1.2.dp, pillAccent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 8.dp)
                            .testTag("chess_status_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isThinkingIndicator) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = pillFg
                                )
                            }
                            Text(
                                text = statusPillText,
                                style = MaterialTheme.typography.labelLarge,
                                color = pillFg,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (showAutoFlipButton) {
                            CartoonIconButton(
                                icon = Icons.Filled.ScreenRotation,
                                contentDescription = if (autoFlipEnabled) "Auto-flip On" else "Auto-flip Off",
                                onClick = onToggleFlipOrAutoFlip,
                                size = 48.dp,
                                containerColor = if (autoFlipEnabled) {
                                    lerp(theme.surface, theme.blue, 0.20f)
                                } else {
                                    theme.surface
                                },
                                iconTint = if (autoFlipEnabled) {
                                    theme.accessibleAccentOn(theme.blue, theme.surface)
                                } else {
                                    theme.surfaceMutedText
                                },
                                modifier = Modifier.testTag("chess_auto_flip_toggle")
                            )
                        }
                        CartoonIconButton(
                            icon = Icons.Filled.Settings,
                            contentDescription = "Chess Settings",
                            onClick = onOpenChessSettings,
                            size = 48.dp,
                            modifier = Modifier.testTag("chess_game_settings_button")
                        )
                    }
                }

                // 2. Scrollable SAN Move History Strip
                ChessMoveHistoryStrip(
                    moves = state.moveHistory,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 4.dp)
                )

                // Optional warning / status banner
                if (warningBannerText != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = lerp(theme.surface, theme.red, 0.16f),
                        border = BorderStroke(1.dp, theme.red.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .testTag("chess_disconnect_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WifiOff,
                                contentDescription = null,
                                tint = theme.red,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = warningBannerText,
                                style = MaterialTheme.typography.labelMedium,
                                color = theme.surfaceText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (infoBannerText != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = lerp(theme.surface, theme.blue, 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                    ) {
                        Text(
                            text = infoBannerText,
                            style = MaterialTheme.typography.labelMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // 3. Top Player Bar + Board + Bottom Player Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ChessPlayerStrip(
                        name = topName,
                        color = topColor,
                        isActiveTurn = !state.isFinished && state.sideToMove == topColor,
                        capturedPieces = topCaptured,
                        materialAdvantage = topAdvantage,
                        pieceSet = chessSettings.pieceSet,
                        timeControl = timeControl,
                        timeRemainingMs = topTimeMs,
                        onlineConnected = topOnlineDot,
                        tagPrefix = "chess_top_player",
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(6.dp))

                    ChessBoardView(
                        state = state,
                        themeSpec = chessSettings.themeSpec,
                        pieceSet = chessSettings.pieceSet,
                        showCoordinates = chessSettings.showCoordinates,
                        isFlipped = isFlipped,
                        interactiveColor = interactiveColor,
                        selectedSquare = selectedSquare,
                        legalMovesForSelected = legalMovesForSelected,
                        moveAnimEvent = moveAnimEvent,
                        captureBurstEvent = captureBurstEvent,
                        checkFlashEvent = checkFlashEvent,
                        checkmateBurstEvent = checkmateBurstEvent,
                        onSquareTapped = onSquareTapped,
                        onDragMoveAttempt = onDragMoveAttempt,
                        onSelectForDrag = onSelectForDrag,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                    )

                    Spacer(Modifier.height(6.dp))

                    ChessPlayerStrip(
                        name = bottomName,
                        color = bottomColor,
                        isActiveTurn = !state.isFinished && state.sideToMove == bottomColor,
                        capturedPieces = bottomCaptured,
                        materialAdvantage = bottomAdvantage,
                        pieceSet = chessSettings.pieceSet,
                        timeControl = timeControl,
                        timeRemainingMs = bottomTimeMs,
                        onlineConnected = bottomOnlineDot,
                        tagPrefix = "chess_bottom_player",
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(8.dp))

                // 4. Bottom Action Bar
                if (state.isFinished) {
                    CartoonButton(
                        text = "View Match Result",
                        onClick = onReopenResultClick,
                        tag = "chess_view_result_button",
                        icon = Icons.Filled.EmojiEvents,
                        containerColor = theme.yellow,
                        minHeight = 50.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (allowUndo) {
                            ChessControlButton(
                                label = "Undo",
                                icon = Icons.AutoMirrored.Filled.Undo,
                                enabled = canUndo,
                                accent = theme.blue,
                                tag = "chess_undo_button",
                                onClick = onUndoClick,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        ChessControlButton(
                            label = drawButtonLabel,
                            icon = Icons.Filled.Handshake,
                            enabled = drawButtonEnabled,
                            accent = theme.yellow,
                            tag = "chess_draw_button",
                            onClick = onOfferDrawClick,
                            modifier = Modifier.weight(1f)
                        )
                        ChessControlButton(
                            label = "Resign",
                            icon = Icons.Filled.Flag,
                            enabled = resignEnabled,
                            accent = theme.red,
                            tag = "chess_resign_button",
                            onClick = onResignClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            FpsCounterOverlay(
                enabled = graphics.showFpsCounter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 6.dp)
            )
        }
    }
}

@Composable
private fun ChessMoveHistoryStrip(
    moves: List<MoveRecord>,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val listState = rememberLazyListState()

    LaunchedEffect(moves.size) {
        if (moves.isNotEmpty()) {
            listState.animateScrollToItem(moves.lastIndex)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = theme.surface,
        border = BorderStroke(1.dp, theme.chipLine),
        modifier = modifier
            .height(38.dp)
            .testTag("chess_move_history_list")
    ) {
        if (moves.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "Moves will appear here (tap or drag pieces to play)",
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.surfaceMutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        } else {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(moves) { index, rec ->
                    val isWhitePly = index % 2 == 0
                    val moveNumber = (index / 2) + 1
                    val isLatest = index == moves.lastIndex
                    val chipBg = if (isLatest) {
                        lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.28f else 0.16f)
                    } else {
                        Color.Transparent
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(chipBg)
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    ) {
                        if (isWhitePly) {
                            Text(
                                text = "$moveNumber.",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.surfaceMutedText,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            text = rec.san,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isLatest) theme.accessibleAccentOn(theme.blue, chipBg) else theme.surfaceText,
                            fontWeight = if (isLatest) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChessPlayerStrip(
    name: String,
    color: ChessColor,
    isActiveTurn: Boolean,
    capturedPieces: List<PieceType>,
    materialAdvantage: Int,
    pieceSet: ChessPieceSet,
    timeControl: ChessTimeControl,
    timeRemainingMs: Long,
    onlineConnected: Boolean?,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val borderColor = if (isActiveTurn) theme.blue else theme.chipLine
    val bgColor = if (isActiveTurn) {
        lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.16f else 0.07f)
    } else {
        theme.surface
    }

    val capturedColor = color.opposite()
    val sortedCaptured = remember(capturedPieces) {
        capturedPieces.sortedByDescending { it.materialValue }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(if (isActiveTurn) 1.8.dp else 1.dp, borderColor),
        modifier = modifier.testTag(tagPrefix)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                // Piece color badge
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (color == ChessColor.WHITE) Color(0xFFFAFBFD) else Color(0xFF1F273D))
                        .border(
                            width = 2.dp,
                            color = if (isActiveTurn) theme.blue else theme.chipLine,
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (onlineConnected != null) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (onlineConnected) theme.green else theme.red)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleSmall,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isActiveTurn) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(theme.green)
                            )
                        }
                    }

                    // Captured pieces row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                        modifier = Modifier.height(18.dp)
                    ) {
                        if (sortedCaptured.isEmpty()) {
                            Text(
                                text = color.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.surfaceMutedText
                            )
                        } else {
                            sortedCaptured.take(10).forEach { capType ->
                                ChessPieceIcon(
                                    piece = com.example.chess.engine.ChessPiece(capturedColor, capType),
                                    pieceSet = pieceSet,
                                    showGlow = false,
                                    showShadow = false,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            if (materialAdvantage > 0) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "+$materialAdvantage",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.accessibleAccentOn(theme.green, bgColor),
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }

            if (timeControl.hasClock) {
                val isLow = timeRemainingMs <= 15_000L
                val clockBg = when {
                    isLow && isActiveTurn -> theme.red
                    isActiveTurn -> theme.blue
                    else -> theme.surfaceVariant
                }
                val clockFg = when {
                    isLow && isActiveTurn -> Color.White
                    isActiveTurn -> Color.White
                    else -> theme.surfaceText
                }
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = clockBg,
                    modifier = Modifier.testTag("${tagPrefix}_clock")
                ) {
                    Text(
                        text = formatChessClock(timeRemainingMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = clockFg,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChessControlButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val shape = RoundedCornerShape(16.dp)
    val bg = if (enabled) theme.surface else theme.surfaceVariant.copy(alpha = 0.65f)
    val fg = if (enabled) theme.accessibleAccentOn(accent, bg) else theme.surfaceMutedText.copy(alpha = 0.55f)
    val border = if (enabled) accent.copy(alpha = 0.42f) else theme.chipLine

    Surface(
        shape = shape,
        color = bg,
        border = BorderStroke(1.3.dp, border),
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun formatChessClock(timeMs: Long): String {
    val clamped = timeMs.coerceAtLeast(0L)
    if (clamped < 10_000L) {
        val secs = clamped / 1000L
        val tenths = (clamped % 1000L) / 100L
        return String.format(Locale.US, "0:%02d.%d", secs, tenths)
    }
    val totalSeconds = (clamped + 999L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
