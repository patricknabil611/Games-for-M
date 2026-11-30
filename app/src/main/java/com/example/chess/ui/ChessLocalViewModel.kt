package com.example.chess.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.LudoHapticsManager
import com.example.audio.SoundManager
import com.example.chess.engine.ChessBot
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessEngine
import com.example.chess.engine.ChessGameState
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessSideChoice
import com.example.chess.engine.ChessTimeControl
import com.example.chess.engine.PieceType
import com.example.chess.engine.Square
import com.example.engine.BotDifficulty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class ChessLocalMode(val displayName: String) {
    PASS_AND_PLAY("Pass & Play"),
    VS_BOT("vs Bot")
}

data class ChessPendingPromotion(
    val from: Square,
    val to: Square,
    val color: ChessColor,
    val viaDrag: Boolean = false
)

private data class ChessUndoSnapshot(
    val state: ChessGameState,
    val whiteTimeMs: Long,
    val blackTimeMs: Long
)

data class ChessLocalUiState(
    val mode: ChessLocalMode = ChessLocalMode.PASS_AND_PLAY,
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val sideChoice: ChessSideChoice = ChessSideChoice.WHITE,
    val humanColor: ChessColor = ChessColor.WHITE,
    val timeControl: ChessTimeControl = ChessTimeControl.NO_TIMER,
    val gameState: ChessGameState = ChessEngine.initialState(),
    val whiteTimeMs: Long = 0L,
    val blackTimeMs: Long = 0L,
    val selectedSquare: Square? = null,
    val legalMovesForSelected: List<ChessMove> = emptyList(),
    val pendingPromotion: ChessPendingPromotion? = null,
    val drawOfferFrom: ChessColor? = null,
    val resignConfirmFor: ChessColor? = null,
    val isBotThinking: Boolean = false,
    val canUndo: Boolean = false,
    val statusBanner: String? = null,
    val showGameOverDialog: Boolean = false,
    val moveAnimEvent: ChessMoveAnimEvent? = null,
    val captureBurstEvent: ChessCaptureBurstEvent? = null,
    val checkFlashEvent: ChessCheckFlashEvent? = null,
    val checkmateBurstEvent: ChessCheckmateBurstEvent? = null
) {
    val whitePlayerName: String
        get() = when (mode) {
            ChessLocalMode.PASS_AND_PLAY -> "White"
            ChessLocalMode.VS_BOT -> if (humanColor == ChessColor.WHITE) "You" else "${botDifficulty.displayName} Bot"
        }

    val blackPlayerName: String
        get() = when (mode) {
            ChessLocalMode.PASS_AND_PLAY -> "Black"
            ChessLocalMode.VS_BOT -> if (humanColor == ChessColor.BLACK) "You" else "${botDifficulty.displayName} Bot"
        }

    val interactiveColor: ChessColor?
        get() {
            if (gameState.isFinished || isBotThinking || pendingPromotion != null) return null
            return when (mode) {
                ChessLocalMode.PASS_AND_PLAY -> gameState.sideToMove
                ChessLocalMode.VS_BOT -> if (gameState.sideToMove == humanColor) humanColor else null
            }
        }
}

class ChessLocalViewModel(
    private val soundManager: SoundManager,
    private val hapticsManager: LudoHapticsManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChessLocalUiState())
    val uiState: StateFlow<ChessLocalUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<ChessUndoSnapshot>()
    private var clockJob: Job? = null
    private var botJob: Job? = null
    private var bannerJob: Job? = null
    private var eventSeq: Long = 0L
    private var lowTimeWarnedWhite = false
    private var lowTimeWarnedBlack = false
    @Volatile
    private var clockPaused = false

    fun startNewMatch(
        mode: ChessLocalMode,
        timeControl: ChessTimeControl,
        botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
        sideChoice: ChessSideChoice = ChessSideChoice.WHITE
    ) {
        clockJob?.cancel()
        botJob?.cancel()
        bannerJob?.cancel()
        undoStack.clear()
        lowTimeWarnedWhite = false
        lowTimeWarnedBlack = false
        clockPaused = false

        val resolvedHumanColor = when (sideChoice) {
            ChessSideChoice.WHITE -> ChessColor.WHITE
            ChessSideChoice.BLACK -> ChessColor.BLACK
            ChessSideChoice.RANDOM -> if (Random.nextBoolean()) ChessColor.WHITE else ChessColor.BLACK
        }

        val initial = ChessEngine.initialState()
        val initialMs = timeControl.initialTimeMs

        _uiState.value = ChessLocalUiState(
            mode = mode,
            botDifficulty = botDifficulty,
            sideChoice = sideChoice,
            humanColor = resolvedHumanColor,
            timeControl = timeControl,
            gameState = initial,
            whiteTimeMs = initialMs,
            blackTimeMs = initialMs
        )

        if (timeControl.hasClock) {
            startClockTicker()
        }
        if (mode == ChessLocalMode.VS_BOT && resolvedHumanColor == ChessColor.BLACK) {
            scheduleBotMove()
        }
    }

    fun rematch() {
        val current = _uiState.value
        startNewMatch(
            mode = current.mode,
            timeControl = current.timeControl,
            botDifficulty = current.botDifficulty,
            sideChoice = current.sideChoice
        )
    }

    fun setClockPaused(paused: Boolean) {
        clockPaused = paused
    }

    fun stopMatch() {
        clockPaused = true
        clockJob?.cancel()
        botJob?.cancel()
        bannerJob?.cancel()
        _uiState.update { it.copy(isBotThinking = false) }
    }

    fun onSquareTapped(square: Square) {
        val current = _uiState.value
        val allowed = current.interactiveColor ?: return
        val state = current.gameState

        val selected = current.selectedSquare
        if (selected != null) {
            if (selected == square) {
                clearSelection()
                return
            }
            val matching = current.legalMovesForSelected.filter { it.to == square }
            if (matching.isNotEmpty()) {
                executeOrPromote(matching, viaDrag = false)
                return
            }
        }

        val piece = state.pieceAt(square)
        if (piece != null && piece.color == allowed) {
            val moves = ChessEngine.legalMovesFrom(state, square)
            _uiState.update {
                it.copy(
                    selectedSquare = square,
                    legalMovesForSelected = moves
                )
            }
        } else {
            clearSelection()
        }
    }

    fun onSelectForDrag(square: Square) {
        val current = _uiState.value
        val allowed = current.interactiveColor ?: return
        val piece = current.gameState.pieceAt(square)
        if (piece != null && piece.color == allowed) {
            val moves = ChessEngine.legalMovesFrom(current.gameState, square)
            _uiState.update {
                it.copy(
                    selectedSquare = square,
                    legalMovesForSelected = moves
                )
            }
        }
    }

    fun onDragMoveAttempt(from: Square, to: Square) {
        val current = _uiState.value
        val allowed = current.interactiveColor ?: return
        val piece = current.gameState.pieceAt(from)
        if (piece == null || piece.color != allowed) {
            clearSelection()
            return
        }
        val matching = ChessEngine.legalMovesFrom(current.gameState, from).filter { it.to == to }
        if (matching.isNotEmpty()) {
            executeOrPromote(matching, viaDrag = true)
        } else {
            clearSelection()
        }
    }

    fun onPromotionPieceSelected(pieceType: PieceType) {
        val current = _uiState.value
        val pending = current.pendingPromotion ?: return
        val move = ChessEngine.legalMovesFrom(current.gameState, pending.from)
            .firstOrNull { it.to == pending.to && it.promotion == pieceType }
        _uiState.update { it.copy(pendingPromotion = null) }
        if (move != null) {
            commitMove(move, skipSlide = pending.viaDrag)
        }
    }

    fun dismissPromotionDialog() {
        _uiState.update { it.copy(pendingPromotion = null) }
    }

    fun undoMove() {
        val current = _uiState.value
        if (current.gameState.isFinished || undoStack.isEmpty()) return

        botJob?.cancel()

        val targetSnapshot = if (current.mode == ChessLocalMode.VS_BOT) {
            // Undo back to the human player's turn (2 plies if bot already replied, 1 ply if bot was thinking)
            var popped = undoStack.removeLast()
            while (popped.state.sideToMove != current.humanColor && undoStack.isNotEmpty()) {
                popped = undoStack.removeLast()
            }
            popped
        } else {
            undoStack.removeLast()
        }

        _uiState.update {
            it.copy(
                gameState = targetSnapshot.state,
                whiteTimeMs = targetSnapshot.whiteTimeMs,
                blackTimeMs = targetSnapshot.blackTimeMs,
                selectedSquare = null,
                legalMovesForSelected = emptyList(),
                pendingPromotion = null,
                drawOfferFrom = null,
                resignConfirmFor = null,
                isBotThinking = false,
                canUndo = undoStack.isNotEmpty(),
                moveAnimEvent = null,
                captureBurstEvent = null,
                checkFlashEvent = null,
                checkmateBurstEvent = null
            )
        }
        soundManager.playTokenMove()

        val after = _uiState.value
        if (after.mode == ChessLocalMode.VS_BOT && after.gameState.sideToMove != after.humanColor) {
            scheduleBotMove()
        }
    }

    fun requestDrawOffer() {
        val current = _uiState.value
        if (current.gameState.isFinished) return

        if (current.mode == ChessLocalMode.PASS_AND_PLAY) {
            _uiState.update { it.copy(drawOfferFrom = current.gameState.sideToMove) }
        } else {
            // In vs Bot mode, the bot evaluates whether accepting a draw makes sense
            val botColor = current.humanColor.opposite()
            val evalForSideToMove = ChessBot.evaluateForSideToMove(current.gameState)
            val botEval = if (current.gameState.sideToMove == botColor) evalForSideToMove else -evalForSideToMove
            val accepts = botEval <= -150 || (current.gameState.moveHistory.size >= 40 && botEval <= 40)
            if (accepts) {
                val drawn = ChessEngine.agreeDraw(current.gameState)
                finishGame(drawn)
            } else {
                showBanner("${current.botDifficulty.displayName} Bot declined the draw offer.")
            }
        }
    }

    fun respondDrawOffer(accept: Boolean) {
        val current = _uiState.value
        if (current.drawOfferFrom == null) return
        if (accept) {
            val drawn = ChessEngine.agreeDraw(current.gameState)
            _uiState.update { it.copy(drawOfferFrom = null) }
            finishGame(drawn)
        } else {
            _uiState.update { it.copy(drawOfferFrom = null) }
            showBanner("Draw offer declined.")
        }
    }

    fun requestResign() {
        val current = _uiState.value
        if (current.gameState.isFinished) return
        val resigningColor = when (current.mode) {
            ChessLocalMode.PASS_AND_PLAY -> current.gameState.sideToMove
            ChessLocalMode.VS_BOT -> current.humanColor
        }
        _uiState.update { it.copy(resignConfirmFor = resigningColor) }
    }

    fun confirmResign() {
        val current = _uiState.value
        val color = current.resignConfirmFor ?: return
        _uiState.update { it.copy(resignConfirmFor = null) }
        val resigned = ChessEngine.resign(current.gameState, color)
        finishGame(resigned)
    }

    fun cancelResign() {
        _uiState.update { it.copy(resignConfirmFor = null) }
    }

    fun dismissGameOverDialog() {
        _uiState.update { it.copy(showGameOverDialog = false) }
    }

    fun reopenGameOverDialog() {
        if (_uiState.value.gameState.isFinished) {
            _uiState.update { it.copy(showGameOverDialog = true) }
        }
    }

    private fun executeOrPromote(matchingMoves: List<ChessMove>, viaDrag: Boolean) {
        val isPromotion = matchingMoves.any { it.promotion != null }
        if (isPromotion) {
            val sample = matchingMoves.first()
            _uiState.update {
                it.copy(
                    pendingPromotion = ChessPendingPromotion(
                        from = sample.from,
                        to = sample.to,
                        color = it.gameState.sideToMove,
                        viaDrag = viaDrag
                    )
                )
            }
        } else {
            commitMove(matchingMoves.first(), skipSlide = viaDrag)
        }
    }

    private fun commitMove(move: ChessMove, skipSlide: Boolean) {
        val current = _uiState.value
        val prevState = current.gameState
        val movedSide = prevState.sideToMove
        val nextState = ChessEngine.applyMove(prevState, move) ?: return

        undoStack.addLast(
            ChessUndoSnapshot(
                state = prevState,
                whiteTimeMs = current.whiteTimeMs,
                blackTimeMs = current.blackTimeMs
            )
        )

        val inc = if (current.timeControl.hasClock && !nextState.isFinished) current.timeControl.incrementMs else 0L
        val nextWhiteMs = if (movedSide == ChessColor.WHITE) current.whiteTimeMs + inc else current.whiteTimeMs
        val nextBlackMs = if (movedSide == ChessColor.BLACK) current.blackTimeMs + inc else current.blackTimeMs

        val lastRecord = nextState.moveHistory.lastOrNull()
        val finalPieceAtDest = nextState.pieceAt(move.to) ?: lastRecord?.movedPiece
        val moveAnim = finalPieceAtDest?.let {
            ChessMoveAnimEvent(
                id = ++eventSeq,
                from = move.from,
                to = move.to,
                piece = it,
                skipSlide = skipSlide
            )
        }
        val captureEvent = lastRecord?.capturedSquare?.let { capSq ->
            ChessCaptureBurstEvent(id = ++eventSeq, square = capSq)
        }
        val checkEvent = if (nextState.inCheck) {
            ChessEngine.findKing(nextState.board, nextState.sideToMove)?.let { kingSq ->
                ChessCheckFlashEvent(id = ++eventSeq, kingSquare = kingSq)
            }
        } else {
            null
        }
        val finishedStatus = nextState.status as? ChessGameStatus.Finished
        val checkmateEvent = if (finishedStatus?.reason == ChessEndReason.CHECKMATE && finishedStatus.winner != null) {
            ChessCheckmateBurstEvent(id = ++eventSeq, winner = finishedStatus.winner)
        } else {
            null
        }

        // Audio + haptics feedback
        when {
            finishedStatus != null -> {
                soundManager.playWin()
                hapticsManager.vibrateWin()
            }
            captureEvent != null -> {
                soundManager.playCapture()
                hapticsManager.vibrateCapture()
            }
            checkEvent != null -> {
                soundManager.playTimerWarning()
                hapticsManager.vibrateDiceRoll()
            }
            else -> {
                soundManager.playTokenMove()
            }
        }

        if (finishedStatus != null) {
            clockJob?.cancel()
            botJob?.cancel()
        }

        _uiState.update {
            it.copy(
                gameState = nextState,
                whiteTimeMs = nextWhiteMs,
                blackTimeMs = nextBlackMs,
                selectedSquare = null,
                legalMovesForSelected = emptyList(),
                pendingPromotion = null,
                drawOfferFrom = null,
                isBotThinking = false,
                canUndo = undoStack.isNotEmpty() && !nextState.isFinished,
                showGameOverDialog = finishedStatus != null,
                moveAnimEvent = moveAnim,
                captureBurstEvent = captureEvent,
                checkFlashEvent = checkEvent,
                checkmateBurstEvent = checkmateEvent
            )
        }

        if (!nextState.isFinished && current.mode == ChessLocalMode.VS_BOT && nextState.sideToMove != current.humanColor) {
            scheduleBotMove()
        }
    }

    private fun scheduleBotMove() {
        botJob?.cancel()
        val snapshot = _uiState.value
        if (snapshot.gameState.isFinished) return

        _uiState.update { it.copy(isBotThinking = true, selectedSquare = null, legalMovesForSelected = emptyList()) }
        val difficulty = snapshot.botDifficulty
        val stateToSearch = snapshot.gameState

        botJob = viewModelScope.launch {
            val minThinkMs = when (difficulty) {
                BotDifficulty.EASY -> 440L
                BotDifficulty.MEDIUM -> 560L
                BotDifficulty.HARD -> 680L
            }
            val startNanos = System.nanoTime()
            val chosen = withContext(Dispatchers.Default) {
                ChessBot.chooseMove(stateToSearch, difficulty)
            }
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            val remainingDelay = (minThinkMs - elapsedMs).coerceAtLeast(0L)
            if (remainingDelay > 0L) {
                delay(remainingDelay)
            }

            val latest = _uiState.value
            if (!isActive || latest.gameState.isFinished || latest.gameState.sideToMove == latest.humanColor) {
                _uiState.update { it.copy(isBotThinking = false) }
                return@launch
            }
            if (chosen != null) {
                commitMove(chosen, skipSlide = false)
            } else {
                _uiState.update { it.copy(isBotThinking = false) }
            }
        }
    }

    private fun startClockTicker() {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            var lastTickNanos = System.nanoTime()
            while (isActive) {
                delay(100L)
                val nowNanos = System.nanoTime()
                val deltaMs = ((nowNanos - lastTickNanos) / 1_000_000L).coerceIn(0L, 1_000L)
                lastTickNanos = nowNanos

                val cur = _uiState.value
                if (!cur.timeControl.hasClock || cur.gameState.isFinished) {
                    break
                }
                if (clockPaused) continue

                if (cur.gameState.sideToMove == ChessColor.WHITE) {
                    val nextMs = (cur.whiteTimeMs - deltaMs).coerceAtLeast(0L)
                    if (nextMs <= 10_000L && !lowTimeWarnedWhite && nextMs > 0L) {
                        lowTimeWarnedWhite = true
                        soundManager.playTimerWarning()
                    }
                    if (nextMs == 0L) {
                        _uiState.update { it.copy(whiteTimeMs = 0L) }
                        finishGame(ChessEngine.flagTimeout(cur.gameState, ChessColor.WHITE))
                        break
                    } else {
                        _uiState.update { it.copy(whiteTimeMs = nextMs) }
                    }
                } else {
                    val nextMs = (cur.blackTimeMs - deltaMs).coerceAtLeast(0L)
                    if (nextMs <= 10_000L && !lowTimeWarnedBlack && nextMs > 0L) {
                        lowTimeWarnedBlack = true
                        soundManager.playTimerWarning()
                    }
                    if (nextMs == 0L) {
                        _uiState.update { it.copy(blackTimeMs = 0L) }
                        finishGame(ChessEngine.flagTimeout(cur.gameState, ChessColor.BLACK))
                        break
                    } else {
                        _uiState.update { it.copy(blackTimeMs = nextMs) }
                    }
                }
            }
        }
    }

    private fun finishGame(finishedState: ChessGameState) {
        clockJob?.cancel()
        botJob?.cancel()
        soundManager.playWin()
        hapticsManager.vibrateWin()
        _uiState.update {
            it.copy(
                gameState = finishedState,
                selectedSquare = null,
                legalMovesForSelected = emptyList(),
                pendingPromotion = null,
                drawOfferFrom = null,
                resignConfirmFor = null,
                isBotThinking = false,
                canUndo = false,
                showGameOverDialog = true
            )
        }
    }

    private fun clearSelection() {
        _uiState.update { it.copy(selectedSquare = null, legalMovesForSelected = emptyList()) }
    }

    private fun showBanner(message: String) {
        bannerJob?.cancel()
        _uiState.update { it.copy(statusBanner = message) }
        bannerJob = viewModelScope.launch {
            delay(3_000L)
            _uiState.update { it.copy(statusBanner = null) }
        }
    }

    override fun onCleared() {
        clockJob?.cancel()
        botJob?.cancel()
        bannerJob?.cancel()
        super.onCleared()
    }

    class Factory(
        private val soundManager: SoundManager,
        private val hapticsManager: LudoHapticsManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChessLocalViewModel(soundManager, hapticsManager) as T
        }
    }
}
