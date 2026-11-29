package com.example.ui.game

import com.example.engine.GameModeId
import com.example.engine.LudoEngine
import com.example.engine.NextRollType
import com.example.engine.PlayerColor
import com.example.engine.PlayerControllerType
import com.example.engine.PlayerSetup
import com.example.engine.RollOutcome
import com.example.engine.RuleSetRegistry
import com.example.engine.TurnPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DiceCube3DEngineTest {

    @Test
    fun rollRandomFace_alwaysProducesValuesBetween1And6() {
        val random = Random(42)
        val seen = mutableSetOf<Int>()
        repeat(240) {
            val rolled = DiceCube3DEngine.rollRandomFace(random)
            assertTrue("Rolled value $rolled out of 1..6 range", rolled in 1..6)
            seen += rolled
        }
        assertEquals(setOf(1, 2, 3, 4, 5, 6), seen)
    }

    @Test
    fun targetAnglesForFace_orientEveryFace1To6DirectlyForward() {
        for (face in 1..6) {
            val angles = DiceCube3DEngine.targetAnglesForFace(face)
            val front = DiceCube3DEngine.frontFacingValue(
                rotXDeg = angles.rotX,
                rotYDeg = angles.rotY,
                rotZDeg = 0f
            )
            assertEquals("Face $face should orient forward for angles $angles", face, front)
        }
    }

    @Test
    fun standardDieGeometry_oppositeFacesSumToSevenAndHaveCorrectPipCounts() {
        val byValue = DiceCube3DEngine.faces.associateBy { it.value }
        assertEquals(6, byValue.size)
        for (value in 1..6) {
            val face = byValue.getValue(value)
            val opposite = byValue.getValue(7 - value)
            assertEquals(value, face.pips.size)
            assertEquals(-face.normal.x, opposite.normal.x, 0.001f)
            assertEquals(-face.normal.y, opposite.normal.y, 0.001f)
            assertEquals(-face.normal.z, opposite.normal.z, 0.001f)
        }
    }

    @Test
    fun rolledDiceValues_updateGameStateAccordingly() {
        val setups = listOf(
            PlayerSetup(0, "Red", PlayerColor.RED, PlayerControllerType.HUMAN_LOCAL),
            PlayerSetup(1, "Yellow", PlayerColor.YELLOW, PlayerControllerType.HUMAN_LOCAL)
        )
        val engine = LudoEngine(RuleSetRegistry.forMode(GameModeId.CLASSIC), Random(1))
        val initial = engine.createGame(setups, GameModeId.CLASSIC)

        // Rolling two non-6s with all tokens in base yields NoLegalMoves and updates rolledDice
        val nonSix = engine.applyTwoDiceRoll(initial, 3, 4)
        assertTrue(nonSix is RollOutcome.NoLegalMoves)
        assertEquals(listOf(3, 4), nonSix.state.rolledDice)
        assertEquals(TurnPhase.NO_LEGAL_MOVES, nonSix.state.phase)

        // Rolling 6 + 2 grants ONE bonus single-die roll before moving
        val rolledWithSix = engine.applyTwoDiceRoll(initial, 6, 2)
        assertTrue(rolledWithSix is RollOutcome.RollAgainStacked)
        assertEquals(listOf(6, 2), rolledWithSix.state.rolledDice)
        assertEquals(TurnPhase.AWAITING_ROLL, rolledWithSix.state.phase)
        assertEquals(NextRollType.BONUS_SINGLE, rolledWithSix.state.nextRollType)

        // Bonus single die = 4 pools [6, 2, 4] into AWAITING_MOVE with 4 base-exit moves for the 6
        val afterBonus = engine.applyRoll(rolledWithSix.state, listOf(4))
        assertTrue(afterBonus is RollOutcome.MultipleLegalMoves)
        assertEquals(listOf(6, 2, 4), afterBonus.state.rolledDice)
        assertEquals(TurnPhase.AWAITING_MOVE, afterBonus.state.phase)
        assertEquals(4, afterBonus.state.legalMoves.size)
    }
}
