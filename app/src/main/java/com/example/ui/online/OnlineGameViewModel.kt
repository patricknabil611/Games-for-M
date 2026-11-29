package com.example.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.LudoHapticsManager
import com.example.audio.SoundManager
import com.example.data.MatchHistoryRepository
import com.example.diagnostics.CrashLogManager
import com.example.engine.GameModeId
import com.example.engine.GameState
import com.example.engine.LegalMove
import com.example.engine.LudoBoardGeometry
import com.example.engine.LudoEngine
import com.example.engine.NextRollType
import com.example.engine.PlayerColor
import com.example.engine.PlayerSetup
import com.example.engine.PowerUpType
import com.example.engine.RuleSetRegistry
import com.example.engine.StuckStateRecoveryAction
import com.example.engine.Token
import com.example.engine.TokenRef
import com.example.engine.TurnEndRevealReason
import com.example.engine.TurnPhase
import com.example.engine.TurnStateMachine
import com.example.engine.TurnTimerController
import com.example.engine.TurnTransitionEvent
import com.example.online.OnlineActionType
import com.example.online.OnlineProfileAndLeaderboardRepository
import com.example.online.OnlineRoom
import com.example.online.OnlineRoomRepository
import com.example.online.RoomStatus
import com.example.online.friendlyNetworkErrorMessage
import com.example.online.unwrapFirestoreError
import com.example.ui.game.CaptureBurstState
import com.example.ui.game.CelebrationSequenceHelper
import com.example.ui.game.ChaosAnnouncementState
import com.example.ui.game.DiceCube3DEngine
import com.example.ui.game.FlyingCapturedToken
import com.example.ui.game.GameUiState
import com.example.ui.game.PowerUpBannerState
import com.example.ui.game.PowerUpTargetingState
import com.example.ui.game.TokenMoveOptionResolver
import com.example.ui.game.TopToastMessage
import com.example.ui.game.TopToastTone
import com.example.ui.game.TURN_TRANSITION_DELAY_MS
import com.example.ui.game.TurnTransitionBannerState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnlineRematchUi(
    val roomCode: String,
    val votedCount: Int,
    val totalRemainingHumans: Int,
    val myVoted: Boolean,
    val isSubmitting: Boolean
)

data class OnlineGameWrapperState(
    val room: OnlineRoom? = null,
    val gameUiState: GameUiState = GameUiState(
        gameState = LudoEngine().createGame(
            listOf(
                PlayerSetup(0, "Player 1", PlayerColor.RED),
                PlayerSetup(1, "Player 2", PlayerColor.YELLOW)
            )
        )
    ),
    val localColor: PlayerColor? = null,
    val isLocalPlayersTurn: Boolean = false,
    val isRoomClosed: Boolean = false,
    val isSubmittingAction: Boolean = false,
    val errorMessage: String? = null,
    val rematchUi: OnlineRematchUi? = null
)

/**
 * Auth-scoped ViewModel (keyed by uid + roomCode) driving synchronized online Ludo v2.1 gameplay.
 * Firestore `/rooms/{roomCode}` is the single source of truth; all clients replay matching
 * single-die roll stacking, hop, Magic item, Master unlock, and capture animations whenever `turnSeq` advances.
 */
class OnlineGameViewModel(
    private val uid: String,
    private val roomCode: String,
    private val myNickname: String,
    private val roomRepo: OnlineRoomRepository,
    private val profileRepo: OnlineProfileAndLeaderboardRepository,
    private val soundManager: SoundManager,
    private val hapticsManager: LudoHapticsManager,
    private val matchHistoryRepo: MatchHistoryRepository? = null,
    private val crashLogger: (Throwable, String) -> Unit = { _, _ -> }
) : ViewModel() {

    private fun exceptionHandler(source: String): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            crashLogger(throwable, source)
            _state.update {
                it.copy(
                    isSubmittingAction = false,
                    gameUiState = it.gameUiState.copy(
                        isDiceRolling = false,
                        isAnimatingMove = false,
                        animatingToken = null,
                        turnTransitionOverlay = null
                    )
                )
            }
        }

    private val _state = MutableStateFlow(OnlineGameWrapperState())
    val state: StateFlow<OnlineGameWrapperState> = _state.asStateFlow()

    private data class PendingOnlineFollowUp(
        val tokenColor: PlayerColor,
        val tokenId: Int,
        val dieSlotId: Int,
        val dieValueUsed: Int,
        val afterTurnSeq: Int
    )

    private var lastObservedTurnSeq: Int = -1
    private var lastObservedRollSeq: Int = -1
    private var lastTimedStartMs: Long = 0L
    private var recordedFinishedTurnSeq: Int = -1
    private var isRevealingTurnPass: Boolean = false
    private val turnStateMachine: TurnStateMachine = TurnStateMachine()

    @Volatile
    private var animationSpeedMultiplier: Float = 1.0f

    fun updateAnimationSpeedMultiplier(multiplier: Float) {
        animationSpeedMultiplier = multiplier.coerceIn(0.4f, 2.0f)
    }

    private fun scaleAnimMs(baseMs: Long, minMs: Long = 16L): Long =
        kotlin.math.round(baseMs * animationSpeedMultiplier.toDouble()).toLong().coerceAtLeast(minMs)

    private suspend fun runTimeBasedAnimation(
        baseDurationMs: Long,
        onProgress: (Float) -> Unit
    ) {
        val totalMs = scaleAnimMs(baseDurationMs).coerceAtLeast(16L)
        val startNs = System.nanoTime()
        var elapsedVirtualMs = 0L
        val tickMs = 8L
        while (elapsedVirtualMs < totalMs) {
            val realElapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            val effectiveMs = maxOf(elapsedVirtualMs, realElapsedMs)
            val t = (effectiveMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            onProgress(t)
            if (effectiveMs >= totalMs) break
            val sleepMs = minOf(tickMs, (totalMs - effectiveMs).coerceAtLeast(1L))
            delay(sleepMs)
            elapsedVirtualMs += sleepMs
        }
        onProgress(1f)
    }
    private val turnTimer: TurnTimerController = TurnTimerController()
    private var powerUpBannerCounter: Int = 0
    private var topToastCounter: Int = 0
    private var celebrationCounter: Int = 0
    private var turnTransitionCounter: Int = 0
    private val pendingFollowUpMoves: MutableList<PendingOnlineFollowUp> = mutableListOf()

    private var animationJob: Job? = null
    private var botCoordinatorJob: Job? = null
    private var autoSingleMoveJob: Job? = null
    private var bannerJob: Job? = null
    private var powerUpBannerJob: Job? = null
    private var topToastJob: Job? = null
    private var timerLoopJob: Job? = null
    private var heartbeatJob: Job? = null

    init {
        startRoomListener()
        startTurnAndMatchTimerLoop()
        startHeartbeatLoop()
    }

    private fun startRoomListener() {
        viewModelScope.launch(exceptionHandler("startRoomListener")) {
            roomRepo.observeRoom(roomCode)
                .catch { error ->
                    val root = unwrapFirestoreError(error)
                    if (error is CancellationException) {
                        throw error
                    } else if (root is FirebaseFirestoreException) {
                        _state.update {
                            it.copy(
                                errorMessage = friendlyNetworkErrorMessage(
                                    error,
                                    "Connection interrupted. Reconnecting..."
                                )
                            )
                        }
                    }
                }
                .collect { room ->
                    if (room == null || room.status == RoomStatus.CLOSED) {
                        _state.update { it.copy(room = room, isRoomClosed = true) }
                        return@collect
                    }
                    onRoomUpdated(room)
                }
        }
    }

    private fun onRoomUpdated(room: OnlineRoom) {
        val prevRoom = _state.value.room
        val newGameState = room.gameState ?: return
        CrashLogManager.updateGameState(newGameState)
        val localSeat = room.seatForUid(uid)
        val localColor = localSeat?.color
        val activeColor = newGameState.activePlayer.color
        val activeSeat = room.seatForColor(activeColor)
        val isLocalTurn = room.status == RoomStatus.PLAYING &&
            localSeat != null &&
            localSeat.color == activeColor &&
            !localSeat.isEffectiveBot &&
            !newGameState.isMatchFinished

        val remainingHumans = room.seats.filter { it.uid in room.memberUids }
        val rematchUi = if (room.status == RoomStatus.FINISHED) {
            OnlineRematchUi(
                roomCode = room.roomCode,
                votedCount = remainingHumans.count { it.rematchVoted },
                totalRemainingHumans = remainingHumans.size.coerceAtLeast(1),
                myVoted = localSeat?.rematchVoted == true,
                isSubmitting = false
            )
        } else null

        if (room.status == RoomStatus.PLAYING && (prevRoom == null || prevRoom.status != RoomStatus.PLAYING)) {
            lastTimedStartMs = room.updatedAt?.toDate()?.time ?: System.currentTimeMillis()
            recordedFinishedTurnSeq = -1
        }

        val turnAdvanced = room.turnSeq != lastObservedTurnSeq
        val rollAdvanced = room.rollSeq != lastObservedRollSeq
        val prevState = prevRoom?.gameState
        val isRematchRestart = room.status == RoomStatus.PLAYING && prevRoom?.status == RoomStatus.FINISHED

        val isTurnPassRollReveal = turnAdvanced &&
            rollAdvanced &&
            (room.lastActionType == OnlineActionType.ROLL || room.lastActionType == OnlineActionType.TIMEOUT) &&
            prevState != null &&
            prevState.phase == TurnPhase.AWAITING_ROLL &&
            !newGameState.isMatchFinished &&
            newGameState.phase == TurnPhase.AWAITING_ROLL &&
            newGameState.activePlayerIndex != prevState.activePlayerIndex

        val isTurnPassMoveReveal = turnAdvanced &&
            room.lastActionType == OnlineActionType.MOVE &&
            prevState != null &&
            !newGameState.isMatchFinished &&
            newGameState.phase == TurnPhase.AWAITING_ROLL &&
            newGameState.activePlayerIndex != prevState.activePlayerIndex

        val isAnyTurnPassReveal = isTurnPassRollReveal || isTurnPassMoveReveal

        val isInitialObservation = prevRoom == null || prevRoom.status != RoomStatus.PLAYING
        val nowMs = System.currentTimeMillis()
        var resetTimerSnapshot: com.example.engine.TurnTimerSnapshot? = null

        if (isTurnPassRollReveal) {
            isRevealingTurnPass = true
            val isTripleSix = room.lastActionSummary.contains("3 sixes", ignoreCase = true) ||
                room.lastActionSummary.contains("three 6s", ignoreCase = true)
            turnStateMachine.onEvent(
                TurnTransitionEvent.RevealTurnEndStarted(
                    state = prevState,
                    reason = if (isTripleSix) TurnEndRevealReason.TRIPLE_SIX else TurnEndRevealReason.NO_LEGAL_MOVES,
                    nowMs = nowMs
                )
            )
            resetTimerSnapshot = turnTimer.resetForTurn(
                turnKey = room.turnSeq.toLong(),
                totalSeconds = room.turnTimerSeconds
            )
        } else if (isTurnPassMoveReveal) {
            isRevealingTurnPass = true
            turnStateMachine.onEvent(
                TurnTransitionEvent.MoveAnimationStarted(
                    state = prevState,
                    nowMs = nowMs
                )
            )
            resetTimerSnapshot = turnTimer.resetForTurn(
                turnKey = room.turnSeq.toLong(),
                totalSeconds = room.turnTimerSeconds
            )
        } else if (turnAdvanced) {
            isRevealingTurnPass = false
            turnStateMachine.onEvent(
                if (isInitialObservation) {
                    TurnTransitionEvent.MatchStarted(newGameState, nowMs)
                } else {
                    TurnTransitionEvent.StateCommitted(newGameState, nowMs)
                }
            )
            val initialElapsedMs = TurnTimerController.computeInitialElapsedMsForOnlineTurn(
                turnStartedAtServerMs = room.turnStartedAt?.toDate()?.time,
                nowMs = nowMs,
                totalSeconds = room.turnTimerSeconds,
                isInitialJoinOrReconnect = isInitialObservation
            )
            resetTimerSnapshot = turnTimer.resetForTurn(
                turnKey = room.turnSeq.toLong(),
                totalSeconds = room.turnTimerSeconds,
                elapsedAlreadyMs = initialElapsedMs
            )
        }

        val detectedCelebration = if (turnAdvanced && prevState != null) {
            CelebrationSequenceHelper.detectAllFourTokensHome(
                prevState = prevState,
                nextState = newGameState,
                nextTriggerKey = celebrationCounter + 1
            )?.also {
                celebrationCounter += 1
                soundManager.playWin()
                hapticsManager.vibrateWin()
            }
        } else null

        val pendingBombTargeting = if (isLocalTurn && !isRevealingTurnPass && newGameState.phase == TurnPhase.AWAITING_BOMB_PLACEMENT) {
            newGameState.powerUpState.pendingBombPlacement?.let {
                PowerUpTargetingState.BombPlacement(it.validTrackIndices.toSet())
            }
        } else null

        _state.update { current ->
            // Preserve the active turn-pass reveal snapshot if a heartbeat arrives mid-reveal
            if (!turnAdvanced && isRevealingTurnPass) {
                return@update current.copy(
                    room = room,
                    localColor = localColor,
                    isLocalPlayersTurn = false,
                    isRoomClosed = false,
                    rematchUi = rematchUi
                )
            }

            if (isTurnPassRollReveal) {
                val basePrev = prevState
                val isTripleSix = room.lastActionSummary.contains("3 sixes", ignoreCase = true) ||
                    room.lastActionSummary.contains("three 6s", ignoreCase = true)
                val finalFace = newGameState.lastDiceValue ?: newGameState.lastRawDiceValue ?: 6
                val finalSecond = if (isTripleSix) null else newGameState.lastSecondDiceValue
                val revealSummary = room.lastActionSummary.ifBlank { newGameState.lastEventMessage }
                val revealState = basePrev.copy(
                    phase = if (isTripleSix) TurnPhase.TURN_CANCELLED_TRIPLE_SIX else TurnPhase.NO_LEGAL_MOVES,
                    lastDiceValue = finalFace,
                    lastRawDiceValue = newGameState.lastRawDiceValue ?: finalFace,
                    lastSecondDiceValue = finalSecond,
                    rolledDice = listOfNotNull(finalFace, finalSecond),
                    dicePool = emptyList(),
                    remainingDice = emptyList(),
                    selectedDieId = null,
                    selectedDieValue = null,
                    legalMoves = emptyList(),
                    consecutiveSixes = if (isTripleSix) 3 else basePrev.consecutiveSixes,
                    lastEventMessage = revealSummary
                )
                return@update current.copy(
                    room = room,
                    gameUiState = current.gameUiState.copy(
                        gameState = revealState,
                        powerUpTargeting = null,
                        turnTransitionOverlay = null,
                        remainingSeconds = resetTimerSnapshot?.remainingSeconds ?: current.gameUiState.remainingSeconds,
                        timerProgress = resetTimerSnapshot?.progress ?: current.gameUiState.timerProgress,
                        displayedDiceValue = finalFace,
                        displayedSecondDiceValue = finalSecond
                    ),
                    localColor = localColor,
                    isLocalPlayersTurn = false,
                    isRoomClosed = false,
                    rematchUi = rematchUi
                )
            }

            if (isTurnPassMoveReveal) {
                val basePrev = prevState
                val diceValues = basePrev.rolledDice.ifEmpty {
                    listOfNotNull(basePrev.lastDiceValue, basePrev.lastSecondDiceValue)
                }
                val revealDisplayState = newGameState.copy(
                    activePlayerIndex = basePrev.activePlayerIndex,
                    phase = TurnPhase.NO_LEGAL_MOVES,
                    rolledDice = diceValues,
                    lastDiceValue = basePrev.lastDiceValue ?: diceValues.firstOrNull(),
                    lastSecondDiceValue = basePrev.lastSecondDiceValue ?: diceValues.getOrNull(1),
                    legalMoves = emptyList(),
                    lastEventMessage = "Turn complete · Next: ${newGameState.activePlayer.nickname}"
                )
                return@update current.copy(
                    room = room,
                    gameUiState = current.gameUiState.copy(
                        gameState = revealDisplayState,
                        powerUpTargeting = null,
                        turnTransitionOverlay = null,
                        remainingSeconds = resetTimerSnapshot?.remainingSeconds ?: current.gameUiState.remainingSeconds,
                        timerProgress = resetTimerSnapshot?.progress ?: current.gameUiState.timerProgress,
                        displayedDiceValue = basePrev.lastDiceValue ?: current.gameUiState.displayedDiceValue,
                        displayedSecondDiceValue = basePrev.lastSecondDiceValue,
                        allTokensHomeCelebration = detectedCelebration ?: current.gameUiState.allTokensHomeCelebration
                    ),
                    localColor = localColor,
                    isLocalPlayersTurn = false,
                    isRoomClosed = false,
                    rematchUi = rematchUi
                )
            }

            val prevSlotId = current.gameUiState.gameState.selectedDieId
            val playableSlotIds = newGameState.playableDiceSlots().map { it.id }.toSet()
            val mergedGameState = when {
                !turnAdvanced &&
                    newGameState.phase == TurnPhase.AWAITING_MOVE &&
                    prevSlotId != null && prevSlotId in playableSlotIds -> {
                    val slotVal = newGameState.playableDiceSlots().firstOrNull { it.id == prevSlotId }?.value
                    newGameState.copy(selectedDieId = prevSlotId, selectedDieValue = slotVal ?: newGameState.selectedDieValue)
                }
                !turnAdvanced &&
                    newGameState.phase == TurnPhase.AWAITING_MOVE &&
                    current.gameUiState.gameState.selectedDieValue in newGameState.playableDiceValues() -> {
                    newGameState.copy(selectedDieValue = current.gameUiState.gameState.selectedDieValue)
                }
                else -> newGameState
            }
            val nextCelebration = when {
                detectedCelebration != null -> detectedCelebration
                isRematchRestart -> null
                else -> current.gameUiState.allTokensHomeCelebration
            }
            val shouldClearRolling = turnAdvanced && !(room.lastActionType == OnlineActionType.ROLL && rollAdvanced)
            val nextGameUi = current.gameUiState.copy(
                gameState = mergedGameState,
                isDiceRolling = if (shouldClearRolling) false else current.gameUiState.isDiceRolling,
                powerUpTargeting = pendingBombTargeting,
                remainingSeconds = resetTimerSnapshot?.remainingSeconds ?: current.gameUiState.remainingSeconds,
                timerProgress = resetTimerSnapshot?.progress ?: current.gameUiState.timerProgress,
                displayedDiceValue = mergedGameState.lastDiceValue
                    ?: mergedGameState.lastRawDiceValue
                    ?: current.gameUiState.displayedDiceValue,
                displayedSecondDiceValue = if (mergedGameState.nextRollType == NextRollType.BONUS_SINGLE) {
                    null
                } else {
                    mergedGameState.lastSecondDiceValue ?: 6
                },
                allTokensHomeCelebration = nextCelebration
            )
            current.copy(
                room = room,
                gameUiState = nextGameUi,
                localColor = localColor,
                isLocalPlayersTurn = isLocalTurn,
                isRoomClosed = false,
                rematchUi = rematchUi
            )
        }

        if (turnAdvanced) {
            lastObservedTurnSeq = room.turnSeq
            triggerSyncedAnimations(
                room = room,
                prevState = prevState,
                newState = newGameState,
                rollAdvanced = rollAdvanced,
                isTurnPassRollReveal = isTurnPassRollReveal,
                isTurnPassMoveReveal = isTurnPassMoveReveal
            )
        }
        if (rollAdvanced) {
            lastObservedRollSeq = room.rollSeq
        }

        if (room.status == RoomStatus.FINISHED && recordedFinishedTurnSeq != room.turnSeq) {
            recordedFinishedTurnSeq = room.turnSeq
            if (detectedCelebration == null) {
                soundManager.playWin()
                hapticsManager.vibrateWin()
            }
            recordStatsIfParticipant(newGameState, localColor)
        }

        // Execute queued follow-up step(s) of a combined chip (e.g. [6+6+5]) once turnSeq advances
        val queued = pendingFollowUpMoves.firstOrNull()
        if (queued != null && room.turnSeq > queued.afterTurnSeq) {
            pendingFollowUpMoves.removeAt(0)
            if (isLocalTurn && newGameState.phase == TurnPhase.AWAITING_MOVE) {
                val matchingNext = (if (queued.dieSlotId >= 0) {
                    newGameState.legalMoves.firstOrNull {
                        it.color == queued.tokenColor &&
                            it.includesToken(queued.tokenId) &&
                            it.dieSlotId == queued.dieSlotId
                    }
                } else null) ?: newGameState.legalMoves.firstOrNull {
                    it.color == queued.tokenColor &&
                        it.includesToken(queued.tokenId) &&
                        it.dieValueUsed == queued.dieValueUsed
                }
                if (matchingNext != null) {
                    val expectedSeq = room.turnSeq
                    if (pendingFollowUpMoves.isNotEmpty()) {
                        val nextFirst = pendingFollowUpMoves[0]
                        pendingFollowUpMoves[0] = nextFirst.copy(afterTurnSeq = expectedSeq)
                    }
                    autoSingleMoveJob?.cancel()
                    autoSingleMoveJob = viewModelScope.launch(exceptionHandler("followUpMove")) {
                        delay(260L)
                        val latest = _state.value.room ?: return@launch
                        if (latest.turnSeq == expectedSeq && latest.status == RoomStatus.PLAYING) {
                            roomRepo.submitTokenMove(
                                roomCode = roomCode,
                                actorUid = uid,
                                expectedTurnSeq = expectedSeq,
                                tokenColor = matchingNext.color,
                                tokenId = matchingNext.tokenId,
                                dieValueUsed = matchingNext.dieValueUsed,
                                dieSlotId = matchingNext.dieSlotId.takeIf { it >= 0 },
                                asBotCoordinator = false
                            )
                        }
                    }
                    return
                } else {
                    pendingFollowUpMoves.clear()
                }
            } else {
                pendingFollowUpMoves.clear()
            }
        }

        // Auto-move only AFTER the dice roll animation finishes and players can clearly see what rolled
        autoSingleMoveJob?.cancel()
        val autoMove = if (isLocalTurn && !isRevealingTurnPass) TokenMoveOptionResolver.findAutoMove(newGameState) else null
        if (autoMove != null) {
            val expectedSeq = room.turnSeq
            val autoDelayMs = if (room.lastActionType == OnlineActionType.ROLL && rollAdvanced) {
                DiceCube3DEngine.scaledRollDurationMs(animationSpeedMultiplier).toLong() + 1250L
            } else {
                900L
            }
            autoSingleMoveJob = viewModelScope.launch(exceptionHandler("autoSingleMove")) {
                delay(autoDelayMs)
                val currentSnap = _state.value
                val latest = currentSnap.room ?: return@launch
                if (latest.turnSeq == expectedSeq &&
                    latest.status == RoomStatus.PLAYING &&
                    !currentSnap.gameUiState.isDiceRolling &&
                    !currentSnap.gameUiState.isAnimatingMove &&
                    !isRevealingTurnPass
                ) {
                    roomRepo.submitTokenMove(
                        roomCode = roomCode,
                        actorUid = uid,
                        expectedTurnSeq = expectedSeq,
                        tokenColor = autoMove.color,
                        tokenId = autoMove.tokenId,
                        dieValueUsed = autoMove.dieValueUsed,
                        dieSlotId = autoMove.dieSlotId.takeIf { it >= 0 },
                        asBotCoordinator = false
                    )
                }
            }
        }

        // Schedule deterministic Bot coordinator step (wait past roll reveal so humans can read every roll)
        botCoordinatorJob?.cancel()
        if (room.status == RoomStatus.PLAYING &&
            !newGameState.isMatchFinished &&
            activeSeat?.isEffectiveBot == true &&
            room.isBotCoordinator(uid)
        ) {
            val expectedSeq = room.turnSeq
            val botDelayMs = when {
                isTurnPassRollReveal -> 3000L
                isTurnPassMoveReveal -> 2900L
                room.lastActionType == OnlineActionType.ROLL && rollAdvanced -> 1900L
                else -> 1350L
            }
            botCoordinatorJob = viewModelScope.launch(exceptionHandler("botCoordinator")) {
                delay(botDelayMs)
                val latest = _state.value.room ?: return@launch
                if (latest.turnSeq == expectedSeq && latest.status == RoomStatus.PLAYING) {
                    roomRepo.executeBotStep(
                        roomCode = roomCode,
                        coordinatorUid = uid,
                        expectedTurnSeq = expectedSeq
                    )
                }
            }
        }
    }

    private fun triggerSyncedAnimations(
        room: OnlineRoom,
        prevState: GameState?,
        newState: GameState,
        rollAdvanced: Boolean,
        isTurnPassRollReveal: Boolean,
        isTurnPassMoveReveal: Boolean
    ) {
        val isAnyTurnPassReveal = isTurnPassRollReveal || isTurnPassMoveReveal
        animationJob?.cancel()
        animationJob = viewModelScope.launch(exceptionHandler("triggerSyncedAnimations")) {
            try {
                when {
                    room.lastActionType == OnlineActionType.ROLL ||
                        (room.lastActionType == OnlineActionType.TIMEOUT && isTurnPassRollReveal) -> {
                        if (rollAdvanced) {
                            val isTripleSix = newState.phase == TurnPhase.TURN_CANCELLED_TRIPLE_SIX ||
                                room.lastActionSummary.contains("3 sixes", ignoreCase = true) ||
                                room.lastActionSummary.contains("three 6s", ignoreCase = true)
                            val finalFace = newState.lastDiceValue ?: newState.lastRawDiceValue ?: 6
                            val finalSecond = if (isTripleSix) null else newState.lastSecondDiceValue
                            soundManager.playDiceRoll()
                            hapticsManager.vibrateDiceRoll()
                            turnStateMachine.onEvent(
                                TurnTransitionEvent.RollAnimationStarted(
                                    state = _state.value.gameUiState.gameState,
                                    nowMs = System.currentTimeMillis()
                                )
                            )
                            _state.update {
                                it.copy(
                                    gameUiState = it.gameUiState.copy(
                                        isDiceRolling = true,
                                        displayedDiceValue = finalFace,
                                        displayedSecondDiceValue = finalSecond,
                                        diceRollTrigger = it.gameUiState.diceRollTrigger + 1
                                    )
                                )
                            }
                            delay(DiceCube3DEngine.scaledRollDurationMs(animationSpeedMultiplier).toLong() + 30L)
                            _state.update {
                                it.copy(
                                    gameUiState = it.gameUiState.copy(
                                        isDiceRolling = false,
                                        displayedDiceValue = finalFace,
                                        displayedSecondDiceValue = finalSecond
                                    )
                                )
                            }
                            if (isTurnPassRollReveal) {
                                turnStateMachine.onEvent(
                                    TurnTransitionEvent.RevealTurnEndStarted(
                                        state = _state.value.gameUiState.gameState,
                                        reason = if (isTripleSix) TurnEndRevealReason.TRIPLE_SIX else TurnEndRevealReason.NO_LEGAL_MOVES,
                                        nowMs = System.currentTimeMillis()
                                    )
                                )
                                val currentActor = prevState?.activePlayer ?: _state.value.gameUiState.gameState.activePlayer
                                val diceList = if (isTripleSix) {
                                    listOf(6, 6, 6)
                                } else {
                                    listOfNotNull(finalFace, finalSecond)
                                }
                                val reasonText = when {
                                    isTripleSix -> "3 sixes – turn lost!"
                                    room.lastActionSummary.contains("No 6!", ignoreCase = true) -> "No 6!"
                                    else -> "No legal moves!"
                                }
                                val transitionMs = scaleAnimMs(TURN_TRANSITION_DELAY_MS, minMs = 600L)
                                turnTransitionCounter += 1
                                val banner = TurnTransitionBannerState(
                                    currentPlayerName = currentActor.nickname,
                                    currentPlayerColor = currentActor.color,
                                    diceValues = diceList,
                                    reasonText = reasonText,
                                    nextPlayerName = newState.activePlayer.nickname,
                                    nextPlayerColor = newState.activePlayer.color,
                                    isTripleSix = isTripleSix,
                                    durationMs = transitionMs,
                                    triggerKey = turnTransitionCounter
                                )
                                _state.update {
                                    it.copy(
                                        gameUiState = it.gameUiState.copy(
                                            turnTransitionOverlay = banner
                                        )
                                    )
                                }
                                delay(transitionMs)
                            } else if (isTripleSix) {
                                showTopToast(
                                    text = room.lastActionSummary.ifBlank { "3 sixes – turn lost!" },
                                    tone = TopToastTone.TRIPLE_SIX,
                                    durationMs = 2400L
                                )
                            } else if (newState.phase == TurnPhase.AWAITING_ROLL &&
                                newState.nextRollType == NextRollType.BONUS_SINGLE
                            ) {
                                showTopToast(
                                    text = "Bonus roll! Tap the die",
                                    tone = TopToastTone.NEUTRAL,
                                    durationMs = 1500L
                                )
                            }
                        }
                    }

                    room.lastActionType == OnlineActionType.DOUBLE_DICE -> {
                        soundManager.playPowerUpActivate(PowerUpType.DOUBLE_DICE)
                        hapticsManager.vibratePowerUpActivate(PowerUpType.DOUBLE_DICE)
                        showTopToast(
                            room.lastActionSummary.ifBlank { "Double Dice activated!" },
                            TopToastTone.MAGIC_DOUBLE
                        )
                    }

                    room.lastActionType == OnlineActionType.MOVE -> {
                        val movedColor = room.lastMovedColor
                        val tokenId = room.lastMovedTokenId
                        val fromP = room.lastMovedFromProgress
                        val toP = room.lastMovedToProgress
                        if (movedColor != null && tokenId in 0..3 && fromP >= -1 && toP >= 0) {
                            turnStateMachine.onEvent(
                                TurnTransitionEvent.MoveAnimationStarted(newState, System.currentTimeMillis())
                            )
                            animateSyncedHop(movedColor, tokenId, fromP, toP)
                        }
                        if (prevState != null) {
                            detectAndPlayMoveFeedback(prevState, newState, room)
                        }
                        if (isTurnPassMoveReveal && prevState != null) {
                            turnStateMachine.onEvent(
                                TurnTransitionEvent.RevealTurnEndStarted(
                                    state = _state.value.gameUiState.gameState,
                                    reason = TurnEndRevealReason.TURN_COMPLETE,
                                    nowMs = System.currentTimeMillis()
                                )
                            )
                            val diceValues = prevState.rolledDice.ifEmpty {
                                listOfNotNull(prevState.lastDiceValue, prevState.lastSecondDiceValue)
                            }
                            val transitionMs = scaleAnimMs(TURN_TRANSITION_DELAY_MS, minMs = 600L)
                            turnTransitionCounter += 1
                            val banner = TurnTransitionBannerState(
                                currentPlayerName = prevState.activePlayer.nickname,
                                currentPlayerColor = prevState.activePlayer.color,
                                diceValues = diceValues,
                                reasonText = "Turn complete",
                                nextPlayerName = newState.activePlayer.nickname,
                                nextPlayerColor = newState.activePlayer.color,
                                isTripleSix = false,
                                durationMs = transitionMs,
                                triggerKey = turnTransitionCounter
                            )
                            _state.update {
                                it.copy(
                                    gameUiState = it.gameUiState.copy(
                                        isAnimatingMove = false,
                                        animatingToken = null,
                                        hopScale = 1f,
                                        turnTransitionOverlay = banner
                                    )
                                )
                            }
                            delay(transitionMs)
                        }
                    }

                    room.lastActionType == OnlineActionType.BOMB -> {
                        soundManager.playPowerUpActivate(PowerUpType.BOMB_TRAP)
                        hapticsManager.vibratePowerUpActivate(PowerUpType.BOMB_TRAP)
                        showTopToast("Bomb Trap hidden on the track!", TopToastTone.MAGIC_BOMB)
                    }

                    else -> Unit
                }
            } finally {
                if (isAnyTurnPassReveal) {
                    isRevealingTurnPass = false
                }
                _state.update { current ->
                    val latestRoom = current.room
                    val latestGs = latestRoom?.gameState
                    val stillSameTurn = latestRoom != null && latestRoom.turnSeq == room.turnSeq && latestGs != null
                    if (isAnyTurnPassReveal && stillSameTurn) {
                        val nowMs = System.currentTimeMillis()
                        turnStateMachine.onEvent(TurnTransitionEvent.RevealTurnEndFinished(latestGs, nowMs))
                        val freshTimer = turnTimer.resetForTurn(
                            turnKey = latestRoom.turnSeq.toLong(),
                            totalSeconds = latestRoom.turnTimerSeconds
                        )
                        val localColor = latestRoom.seatForUid(uid)?.color
                        val activeSeat = latestRoom.seatForColor(latestGs.activePlayer.color)
                        val restoredIsLocalTurn = latestRoom.status == RoomStatus.PLAYING &&
                            localColor != null &&
                            latestGs.activePlayer.color == localColor &&
                            activeSeat?.isEffectiveBot == false &&
                            !latestGs.isMatchFinished
                        current.copy(
                            isLocalPlayersTurn = restoredIsLocalTurn,
                            gameUiState = current.gameUiState.copy(
                                gameState = latestGs,
                                isDiceRolling = false,
                                isAnimatingMove = false,
                                animatingToken = null,
                                hopScale = 1f,
                                flyingCapturedTokens = emptyList(),
                                turnTransitionOverlay = null,
                                remainingSeconds = freshTimer.remainingSeconds,
                                timerProgress = freshTimer.progress,
                                displayedDiceValue = latestGs.lastDiceValue
                                    ?: latestGs.lastRawDiceValue
                                    ?: current.gameUiState.displayedDiceValue,
                                displayedSecondDiceValue = if (latestGs.nextRollType == NextRollType.BONUS_SINGLE) {
                                    null
                                } else {
                                    latestGs.lastSecondDiceValue ?: 6
                                }
                            )
                        )
                    } else {
                        if (stillSameTurn) {
                            turnStateMachine.onEvent(
                                TurnTransitionEvent.StateCommitted(latestGs, System.currentTimeMillis())
                            )
                        }
                        current.copy(
                            gameUiState = current.gameUiState.copy(
                                isDiceRolling = false,
                                isAnimatingMove = false,
                                animatingToken = null,
                                hopScale = 1f,
                                flyingCapturedTokens = emptyList(),
                                turnTransitionOverlay = null
                            )
                        )
                    }
                }
            }

            if (prevState != null) {
                // Master mode home-column unlock toast
                if (newState.lastHomeUnlockEventId > prevState.lastHomeUnlockEventId &&
                    newState.lastHomeUnlockedColor != null
                ) {
                    val unlockedName = newState.playerByColor(newState.lastHomeUnlockedColor)?.nickname
                        ?: newState.lastHomeUnlockedColor.displayName
                    showTopToast("$unlockedName unlocked Home!", TopToastTone.MASTER_UNLOCK)
                }

                val newAnnId = newState.chaosState.announcementId
                if (newAnnId > prevState.chaosState.announcementId && newState.chaosState.activeAnnouncement != null) {
                    val ev = newState.chaosState.activeAnnouncement
                    soundManager.playTokenHome()
                    hapticsManager.vibrateCapture()
                    showTopToast(
                        "${ev.title} ${newState.chaosState.announcementDetail}",
                        TopToastTone.CHAOS
                    )
                } else if (newState.eliminatedOrder.size > prevState.eliminatedOrder.size) {
                    val elimColor = newState.eliminatedOrder.lastOrNull()
                    if (elimColor != null) {
                        soundManager.playCapture()
                        hapticsManager.vibrateCapture()
                        val elimName = newState.playerByColor(elimColor)?.nickname ?: elimColor.displayName
                        showTopToast("$elimName eliminated!", TopToastTone.ELIMINATION)
                    }
                }
            }
        }
    }

    private suspend fun animateSyncedHop(
        color: PlayerColor,
        tokenId: Int,
        fromProgress: Int,
        toProgress: Int
    ) {
        val ref = TokenRef(color, tokenId)
        val steps = if (fromProgress < 0) {
            listOf(0)
        } else if (toProgress > fromProgress && (toProgress - fromProgress) <= 14) {
            (fromProgress + 1..toProgress).toList()
        } else {
            listOf(toProgress)
        }

        var prevP = fromProgress
        for (stepP in steps) {
            val (fromR, fromC) = LudoBoardGeometry.tokenBoardPosition(color, tokenId, prevP, false)
            val (toR, toC) = LudoBoardGeometry.tokenBoardPosition(color, tokenId, stepP, false)
            soundManager.playTokenMove()
            val stepMs = if (steps.size > 6) 80L else 110L
            runTimeBasedAnimation(stepMs) { t ->
                val arc = kotlin.math.sin(t * Math.PI).toFloat()
                _state.update {
                    it.copy(
                        gameUiState = it.gameUiState.copy(
                            isAnimatingMove = true,
                            animatingToken = ref,
                            animatingRow = fromR + (toR - fromR) * t - arc * 0.24f,
                            animatingCol = fromC + (toC - fromC) * t,
                            hopScale = 1f + arc * 0.28f
                        )
                    )
                }
            }
            prevP = stepP
        }
        _state.update {
            it.copy(
                gameUiState = it.gameUiState.copy(
                    isAnimatingMove = false,
                    animatingToken = null,
                    hopScale = 1f
                )
            )
        }
    }

    private suspend fun detectAndPlayMoveFeedback(prev: GameState, next: GameState, room: OnlineRoom) {
        val movedColor = room.lastMovedColor ?: return
        val tokenId = room.lastMovedTokenId
        val toP = room.lastMovedToProgress

        val movedTokenNow = next.playerByColor(movedColor)?.tokens?.firstOrNull { it.id == tokenId }
        if (next.powerUpState.bombs.size < prev.powerUpState.bombs.size &&
            movedTokenNow?.isInBase == true &&
            room.lastActionSummary.contains("bomb", ignoreCase = true)
        ) {
            soundManager.playBombExplosion()
            hapticsManager.vibrateBombExplosion()
            val (r, c) = LudoBoardGeometry.tokenBoardPosition(movedColor, tokenId, toP.coerceAtLeast(0), false)
            _state.update {
                it.copy(
                    gameUiState = it.gameUiState.copy(
                        bombExplosionBurst = CaptureBurstState(
                            color = movedColor,
                            row = r,
                            col = c,
                            triggerKey = (it.gameUiState.bombExplosionBurst?.triggerKey ?: 0) + 1
                        )
                    )
                )
            }
            showTopToast(room.lastActionSummary.ifBlank { "Bomb Trap triggered!" }, TopToastTone.MAGIC_BOMB)
            animateOnlineCapturedReturn(listOf(TokenRef(movedColor, tokenId)), r, c)
            return
        }

        if (toP == Token.HOME_PROGRESS) {
            soundManager.playTokenHome()
            _state.update {
                it.copy(
                    gameUiState = it.gameUiState.copy(
                        homeConfettiTrigger = it.gameUiState.homeConfettiTrigger + 1,
                        homeConfettiColor = movedColor
                    )
                )
            }
        }

        val capturedRefs = mutableListOf<TokenRef>()
        for (np in next.players) {
            if (np.color == movedColor) continue
            val op = prev.playerByColor(np.color) ?: continue
            np.tokens.indices.forEach { idx ->
                if (!op.tokens[idx].isInBase && np.tokens[idx].isInBase) {
                    capturedRefs += TokenRef(np.color, np.tokens[idx].id)
                }
            }
        }
        val firstCapturedRef = capturedRefs.firstOrNull()
        if (firstCapturedRef != null) {
            val (hitR, hitC) = LudoBoardGeometry.tokenBoardPosition(movedColor, tokenId, toP.coerceAtLeast(0), false)
            soundManager.playCapture()
            hapticsManager.vibrateCapture()
            _state.update {
                it.copy(
                    gameUiState = it.gameUiState.copy(
                        captureBurst = CaptureBurstState(
                            color = firstCapturedRef.color,
                            row = hitR,
                            col = hitC,
                            triggerKey = (it.gameUiState.captureBurst?.triggerKey ?: 0) + 1,
                            capturerColor = movedColor
                        )
                    )
                )
            }
            animateOnlineCapturedReturn(capturedRefs, hitR, hitC)
        }

        // Instant Magic item pickup detection (tile removed from board)
        if (RuleSetRegistry.forMode(next.mode, next.matchFormat).magicItemsEnabled && next.powerUpState.tiles.size < prev.powerUpState.tiles.size) {
            val nextIds = next.powerUpState.tiles.map { it.id }.toSet()
            val collectedTile = prev.powerUpState.tiles.firstOrNull { it.id !in nextIds }
            if (collectedTile != null) {
                soundManager.playPowerUpPickup(collectedTile.type)
                hapticsManager.vibratePowerUpPickup(collectedTile.type)
                val tone = when (collectedTile.type) {
                    PowerUpType.ROCKET -> TopToastTone.MAGIC_ROCKET
                    PowerUpType.DOUBLE_DICE -> TopToastTone.MAGIC_DOUBLE
                    PowerUpType.GOLDEN_DICE -> TopToastTone.MAGIC_GOLDEN
                    PowerUpType.SHIELD -> TopToastTone.MAGIC_SHIELD
                    PowerUpType.BOMB_TRAP -> TopToastTone.MAGIC_BOMB
                }
                showTopToast(
                    room.lastActionSummary.ifBlank { "${collectedTile.type.title} collected!" },
                    tone
                )
            }
        }
    }

    private suspend fun animateOnlineCapturedReturn(
        victims: List<TokenRef>,
        originRow: Float,
        originCol: Float
    ) {
        if (victims.isEmpty()) return
        val targets = victims.map { v ->
            val (br, bc) = LudoBoardGeometry.baseTokenCenter(v.color, v.tokenId)
            Triple(v, br, bc)
        }
        runTimeBasedAnimation(242L) { rawT ->
            val t = 1f - (1f - rawT) * (1f - rawT)
            val lift = kotlin.math.sin(rawT * Math.PI).toFloat()
            val flying = targets.map { (v, destR, destC) ->
                FlyingCapturedToken(
                    color = v.color,
                    tokenId = v.tokenId,
                    row = originRow + (destR - originRow) * t - lift * 0.85f,
                    col = originCol + (destC - originCol) * t,
                    scale = 1f + lift * 0.24f
                )
            }
            _state.update { it.copy(gameUiState = it.gameUiState.copy(flyingCapturedTokens = flying)) }
        }
        _state.update { it.copy(gameUiState = it.gameUiState.copy(flyingCapturedTokens = emptyList())) }
    }

    private fun startTurnAndMatchTimerLoop() {
        timerLoopJob?.cancel()
        timerLoopJob = viewModelScope.launch(exceptionHandler("startTurnAndMatchTimerLoop")) {
            val tickMs = 200L
            while (true) {
                delay(tickMs)
                val current = _state.value
                val room = current.room ?: continue
                if (room.status != RoomStatus.PLAYING) continue
                val gs = room.gameState ?: continue
                if (gs.isMatchFinished) continue

                val nowMs = System.currentTimeMillis()

                // Watchdog: break any stuck client-side roll/move/reveal animation lock
                val watchdogRes = turnStateMachine.onEvent(
                    TurnTransitionEvent.WatchdogTick(
                        state = current.gameUiState.gameState,
                        isUiDiceRolling = current.gameUiState.isDiceRolling,
                        isUiAnimatingMove = current.gameUiState.isAnimatingMove,
                        nowMs = nowMs
                    )
                )
                val recovery = watchdogRes.recoveryAction
                if (recovery is StuckStateRecoveryAction.ClearStuckRollAnimation ||
                    recovery is StuckStateRecoveryAction.ClearStuckMoveAnimation ||
                    recovery is StuckStateRecoveryAction.FinishStuckReveal
                ) {
                    animationJob?.cancel()
                    isRevealingTurnPass = false
                    val freshTimer = turnTimer.resetForTurn(
                        turnKey = room.turnSeq.toLong(),
                        totalSeconds = room.turnTimerSeconds
                    )
                    val localColor = room.seatForUid(uid)?.color
                    val activeSeat = room.seatForColor(gs.activePlayer.color)
                    val restoredIsLocalTurn = localColor != null &&
                        gs.activePlayer.color == localColor &&
                        activeSeat?.isEffectiveBot == false &&
                        !gs.isMatchFinished
                    _state.update {
                        it.copy(
                            isLocalPlayersTurn = restoredIsLocalTurn,
                            gameUiState = it.gameUiState.copy(
                                gameState = gs,
                                isDiceRolling = false,
                                isAnimatingMove = false,
                                animatingToken = null,
                                hopScale = 1f,
                                flyingCapturedTokens = emptyList(),
                                turnTransitionOverlay = null,
                                remainingSeconds = freshTimer.remainingSeconds,
                                timerProgress = freshTimer.progress
                            )
                        )
                    }
                    continue
                }

                // Ensure timer controller is synced to the latest room turnSeq
                if (turnTimer.currentTurnKey != room.turnSeq.toLong()) {
                    val elapsed = TurnTimerController.computeInitialElapsedMsForOnlineTurn(
                        turnStartedAtServerMs = room.turnStartedAt?.toDate()?.time,
                        nowMs = nowMs,
                        totalSeconds = room.turnTimerSeconds,
                        isInitialJoinOrReconnect = false
                    )
                    turnTimer.resetForTurn(
                        turnKey = room.turnSeq.toLong(),
                        totalSeconds = room.turnTimerSeconds,
                        elapsedAlreadyMs = elapsed
                    )
                }

                val timerPaused = isRevealingTurnPass ||
                    current.gameUiState.isDiceRolling ||
                    current.gameUiState.isAnimatingMove

                val snap = turnTimer.tick(
                    deltaMs = tickMs,
                    isPaused = timerPaused,
                    nowMs = nowMs
                )

                if (snap.warningSecondTriggered != null) {
                    soundManager.playTimerWarning()
                }

                val timedRemaining = if (room.mode == GameModeId.TIMED && lastTimedStartMs > 0L) {
                    val elapsedMatchSec = ((nowMs - lastTimedStartMs) / 1000L).toInt()
                    (room.timedDurationSeconds - elapsedMatchSec).coerceAtLeast(0)
                } else {
                    gs.timedRemainingSeconds
                }

                _state.update {
                    it.copy(
                        gameUiState = it.gameUiState.copy(
                            remainingSeconds = snap.remainingSeconds,
                            timerProgress = snap.progress,
                            gameState = if (room.mode == GameModeId.TIMED) {
                                it.gameUiState.gameState.copy(timedRemainingSeconds = timedRemaining)
                            } else {
                                it.gameUiState.gameState
                            }
                        )
                    )
                }

                if (room.mode == GameModeId.TIMED && timedRemaining <= 0 && room.isBotCoordinator(uid)) {
                    roomRepo.submitTimedClockExpired(roomCode, uid, room.turnSeq)
                }

                // 3-tier timeout failover:
                // 1) Active local player submits immediately at 0ms
                // 2) Bot coordinator submits at +1.5s overdue
                // 3) Any connected member submits at +4.0s overdue so host disconnect cannot deadlock
                if (snap.isEnabled && !timerPaused && snap.isExpired) {
                    val eligibleToSubmit = current.isLocalPlayersTurn ||
                        (snap.overdueMs >= 1500L && room.isBotCoordinator(uid)) ||
                        (snap.overdueMs >= 4000L && uid in room.memberUids)

                    if (eligibleToSubmit && snap.shouldTriggerTimeout) {
                        val expectedSeq = room.turnSeq
                        viewModelScope.launch(exceptionHandler("submitTurnTimeout")) {
                            val res = roomRepo.submitTurnTimeout(roomCode, uid, expectedSeq)
                            if (res.isFailure) {
                                turnTimer.markTimeoutAttemptFailed(
                                    turnKey = expectedSeq.toLong(),
                                    nowMs = System.currentTimeMillis()
                                )
                            }
                        }
                    } else if (!eligibleToSubmit && snap.shouldTriggerTimeout) {
                        // Release the dispatch slot so we immediately fire once overdueMs crosses our tier
                        turnTimer.clearTimeoutDispatch(room.turnSeq.toLong())
                    }
                }
            }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch(exceptionHandler("startHeartbeatLoop")) {
            roomRepo.sendHeartbeatAndSyncPresence(roomCode, uid)
            while (true) {
                delay(15_000L)
                val room = _state.value.room
                if (room?.status == RoomStatus.PLAYING) {
                    roomRepo.sendHeartbeatAndSyncPresence(roomCode, uid)
                }
            }
        }
    }

    private fun recordStatsIfParticipant(finalState: GameState, localColor: PlayerColor?) {
        if (localColor == null) return
        val winnerColor = finalState.finishOrder.firstOrNull()
        val won = when {
            finalState.isTeamMatch && winnerColor != null ->
                localColor == winnerColor || localColor == winnerColor.opposite()
            else -> localColor == winnerColor
        }
        viewModelScope.launch(exceptionHandler("recordStatsIfParticipant")) {
            profileRepo.recordOnlineMatchResult(
                uid = uid,
                fallbackNickname = myNickname,
                won = won,
                mode = finalState.mode
            )
            matchHistoryRepo?.recordMatch(
                entry = MatchHistoryRepository.buildEntryFromGameState(
                    finalState = finalState,
                    onlineMatch = true,
                    roomCode = roomCode,
                    localColor = localColor
                ),
                authenticatedUid = uid
            )
        }
    }

    fun onRollDiceTapped() {
        val current = _state.value
        val room = current.room ?: return
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        if (current.gameUiState.gameState.phase != TurnPhase.AWAITING_ROLL) return

        viewModelScope.launch(exceptionHandler("onRollDiceTapped")) {
            _state.update { it.copy(isSubmittingAction = true, errorMessage = null) }
            try {
                val res = roomRepo.submitDiceRoll(
                    roomCode = roomCode,
                    actorUid = uid,
                    expectedTurnSeq = room.turnSeq,
                    asBotCoordinator = false
                )
                _state.update {
                    it.copy(
                        errorMessage = res.exceptionOrNull()?.let { err ->
                            friendlyNetworkErrorMessage(err, "Could not roll right now. Please try again.")
                        }
                    )
                }
            } finally {
                _state.update { it.copy(isSubmittingAction = false) }
            }
        }
    }

    fun onSelectDieValue(dieValue: Int) {
        val current = _state.value
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        val gs = current.gameUiState.gameState
        if (gs.phase != TurnPhase.AWAITING_MOVE) return
        val slot = gs.playableDiceSlots().firstOrNull { it.value == dieValue } ?: return
        _state.update {
            it.copy(
                gameUiState = it.gameUiState.copy(
                    gameState = gs.copy(selectedDieId = slot.id, selectedDieValue = slot.value)
                )
            )
        }
    }

    fun onSelectDieSlot(dieSlotId: Int) {
        val current = _state.value
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        val gs = current.gameUiState.gameState
        if (gs.phase != TurnPhase.AWAITING_MOVE) return
        val slot = gs.playableDiceSlots().firstOrNull { it.id == dieSlotId } ?: return
        _state.update {
            it.copy(
                gameUiState = it.gameUiState.copy(
                    gameState = gs.copy(selectedDieId = slot.id, selectedDieValue = slot.value)
                )
            )
        }
    }

    fun onApplyDoubleDice(dieValue: Int) {
        val current = _state.value
        val room = current.room ?: return
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        val gs = current.gameUiState.gameState
        if (gs.phase != TurnPhase.AWAITING_MOVE || !gs.activePlayer.doubleDiceActive) return

        viewModelScope.launch(exceptionHandler("onApplyDoubleDice")) {
            _state.update { it.copy(isSubmittingAction = true, errorMessage = null) }
            try {
                val res = roomRepo.submitDoubleDiceChoice(
                    roomCode = roomCode,
                    actorUid = uid,
                    expectedTurnSeq = room.turnSeq,
                    dieValue = dieValue,
                    asBotCoordinator = false
                )
                _state.update {
                    it.copy(
                        errorMessage = res.exceptionOrNull()?.let { err ->
                            friendlyNetworkErrorMessage(err, "Could not apply Double Dice right now.")
                        }
                    )
                }
            } finally {
                _state.update { it.copy(isSubmittingAction = false) }
            }
        }
    }

    fun onApplyDoubleDiceSlot(dieSlotId: Int) {
        val current = _state.value
        val room = current.room ?: return
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        val gs = current.gameUiState.gameState
        if (gs.phase != TurnPhase.AWAITING_MOVE || !gs.activePlayer.doubleDiceActive) return
        val slot = gs.unspentDiceSlots().firstOrNull { it.id == dieSlotId } ?: return

        viewModelScope.launch(exceptionHandler("onApplyDoubleDiceSlot")) {
            _state.update { it.copy(isSubmittingAction = true, errorMessage = null) }
            try {
                val res = roomRepo.submitDoubleDiceChoice(
                    roomCode = roomCode,
                    actorUid = uid,
                    expectedTurnSeq = room.turnSeq,
                    dieValue = slot.value,
                    dieSlotId = slot.id,
                    asBotCoordinator = false
                )
                _state.update {
                    it.copy(
                        errorMessage = res.exceptionOrNull()?.let { err ->
                            friendlyNetworkErrorMessage(err, "Could not apply Double Dice right now.")
                        }
                    )
                }
            } finally {
                _state.update { it.copy(isSubmittingAction = false) }
            }
        }
    }

    fun onTokenTapped(tokenRef: TokenRef) {
        val current = _state.value
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        if (current.gameUiState.gameState.phase != TurnPhase.AWAITING_MOVE) return

        val chosenMove = current.gameUiState.gameState.resolveMoveForToken(tokenRef) ?: return
        onMoveSelected(chosenMove)
    }

    fun onMoveSelected(move: LegalMove) {
        onMoveSequenceSelected(listOf(move))
    }

    fun onMoveSequenceSelected(moves: List<LegalMove>) {
        val firstMove = moves.firstOrNull() ?: return
        val current = _state.value
        val room = current.room ?: return
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            current.gameUiState.isDiceRolling ||
            current.gameUiState.isAnimatingMove ||
            isRevealingTurnPass
        ) return
        if (current.gameUiState.gameState.phase != TurnPhase.AWAITING_MOVE) return

        pendingFollowUpMoves.clear()
        for (i in 1 until moves.size) {
            val step = moves[i]
            pendingFollowUpMoves += PendingOnlineFollowUp(
                tokenColor = step.color,
                tokenId = step.tokenId,
                dieSlotId = step.dieSlotId,
                dieValueUsed = step.dieValueUsed,
                afterTurnSeq = room.turnSeq
            )
        }

        autoSingleMoveJob?.cancel()
        viewModelScope.launch(exceptionHandler("onMoveSequenceSelected")) {
            _state.update { it.copy(isSubmittingAction = true, errorMessage = null) }
            try {
                val res = roomRepo.submitTokenMove(
                    roomCode = roomCode,
                    actorUid = uid,
                    expectedTurnSeq = room.turnSeq,
                    tokenColor = firstMove.color,
                    tokenId = firstMove.tokenId,
                    dieValueUsed = firstMove.dieValueUsed,
                    dieSlotId = firstMove.dieSlotId.takeIf { it >= 0 },
                    asBotCoordinator = false
                )
                if (res.isFailure) {
                    pendingFollowUpMoves.clear()
                }
                _state.update {
                    it.copy(
                        errorMessage = res.exceptionOrNull()?.let { err ->
                            friendlyNetworkErrorMessage(err, "Could not submit move. Please try again.")
                        }
                    )
                }
            } finally {
                _state.update { it.copy(isSubmittingAction = false) }
            }
        }
    }

    fun onBombSquareSelected(trackIndex: Int) {
        val current = _state.value
        val room = current.room ?: return
        val gs = current.gameUiState.gameState
        if (!current.isLocalPlayersTurn ||
            current.isSubmittingAction ||
            isRevealingTurnPass ||
            current.gameUiState.turnTransitionOverlay != null ||
            gs.phase != TurnPhase.AWAITING_BOMB_PLACEMENT
        ) return
        val pending = gs.powerUpState.pendingBombPlacement ?: return
        if (trackIndex !in pending.validTrackIndices) return

        viewModelScope.launch(exceptionHandler("onBombSquareSelected")) {
            _state.update {
                it.copy(
                    isSubmittingAction = true,
                    errorMessage = null,
                    gameUiState = it.gameUiState.copy(powerUpTargeting = null)
                )
            }
            val res = roomRepo.submitBombPlacement(
                roomCode = roomCode,
                actorUid = uid,
                expectedTurnSeq = room.turnSeq,
                trackIndex = trackIndex,
                asBotCoordinator = false
            )
            _state.update {
                it.copy(
                    isSubmittingAction = false,
                    errorMessage = res.exceptionOrNull()?.let { err ->
                        friendlyNetworkErrorMessage(err, "Could not place Bomb Trap. Please try again.")
                    }
                )
            }
        }
    }

    fun voteRematch() {
        viewModelScope.launch(exceptionHandler("voteRematch")) {
            _state.update {
                it.copy(rematchUi = it.rematchUi?.copy(isSubmitting = true))
            }
            val res = roomRepo.voteRematch(roomCode, uid)
            _state.update {
                it.copy(
                    rematchUi = it.rematchUi?.copy(isSubmitting = false),
                    errorMessage = res.exceptionOrNull()?.let { err ->
                        friendlyNetworkErrorMessage(err, "Could not send rematch vote.")
                    }
                )
            }
        }
    }

    fun leaveOnlineMatch(onDone: () -> Unit = {}) {
        viewModelScope.launch(exceptionHandler("leaveOnlineMatch")) {
            roomRepo.leaveRoom(roomCode, uid)
            onDone()
        }
    }

    fun pauseMenuOpen(open: Boolean) {
        _state.update { it.copy(gameUiState = it.gameUiState.copy(isPaused = open)) }
    }

    fun dismissAllTokensHomeCelebration() {
        _state.update { it.copy(gameUiState = it.gameUiState.copy(allTokensHomeCelebration = null)) }
    }

    fun showTopToast(
        text: String,
        tone: TopToastTone = TopToastTone.NEUTRAL,
        durationMs: Long = 1500L
    ) {
        topToastCounter += 1
        val key = topToastCounter
        topToastJob?.cancel()
        topToastJob = viewModelScope.launch(exceptionHandler("showTopToast")) {
            _state.update {
                it.copy(
                    gameUiState = it.gameUiState.copy(
                        topToast = TopToastMessage(
                            text = text,
                            tone = tone,
                            triggerKey = key
                        )
                    )
                )
            }
            delay(durationMs)
            _state.update { curr ->
                if (curr.gameUiState.topToast?.triggerKey == key) {
                    curr.copy(gameUiState = curr.gameUiState.copy(topToast = null))
                } else curr
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        animationJob?.cancel()
        botCoordinatorJob?.cancel()
        autoSingleMoveJob?.cancel()
        bannerJob?.cancel()
        powerUpBannerJob?.cancel()
        topToastJob?.cancel()
        timerLoopJob?.cancel()
        heartbeatJob?.cancel()
    }

    class Factory(
        private val uid: String,
        private val roomCode: String,
        private val myNickname: String,
        private val roomRepo: OnlineRoomRepository,
        private val profileRepo: OnlineProfileAndLeaderboardRepository,
        private val soundManager: SoundManager,
        private val hapticsManager: LudoHapticsManager,
        private val matchHistoryRepo: MatchHistoryRepository? = null,
        private val crashLogger: (Throwable, String) -> Unit = { _, _ -> }
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OnlineGameViewModel(
                uid = uid,
                roomCode = roomCode,
                myNickname = myNickname,
                roomRepo = roomRepo,
                profileRepo = profileRepo,
                soundManager = soundManager,
                hapticsManager = hapticsManager,
                matchHistoryRepo = matchHistoryRepo,
                crashLogger = crashLogger
            ) as T
        }
    }
}
