package com.example.engine

import com.example.bot.LudoBotBrain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Verifies the "Bomber" game mode:
 * Classic 4-token Ludo rules combined with Magic items, Arrow shortcuts, and Chaos events every 3 rounds
 * (without token pairing or blockades).
 */
class BomberModeTest {

    private fun twoPlayers() = listOf(
        PlayerSetup(0, "Red", PlayerColor.RED),
        PlayerSetup(2, "Yellow", PlayerColor.YELLOW)
    )

    private fun fourBotPlayers() = listOf(
        PlayerSetup(0, "Red Bot", PlayerColor.RED, PlayerControllerType.BOT, BotDifficulty.HARD),
        PlayerSetup(1, "Green Bot", PlayerColor.GREEN, PlayerControllerType.BOT, BotDifficulty.MEDIUM),
        PlayerSetup(2, "Yellow Bot", PlayerColor.YELLOW, PlayerControllerType.BOT, BotDifficulty.HARD),
        PlayerSetup(3, "Blue Bot", PlayerColor.BLUE, PlayerControllerType.BOT, BotDifficulty.MEDIUM)
    )

    @Test
    fun bomberRuleSetCombinesClassicCoreWithEveryTrickAndPowerUp() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.FOUR_PLAYERS)

        // Classic base rules
        assertEquals(4, rules.tokensPerPlayer)
        assertEquals(0, rules.startingTokensOnTrack)
        assertEquals(4, rules.tokensHomeToWin)
        assertFalse(rules.requiresCaptureBeforeHomeColumn)
        assertFalse(rules.timedScoringEnabled)
        assertNull(rules.eliminationEveryNRounds)
        assertEquals(2, rules.diceCount)

        // Tricks & power-ups enabled simultaneously
        assertTrue(rules.magicItemsEnabled)
        assertTrue(rules.arrowsEnabled)
        assertEquals(3, rules.chaosEventsEveryNRounds)

        // 2v2 Teams also supported
        val teamRules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.TEAMS_2V2)
        assertTrue(teamRules.teamsMode)
        assertTrue(teamRules.magicItemsEnabled)
        assertTrue(teamRules.arrowsEnabled)
        assertEquals(3, teamRules.chaosEventsEveryNRounds)
    }

    @Test
    fun bomberSpawnsInitialMagicItemsAvoidingArrowTailsAndStartsAllTokensInBase() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(42))
        val state = engine.createGame(twoPlayers(), GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)

        // Classic start: all 4 tokens start in base
        for (player in state.players) {
            assertTrue(player.tokens.all { it.isInBase })
        }

        // Magic tiles spawn on valid non-safe, non-arrow-tail squares
        assertEquals(3, state.powerUpState.tiles.size)
        val arrowTails = LudoBoardGeometry.ARROW_SHORTCUTS.keys
        val safeSquares = state.chaosState.activeSafeTrackIndices ?: LudoBoardGeometry.SAFE_TRACK_INDICES
        for (tile in state.powerUpState.tiles) {
            assertFalse("Magic item must not spawn on arrow tail ${tile.trackIndex}", tile.trackIndex in arrowTails)
            assertFalse("Magic item must not spawn on safe square ${tile.trackIndex}", tile.trackIndex in safeSquares)
        }
    }

    @Test
    fun bomberAllowsHomeColumnEntryWithoutCaptureLikeClassic() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(7))
        val base = engine.createGame(twoPlayers(), GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val custom = base.copy(
            players = base.players.map { p ->
                if (p.color == PlayerColor.RED) {
                    p.copy(
                        hasCapturedOpponent = false,
                        capturesMade = 0,
                        tokens = listOf(
                            Token(0, PlayerColor.RED, 49),
                            Token(1, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                        )
                    )
                } else p
            }
        )

        val roll = engine.applyRoll(custom, listOf(3, 1))
        val moveIntoHomeColumn = roll.state.legalMoves.firstOrNull {
            it.color == PlayerColor.RED && it.tokenId == 0 && it.dieValueUsed == 3
        }
        assertNotNull("Expected Red token to enter home column without needing a capture", moveIntoHomeColumn)
        assertEquals(52, moveIntoHomeColumn!!.toProgress)
    }

    @Test
    fun bomberActivatesArrowShortcutOnExactLanding() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(99))
        val base = engine.createGame(twoPlayers(), GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val arrowStart = LudoBoardGeometry.ARROW_SHORTCUTS.keys.min()
        val arrowEnd = LudoBoardGeometry.ARROW_SHORTCUTS.getValue(arrowStart)
        val custom = base.copy(
            powerUpState = PowerUpState(),
            players = base.players.map { p ->
                if (p.color == PlayerColor.RED) {
                    p.copy(
                        tokens = listOf(
                            Token(0, PlayerColor.RED, arrowStart - 2),
                            Token(1, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                        )
                    )
                } else p
            }
        )

        val roll = engine.applyRoll(custom, listOf(2, 1))
        val moveOntoArrow = roll.state.legalMoves.first {
            it.color == PlayerColor.RED && it.tokenId == 0 && it.dieValueUsed == 2
        }
        assertEquals(arrowStart, moveOntoArrow.arrowFromTrackIndex)
        assertEquals(arrowEnd, moveOntoArrow.arrowToTrackIndex)
        val outcome = engine.applyMove(roll.state, moveOntoArrow)
        assertEquals(arrowEnd, outcome.state.playerByColor(PlayerColor.RED)!!.tokens[0].progress)
    }

    @Test
    fun bomberKeepsSameSquareTokensIndependentAndRocketMovesOnlySelectedToken() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)
        val engine = LudoEngine(rules, Random(123))
        val base = engine.createGame(twoPlayers(), GameModeId.BOMBER, MatchFormat.ONE_VS_ONE)

        // Place Red token 0 at progress 14 (non-safe, non-arrow) and Red token 1 at progress 12.
        // Place a Rocket tile at trackIndex 16.
        // Place Yellow token 0 right behind trackIndex 14 (for Yellow, track 12 = progress 38).
        val custom = base.copy(
            powerUpState = PowerUpState(
                tiles = listOf(PowerUpTile(id = 1, trackIndex = 16, type = PowerUpType.ROCKET)),
                nextEntityId = 2
            ),
            players = base.players.map { p ->
                when (p.color) {
                    PlayerColor.RED -> p.copy(
                        tokens = listOf(
                            Token(0, PlayerColor.RED, 14),
                            Token(1, PlayerColor.RED, 12),
                            Token(2, PlayerColor.RED, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.RED, Token.BASE_PROGRESS)
                        )
                    )
                    PlayerColor.YELLOW -> p.copy(
                        tokens = listOf(
                            Token(0, PlayerColor.YELLOW, 38), // trackIndex = (26 + 38) % 52 = 12
                            Token(1, PlayerColor.YELLOW, Token.BASE_PROGRESS),
                            Token(2, PlayerColor.YELLOW, Token.BASE_PROGRESS),
                            Token(3, PlayerColor.YELLOW, Token.BASE_PROGRESS)
                        )
                    )
                    else -> p
                }
            }
        )

        // Red rolls [2, 2]: first 2 lands token 1 onto token 0 at 14 — they stay independent!
        val roll = engine.applyRoll(custom, listOf(2, 2))
        val stackMove = roll.state.legalMoves.first { it.color == PlayerColor.RED && it.tokenId == 1 }
        val stackedOutcome = engine.applyMove(roll.state, stackMove)
        val redAfterStack = stackedOutcome.state.playerByColor(PlayerColor.RED)!!
        assertEquals(14, redAfterStack.tokens[0].progress)
        assertEquals(14, redAfterStack.tokens[1].progress)

        // Both tokens 0 and 1 have separate single-token legal moves for the second 2
        val movesFor0 = stackedOutcome.state.legalMoves.filter { it.tokenId == 0 }
        val movesFor1 = stackedOutcome.state.legalMoves.filter { it.tokenId == 1 }
        assertTrue(movesFor0.isNotEmpty())
        assertTrue(movesFor1.isNotEmpty())
        assertEquals(listOf(0), movesFor0.first().tokenIds)

        // Moving token 0 onto the Rocket tile at 16 boosts ONLY token 0; token 1 stays on 14!
        val rocketOutcome = engine.applyMove(stackedOutcome.state, movesFor0.first())
        assertEquals(PowerUpType.ROCKET, rocketOutcome.collectedPowerUp)
        val redAfterRocket = rocketOutcome.state.playerByColor(PlayerColor.RED)!!
        assertTrue("Rocket must boost token 0 past 16", redAfterRocket.tokens[0].progress > 16)
        assertEquals("Token 1 must remain independent on 14", 14, redAfterRocket.tokens[1].progress)
    }

    @Test
    fun bomberTriggersChaosEventAfterThreeRoundsAndCompletesBotMatchCleanly() {
        val rules = RuleSetRegistry.forMode(GameModeId.BOMBER, MatchFormat.FOUR_PLAYERS)
        val rng = Random(2026)
        val engine = LudoEngine(rules, Random(2027))
        val bot = LudoBotBrain(Random(2028))
        var state = engine.createGame(fourBotPlayers(), GameModeId.BOMBER, MatchFormat.FOUR_PLAYERS)
        var sawChaosEvent = false
        var steps = 0

        while (!state.isMatchFinished && steps < 4000) {
            steps++
            if (state.chaosState.lastTriggeredEvent != null) {
                sawChaosEvent = true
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
                        val chosen = bot.chooseMove(w, rules, w.legalMoves, w.activePlayer.setup.botDifficulty)
                        engine.applyMove(w, chosen).state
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

        assertTrue("Expected at least one Chaos event during a Bomber match", sawChaosEvent)
        assertTrue("Expected Bomber 4P bot match to finish cleanly (steps=$steps, phase=${state.phase})", state.isMatchFinished)
    }
}
