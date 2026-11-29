package com.example.bot

import com.example.engine.BotDifficulty
import com.example.engine.GameModeId
import com.example.engine.MatchFormat
import com.example.engine.PlayerColor
import com.example.engine.PlayerControllerType
import com.example.engine.PlayerSetup

enum class SeatOccupancy(val label: String) {
    HUMAN("Human"),
    BOT("Bot"),
    EMPTY("Empty")
}

data class SeatConfig(
    val seatIndex: Int,
    val occupancy: SeatOccupancy,
    val nickname: String,
    val color: PlayerColor,
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val avatarId: String = ""
)

/**
 * Resolves the 4 setup seats + chosen [MatchFormat] into valid [PlayerSetup] entries:
 * - 1v1: 2 players seated in OPPOSITE corners (e.g., Red & Yellow).
 * - 4 Players: 4 players across all 4 corners.
 * - 2v2 Team: 4 players with partners seated in OPPOSITE corners (Red+Yellow vs Green+Blue).
 */
object MatchSeatPlanner {

    fun buildMatchSetups(
        seats: List<SeatConfig>,
        matchFormat: MatchFormat,
        @Suppress("UNUSED_PARAMETER") mode: GameModeId = GameModeId.CLASSIC
    ): List<PlayerSetup> {
        return buildMatchSetupsInternal(seats, matchFormat.playerCount, matchFormat.isTeamFormat)
    }

    fun buildMatchSetups(
        seats: List<SeatConfig>,
        targetPlayerCount: Int,
        mode: GameModeId = GameModeId.CLASSIC
    ): List<PlayerSetup> {
        val count = targetPlayerCount.coerceIn(mode.minPlayers, mode.maxPlayers)
        return buildMatchSetupsInternal(seats, count, isTeam = false)
    }

    fun colorsForPlayerCount(playerCount: Int): List<PlayerColor> = when (playerCount.coerceIn(2, 4)) {
        2 -> listOf(PlayerColor.RED, PlayerColor.YELLOW)
        3 -> listOf(PlayerColor.RED, PlayerColor.GREEN, PlayerColor.YELLOW)
        else -> listOf(PlayerColor.RED, PlayerColor.GREEN, PlayerColor.YELLOW, PlayerColor.BLUE)
    }

    private fun buildMatchSetupsInternal(
        seats: List<SeatConfig>,
        desiredCount: Int,
        isTeam: Boolean
    ): List<PlayerSetup> {
        require(seats.size in 2..4) { "Expected 2 to 4 seats" }
        val clampedCount = desiredCount.coerceIn(2, 4)

        val nonEmpty = seats.filter { it.occupancy != SeatOccupancy.EMPTY }.toMutableList()
        val emptySeats = seats.filter { it.occupancy == SeatOccupancy.EMPTY }.toMutableList()

        val neededBots = (clampedCount - nonEmpty.size).coerceAtLeast(0)
        repeat(neededBots) {
            val slot = emptySeats.removeFirstOrNull() ?: return@repeat
            nonEmpty += slot.copy(
                occupancy = SeatOccupancy.BOT,
                nickname = "Bot ${slot.seatIndex + 1}",
                botDifficulty = BotDifficulty.MEDIUM
            )
        }

        val activeSeats = nonEmpty.take(clampedCount)

        val finalColors = when {
            isTeam -> {
                // Partners sit opposite: Red + Yellow (Team A) vs Green + Blue (Team B)
                val used = mutableListOf<PlayerColor>()
                activeSeats.map { seat ->
                    if (seat.color !in used) {
                        used += seat.color
                        seat.color
                    } else {
                        val free = PlayerColor.entries.first { it !in used }
                        used += free
                        free
                    }
                }
            }
            activeSeats.size == 2 -> {
                // 1v1 always sits in OPPOSITE corners
                val c0 = activeSeats[0].color
                listOf(c0, c0.opposite())
            }
            else -> {
                val used = mutableListOf<PlayerColor>()
                activeSeats.map { seat ->
                    if (seat.color !in used) {
                        used += seat.color
                        seat.color
                    } else {
                        val free = PlayerColor.entries.first { it !in used }
                        used += free
                        free
                    }
                }
            }
        }

        return activeSeats.mapIndexed { idx, seat ->
            val defaultName = if (seat.occupancy == SeatOccupancy.BOT) {
                "Bot ${idx + 1}"
            } else {
                "Player ${idx + 1}"
            }
            PlayerSetup(
                seatIndex = seat.seatIndex,
                nickname = seat.nickname.trim().ifEmpty { defaultName },
                color = finalColors[idx],
                controllerType = if (seat.occupancy == SeatOccupancy.BOT) {
                    PlayerControllerType.BOT
                } else {
                    PlayerControllerType.HUMAN_LOCAL
                },
                botDifficulty = seat.botDifficulty,
                avatarId = seat.avatarId
            )
        }
    }
}
