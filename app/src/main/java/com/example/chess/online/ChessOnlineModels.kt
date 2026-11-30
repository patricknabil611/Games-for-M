package com.example.chess.online

import androidx.annotation.Keep
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessTimeControl
import com.example.online.RoomStatus
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class ChessLeaderboardEntryDoc(
    @DocumentId val docId: String = "",
    val userId: String = "",
    val nickname: String = "Player",
    val avatarId: String = "",
    val googleLinked: Boolean = true,
    val wins: Long = 0L,
    val losses: Long = 0L,
    val draws: Long = 0L,
    val gamesPlayed: Long = 0L,
    val weeklyWins: Long = 0L,
    val weeklyLosses: Long = 0L,
    val weeklyDraws: Long = 0L,
    val weeklyGamesPlayed: Long = 0L,
    val weekKey: String = "",
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class RankedChessLeaderboardRow(
    val rank: Int,
    val entry: ChessLeaderboardEntryDoc,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val gamesPlayed: Int,
    val winRatePercent: Int
)

data class ChessLeaderboardSnapshot(
    val topEntries: List<RankedChessLeaderboardRow> = emptyList(),
    val myRow: RankedChessLeaderboardRow? = null,
    val totalPlayers: Int = 0
)

enum class ChessMatchOutcome {
    WIN,
    LOSS,
    DRAW
}

@Keep
@IgnoreExtraProperties
data class ChessOnlineRoom(
    @DocumentId val docId: String = "",
    val roomCode: String = "",
    val hostUid: String = "",
    val status: RoomStatus = RoomStatus.LOBBY,
    val publicMatchmaking: Boolean = false,
    val timeControl: ChessTimeControl = ChessTimeControl.MIN_5,
    val memberUids: List<String> = emptyList(),
    val whiteUid: String = "",
    val whiteNickname: String = "",
    val whiteAvatarId: String = "",
    val whiteConnected: Boolean = false,
    val whiteLastHeartbeatMs: Long = 0L,
    val whiteTimeMs: Long = 0L,
    val whiteRematchVoted: Boolean = false,
    val blackUid: String = "",
    val blackNickname: String = "",
    val blackAvatarId: String = "",
    val blackConnected: Boolean = false,
    val blackLastHeartbeatMs: Long = 0L,
    val blackTimeMs: Long = 0L,
    val blackRematchVoted: Boolean = false,
    val moves: List<String> = emptyList(),
    val moveSeq: Int = 0,
    val drawOfferBy: String = "",
    val winnerColor: String = "",
    val endReason: String = "",
    val lastActionSummary: String = "",
    val turnStartedAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun colorForUid(uid: String): ChessColor? = when (uid) {
        whiteUid -> ChessColor.WHITE
        blackUid -> ChessColor.BLACK
        else -> null
    }

    fun opponentColorForUid(uid: String): ChessColor? = colorForUid(uid)?.opposite()

    fun parsedEndReason(): ChessEndReason? =
        ChessEndReason.entries.firstOrNull { it.name == endReason }

    fun parsedWinner(): ChessColor? = when (winnerColor) {
        "WHITE" -> ChessColor.WHITE
        "BLACK" -> ChessColor.BLACK
        else -> null
    }

    fun parsedDrawOffer(): ChessColor? = when (drawOfferBy) {
        "WHITE" -> ChessColor.WHITE
        "BLACK" -> ChessColor.BLACK
        else -> null
    }
}
