package com.example.engine

/**
 * Reason why a turn ended without entering the move phase and is being shown to players
 * before handing off to the next player.
 */
enum class TurnEndRevealReason {
    NO_LEGAL_MOVES,
    TRIPLE_SIX,
    TURN_COMPLETE
}

/**
 * Explicit finite-state representation of the active turn lifecycle.
 * Every turn transition flows through [TurnStateMachine] so UI animation flags,
 * timer resets, and turn handoffs stay strictly synchronized and cannot deadlock.
 */
sealed interface TurnLifecycleState {
    val turnId: Long

    data object Idle : TurnLifecycleState {
        override val turnId: Long = 0L
    }

    data class AwaitingRoll(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val nextRollType: NextRollType
    ) : TurnLifecycleState

    data class Rolling(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val startedAtMs: Long
    ) : TurnLifecycleState

    data class AwaitingMove(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val legalMoveCount: Int
    ) : TurnLifecycleState

    data class AnimatingMove(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val startedAtMs: Long
    ) : TurnLifecycleState

    data class AwaitingBombPlacement(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val validSquareCount: Int
    ) : TurnLifecycleState

    data class RevealingTurnEnd(
        override val turnId: Long,
        val activePlayerIndex: Int,
        val activeColor: PlayerColor,
        val reason: TurnEndRevealReason,
        val startedAtMs: Long
    ) : TurnLifecycleState

    data class MatchFinished(
        override val turnId: Long,
        val winnerColor: PlayerColor?
    ) : TurnLifecycleState

    val isTimerPaused: Boolean
        get() = when (this) {
            is Idle,
            is Rolling,
            is AnimatingMove,
            is RevealingTurnEnd,
            is MatchFinished -> true
            is AwaitingRoll,
            is AwaitingMove,
            is AwaitingBombPlacement -> false
        }

    val activePlayerIndexOrNull: Int?
        get() = when (this) {
            is AwaitingRoll -> activePlayerIndex
            is Rolling -> activePlayerIndex
            is AwaitingMove -> activePlayerIndex
            is AnimatingMove -> activePlayerIndex
            is AwaitingBombPlacement -> activePlayerIndex
            is RevealingTurnEnd -> activePlayerIndex
            is Idle, is MatchFinished -> null
        }
}

/**
 * Typed events accepted by [TurnStateMachine].
 */
sealed interface TurnTransitionEvent {
    data class MatchStarted(val state: GameState, val nowMs: Long) : TurnTransitionEvent
    data class RollAnimationStarted(val state: GameState, val nowMs: Long) : TurnTransitionEvent
    data class MoveAnimationStarted(val state: GameState, val nowMs: Long) : TurnTransitionEvent
    data class RevealTurnEndStarted(
        val state: GameState,
        val reason: TurnEndRevealReason,
        val nowMs: Long
    ) : TurnTransitionEvent
    data class RevealTurnEndFinished(val nextState: GameState, val nowMs: Long) : TurnTransitionEvent
    data class StateCommitted(val state: GameState, val nowMs: Long) : TurnTransitionEvent
    data class WatchdogTick(
        val state: GameState,
        val isUiDiceRolling: Boolean,
        val isUiAnimatingMove: Boolean,
        val nowMs: Long
    ) : TurnTransitionEvent
    data object ResetToIdle : TurnTransitionEvent
}

/**
 * Corrective action emitted by [TurnStateMachine] when an impossible, corrupted,
 * or timed-out animation/phase state is detected by the watchdog.
 */
sealed interface StuckStateRecoveryAction {
    data object ClearStuckRollAnimation : StuckStateRecoveryAction
    data object ClearStuckMoveAnimation : StuckStateRecoveryAction
    data class FinishStuckReveal(val reason: TurnEndRevealReason) : StuckStateRecoveryAction
    data class RepairCorruptGameState(val repairedState: GameState) : StuckStateRecoveryAction
    data object AdvanceStalledTurn : StuckStateRecoveryAction
}

/**
 * Deterministic output of processing a [TurnTransitionEvent].
 */
data class TurnTransitionResult(
    val previousState: TurnLifecycleState,
    val currentState: TurnLifecycleState,
    val turnId: Long,
    val playerChanged: Boolean,
    val shouldResetTimer: Boolean,
    val shouldPauseTimer: Boolean,
    val recoveryAction: StuckStateRecoveryAction? = null
)

/**
 * Robust, pure turn-management finite state machine that:
 * 1. Tracks the authoritative turn lifecycle (`AwaitingRoll` -> `Rolling` -> `AwaitingMove` ->
 *    `AnimatingMove` -> next player / bonus roll / `RevealingTurnEnd` -> `MatchFinished`).
 * 2. Signals exact timer reset and timer pause boundaries on every player or phase transition.
 * 3. Runs a deterministic watchdog to detect and break any stuck animation lock, stalled reveal,
 *    or inconsistent `GameState` phase so the match can never freeze.
 */
class TurnStateMachine(
    private val maxRollAnimationMs: Long = DEFAULT_MAX_ROLL_ANIMATION_MS,
    private val maxMoveAnimationMs: Long = DEFAULT_MAX_MOVE_ANIMATION_MS,
    private val maxRevealMs: Long = DEFAULT_MAX_REVEAL_MS
) {
    companion object {
        const val DEFAULT_MAX_ROLL_ANIMATION_MS: Long = 2_800L
        const val DEFAULT_MAX_MOVE_ANIMATION_MS: Long = 7_500L
        const val DEFAULT_MAX_REVEAL_MS: Long = 4_800L
    }

    var state: TurnLifecycleState = TurnLifecycleState.Idle
        private set

    private var nextTurnId: Long = 0L
    private var uiRollStuckSinceMs: Long? = null
    private var uiMoveStuckSinceMs: Long? = null
    private var skipPhaseStuckSinceMs: Long? = null

    fun onEvent(
        event: TurnTransitionEvent,
        engine: LudoEngine? = null
    ): TurnTransitionResult {
        val prev = state
        return when (event) {
            is TurnTransitionEvent.ResetToIdle -> {
                clearWatchdogTimers()
                state = TurnLifecycleState.Idle
                TurnTransitionResult(
                    previousState = prev,
                    currentState = state,
                    turnId = state.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true
                )
            }

            is TurnTransitionEvent.MatchStarted -> {
                clearWatchdogTimers()
                val repaired = engine?.validateAndRepairState(event.state) ?: event.state
                val newId = allocateTurnId()
                val next = mapGameStateToLifecycle(repaired, newId, event.nowMs)
                state = next
                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = true,
                    shouldResetTimer = !next.isTimerPaused,
                    shouldPauseTimer = next.isTimerPaused,
                    recoveryAction = if (repaired !== event.state) {
                        StuckStateRecoveryAction.RepairCorruptGameState(repaired)
                    } else null
                )
            }

            is TurnTransitionEvent.RollAnimationStarted -> {
                uiRollStuckSinceMs = event.nowMs
                val next = TurnLifecycleState.Rolling(
                    turnId = prev.turnId.coerceAtLeast(1L),
                    activePlayerIndex = event.state.activePlayerIndex,
                    activeColor = event.state.activePlayer.color,
                    startedAtMs = event.nowMs
                )
                state = next
                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true
                )
            }

            is TurnTransitionEvent.MoveAnimationStarted -> {
                uiMoveStuckSinceMs = event.nowMs
                val next = TurnLifecycleState.AnimatingMove(
                    turnId = prev.turnId.coerceAtLeast(1L),
                    activePlayerIndex = event.state.activePlayerIndex,
                    activeColor = event.state.activePlayer.color,
                    startedAtMs = event.nowMs
                )
                state = next
                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true
                )
            }

            is TurnTransitionEvent.RevealTurnEndStarted -> {
                uiRollStuckSinceMs = null
                uiMoveStuckSinceMs = null
                skipPhaseStuckSinceMs = event.nowMs
                val next = TurnLifecycleState.RevealingTurnEnd(
                    turnId = prev.turnId.coerceAtLeast(1L),
                    activePlayerIndex = event.state.activePlayerIndex,
                    activeColor = event.state.activePlayer.color,
                    reason = event.reason,
                    startedAtMs = event.nowMs
                )
                state = next
                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true
                )
            }

            is TurnTransitionEvent.RevealTurnEndFinished -> {
                clearWatchdogTimers()
                val repaired = engine?.validateAndRepairState(event.nextState) ?: event.nextState
                val newId = allocateTurnId()
                val next = mapGameStateToLifecycle(repaired, newId, event.nowMs)
                val playerChanged = prev.activePlayerIndexOrNull != next.activePlayerIndexOrNull
                state = next
                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = playerChanged,
                    shouldResetTimer = !next.isTimerPaused,
                    shouldPauseTimer = next.isTimerPaused,
                    recoveryAction = if (repaired !== event.nextState) {
                        StuckStateRecoveryAction.RepairCorruptGameState(repaired)
                    } else null
                )
            }

            is TurnTransitionEvent.StateCommitted -> {
                uiRollStuckSinceMs = null
                uiMoveStuckSinceMs = null
                val repaired = engine?.validateAndRepairState(event.state) ?: event.state
                val prevIdx = prev.activePlayerIndexOrNull
                val nextIdx = if (repaired.isMatchFinished) null else repaired.activePlayerIndex
                val playerChanged = prevIdx != null && nextIdx != null && prevIdx != nextIdx

                val isInteractivePhase = !repaired.isMatchFinished && (
                    repaired.phase == TurnPhase.AWAITING_ROLL ||
                        repaired.phase == TurnPhase.AWAITING_MOVE ||
                        repaired.phase == TurnPhase.AWAITING_BOMB_PLACEMENT
                    )

                // Allocate a fresh turnId on every meaningful turn/action transition so the timer resets cleanly.
                val shouldAdvanceTurnId = prev is TurnLifecycleState.Idle ||
                    playerChanged ||
                    isInteractivePhase ||
                    repaired.isMatchFinished

                val resolvedId = if (shouldAdvanceTurnId) allocateTurnId() else prev.turnId.coerceAtLeast(1L)
                val next = mapGameStateToLifecycle(repaired, resolvedId, event.nowMs)
                if (next is TurnLifecycleState.RevealingTurnEnd) {
                    skipPhaseStuckSinceMs = event.nowMs
                } else {
                    skipPhaseStuckSinceMs = null
                }
                state = next

                TurnTransitionResult(
                    previousState = prev,
                    currentState = next,
                    turnId = next.turnId,
                    playerChanged = playerChanged,
                    shouldResetTimer = isInteractivePhase,
                    shouldPauseTimer = next.isTimerPaused,
                    recoveryAction = if (repaired !== event.state) {
                        StuckStateRecoveryAction.RepairCorruptGameState(repaired)
                    } else null
                )
            }

            is TurnTransitionEvent.WatchdogTick -> {
                evaluateWatchdog(prev, event, engine)
            }
        }
    }

    private fun evaluateWatchdog(
        prev: TurnLifecycleState,
        event: TurnTransitionEvent.WatchdogTick,
        engine: LudoEngine?
    ): TurnTransitionResult {
        val gs = event.state
        val nowMs = event.nowMs

        if (gs.isMatchFinished) {
            clearWatchdogTimers()
            val finished = if (prev is TurnLifecycleState.MatchFinished) prev else TurnLifecycleState.MatchFinished(
                turnId = prev.turnId.coerceAtLeast(1L),
                winnerColor = gs.finishOrder.firstOrNull()
            )
            state = finished
            return TurnTransitionResult(
                previousState = prev,
                currentState = finished,
                turnId = finished.turnId,
                playerChanged = false,
                shouldResetTimer = false,
                shouldPauseTimer = true
            )
        }

        // 1. Detect stuck dice-roll animation (either in FSM or UI flag)
        if (event.isUiDiceRolling || prev is TurnLifecycleState.Rolling) {
            val started = (prev as? TurnLifecycleState.Rolling)?.startedAtMs
                ?: uiRollStuckSinceMs
                ?: nowMs.also { uiRollStuckSinceMs = it }
            if (nowMs - started >= maxRollAnimationMs) {
                uiRollStuckSinceMs = null
                val newId = allocateTurnId()
                val recovered = mapGameStateToLifecycle(gs, newId, nowMs)
                state = recovered
                return TurnTransitionResult(
                    previousState = prev,
                    currentState = recovered,
                    turnId = recovered.turnId,
                    playerChanged = false,
                    shouldResetTimer = !recovered.isTimerPaused,
                    shouldPauseTimer = recovered.isTimerPaused,
                    recoveryAction = StuckStateRecoveryAction.ClearStuckRollAnimation
                )
            }
        } else {
            uiRollStuckSinceMs = null
        }

        // 2. Detect stuck token-move animation (either in FSM or UI flag)
        if (event.isUiAnimatingMove || prev is TurnLifecycleState.AnimatingMove) {
            val started = (prev as? TurnLifecycleState.AnimatingMove)?.startedAtMs
                ?: uiMoveStuckSinceMs
                ?: nowMs.also { uiMoveStuckSinceMs = it }
            if (nowMs - started >= maxMoveAnimationMs) {
                uiMoveStuckSinceMs = null
                val newId = allocateTurnId()
                val recovered = mapGameStateToLifecycle(gs, newId, nowMs)
                state = recovered
                return TurnTransitionResult(
                    previousState = prev,
                    currentState = recovered,
                    turnId = recovered.turnId,
                    playerChanged = false,
                    shouldResetTimer = !recovered.isTimerPaused,
                    shouldPauseTimer = recovered.isTimerPaused,
                    recoveryAction = StuckStateRecoveryAction.ClearStuckMoveAnimation
                )
            }
        } else {
            uiMoveStuckSinceMs = null
        }

        // 3. Detect stalled turn-end reveal (NO_LEGAL_MOVES or TURN_CANCELLED_TRIPLE_SIX)
        val isRevealPhase = prev is TurnLifecycleState.RevealingTurnEnd ||
            gs.phase == TurnPhase.NO_LEGAL_MOVES ||
            gs.phase == TurnPhase.TURN_CANCELLED_TRIPLE_SIX
        if (isRevealPhase) {
            val started = (prev as? TurnLifecycleState.RevealingTurnEnd)?.startedAtMs
                ?: skipPhaseStuckSinceMs
                ?: nowMs.also { skipPhaseStuckSinceMs = it }
            if (nowMs - started >= maxRevealMs) {
                skipPhaseStuckSinceMs = null
                val reason = (prev as? TurnLifecycleState.RevealingTurnEnd)?.reason
                    ?: if (gs.phase == TurnPhase.TURN_CANCELLED_TRIPLE_SIX) {
                        TurnEndRevealReason.TRIPLE_SIX
                    } else {
                        TurnEndRevealReason.NO_LEGAL_MOVES
                    }
                return TurnTransitionResult(
                    previousState = prev,
                    currentState = prev,
                    turnId = prev.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true,
                    recoveryAction = StuckStateRecoveryAction.FinishStuckReveal(reason)
                )
            }
        } else {
            skipPhaseStuckSinceMs = null
        }

        // 4. Detect structurally impossible/corrupt GameState (only when not mid-animation/reveal)
        if (!event.isUiDiceRolling && !event.isUiAnimatingMove && !isRevealPhase) {
            val hasEmptyMoves = gs.phase == TurnPhase.AWAITING_MOVE && gs.legalMoves.isEmpty()
            val hasInvalidBomb = gs.phase == TurnPhase.AWAITING_BOMB_PLACEMENT &&
                gs.powerUpState.pendingBombPlacement?.validTrackIndices.isNullOrEmpty()
            val activeIneligible = engine != null &&
                !TurnManager.isPlayerEligibleForTurns(gs.players, gs.activePlayerIndex, gs.finishOrder, engine.ruleSet)

            if (hasEmptyMoves || hasInvalidBomb || activeIneligible) {
                val repaired = engine?.validateAndRepairState(gs)
                if (repaired != null && repaired !== gs && !isStillCorrupt(repaired, engine)) {
                    val newId = allocateTurnId()
                    val recovered = mapGameStateToLifecycle(repaired, newId, nowMs)
                    state = recovered
                    return TurnTransitionResult(
                        previousState = prev,
                        currentState = recovered,
                        turnId = recovered.turnId,
                        playerChanged = prev.activePlayerIndexOrNull != recovered.activePlayerIndexOrNull,
                        shouldResetTimer = !recovered.isTimerPaused,
                        shouldPauseTimer = recovered.isTimerPaused,
                        recoveryAction = StuckStateRecoveryAction.RepairCorruptGameState(repaired)
                    )
                }
                return TurnTransitionResult(
                    previousState = prev,
                    currentState = prev,
                    turnId = prev.turnId,
                    playerChanged = false,
                    shouldResetTimer = false,
                    shouldPauseTimer = true,
                    recoveryAction = StuckStateRecoveryAction.AdvanceStalledTurn
                )
            }
        }

        return TurnTransitionResult(
            previousState = prev,
            currentState = prev,
            turnId = prev.turnId,
            playerChanged = false,
            shouldResetTimer = false,
            shouldPauseTimer = prev.isTimerPaused
        )
    }

    private fun isStillCorrupt(gs: GameState, engine: LudoEngine): Boolean {
        if (gs.isMatchFinished) return false
        if (gs.phase == TurnPhase.AWAITING_MOVE && gs.legalMoves.isEmpty()) return true
        if (gs.phase == TurnPhase.AWAITING_BOMB_PLACEMENT &&
            gs.powerUpState.pendingBombPlacement?.validTrackIndices.isNullOrEmpty()
        ) return true
        return !TurnManager.isPlayerEligibleForTurns(gs.players, gs.activePlayerIndex, gs.finishOrder, engine.ruleSet)
    }

    private fun mapGameStateToLifecycle(
        gs: GameState,
        turnId: Long,
        nowMs: Long
    ): TurnLifecycleState {
        if (gs.isMatchFinished || gs.phase == TurnPhase.MATCH_FINISHED) {
            return TurnLifecycleState.MatchFinished(
                turnId = turnId,
                winnerColor = gs.finishOrder.firstOrNull()
            )
        }
        val activeColor = gs.activePlayer.color
        return when (gs.phase) {
            TurnPhase.AWAITING_ROLL -> TurnLifecycleState.AwaitingRoll(
                turnId = turnId,
                activePlayerIndex = gs.activePlayerIndex,
                activeColor = activeColor,
                nextRollType = gs.nextRollType
            )
            TurnPhase.AWAITING_MOVE -> TurnLifecycleState.AwaitingMove(
                turnId = turnId,
                activePlayerIndex = gs.activePlayerIndex,
                activeColor = activeColor,
                legalMoveCount = gs.legalMoves.size
            )
            TurnPhase.AWAITING_BOMB_PLACEMENT -> TurnLifecycleState.AwaitingBombPlacement(
                turnId = turnId,
                activePlayerIndex = gs.activePlayerIndex,
                activeColor = activeColor,
                validSquareCount = gs.powerUpState.pendingBombPlacement?.validTrackIndices?.size ?: 0
            )
            TurnPhase.NO_LEGAL_MOVES -> TurnLifecycleState.RevealingTurnEnd(
                turnId = turnId,
                activePlayerIndex = gs.activePlayerIndex,
                activeColor = activeColor,
                reason = TurnEndRevealReason.NO_LEGAL_MOVES,
                startedAtMs = nowMs
            )
            TurnPhase.TURN_CANCELLED_TRIPLE_SIX -> TurnLifecycleState.RevealingTurnEnd(
                turnId = turnId,
                activePlayerIndex = gs.activePlayerIndex,
                activeColor = activeColor,
                reason = TurnEndRevealReason.TRIPLE_SIX,
                startedAtMs = nowMs
            )
            TurnPhase.MATCH_FINISHED -> TurnLifecycleState.MatchFinished(
                turnId = turnId,
                winnerColor = gs.finishOrder.firstOrNull()
            )
        }
    }

    private fun allocateTurnId(): Long {
        nextTurnId += 1L
        return nextTurnId
    }

    private fun clearWatchdogTimers() {
        uiRollStuckSinceMs = null
        uiMoveStuckSinceMs = null
        skipPhaseStuckSinceMs = null
    }
}
