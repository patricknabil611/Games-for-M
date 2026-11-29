package com.example.engine

import com.example.bot.LudoBotBrain
import com.example.online.GameStateFirestoreMapper
import com.example.ui.game.TokenMoveOptionResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Pure-JVM unit & fuzz test suite for Ludo for M v28.05.92.9:
 * - Opening roll throws TWO dice at once (`NextRollType.TWO_DICE`).
 * - Any 6 on opening roll (`6+x` or `6+6`) grants EXACTLY ONE bonus single die BEFORE moving.
 * - Another 6 on bonus roll grants another bonus single die up to 3 total sixes.
 * - 3rd six (`6+6` + `6` OR `6+x` + `6` + `6`) discards ALL dice and passes turn with `TWO_DICE`.
 * - Full `[6, 6, 5]` and `[6, 3, 6, 5]` duplicate-die pools resolve unique DieSlot IDs & move chips.
 * - Unplayable dice are skipped cleanly; zero legal moves advances cleanly.
 * - Saved-state validation & repair fixes corrupted single-die / empty-pool states on load.
 * - 500 random bot-only games across all 9 modes with fixed seed complete with zero exceptions.
 */
class TwoDiceGameplayTest {

    private fun twoPlayers() = listOf(
        PlayerSetup(0, "Red", PlayerColor.RED),
        PlayerSetup(2, "Yellow", PlayerColor.YELLOW)
    )

    @Test
    fun allGameModesUseTwoDiceOpeningRoll() {
        for (mode in GameModeId.entries) {
            val ruleSet = RuleSetRegistry.forMode(mode)
            assertEquals("Expected two opening dice for $mode", 2, ruleSet.diceCount)
            val engine = LudoEngine(ruleSet, Random(1))
            val state = engine.createGame(twoPlayers(), mode, MatchFormat.ONE_VS_ONE)
            assertEquals(NextRollType.TWO_DICE, state.nextRollType)
            assertTrue(state.dicePool.isEmpty())
            assertEquals(0, state.consecutiveSixes)
        }
    }

    @Test
    fun openingRollWithoutSixEntersMovePhaseAndResetsNextPlayerToTwoDice() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(12))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE).let { s ->
            s.copy(
                players = s.players.map { p ->
                    if (p.color == PlayerColor.RED) {
                        p.copy(
                            tokens = listOf(
                                Token(0, PlayerColor.RED, 2),
                                Token(1, PlayerColor.RED, 10),
                                Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                                Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                            )
                        )
                    } else p
                }
            )
        }

        val roll = engine.applyRoll(initial, listOf(5, 3))
        assertTrue(roll is RollOutcome.MultipleLegalMoves)
        var state = roll.state
        assertEquals(TurnPhase.AWAITING_MOVE, state.phase)
        assertEquals(listOf(5, 3), state.remainingDice)
        assertEquals(2, state.dicePool.size)
        assertEquals(2, state.dicePool.map { it.id }.distinct().size)
        assertEquals(0, state.consecutiveSixes)

        // Pick the 3 first and move token 1 (10 -> 13)
        val slot3 = state.dicePool.first { it.value == 3 }
        state = engine.selectDieSlot(state, slot3.id)
        assertEquals(slot3.id, state.selectedDieId)
        val moveToken1By3 = state.resolveMoveForToken(TokenRef(PlayerColor.RED, 1))!!
        assertEquals(3, moveToken1By3.dieValueUsed)
        assertEquals(slot3.id, moveToken1By3.dieSlotId)

        val firstMove = engine.applyMove(state, moveToken1By3)
        assertTrue(firstMove.hasRemainingDiceMoves)
        state = firstMove.state
        assertEquals(listOf(5), state.remainingDice)
        assertTrue(state.dicePool.first { it.id == slot3.id }.used)

        // Spend remaining 5 on token 0 (2 -> 7) -> turn passes to Yellow with TWO_DICE
        val moveToken0By5 = state.resolveMoveForToken(TokenRef(PlayerColor.RED, 0))!!
        val secondMove = engine.applyMove(state, moveToken0By5)
        assertFalse(secondMove.hasRemainingDiceMoves)

        val finalState = secondMove.state
        assertEquals(PlayerColor.YELLOW, finalState.activePlayer.color)
        assertEquals(TurnPhase.AWAITING_ROLL, finalState.phase)
        assertEquals(NextRollType.TWO_DICE, finalState.nextRollType)
        assertFalse(finalState.isBonusSingleDieRoll)
        assertTrue(finalState.dicePool.isEmpty())
        assertEquals(7, finalState.playerByColor(PlayerColor.RED)!!.tokens[0].progress)
        assertEquals(13, finalState.playerByColor(PlayerColor.RED)!!.tokens[1].progress)
    }

    @Test
    fun openingSixPlusNonSixGrantsOneBonusDieBeforeMovingThenPoolsAllThreeDice() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(15))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        val open = engine.applyRoll(initial, listOf(6, 3))
        assertTrue(open is RollOutcome.RollAgainStacked)
        assertEquals(TurnPhase.AWAITING_ROLL, open.state.phase)
        assertEquals(NextRollType.BONUS_SINGLE, open.state.nextRollType)
        assertEquals(1, open.state.consecutiveSixes)
        assertEquals(listOf(6, 3), open.state.remainingDice)

        val bonus = engine.applyRoll(open.state, listOf(4))
        assertTrue(bonus is RollOutcome.MultipleLegalMoves)
        assertEquals(TurnPhase.AWAITING_MOVE, bonus.state.phase)
        assertEquals(listOf(6, 3, 4), bonus.state.remainingDice)
        assertEquals(3, bonus.state.dicePool.size)
        assertEquals(1, bonus.state.consecutiveSixes)
    }

    @Test
    fun doubleSixThenFivePoolResolvesOptionsAndSpendsDuplicateSixesIndividuallyWithoutCrashing() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(20))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE).let { s ->
            s.copy(
                players = s.players.map { p ->
                    if (p.color == PlayerColor.RED) {
                        p.copy(
                            tokens = listOf(
                                Token(0, PlayerColor.RED, 4),
                                Token(1, PlayerColor.RED, Token.BASE_PROGRESS),
                                Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                                Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                            )
                        )
                    } else p
                }
            )
        }

        // Exact bug repro: opening 6+6 -> EXACTLY ONE bonus single die -> bonus 5 -> pool [6, 6, 5]!
        val open = engine.applyRoll(initial, listOf(6, 6))
        assertTrue("6+6 must grant ONE bonus single die", open is RollOutcome.RollAgainStacked)
        assertEquals(NextRollType.BONUS_SINGLE, open.state.nextRollType)
        assertEquals(2, open.state.consecutiveSixes)

        val afterBonus = engine.applyRoll(open.state, listOf(5))
        assertTrue("Pool [6, 6, 5] must enter AWAITING_MOVE", afterBonus is RollOutcome.MultipleLegalMoves)
        val poolState = afterBonus.state
        assertEquals(listOf(6, 6, 5), poolState.remainingDice)
        assertEquals(3, poolState.dicePool.size)
        assertEquals(3, poolState.dicePool.map { it.id }.distinct().size)

        // Verify TokenMoveOptionResolver handles duplicate [6, 6, 5] for BOTH on-track and base tokens!
        val trackOptions = TokenMoveOptionResolver.optionsForToken(poolState, TokenRef(PlayerColor.RED, 0))
        assertTrue("Expected single and combined options for token 0", trackOptions.size >= 4)
        assertEquals(
            "Every move option chip must have a unique Compose key ID",
            trackOptions.size,
            trackOptions.map { it.id }.distinct().size
        )
        assertTrue("Should offer 5, 6, 11 (6+5), 12 (6+6), and 17 (6+6+5)", trackOptions.any { it.totalSteps == 17 })

        val baseOptions = TokenMoveOptionResolver.optionsForToken(poolState, TokenRef(PlayerColor.RED, 1))
        assertTrue("Base token must offer exiting with 6 and chained follow-ups", baseOptions.isNotEmpty())
        assertEquals(baseOptions.size, baseOptions.map { it.id }.distinct().size)

        // Spend ONLY the first 6 slot on token 1 (exits base) -> second 6 and 5 MUST remain unspent!
        val firstSixSlot = poolState.dicePool[0]
        val secondSixSlot = poolState.dicePool[1]
        val fiveSlot = poolState.dicePool[2]

        val exitMove = poolState.legalMoves.first { it.tokenId == 1 && it.dieSlotId == firstSixSlot.id }
        val afterFirst6 = engine.applyMove(poolState, exitMove)
        assertTrue(afterFirst6.hasRemainingDiceMoves)
        assertEquals(listOf(6, 5), afterFirst6.state.remainingDice)
        assertTrue(afterFirst6.state.dicePool.first { it.id == firstSixSlot.id }.used)
        assertFalse(afterFirst6.state.dicePool.first { it.id == secondSixSlot.id }.used)
        assertFalse(afterFirst6.state.dicePool.first { it.id == fiveSlot.id }.used)

        // Spend second 6 slot on token 0 (4 -> 10)
        val moveSecond6 = afterFirst6.state.legalMoves.first { it.tokenId == 0 && it.dieSlotId == secondSixSlot.id }
        val afterSecond6 = engine.applyMove(afterFirst6.state, moveSecond6)
        assertTrue(afterSecond6.hasRemainingDiceMoves)
        assertEquals(listOf(5), afterSecond6.state.remainingDice)

        // Spend final 5 slot on token 0 (10 -> 15) -> turn ends cleanly with TWO_DICE for Yellow!
        val moveFive = afterSecond6.state.legalMoves.first { it.tokenId == 0 && it.dieSlotId == fiveSlot.id }
        val afterFive = engine.applyMove(afterSecond6.state, moveFive)
        assertFalse(afterFive.hasRemainingDiceMoves)
        assertEquals(PlayerColor.YELLOW, afterFive.state.activePlayer.color)
        assertEquals(TurnPhase.AWAITING_ROLL, afterFive.state.phase)
        assertEquals(NextRollType.TWO_DICE, afterFive.state.nextRollType)
        assertEquals(0, afterFive.state.consecutiveSixes)
        assertTrue(afterFive.state.dicePool.isEmpty())
    }

    @Test
    fun fourDiePoolFromSixThreeThenSixThenFiveResolvesAndExecutesCleanly() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(25))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        val r1 = engine.applyRoll(initial, listOf(6, 3)) as RollOutcome.RollAgainStacked
        assertEquals(1, r1.state.consecutiveSixes)
        val r2 = engine.applyRoll(r1.state, listOf(6)) as RollOutcome.RollAgainStacked
        assertEquals(2, r2.state.consecutiveSixes)
        assertEquals(NextRollType.BONUS_SINGLE, r2.state.nextRollType)
        val r3 = engine.applyRoll(r2.state, listOf(5)) as RollOutcome.MultipleLegalMoves

        assertEquals(listOf(6, 3, 6, 5), r3.state.remainingDice)
        assertEquals(4, r3.state.dicePool.size)
        assertEquals(4, r3.state.dicePool.map { it.id }.distinct().size)

        val opts = TokenMoveOptionResolver.optionsForToken(r3.state, TokenRef(PlayerColor.RED, 0))
        assertTrue(opts.isNotEmpty())
        assertEquals(opts.size, opts.map { it.id }.distinct().size)

        // Execute the longest combined option (exit on 6, then 3 + 6 + 5 = progress 14)
        val longest = opts.maxByOrNull { it.moves.size }!!
        assertEquals(4, longest.moves.size)
        var s = r3.state
        for (step in longest.moves) {
            val legal = s.legalMoves.first { it.dieSlotId == step.dieSlotId && it.tokenId == step.tokenId }
            s = engine.applyMove(s, legal).state
        }
        assertEquals(PlayerColor.YELLOW, s.activePlayer.color)
        assertEquals(NextRollType.TWO_DICE, s.nextRollType)
        assertEquals(14, s.playerByColor(PlayerColor.RED)!!.tokens[0].progress)
    }

    @Test
    fun threeSixesFromDoubleSixPlusBonusSixCancelsTurnAndResetsNextPlayerToTwoDice() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(7))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        val open = engine.applyRoll(initial, listOf(6, 6)) as RollOutcome.RollAgainStacked
        assertEquals(2, open.state.consecutiveSixes)
        assertEquals(NextRollType.BONUS_SINGLE, open.state.nextRollType)

        val third = engine.applyRoll(open.state, listOf(6))
        assertTrue(third is RollOutcome.TripleSixCancelled)
        assertEquals(TurnPhase.TURN_CANCELLED_TRIPLE_SIX, third.state.phase)
        assertEquals(3, third.state.consecutiveSixes)
        assertEquals("3 sixes – turn lost!", third.state.lastEventMessage)
        assertTrue(third.state.dicePool.isEmpty())
        assertTrue(third.state.remainingDice.isEmpty())

        val next = engine.advanceTurnAfterSkip(third.state)
        assertEquals(PlayerColor.YELLOW, next.activePlayer.color)
        assertEquals(TurnPhase.AWAITING_ROLL, next.phase)
        assertEquals(NextRollType.TWO_DICE, next.nextRollType)
        assertEquals(0, next.consecutiveSixes)
    }

    @Test
    fun threeSixesFromSixThreeThenBonusSixThenBonusSixCancelsTurnImmediately() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(8))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        val open = engine.applyRoll(initial, listOf(6, 3)) as RollOutcome.RollAgainStacked
        assertEquals(1, open.state.consecutiveSixes)
        val bonus1 = engine.applyRoll(open.state, listOf(6)) as RollOutcome.RollAgainStacked
        assertEquals(2, bonus1.state.consecutiveSixes)
        assertEquals(NextRollType.BONUS_SINGLE, bonus1.state.nextRollType)

        val bonus2 = engine.applyRoll(bonus1.state, listOf(6))
        assertTrue(bonus2 is RollOutcome.TripleSixCancelled)
        assertEquals(3, bonus2.state.consecutiveSixes)
        assertTrue(bonus2.state.dicePool.isEmpty())
        assertEquals("3 sixes – turn lost!", bonus2.state.lastEventMessage)

        val next = engine.advanceTurnAfterSkip(bonus2.state)
        assertEquals(PlayerColor.YELLOW, next.activePlayer.color)
        assertEquals(NextRollType.TWO_DICE, next.nextRollType)
        assertEquals(0, next.consecutiveSixes)
    }

    @Test
    fun baseExitRequiresSixAndUnplayableDieIsAutoSkipped() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(5))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        // All tokens in base: 4 + 5 has no legal moves
        val noMoveRoll = engine.applyRoll(initial, listOf(4, 5))
        assertTrue(noMoveRoll is RollOutcome.NoLegalMoves)
        val nextAfterSkip = engine.advanceTurnAfterSkip(noMoveRoll.state)
        assertEquals(PlayerColor.YELLOW, nextAfterSkip.activePlayer.color)
        assertEquals(NextRollType.TWO_DICE, nextAfterSkip.nextRollType)

        // Token 0 at progress 55 (1 step from Home), tokens 1..3 in base.
        // Roll 1 + 4 -> 1 brings token 0 home, leaving 4 with NO legal moves (skipped automatically),
        // while Home bonus grants a single-die bonus roll!
        val nearHome = initial.copy(
            players = initial.players.map { p ->
                if (p.color == PlayerColor.RED) {
                    p.copy(
                        tokens = listOf(
                            Token(0, PlayerColor.RED, 55),
                            Token(1, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                        )
                    )
                } else p
            }
        )
        val roll14 = engine.applyRoll(nearHome, listOf(1, 4)) as RollOutcome.SingleLegalMove
        assertEquals(1, roll14.move.dieValueUsed)
        val afterHome = engine.applyMove(roll14.state, roll14.move)
        assertFalse("Unplayable leftover 4 must be skipped automatically", afterHome.hasRemainingDiceMoves)
        assertTrue("Reaching home must still grant single-die bonus roll", afterHome.grantedExtraRoll)
        assertEquals(NextRollType.BONUS_SINGLE, afterHome.state.nextRollType)
        assertEquals(PlayerColor.RED, afterHome.state.activePlayer.color)
    }

    @Test
    fun bonusRollFromCaptureIsGrantedAsSingleDieOnlyAfterOpeningPoolIsSpent() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(9))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE).let { s ->
            s.copy(
                players = s.players.map { p ->
                    when (p.color) {
                        PlayerColor.RED -> p.copy(tokens = p.tokens.map { if (it.id == 0) it.copy(progress = 24) else it })
                        PlayerColor.YELLOW -> p.copy(tokens = p.tokens.map { if (it.id == 0) it.copy(progress = 1) else it })
                        else -> p
                    }
                }
            )
        }

        val rolled = engine.applyRoll(initial, listOf(5, 3)) as RollOutcome.MultipleLegalMoves
        val pick3 = engine.selectDieValue(rolled.state, 3)
        val capOutcome = engine.applyMove(pick3, pick3.resolveMoveForToken(TokenRef(PlayerColor.RED, 0))!!)
        assertTrue(capOutcome.move.capturedTokens.isNotEmpty())
        assertTrue(capOutcome.hasRemainingDiceMoves)
        assertFalse(capOutcome.grantedExtraRoll)
        assertEquals(1, capOutcome.state.pendingBonusRolls)

        val spend5 = engine.applyMove(capOutcome.state, capOutcome.state.resolveMoveForToken(TokenRef(PlayerColor.RED, 0))!!)
        assertFalse(spend5.hasRemainingDiceMoves)
        assertTrue(spend5.grantedExtraRoll)
        assertEquals(NextRollType.BONUS_SINGLE, spend5.state.nextRollType)
        assertEquals(PlayerColor.RED, spend5.state.activePlayer.color)
        assertEquals(TurnPhase.AWAITING_ROLL, spend5.state.phase)
    }

    @Test
    fun savedStateValidationAndRepairFixesStuckSingleDieAndRoundTripsDuplicatePool() {
        val rules = RuleSetRegistry.forMode(GameModeId.QUICK, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(19))
        val initial = engine.createGame(twoPlayers(), GameModeId.QUICK, MatchFormat.ONE_VS_ONE)

        // 1. Corrupt "only one die after crash" state: AWAITING_ROLL with BONUS_SINGLE but no pool/sixes/pending bonus
        val stuckSingleDie = initial.copy(
            phase = TurnPhase.AWAITING_ROLL,
            nextRollType = NextRollType.BONUS_SINGLE,
            isBonusSingleDieRoll = true,
            dicePool = emptyList(),
            remainingDice = emptyList(),
            consecutiveSixes = 0,
            pendingBonusRolls = 0,
            pendingSixBonusRoll = false
        )
        val repairedSingle = engine.validateAndRepairState(stuckSingleDie)
        assertEquals(NextRollType.TWO_DICE, repairedSingle.nextRollType)
        assertFalse(repairedSingle.isBonusSingleDieRoll)
        assertEquals(TurnPhase.AWAITING_ROLL, repairedSingle.phase)

        // 2. Corrupt AWAITING_MOVE with empty dice pool -> repairs back to AWAITING_ROLL + TWO_DICE
        val stuckEmptyMove = initial.copy(
            phase = TurnPhase.AWAITING_MOVE,
            dicePool = emptyList(),
            remainingDice = emptyList(),
            legalMoves = emptyList()
        )
        val repairedMove = engine.validateAndRepairState(stuckEmptyMove)
        assertEquals(TurnPhase.AWAITING_ROLL, repairedMove.phase)
        assertEquals(NextRollType.TWO_DICE, repairedMove.nextRollType)

        // 3. Lossless round-trip of a live [6, 6, 5] pool through Firestore mapper
        val open = (engine.applyRoll(initial, listOf(6, 6)) as RollOutcome.RollAgainStacked).state
        val poolState = (engine.applyRoll(open, listOf(5)) as RollOutcome.MultipleLegalMoves).state
        val secondSix = poolState.dicePool[1]
        val selected = engine.selectDieSlot(poolState, secondSix.id)

        val serialized = GameStateFirestoreMapper.toFirestoreMap(selected)
        val restored = GameStateFirestoreMapper.fromFirestoreMap(serialized)
        assertNotNull(restored)
        assertEquals(listOf(6, 6, 5), restored!!.remainingDice)
        assertEquals(3, restored.dicePool.size)
        assertEquals(secondSix.id, restored.selectedDieId)
        assertEquals(6, restored.selectedDieValue)
        assertEquals(2, restored.consecutiveSixes)
        assertTrue(restored.legalMoves.all { it.dieSlotId >= 0 })
    }

    @Test
    fun fuzz500RandomBotOnlyGamesAcrossAll9ModesCompleteWithZeroExceptions() {
        val rng = Random(20260592)
        val modes = GameModeId.entries
        val botDifficulties = BotDifficulty.entries
        var totalTurnsSimulated = 0

        for (gameIdx in 0 until 500) {
            val mode = modes[gameIdx % modes.size]
            val format = when (gameIdx % 4) {
                0 -> MatchFormat.ONE_VS_ONE
                1 -> MatchFormat.FOUR_PLAYERS
                2 -> MatchFormat.TEAMS_2V2
                else -> MatchFormat.FOUR_PLAYERS
            }
            val playerCount = when {
                format == MatchFormat.ONE_VS_ONE -> 2
                format == MatchFormat.TEAMS_2V2 -> 4
                gameIdx % 4 == 3 -> 3
                else -> 4
            }
            val colors = when (playerCount) {
                2 -> listOf(PlayerColor.RED, PlayerColor.YELLOW)
                3 -> listOf(PlayerColor.RED, PlayerColor.GREEN, PlayerColor.YELLOW)
                else -> listOf(PlayerColor.RED, PlayerColor.GREEN, PlayerColor.YELLOW, PlayerColor.BLUE)
            }
            val setups = colors.mapIndexed { idx, color ->
                PlayerSetup(
                    seatIndex = idx,
                    nickname = "Bot${idx + 1}",
                    color = color,
                    controllerType = PlayerControllerType.BOT,
                    botDifficulty = botDifficulties[(gameIdx + idx) % botDifficulties.size]
                )
            }

            val ruleSet = RuleSetRegistry.forMode(mode, format)
            val engine = LudoEngine(ruleSet = ruleSet, eventRandom = Random(rng.nextInt()))
            val bot = LudoBotBrain(Random(rng.nextInt()))
            var state = engine.createGame(
                playerSetups = setups,
                mode = mode,
                matchFormat = format,
                timedDurationSeconds = 180
            )

            var steps = 0
            val maxSteps = 220
            while (!state.isMatchFinished && steps < maxSteps) {
                steps++
                totalTurnsSimulated++

                // Invariant: DieSlot IDs are always unique
                assertEquals(
                    "Duplicate DieSlot IDs in game=$gameIdx mode=$mode",
                    state.dicePool.size,
                    state.dicePool.map { it.id }.distinct().size
                )

                val prevPlayerIdx = state.activePlayerIndex
                state = when (state.phase) {
                    TurnPhase.AWAITING_ROLL -> {
                        val rawValues = if (state.nextRollType == NextRollType.TWO_DICE) {
                            listOf(rng.nextInt(1, 7), rng.nextInt(1, 7))
                        } else {
                            listOf(rng.nextInt(1, 7))
                        }
                        when (val outcome = engine.applyRoll(state, rawValues)) {
                            is RollOutcome.RollAgainStacked -> outcome.state
                            is RollOutcome.TripleSixCancelled,
                            is RollOutcome.NoLegalMoves -> engine.advanceTurnAfterSkip(outcome.state)
                            is RollOutcome.SingleLegalMove,
                            is RollOutcome.MultipleLegalMoves -> outcome.state
                        }
                    }

                    TurnPhase.AWAITING_MOVE -> {
                        // Also exercise TokenMoveOptionResolver on every active token to verify zero crashes!
                        val controlledColor = engine.controlledColor(state)
                        val controlledPlayer = state.playerByColor(controlledColor)
                        if (controlledPlayer != null) {
                            for (tok in controlledPlayer.tokens) {
                                val opts = TokenMoveOptionResolver.optionsForToken(state, TokenRef(controlledColor, tok.id))
                                assertEquals(
                                    "Duplicate move option chip IDs in game=$gameIdx mode=$mode",
                                    opts.size,
                                    opts.map { it.id }.distinct().size
                                )
                            }
                        }
                        TokenMoveOptionResolver.findAutoMove(state)

                        var working = state
                        if (working.activePlayer.doubleDiceActive) {
                            val target = bot.chooseDoubleDiceTarget(working, engine, working.activePlayer.setup.botDifficulty)
                            if (target != null) {
                                working = engine.applyDoubleDiceToDie(working, target)
                            }
                        }
                        if (working.legalMoves.isEmpty()) {
                            engine.advanceTurnAfterSkip(working)
                        } else {
                            val chosen = bot.chooseMove(
                                state = working,
                                ruleSet = ruleSet,
                                legalMoves = working.legalMoves,
                                difficulty = working.activePlayer.setup.botDifficulty
                            )
                            engine.applyMove(working, chosen).state
                        }
                    }

                    TurnPhase.AWAITING_BOMB_PLACEMENT -> {
                        val pending = state.powerUpState.pendingBombPlacement
                        if (pending != null && pending.validTrackIndices.isNotEmpty()) {
                            val sq = bot.choosePendingBombSquare(
                                state = state,
                                ruleSet = ruleSet,
                                validTrackIndices = pending.validTrackIndices,
                                difficulty = state.activePlayer.setup.botDifficulty
                            )
                            engine.placePendingBomb(state, sq)
                        } else {
                            engine.advanceTurnAfterSkip(state)
                        }
                    }

                    TurnPhase.NO_LEGAL_MOVES,
                    TurnPhase.TURN_CANCELLED_TRIPLE_SIX -> engine.advanceTurnAfterSkip(state)

                    TurnPhase.MATCH_FINISHED -> state
                }

                // Invariant: whenever the turn hands off to a DIFFERENT player, roll state MUST reset to TWO_DICE!
                if (!state.isMatchFinished && state.activePlayerIndex != prevPlayerIdx) {
                    assertEquals(
                        "New player must start with TWO_DICE (game=$gameIdx mode=$mode)",
                        NextRollType.TWO_DICE,
                        state.nextRollType
                    )
                    assertEquals(0, state.consecutiveSixes)
                    assertTrue(state.dicePool.isEmpty())
                }

                // Periodically exercise validateAndRepairState mid-game
                if (steps % 25 == 0) {
                    state = engine.validateAndRepairState(state)
                }
            }
        }

        assertTrue("Expected >50,000 simulated steps across 500 games", totalTurnsSimulated > 50_000)
    }

    @Test
    fun noLegalMovesMessageDistinguishesNoSixFromBlockedMovesAndPreservesRolledDice() {
        val rules = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(77))
        val initial = engine.createGame(twoPlayers(), GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)

        // All tokens in base rolling [3, 4] -> clearly says "No 6!" and keeps rolled dice visible
        val noSix = engine.applyRoll(initial, listOf(3, 4))
        assertTrue(noSix is RollOutcome.NoLegalMoves)
        assertEquals(TurnPhase.NO_LEGAL_MOVES, noSix.state.phase)
        assertEquals(listOf(3, 4), noSix.state.rolledDice)
        assertEquals(3, noSix.state.lastDiceValue)
        assertEquals(4, noSix.state.lastSecondDiceValue)
        assertTrue(
            "Expected 'No 6!' in message, got: ${noSix.state.lastEventMessage}",
            noSix.state.lastEventMessage.contains("No 6!")
        )

        // Token on board 1 step from home rolling [3, 4] -> overshoots, says "No legal moves!"
        val overshootState = initial.copy(
            players = initial.players.map { p ->
                if (p.color == PlayerColor.RED) {
                    p.copy(
                        tokens = listOf(
                            Token(0, PlayerColor.RED, 55),
                            Token(1, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                        )
                    )
                } else p
            }
        )
        val noMoves = engine.applyRoll(overshootState, listOf(3, 4))
        assertTrue(noMoves is RollOutcome.NoLegalMoves)
        assertTrue(
            "Expected 'No legal moves!' in message, got: ${noMoves.state.lastEventMessage}",
            noMoves.state.lastEventMessage.contains("No legal moves!")
        )
    }

    @Test
    fun magicModeFourAndThreeMoveOptionResolverNeverCrashes() {
        val rules = RuleSetRegistry.forMode(GameModeId.MAGIC, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(ruleSet = rules, eventRandom = Random(123))
        val initial = engine.createGame(twoPlayers(), GameModeId.MAGIC, MatchFormat.ONE_VS_ONE).let { s ->
            s.copy(
                players = s.players.map { p ->
                    if (p.color == PlayerColor.RED) {
                        p.copy(
                            doubleDiceActive = true,
                            tokens = listOf(
                                Token(0, PlayerColor.RED, 8),
                                Token(1, PlayerColor.RED, 14),
                                Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                                Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                            )
                        )
                    } else p
                }
            )
        }
        val rolled = engine.applyRoll(initial, listOf(4, 3))
        assertTrue(rolled is RollOutcome.MultipleLegalMoves)
        val opts0 = TokenMoveOptionResolver.optionsForToken(rolled.state, TokenRef(PlayerColor.RED, 0))
        val opts1 = TokenMoveOptionResolver.optionsForToken(rolled.state, TokenRef(PlayerColor.RED, 1))
        assertTrue("Expected options for token 0 (4, 3, and combined 7)", opts0.size >= 3)
        assertTrue("Expected options for token 1", opts1.size >= 3)
        assertEquals(opts0.size, opts0.map { it.id }.distinct().size)
    }

    @Test
    fun full1v1MatchesReachMatchFinishedAcrossAll9Modes() {
        val rng = Random(92010)
        for (mode in GameModeId.entries) {
            val rules = RuleSetRegistry.forMode(mode, MatchFormat.ONE_VS_ONE)
            val engine = LudoEngine(ruleSet = rules, eventRandom = Random(rng.nextInt()))
            val bot = LudoBotBrain(Random(rng.nextInt()))
            var state = engine.createGame(
                playerSetups = listOf(
                    PlayerSetup(0, "P1", PlayerColor.RED, PlayerControllerType.BOT, BotDifficulty.HARD),
                    PlayerSetup(1, "P2", PlayerColor.YELLOW, PlayerControllerType.BOT, BotDifficulty.MEDIUM)
                ),
                mode = mode,
                matchFormat = MatchFormat.ONE_VS_ONE,
                timedDurationSeconds = 90
            )
            var steps = 0
            while (!state.isMatchFinished && steps < 2500) {
                steps++
                if (mode == GameModeId.TIMED && steps % 4 == 0) {
                    state = engine.tickTimedClock(state, 1)
                    if (state.isMatchFinished) break
                }
                state = when (state.phase) {
                    TurnPhase.AWAITING_ROLL -> {
                        val vals = if (state.nextRollType == NextRollType.TWO_DICE) {
                            listOf(rng.nextInt(1, 7), rng.nextInt(1, 7))
                        } else {
                            listOf(rng.nextInt(1, 7))
                        }
                        when (val out = engine.applyRoll(state, vals)) {
                            is RollOutcome.RollAgainStacked -> out.state
                            is RollOutcome.TripleSixCancelled,
                            is RollOutcome.NoLegalMoves -> engine.advanceTurnAfterSkip(out.state)
                            is RollOutcome.SingleLegalMove,
                            is RollOutcome.MultipleLegalMoves -> out.state
                        }
                    }
                    TurnPhase.AWAITING_MOVE -> {
                        var w = state
                        if (w.activePlayer.doubleDiceActive) {
                            bot.chooseDoubleDiceTarget(w, engine, w.activePlayer.setup.botDifficulty)?.let {
                                w = engine.applyDoubleDiceToDie(w, it)
                            }
                        }
                        if (w.legalMoves.isEmpty()) {
                            engine.advanceTurnAfterSkip(w)
                        } else {
                            val m = bot.chooseMove(w, rules, w.legalMoves, w.activePlayer.setup.botDifficulty)
                            engine.applyMove(w, m).state
                        }
                    }
                    TurnPhase.AWAITING_BOMB_PLACEMENT -> {
                        val pending = state.powerUpState.pendingBombPlacement
                        if (pending != null && pending.validTrackIndices.isNotEmpty()) {
                            val sq = bot.choosePendingBombSquare(state, rules, pending.validTrackIndices, BotDifficulty.HARD)
                            engine.placePendingBomb(state, sq)
                        } else {
                            engine.advanceTurnAfterSkip(state)
                        }
                    }
                    TurnPhase.NO_LEGAL_MOVES,
                    TurnPhase.TURN_CANCELLED_TRIPLE_SIX -> engine.advanceTurnAfterSkip(state)
                    TurnPhase.MATCH_FINISHED -> state
                }
            }
            assertTrue("1v1 mode=$mode must reach MATCH_FINISHED cleanly (stopped at steps=$steps, phase=${state.phase})", state.isMatchFinished)
            assertTrue("1v1 mode=$mode must have a winner in finishOrder", state.finishOrder.isNotEmpty())
        }
    }
}
