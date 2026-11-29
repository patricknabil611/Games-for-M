package com.example.engine

import com.example.bot.MatchSeatPlanner
import com.example.bot.SeatConfig
import com.example.bot.SeatOccupancy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardPerspectiveAndColorSetupTest {

    @Test
    fun everyPlayerColorRotatesToBottomLeftAndOpponentToTopRight() {
        for (playerColor in PlayerColor.entries) {
            val qt = LudoBoardGeometry.quarterTurnsForBottomLeft(playerColor)
            assertEquals(
                "Anchor color $playerColor should occupy Bottom-Left (corner 3)",
                playerColor,
                LudoBoardGeometry.colorAtVisualCorner(3, qt)
            )
            assertEquals(
                "Opposite color of $playerColor should occupy Top-Right (corner 1)",
                playerColor.opposite(),
                LudoBoardGeometry.colorAtVisualCorner(1, qt)
            )

            // Every base token for the anchored color must land in the bottom-left 6x6 quadrant (rows 9..15, cols 0..6)
            for (tokenId in 0..3) {
                val (rawR, rawC) = LudoBoardGeometry.baseTokenCenter(playerColor, tokenId)
                val (viewR, viewC) = LudoBoardGeometry.toViewPosition(rawR, rawC, qt)
                assertTrue("Expected $playerColor token $tokenId viewR >= 9f, got $viewR", viewR in 9f..15f)
                assertTrue("Expected $playerColor token $tokenId viewC <= 6f, got $viewC", viewC in 0f..6f)

                val (backR, backC) = LudoBoardGeometry.toLogicalPosition(viewR, viewC, qt)
                assertEquals(rawR, backR, 0.001f)
                assertEquals(rawC, backC, 0.001f)
            }

            // Anchored color's 5-cell home column must always map to the bottom arm center column (13..9, 7)
            val rotatedHome = LudoBoardGeometry.homeColumnCoords(playerColor)
                .map { LudoBoardGeometry.toViewCell(it, qt) }
            val expectedBottomArm = listOf(
                BoardCoord(13, 7),
                BoardCoord(12, 7),
                BoardCoord(11, 7),
                BoardCoord(10, 7),
                BoardCoord(9, 7)
            )
            assertEquals("Home column for $playerColor should enter from bottom arm", expectedBottomArm, rotatedHome)
        }
    }

    @Test
    fun toViewCellMatchesToViewPositionForAllTrackCellsAndRotations() {
        for (qt in 0..3) {
            for (coord in LudoBoardGeometry.OUTER_TRACK) {
                val viewCell = LudoBoardGeometry.toViewCell(coord, qt)
                val (viewR, viewC) = LudoBoardGeometry.toViewPosition(coord.row + 0.5f, coord.col + 0.5f, qt)
                assertEquals(viewCell.row + 0.5f, viewR, 0.001f)
                assertEquals(viewCell.col + 0.5f, viewC, 0.001f)
            }
        }
    }

    @Test
    fun oneVsOneSetupSupportsAllFourColorsPairedWithOppositeCorner() {
        for (chosen in listOf(PlayerColor.RED, PlayerColor.BLUE, PlayerColor.YELLOW, PlayerColor.GREEN)) {
            val seats = listOf(
                SeatConfig(
                    seatIndex = 0,
                    occupancy = SeatOccupancy.HUMAN,
                    nickname = "Player 1",
                    color = chosen
                ),
                SeatConfig(
                    seatIndex = 1,
                    occupancy = SeatOccupancy.BOT,
                    nickname = "Bot 2",
                    color = chosen.opposite()
                )
            )
            val setups = MatchSeatPlanner.buildMatchSetups(
                seats = seats,
                matchFormat = MatchFormat.ONE_VS_ONE,
                mode = GameModeId.CLASSIC
            )
            assertEquals(2, setups.size)
            assertEquals(chosen, setups[0].color)
            assertEquals(chosen.opposite(), setups[1].color)
            assertEquals(false, setups[0].isBot)
            assertEquals(true, setups[1].isBot)
        }
    }
}
