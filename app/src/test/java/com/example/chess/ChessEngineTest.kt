package com.example.chess

import com.example.chess.engine.CastlingRights
import com.example.chess.engine.ChessBot
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessEngine
import com.example.chess.engine.ChessGameState
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessPiece
import com.example.chess.engine.PieceType
import com.example.chess.engine.Square
import com.example.engine.BotDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ChessEngineTest {

    private fun sq(alg: String): Square = Square.fromAlgebraic(alg)!!

    private fun playUci(state: ChessGameState, vararg ucis: String): ChessGameState {
        var cur = state
        for (u in ucis) {
            val (from, to, promo) = ChessMove.parseUciSquares(u)!!
            val next = ChessEngine.applyMove(cur, ChessMove(from, to, promo))
            assertNotNull("Expected legal move $u", next)
            cur = next!!
        }
        return cur
    }

    @Test
    fun initialPositionHas20LegalMoves() {
        val state = ChessEngine.initialState()
        val moves = ChessEngine.legalMoves(state)
        assertEquals(20, moves.size)
        assertEquals(ChessColor.WHITE, state.sideToMove)
        assertFalse(state.inCheck)
    }

    @Test
    fun castlingBothSidesLegalAndSanRecorded() {
        // White & Black kingside castling
        var state = playUci(
            ChessEngine.initialState(),
            "e2e4", "e7e5",
            "g1f3", "g8f6",
            "f1c4", "f8c5"
        )
        val whiteCastle = ChessEngine.legalMovesFrom(state, sq("e1")).firstOrNull { it.isCastleKingSide }
        assertNotNull(whiteCastle)
        state = ChessEngine.applyMove(state, whiteCastle!!)!!
        assertEquals("O-O", state.moveHistory.last().san)
        assertEquals(PieceType.KING, state.pieceAt(sq("g1"))?.type)
        assertEquals(PieceType.ROOK, state.pieceAt(sq("f1"))?.type)

        // Queenside castling test on clean position
        val qsPos = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("a1") to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
                sq("e8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            castlingRights = CastlingRights(whiteKingSide = false, whiteQueenSide = true, blackKingSide = false, blackQueenSide = false)
        )
        val qsMove = ChessEngine.legalMovesFrom(qsPos, sq("e1")).firstOrNull { it.isCastleQueenSide }
        assertNotNull(qsMove)
        val afterQs = ChessEngine.applyMove(qsPos, qsMove!!)!!
        assertEquals("O-O-O", afterQs.moveHistory.last().san)
        assertEquals(PieceType.KING, afterQs.pieceAt(sq("c1"))?.type)
        assertEquals(PieceType.ROOK, afterQs.pieceAt(sq("d1"))?.type)
    }

    @Test
    fun castlingBlockedWhenPassingThroughAttackedSquare() {
        val pos = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("h1") to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
                sq("f8") to ChessPiece(ChessColor.BLACK, PieceType.ROOK), // attacks f1!
                sq("a8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            castlingRights = CastlingRights(whiteKingSide = true, whiteQueenSide = false, blackKingSide = false, blackQueenSide = false)
        )
        val castle = ChessEngine.legalMovesFrom(pos, sq("e1")).firstOrNull { it.isCastleKingSide }
        assertNull("Cannot castle through attacked f1", castle)
    }

    @Test
    fun enPassantCaptureAndDiscoveredCheckPin() {
        // Normal en passant: 1. e4 a6 2. e5 d5 3. exd6
        var state = playUci(ChessEngine.initialState(), "e2e4", "a7a6", "e4e5", "d7d5")
        val epMove = ChessEngine.legalMovesFrom(state, sq("e5")).firstOrNull { it.isEnPassant }
        assertNotNull("Expected legal en passant move", epMove)
        assertEquals(sq("d6"), epMove!!.to)
        state = ChessEngine.applyMove(state, epMove)!!
        assertEquals("exd6", state.moveHistory.last().san)
        assertNull("Captured pawn on d5 should be removed", state.pieceAt(sq("d5")))
        assertEquals(PieceType.PAWN, state.pieceAt(sq("d6"))?.type)

        // Horizontal discovered check: White King a5, White Pawn d5, Black Pawn e5 (EP target e6), Black Rook h5
        val epPinned = ChessEngine.createPosition(
            pieces = mapOf(
                sq("a5") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("d5") to ChessPiece(ChessColor.WHITE, PieceType.PAWN),
                sq("e5") to ChessPiece(ChessColor.BLACK, PieceType.PAWN),
                sq("h5") to ChessPiece(ChessColor.BLACK, PieceType.ROOK),
                sq("h8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            sideToMove = ChessColor.WHITE,
            enPassantTarget = sq("e6")
        )
        val pinnedEp = ChessEngine.legalMovesFrom(epPinned, sq("d5")).firstOrNull { it.isEnPassant }
        assertNull("En passant exposing king horizontally to rook must be illegal", pinnedEp)
    }

    @Test
    fun pawnPromotionOffersAllFourPiecesAndProducesSan() {
        val pos = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e7") to ChessPiece(ChessColor.WHITE, PieceType.PAWN),
                sq("a1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("h8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            sideToMove = ChessColor.WHITE
        )
        val promoMoves = ChessEngine.legalMovesFrom(pos, sq("e7")).filter { it.to == sq("e8") }
        assertEquals(4, promoMoves.size)
        assertEquals(
            setOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT),
            promoMoves.mapNotNull { it.promotion }.toSet()
        )
        val queenPromo = promoMoves.first { it.promotion == PieceType.QUEEN }
        val after = ChessEngine.applyMove(pos, queenPromo)!!
        assertEquals(PieceType.QUEEN, after.pieceAt(sq("e8"))?.type)
        assertEquals("e8=Q+", after.moveHistory.last().san)
        assertTrue(after.inCheck)
    }

    @Test
    fun detectsCheckmateFoolsMate() {
        val state = playUci(ChessEngine.initialState(), "f2f3", "e7e5", "g2g4", "d8h4")
        assertTrue(state.inCheck)
        assertEquals("Qh4#", state.moveHistory.last().san)
        val fin = state.status as? ChessGameStatus.Finished
        assertNotNull(fin)
        assertEquals(ChessColor.BLACK, fin!!.winner)
        assertEquals(ChessEndReason.CHECKMATE, fin.reason)
    }

    @Test
    fun detectsStalemate() {
        // Black king trapped on h8, White king f7, White queen g6 -> Black to move has 0 moves & not in check
        val preStalemate = ChessEngine.createPosition(
            pieces = mapOf(
                sq("f7") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("g5") to ChessPiece(ChessColor.WHITE, PieceType.QUEEN),
                sq("h8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            sideToMove = ChessColor.WHITE
        )
        val stalemated = playUci(preStalemate, "g5g6")
        val fin = stalemated.status as? ChessGameStatus.Finished
        assertNotNull(fin)
        assertNull(fin!!.winner)
        assertEquals(ChessEndReason.STALEMATE, fin.reason)
    }

    @Test
    fun detectsThreefoldRepetition() {
        val state = playUci(
            ChessEngine.initialState(),
            "g1f3", "g8f6", "f3g1", "f6g8", // 2nd occurrence
            "g1f3", "g8f6", "f3g1", "f6g8"  // 3rd occurrence
        )
        val fin = state.status as? ChessGameStatus.Finished
        assertNotNull(fin)
        assertNull(fin!!.winner)
        assertEquals(ChessEndReason.THREEFOLD_REPETITION, fin.reason)
    }

    @Test
    fun detectsFiftyMoveRule() {
        val pos = ChessEngine.createPosition(
            pieces = mapOf(
                sq("a1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("b1") to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
                sq("h8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            ),
            sideToMove = ChessColor.WHITE,
            halfMoveClock = 99
        )
        val after = playUci(pos, "b1b2")
        val fin = after.status as? ChessGameStatus.Finished
        assertNotNull(fin)
        assertNull(fin!!.winner)
        assertEquals(ChessEndReason.FIFTY_MOVE_RULE, fin.reason)
    }

    @Test
    fun detectsInsufficientMaterial() {
        val kVsK = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("e8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            )
        )
        assertEquals(
            ChessGameStatus.Finished(null, ChessEndReason.INSUFFICIENT_MATERIAL),
            kVsK.status
        )

        val kbVsK = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("c1") to ChessPiece(ChessColor.WHITE, PieceType.BISHOP),
                sq("e8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            )
        )
        assertEquals(
            ChessGameStatus.Finished(null, ChessEndReason.INSUFFICIENT_MATERIAL),
            kbVsK.status
        )

        // K+R vs K is sufficient mating material
        val krVsK = ChessEngine.createPosition(
            pieces = mapOf(
                sq("e1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("a1") to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
                sq("e8") to ChessPiece(ChessColor.BLACK, PieceType.KING)
            )
        )
        assertEquals(ChessGameStatus.Ongoing, krVsK.status)
    }

    @Test
    fun botLevelsReturnLegalMovesAndHardFindsMateInOne() {
        val initial = ChessEngine.initialState()
        for (diff in BotDifficulty.entries) {
            val move = ChessBot.chooseMove(initial, diff, Random(42))
            assertNotNull("Bot $diff must return a legal move", move)
            assertNotNull("Bot $diff move must be legal", ChessEngine.applyMove(initial, move!!))
        }

        // Back-rank mate in 1: White Rook d1->d8#
        val mateInOne = ChessEngine.createPosition(
            pieces = mapOf(
                sq("g1") to ChessPiece(ChessColor.WHITE, PieceType.KING),
                sq("d1") to ChessPiece(ChessColor.WHITE, PieceType.ROOK),
                sq("g8") to ChessPiece(ChessColor.BLACK, PieceType.KING),
                sq("f7") to ChessPiece(ChessColor.BLACK, PieceType.PAWN),
                sq("g7") to ChessPiece(ChessColor.BLACK, PieceType.PAWN),
                sq("h7") to ChessPiece(ChessColor.BLACK, PieceType.PAWN)
            ),
            sideToMove = ChessColor.WHITE
        )
        val hardMove = ChessBot.chooseMove(mateInOne, BotDifficulty.HARD, Random(1))
        assertNotNull(hardMove)
        assertEquals(sq("d1"), hardMove!!.from)
        assertEquals(sq("d8"), hardMove.to)
        val afterMate = ChessEngine.applyMove(mateInOne, hardMove)!!
        assertEquals(
            ChessGameStatus.Finished(ChessColor.WHITE, ChessEndReason.CHECKMATE),
            afterMate.status
        )
    }

    @Test
    fun uciReplayReconstructsExactGame() {
        val ucis = listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1b5")
        val replayed = ChessEngine.replayUciMoves(ucis)
        assertEquals(5, replayed.moveHistory.size)
        assertEquals(listOf("e4", "e5", "Nf3", "Nc6", "Bb5"), replayed.moveHistory.map { it.san })
    }
}
