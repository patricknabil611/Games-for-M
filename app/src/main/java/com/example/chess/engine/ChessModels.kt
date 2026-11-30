package com.example.chess.engine

enum class ChessColor(val displayName: String) {
    WHITE("White"),
    BLACK("Black");

    fun opposite(): ChessColor = if (this == WHITE) BLACK else WHITE
}

enum class PieceType(
    val displayName: String,
    val sanLetter: String,
    val uciPromoChar: Char,
    val materialValue: Int
) {
    PAWN("Pawn", "", 'p', 1),
    KNIGHT("Knight", "N", 'n', 3),
    BISHOP("Bishop", "B", 'b', 3),
    ROOK("Rook", "R", 'r', 5),
    QUEEN("Queen", "Q", 'q', 9),
    KING("King", "K", 'k', 0);

    companion object {
        val PROMOTION_CHOICES: List<PieceType> = listOf(QUEEN, ROOK, BISHOP, KNIGHT)

        fun fromUciPromo(c: Char?): PieceType? = when (c?.lowercaseChar()) {
            'q' -> QUEEN
            'r' -> ROOK
            'b' -> BISHOP
            'n' -> KNIGHT
            else -> null
        }
    }
}

data class ChessPiece(
    val color: ChessColor,
    val type: PieceType
)

/**
 * Chess square with rank 0..7 (0 = rank 1 / White back rank, 7 = rank 8 / Black back rank)
 * and file 0..7 (0 = 'a', 7 = 'h').
 */
data class Square(
    val rank: Int,
    val file: Int
) {
    val index: Int get() = rank * 8 + file
    val isLightSquare: Boolean get() = (rank + file) % 2 == 1
    val fileChar: Char get() = ('a' + file)
    val rankChar: Char get() = ('1' + rank)

    fun toAlgebraic(): String = "$fileChar$rankChar"

    fun isValid(): Boolean = rank in 0..7 && file in 0..7

    companion object {
        fun fromIndex(index: Int): Square = Square(rank = index / 8, file = index % 8)

        fun fromAlgebraic(str: String): Square? {
            if (str.length != 2) return null
            val f = str[0].lowercaseChar() - 'a'
            val r = str[1] - '1'
            if (r !in 0..7 || f !in 0..7) return null
            return Square(rank = r, file = f)
        }
    }
}

data class CastlingRights(
    val whiteKingSide: Boolean = true,
    val whiteQueenSide: Boolean = true,
    val blackKingSide: Boolean = true,
    val blackQueenSide: Boolean = true
) {
    fun toFenPart(): String {
        val sb = StringBuilder(4)
        if (whiteKingSide) sb.append('K')
        if (whiteQueenSide) sb.append('Q')
        if (blackKingSide) sb.append('k')
        if (blackQueenSide) sb.append('q')
        return if (sb.isEmpty()) "-" else sb.toString()
    }
}

data class ChessMove(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null,
    val isEnPassant: Boolean = false,
    val isCastleKingSide: Boolean = false,
    val isCastleQueenSide: Boolean = false
) {
    fun toUci(): String {
        val promo = promotion?.uciPromoChar?.toString().orEmpty()
        return "${from.toAlgebraic()}${to.toAlgebraic()}$promo"
    }

    companion object {
        fun parseUciSquares(uci: String): Triple<Square, Square, PieceType?>? {
            val clean = uci.trim().lowercase()
            if (clean.length !in 4..5) return null
            val from = Square.fromAlgebraic(clean.substring(0, 2)) ?: return null
            val to = Square.fromAlgebraic(clean.substring(2, 4)) ?: return null
            val promo = if (clean.length == 5) PieceType.fromUciPromo(clean[4]) else null
            return Triple(from, to, promo)
        }
    }
}

data class MoveRecord(
    val move: ChessMove,
    val san: String,
    val movedPiece: ChessPiece,
    val capturedPiece: ChessPiece? = null,
    val capturedSquare: Square? = null,
    val plyIndex: Int
)

enum class ChessTimeControl(
    val label: String,
    val shortLabel: String,
    val initialTimeMs: Long,
    val incrementMs: Long
) {
    NO_TIMER("No Timer", "No Timer", 0L, 0L),
    MIN_3("3 min", "3 min", 3 * 60_000L, 0L),
    MIN_5("5 min", "5 min", 5 * 60_000L, 0L),
    MIN_10("10 min", "10 min", 10 * 60_000L, 0L),
    BLITZ_3_2("3+2", "3+2", 3 * 60_000L, 2_000L),
    RAPID_10_5("10+5", "10+5", 10 * 60_000L, 5_000L);

    val hasClock: Boolean get() = initialTimeMs > 0L

    companion object {
        fun fromStorageKey(raw: String?): ChessTimeControl {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MIN_5
        }
    }
}

enum class ChessEndReason(val displayReason: String) {
    CHECKMATE("Checkmate"),
    STALEMATE("Stalemate"),
    THREEFOLD_REPETITION("Threefold Repetition"),
    FIFTY_MOVE_RULE("50-Move Rule"),
    INSUFFICIENT_MATERIAL("Insufficient Material"),
    DRAW_AGREEMENT("Draw by Agreement"),
    RESIGNATION("Resignation"),
    TIMEOUT("Time Out"),
    OPPONENT_DISCONNECTED("Opponent Disconnected")
}

sealed interface ChessGameStatus {
    data object Ongoing : ChessGameStatus
    data class Finished(
        val winner: ChessColor?, // null = Draw
        val reason: ChessEndReason
    ) : ChessGameStatus
}

data class ChessGameState(
    val board: List<ChessPiece?>,
    val sideToMove: ChessColor = ChessColor.WHITE,
    val castlingRights: CastlingRights = CastlingRights(),
    val enPassantTarget: Square? = null,
    val halfMoveClock: Int = 0,
    val fullMoveNumber: Int = 1,
    val positionCounts: Map<String, Int> = emptyMap(),
    val moveHistory: List<MoveRecord> = emptyList(),
    val capturedByWhite: List<PieceType> = emptyList(),
    val capturedByBlack: List<PieceType> = emptyList(),
    val lastMove: ChessMove? = null,
    val status: ChessGameStatus = ChessGameStatus.Ongoing,
    val inCheck: Boolean = false
) {
    fun pieceAt(square: Square): ChessPiece? = board[square.index]
    fun pieceAt(rank: Int, file: Int): ChessPiece? = board[rank * 8 + file]
    val isFinished: Boolean get() = status is ChessGameStatus.Finished

    fun materialBalanceFor(color: ChessColor): Int {
        var whiteScore = 0
        var blackScore = 0
        for (piece in board) {
            if (piece == null) continue
            if (piece.color == ChessColor.WHITE) whiteScore += piece.type.materialValue
            else blackScore += piece.type.materialValue
        }
        return if (color == ChessColor.WHITE) whiteScore - blackScore else blackScore - whiteScore
    }
}

enum class ChessSideChoice(val label: String) {
    WHITE("White"),
    BLACK("Black"),
    RANDOM("Random")
}
