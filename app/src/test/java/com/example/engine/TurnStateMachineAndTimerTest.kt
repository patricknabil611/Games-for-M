package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Pure-JVM unit tests verifying [TurnStateMachine] and [TurnTimerController]:
 * - Clean lifecycle transitions across roll, bonus die, move, bomb placement, turn-end reveal, and match finish.
 * - Atomic timer resets on every player transition and phase change.
 * - Exact timer pause/resume preservation with 3-2-1 warning triggers and retry backoff.
 * - Clock-skew-safe online initial elapsed calculation.
 * - Watchdog recovery for stuck roll animation, stuck move animation, stalled reveal, and corrupt phases.
 */
class TurnStateMachineAndTimerTest {

    private fun twoPlayers() = listOf(
        PlayerSetup(0, "Red", PlayerColor.RED, PlayerControllerType.HUMAN_LOCAL),
        PlayerSetup(1, "Yellow", PlayerColor.YELLOW, PlayerControllerType.HUMAN_LOCAL)
    )

    @Test
    fun turnLifecycleTransitionsResetAndPauseTimerCorrectlyAcrossPlayerHandoff() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(11))
        val fsm = TurnStateMachine()
        val timer = TurnTimerController()

        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE, turnTimerSeconds = 15)

        // 1. Match start -> AwaitingRoll for RED, timer resets to full 15s
        val startRes = fsm.onEvent(TurnTransitionEvent.MatchStarted(initial, nowMs = 1_000L), engine)
        assertTrue(startRes.currentState is TurnLifecycleState.AwaitingRoll)
        assertTrue(startRes.shouldResetTimer)
        assertFalse(startRes.shouldPauseTimer)
        var tSnap = timer.resetForTurn(startRes.turnId, initial.turnTimerSeconds)
        assertEquals(15, tSnap.remainingSeconds)
        assertEquals(1f, tSnap.progress, 0.001f)

        // 2. Tick down 6 seconds -> 9 seconds remain
        tSnap = timer.tick(deltaMs = 6_000L, isPaused = false, nowMs = 7_000L)
        assertEquals(9, tSnap.remainingSeconds)

        // 3. Roll starts -> FSM enters Rolling and pauses timer; ticking during roll does not consume time
        val rollStart = fsm.onEvent(TurnTransitionEvent.RollAnimationStarted(initial, nowMs = 7_000L), engine)
        assertTrue(rollStart.currentState is TurnLifecycleState.Rolling)
        assertTrue(rollStart.shouldPauseTimer)
        tSnap = timer.tick(deltaMs = 700L, isPaused = rollStart.shouldPauseTimer, nowMs = 7_700L)
        assertEquals(9, tSnap.remainingSeconds)

        // 4. Roll lands [3, 4] (NoLegalMoves) -> RevealTurnEndStarted pauses timer
        val noMovesOutcome = engine.applyRoll(initial, listOf(3, 4)) as RollOutcome.NoLegalMoves
        val revealStart = fsm.onEvent(
            TurnTransitionEvent.RevealTurnEndStarted(noMovesOutcome.state, TurnEndRevealReason.NO_LEGAL_MOVES, nowMs = 7_700L),
            engine
        )
        assertTrue(revealStart.currentState is TurnLifecycleState.RevealingTurnEnd)
        assertTrue(revealStart.shouldPauseTimer)

        // 5. Reveal finishes -> Turn passes to YELLOW -> playerChanged == true, shouldResetTimer == true, full 15s restored
        val nextPlayerState = engine.advanceTurnAfterSkip(noMovesOutcome.state)
        val revealEnd = fsm.onEvent(
            TurnTransitionEvent.RevealTurnEndFinished(nextPlayerState, nowMs = 10_200L),
            engine
        )
        assertTrue(revealEnd.currentState is TurnLifecycleState.AwaitingRoll)
        assertEquals(PlayerColor.YELLOW, (revealEnd.currentState as TurnLifecycleState.AwaitingRoll).activeColor)
        assertTrue(revealEnd.playerChanged)
        assertTrue(revealEnd.shouldResetTimer)
        assertFalse(revealEnd.shouldPauseTimer)
        assertTrue(revealEnd.turnId > startRes.turnId)

        tSnap = timer.resetForTurn(revealEnd.turnId, nextPlayerState.turnTimerSeconds)
        assertEquals(15, tSnap.remainingSeconds)
        assertEquals(1f, tSnap.progress, 0.001f)
    }

    @Test
    fun timerTriggersWarningsOncePerSecondAndSupportsRetryBackoffOnFailedTimeout() {
        val timer = TurnTimerController(
            timeoutRetryBackoffMs = 3_500L,
            failedAttemptRetryDelayMs = 1_500L
        )
        timer.resetForTurn(turnKey = 42L, totalSeconds = 5)

        // Tick 2.0s -> 3s remaining -> triggers warning for 3
        var snap = timer.tick(deltaMs = 2_000L, isPaused = false, nowMs = 2_000L)
        assertEquals(3, snap.remainingSeconds)
        assertEquals(3, snap.warningSecondTriggered)

        // Another 200ms within second 3 -> does NOT re-trigger warning 3
        snap = timer.tick(deltaMs = 200L, isPaused = false, nowMs = 2_200L)
        assertEquals(3, snap.remainingSeconds)
        assertNull(snap.warningSecondTriggered)

        // Tick down to 0ms -> expires and dispatches timeout ONCE
        snap = timer.tick(deltaMs = 2_800L, isPaused = false, nowMs = 5_000L)
        assertTrue(snap.isExpired)
        assertTrue(snap.shouldTriggerTimeout)

        // Immediately ticking again does NOT spam timeout while backoff is active
        snap = timer.tick(deltaMs = 200L, isPaused = false, nowMs = 5_200L)
        assertTrue(snap.isExpired)
        assertFalse(snap.shouldTriggerTimeout)
        assertEquals(200L, snap.overdueMs)

        // Simulate failed remote timeout -> retry becomes eligible after 1500ms
        timer.markTimeoutAttemptFailed(turnKey = 42L, nowMs = 5_200L)
        snap = timer.tick(deltaMs = 1_000L, isPaused = false, nowMs = 6_200L)
        assertFalse(snap.shouldTriggerTimeout)
        snap = timer.tick(deltaMs = 600L, isPaused = false, nowMs = 6_800L)
        assertTrue(snap.shouldTriggerTimeout)

        // Resetting for next player clears warnings and overdue time completely
        snap = timer.resetForTurn(turnKey = 43L, totalSeconds = 5)
        assertEquals(5, snap.remainingSeconds)
        assertEquals(0L, snap.overdueMs)
        assertFalse(snap.isExpired)
        assertFalse(snap.shouldTriggerTimeout)
    }

    @Test
    fun clockSkewSafeOnlineInitialElapsedPreventsInstantExpiryOnLiveTransitions() {
        // Phone clock is 25s ahead of server timestamp during a LIVE turn transition -> must still start at 0ms elapsed
        val liveElapsed = TurnTimerController.computeInitialElapsedMsForOnlineTurn(
            turnStartedAtServerMs = 100_000L,
            nowMs = 125_000L,
            totalSeconds = 15,
            isInitialJoinOrReconnect = false
        )
        assertEquals(0L, liveElapsed)

        // On initial join / reconnect mid-turn (6s into a 15s turn) -> reflects 6s elapsed
        val joinElapsed = TurnTimerController.computeInitialElapsedMsForOnlineTurn(
            turnStartedAtServerMs = 100_000L,
            nowMs = 106_000L,
            totalSeconds = 15,
            isInitialJoinOrReconnect = true
        )
        assertEquals(6_000L, joinElapsed)

        // On initial join with extreme negative clock skew -> clamped safely to 0ms
        val negativeSkewElapsed = TurnTimerController.computeInitialElapsedMsForOnlineTurn(
            turnStartedAtServerMs = 120_000L,
            nowMs = 100_000L,
            totalSeconds = 15,
            isInitialJoinOrReconnect = true
        )
        assertEquals(0L, negativeSkewElapsed)
    }

    @Test
    fun watchdogDetectsAndRecoversStuckRollMoveRevealAndCorruptEmptyMoves() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(99))
        val fsm = TurnStateMachine(
            maxRollAnimationMs = 2_000L,
            maxMoveAnimationMs = 4_000L,
            maxRevealMs = 3_000L
        )
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        fsm.onEvent(TurnTransitionEvent.MatchStarted(initial, nowMs = 0L), engine)

        // Case 1: Stuck roll animation beyond maxRollAnimationMs -> ClearStuckRollAnimation
        fsm.onEvent(TurnTransitionEvent.RollAnimationStarted(initial, nowMs = 1_000L), engine)
        val beforeRollLimit = fsm.onEvent(
            TurnTransitionEvent.WatchdogTick(initial, isUiDiceRolling = true, isUiAnimatingMove = false, nowMs = 2_500L),
            engine
        )
        assertNull(beforeRollLimit.recoveryAction)
        val afterRollLimit = fsm.onEvent(
            TurnTransitionEvent.WatchdogTick(initial, isUiDiceRolling = true, isUiAnimatingMove = false, nowMs = 3_100L),
            engine
        )
        assertEquals(StuckStateRecoveryAction.ClearStuckRollAnimation, afterRollLimit.recoveryAction)
        assertTrue(afterRollLimit.shouldResetTimer)

        // Case 2: Stuck move animation beyond maxMoveAnimationMs -> ClearStuckMoveAnimation
        fsm.onEvent(TurnTransitionEvent.MoveAnimationStarted(initial, nowMs = 4_000L), engine)
        val afterMoveLimit = fsm.onEvent(
            TurnTransitionEvent.WatchdogTick(initial, isUiDiceRolling = false, isUiAnimatingMove = true, nowMs = 8_500L),
            engine
        )
        assertEquals(StuckStateRecoveryAction.ClearStuckMoveAnimation, afterMoveLimit.recoveryAction)
        assertTrue(afterMoveLimit.shouldResetTimer)

        // Case 3: Stalled turn-end reveal beyond maxRevealMs -> FinishStuckReveal
        val noMoveState = (engine.applyRoll(initial, listOf(2, 3)) as RollOutcome.NoLegalMoves).state
        fsm.onEvent(
            TurnTransitionEvent.RevealTurnEndStarted(noMoveState, TurnEndRevealReason.NO_LEGAL_MOVES, nowMs = 10_000L),
            engine
        )
        val afterRevealLimit = fsm.onEvent(
            TurnTransitionEvent.WatchdogTick(noMoveState, isUiDiceRolling = false, isUiAnimatingMove = false, nowMs = 13_500L),
            engine
        )
        assertEquals(
            StuckStateRecoveryAction.FinishStuckReveal(TurnEndRevealReason.NO_LEGAL_MOVES),
            afterRevealLimit.recoveryAction
        )

        // Case 4: Corrupt AWAITING_MOVE with empty legalMoves -> RepairCorruptGameState
        val corruptMoveState = initial.copy(
            phase = TurnPhase.AWAITING_MOVE,
            dicePool = emptyList(),
            remainingDice = emptyList(),
            legalMoves = emptyList()
        )
        fsm.onEvent(TurnTransitionEvent.MatchStarted(initial, nowMs = 14_000L), engine)
        val corruptWatchdog = fsm.onEvent(
            TurnTransitionEvent.WatchdogTick(corruptMoveState, isUiDiceRolling = false, isUiAnimatingMove = false, nowMs = 14_200L),
            engine
        )
        assertNotNull(corruptWatchdog.recoveryAction)
        assertTrue(corruptWatchdog.recoveryAction is StuckStateRecoveryAction.RepairCorruptGameState)
        val repaired = (corruptWatchdog.recoveryAction as StuckStateRecoveryAction.RepairCorruptGameState).repairedState
        assertEquals(TurnPhase.AWAITING_ROLL, repaired.phase)
        assertEquals(NextRollType.TWO_DICE, repaired.nextRollType)
    }

    @Test
    fun turnCompleteOverlayRevealPausesTimerForTwoSecondsThenResetsForNextPlayer() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(7))
        val fsm = TurnStateMachine()
        val timer = TurnTimerController()

        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE, turnTimerSeconds = 15)
        val start = fsm.onEvent(TurnTransitionEvent.MatchStarted(initial, nowMs = 0L), engine)
        timer.resetForTurn(start.turnId, initial.turnTimerSeconds)

        // Player 1 spends 5s rolling/moving, then finishes turn -> 2-second TURN_COMPLETE overlay starts
        var tSnap = timer.tick(deltaMs = 5_000L, isPaused = false, nowMs = 5_000L)
        assertEquals(10, tSnap.remainingSeconds)

        val revealStart = fsm.onEvent(
            TurnTransitionEvent.RevealTurnEndStarted(initial, TurnEndRevealReason.TURN_COMPLETE, nowMs = 5_000L),
            engine
        )
        assertTrue(revealStart.currentState is TurnLifecycleState.RevealingTurnEnd)
        assertTrue(revealStart.shouldPauseTimer)

        // Ticking 2,000ms during the TurnTransitionOverlay must NOT consume any timer seconds
        tSnap = timer.tick(deltaMs = 2_000L, isPaused = revealStart.shouldPauseTimer, nowMs = 7_000L)
        assertEquals(10, tSnap.remainingSeconds)

        // Overlay finishes -> control hands over to Player 2 (YELLOW) and timer resets cleanly to 15s (100%)
        val nextPlayerState = engine.advanceTurnAfterSkip(initial)
        val revealEnd = fsm.onEvent(
            TurnTransitionEvent.RevealTurnEndFinished(nextPlayerState, nowMs = 7_000L),
            engine
        )
        assertTrue(revealEnd.playerChanged)
        assertTrue(revealEnd.shouldResetTimer)
        assertFalse(revealEnd.shouldPauseTimer)
        tSnap = timer.resetForTurn(revealEnd.turnId, nextPlayerState.turnTimerSeconds)
        assertEquals(15, tSnap.remainingSeconds)
        assertEquals(1f, tSnap.progress, 0.001f)
    }
}
