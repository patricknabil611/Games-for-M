package com.example.chess.engine

import com.example.engine.BotDifficulty
import kotlin.math.abs
import kotlin.random.Random

/**
 * Chess AI engine reusing Ludo's [BotDifficulty] levels (Easy, Medium, Hard).
 * - EASY: Shallow 1-ply evaluation with deliberate occasional mistakes/blunders.
 * - MEDIUM: 2-ply alpha-beta search with solid positional evaluation and slight move variety.
 * - HARD: 3-ply alpha-beta search with tactical quiescence search on captures/promotions,
 *   MVV-LVA move ordering, and piece-square tables.
 *
 * Designed to run off the main thread on Dispatchers.Default so UI stays 120Hz-smooth.
 */
object ChessBot {

    private const val INF = 1_000_000
    private const val MATE_SCORE = 100_000

    private val PIECE_CP = mapOf(
        PieceType.PAWN to 100,
        PieceType.KNIGHT to 320,
        PieceType.BISHOP to 330,
        PieceType.ROOK to 500,
        PieceType.QUEEN to 900,
        PieceType.KING to 20_000
    )

    // Piece-square tables indexed from White's perspective (rank 7 = top row down to rank 0 = bottom row)
    private val PAWN_PST = intArrayOf(
        0,  0,  0,  0,  0,  0,  0,  0,
        50, 50, 50, 50, 50, 50, 50, 50,
        10, 10, 20, 30, 30, 20, 10, 10,
        5,  5, 10, 27, 27, 10,  5,  5,
        0,  0,  0, 24, 24,  0,  0,  0,
        5, -5,-10,  0,  0,-10, -5,  5,
        5, 10, 10,-20,-20, 10, 10,  5,
        0,  0,  0,  0,  0,  0,  0,  0
    )

    private val KNIGHT_PST = intArrayOf(
        -50,-40,-30,-30,-30,-30,-40,-50,
        -40,-20,  0,  0,  0,  0,-20,-40,
        -30,  0, 12, 16, 16, 12,  0,-30,
        -30,  5, 16, 22, 22, 16,  5,-30,
        -30,  0, 16, 22, 22, 16,  0,-30,
        -30,  5, 12, 16, 16, 12,  5,-30,
        -40,-20,  0,  5,  5,  0,-20,-40,
        -50,-40,-30,-30,-30,-30,-40,-50
    )

    private val BISHOP_PST = intArrayOf(
        -20,-10,-10,-10,-10,-10,-10,-20,
        -10,  0,  0,  0,  0,  0,  0,-10,
        -10,  0,  8, 12, 12,  8,  0,-10,
        -10,  6,  8, 12, 12,  8,  6,-10,
        -10,  0, 12, 12, 12, 12,  0,-10,
        -10, 10, 10, 10, 10, 10, 10,-10,
        -10,  6,  0,  0,  0,  0,  6,-10,
        -20,-10,-10,-10,-10,-10,-10,-20
    )

    private val ROOK_PST = intArrayOf(
        0,  0,  0,  0,  0,  0,  0,  0,
        5, 12, 12, 12, 12, 12, 12,  5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        -5,  0,  0,  0,  0,  0,  0, -5,
        0,  0,  0,  6,  6,  0,  0,  0
    )

    private val QUEEN_PST = intArrayOf(
        -20,-10,-10, -5, -5,-10,-10,-20,
        -10,  0,  0,  0,  0,  0,  0,-10,
        -10,  0,  5,  5,  5,  5,  0,-10,
        -5,  0,  5,  5,  5,  5,  0, -5,
        0,  0,  5,  5,  5,  5,  0, -5,
        -10,  5,  5,  5,  5,  5,  0,-10,
        -10,  0,  5,  0,  0,  0,  0,-10,
        -20,-10,-10, -5, -5,-10,-10,-20
    )

    private val KING_MID_PST = intArrayOf(
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -20,-30,-30,-40,-40,-30,-30,-20,
        -10,-20,-20,-20,-20,-20,-20,-10,
        20, 20,  0,  0,  0,  0, 20, 20,
        20, 30, 10,  0,  0, 10, 30, 20
    )

    private val KING_END_PST = intArrayOf(
        -50,-40,-30,-20,-20,-30,-40,-50,
        -30,-20,-10,  0,  0,-10,-20,-30,
        -30,-10, 20, 30, 30, 20,-10,-30,
        -30,-10, 30, 40, 40, 30,-10,-30,
        -30,-10, 30, 40, 40, 30,-10,-30,
        -30,-10, 20, 30, 30, 20,-10,-30,
        -30,-30,  0,  0,  0,  0,-30,-30,
        -50,-30,-30,-30,-30,-30,-30,-50
    )

    fun chooseMove(
        state: ChessGameState,
        difficulty: BotDifficulty,
        random: Random = Random.Default
    ): ChessMove? {
        val legal = ChessEngine.legalMoves(state)
        if (legal.isEmpty()) return null
        if (legal.size == 1) return legal.first()

        val ordered = orderMoves(state, legal)
        return when (difficulty) {
            BotDifficulty.EASY -> chooseEasyMove(state, ordered, random)
            BotDifficulty.MEDIUM -> chooseSearchMove(
                state = state,
                ordered = ordered,
                depth = 2,
                useQuiescence = false,
                nearBestWindowCp = 28,
                random = random
            )
            BotDifficulty.HARD -> chooseSearchMove(
                state = state,
                ordered = ordered,
                depth = 3,
                useQuiescence = true,
                nearBestWindowCp = 8,
                random = random
            )
        }
    }

    private fun chooseEasyMove(
        state: ChessGameState,
        ordered: List<ChessMove>,
        random: Random
    ): ChessMove {
        // 28% chance of an imprecise/casual move (still legal!) so Easy feels friendly & beatable
        if (random.nextFloat() < 0.28f) {
            val pool = ordered.take(minOf(ordered.size, 8))
            return pool[random.nextInt(pool.size)]
        }

        val scored = ordered.mapNotNull { move ->
            val next = ChessEngine.applyMove(state, move) ?: return@mapNotNull null
            val baseScore = -evaluateForSideToMove(next)
            val noise = random.nextInt(-85, 86)
            move to (baseScore + noise)
        }.sortedByDescending { it.second }

        val topPool = scored.take(minOf(scored.size, 3))
        return topPool[random.nextInt(topPool.size)].first
    }

    private fun chooseSearchMove(
        state: ChessGameState,
        ordered: List<ChessMove>,
        depth: Int,
        useQuiescence: Boolean,
        nearBestWindowCp: Int,
        random: Random
    ): ChessMove {
        var bestScore = -INF
        val scoredMoves = ArrayList<Pair<ChessMove, Int>>(ordered.size)

        for (move in ordered) {
            val next = ChessEngine.applyMove(state, move) ?: continue
            val score = -negamax(
                state = next,
                depth = depth - 1,
                alpha = -INF,
                beta = INF,
                ply = 1,
                useQuiescence = useQuiescence
            )
            scoredMoves.add(move to score)
            if (score > bestScore) {
                bestScore = score
            }
        }

        if (scoredMoves.isEmpty()) return ordered.first()

        // If a forced mate is found, always play the sharpest mating move
        if (bestScore >= MATE_SCORE - 500) {
            return scoredMoves.maxBy { it.second }.first
        }

        val candidates = scoredMoves.filter { it.second >= bestScore - nearBestWindowCp }
        return candidates[random.nextInt(candidates.size)].first
    }

    private fun negamax(
        state: ChessGameState,
        depth: Int,
        alpha: Int,
        beta: Int,
        ply: Int,
        useQuiescence: Boolean
    ): Int {
        val status = state.status
        if (status is ChessGameStatus.Finished) {
            return when {
                status.winner == null -> 0
                status.winner == state.sideToMove -> MATE_SCORE - ply
                else -> -(MATE_SCORE - ply)
            }
        }

        if (depth <= 0) {
            return if (useQuiescence) {
                quiescence(state, alpha, beta, qDepth = 3)
            } else {
                evaluateForSideToMove(state)
            }
        }

        val moves = orderMoves(state, ChessEngine.legalMoves(state))
        if (moves.isEmpty()) {
            return if (state.inCheck) -(MATE_SCORE - ply) else 0
        }

        var localAlpha = alpha
        var best = -INF
        for (move in moves) {
            val next = ChessEngine.applyMove(state, move) ?: continue
            val score = -negamax(next, depth - 1, -beta, -localAlpha, ply + 1, useQuiescence)
            if (score > best) best = score
            if (score > localAlpha) localAlpha = score
            if (localAlpha >= beta) break
        }
        return best
    }

    /**
     * Searches tactical captures and promotions beyond the horizon so Hard bot doesn't hang pieces.
     */
    private fun quiescence(
        state: ChessGameState,
        alpha: Int,
        beta: Int,
        qDepth: Int
    ): Int {
        val status = state.status
        if (status is ChessGameStatus.Finished) {
            return when {
                status.winner == null -> 0
                status.winner == state.sideToMove -> MATE_SCORE - 20
                else -> -(MATE_SCORE - 20)
            }
        }

        val standPat = evaluateForSideToMove(state)
        if (qDepth <= 0) return standPat
        if (standPat >= beta) return beta

        var localAlpha = if (standPat > alpha) standPat else alpha

        val tacticalMoves = ChessEngine.legalMoves(state).filter { move ->
            move.promotion != null || move.isEnPassant || state.pieceAt(move.to) != null
        }
        if (tacticalMoves.isEmpty()) return localAlpha

        val ordered = orderMoves(state, tacticalMoves)
        for (move in ordered) {
            val next = ChessEngine.applyMove(state, move) ?: continue
            val score = -quiescence(next, -beta, -localAlpha, qDepth - 1)
            if (score >= beta) return beta
            if (score > localAlpha) localAlpha = score
        }
        return localAlpha
    }

    private fun orderMoves(state: ChessGameState, moves: List<ChessMove>): List<ChessMove> {
        return moves.sortedByDescending { move ->
            var score = 0
            val attacker = state.pieceAt(move.from)
            val victim = if (move.isEnPassant) {
                ChessPiece(state.sideToMove.opposite(), PieceType.PAWN)
            } else {
                state.pieceAt(move.to)
            }
            if (victim != null && attacker != null) {
                // MVV-LVA: Most Valuable Victim - Least Valuable Attacker
                score += 10 * (PIECE_CP[victim.type] ?: 0) - (PIECE_CP[attacker.type] ?: 0)
            }
            if (move.promotion != null) {
                score += (PIECE_CP[move.promotion] ?: 0) + 500
            }
            if (move.isCastleKingSide || move.isCastleQueenSide) {
                score += 65
            }
            // Prefer central squares slightly
            val centerDist = abs(move.to.file - 3.5) + abs(move.to.rank - 3.5)
            score += ((7.0 - centerDist) * 4).toInt()
            score
        }
    }

    fun evaluateForSideToMove(state: ChessGameState): Int {
        val status = state.status
        if (status is ChessGameStatus.Finished) {
            return when {
                status.winner == null -> 0
                status.winner == state.sideToMove -> MATE_SCORE
                else -> -MATE_SCORE
            }
        }

        // Detect endgame based on remaining non-pawn material
        var nonPawnMaterial = 0
        for (p in state.board) {
            if (p != null && p.type != PieceType.PAWN && p.type != PieceType.KING) {
                nonPawnMaterial += PIECE_CP[p.type] ?: 0
            }
        }
        val isEndgame = nonPawnMaterial <= 2600

        var whiteScore = 0
        var blackScore = 0
        var whiteBishops = 0
        var blackBishops = 0

        for (idx in 0 until 64) {
            val piece = state.board[idx] ?: continue
            val rank = idx / 8
            val file = idx % 8
            val pstIndex = if (piece.color == ChessColor.WHITE) {
                (7 - rank) * 8 + file
            } else {
                rank * 8 + file
            }
            val material = PIECE_CP[piece.type] ?: 0
            val positional = when (piece.type) {
                PieceType.PAWN -> PAWN_PST[pstIndex]
                PieceType.KNIGHT -> KNIGHT_PST[pstIndex]
                PieceType.BISHOP -> {
                    if (piece.color == ChessColor.WHITE) whiteBishops++ else blackBishops++
                    BISHOP_PST[pstIndex]
                }
                PieceType.ROOK -> ROOK_PST[pstIndex]
                PieceType.QUEEN -> QUEEN_PST[pstIndex]
                PieceType.KING -> if (isEndgame) KING_END_PST[pstIndex] else KING_MID_PST[pstIndex]
            }

            if (piece.color == ChessColor.WHITE) {
                whiteScore += material + positional
            } else {
                blackScore += material + positional
            }
        }

        // Bishop pair bonus
        if (whiteBishops >= 2) whiteScore += 30
        if (blackBishops >= 2) blackScore += 30

        val netWhite = whiteScore - blackScore
        return if (state.sideToMove == ChessColor.WHITE) netWhite else -netWhite
    }
}
