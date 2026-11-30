package com.example.chess.engine

import kotlin.math.abs

/**
 * Pure Kotlin standard Chess rules engine.
 * Enforces every FIDE rule: castling (both sides, check/through-check/rights), en passant
 * (including discovered-check legality), pawn promotion (Q/R/B/N), check, checkmate, stalemate,
 * threefold repetition, 50-move rule, insufficient material, and Standard Algebraic Notation (SAN).
 */
object ChessEngine {

    private val KNIGHT_OFFSETS = arrayOf(
        -2 to -1, -2 to 1, -1 to -2, -1 to 2,
        1 to -2, 1 to 2, 2 to -1, 2 to 1
    )

    private val KING_OFFSETS = arrayOf(
        -1 to -1, -1 to 0, -1 to 1,
        0 to -1,           0 to 1,
        1 to -1,  1 to 0,  1 to 1
    )

    private val BISHOP_DIRS = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
    private val ROOK_DIRS = arrayOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val QUEEN_DIRS = arrayOf(
        -1 to -1, -1 to 1, 1 to -1, 1 to 1,
        -1 to 0, 1 to 0, 0 to -1, 0 to 1
    )

    fun initialState(): ChessGameState {
        val board = MutableList<ChessPiece?>(64) { null }
        val backRank = listOf(
            PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
            PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK
        )
        for (file in 0..7) {
            board[0 * 8 + file] = ChessPiece(ChessColor.WHITE, backRank[file])
            board[1 * 8 + file] = ChessPiece(ChessColor.WHITE, PieceType.PAWN)
            board[6 * 8 + file] = ChessPiece(ChessColor.BLACK, PieceType.PAWN)
            board[7 * 8 + file] = ChessPiece(ChessColor.BLACK, backRank[file])
        }
        val base = ChessGameState(
            board = board.toList(),
            sideToMove = ChessColor.WHITE,
            castlingRights = CastlingRights(),
            enPassantTarget = null,
            halfMoveClock = 0,
            fullMoveNumber = 1
        )
        val initialKey = repetitionKey(base)
        return base.copy(positionCounts = mapOf(initialKey to 1))
    }

    /**
     * Constructs a custom position (useful for unit tests and endgame verification).
     */
    fun createPosition(
        pieces: Map<Square, ChessPiece>,
        sideToMove: ChessColor = ChessColor.WHITE,
        castlingRights: CastlingRights = CastlingRights(false, false, false, false),
        enPassantTarget: Square? = null,
        halfMoveClock: Int = 0,
        fullMoveNumber: Int = 1
    ): ChessGameState {
        val board = MutableList<ChessPiece?>(64) { null }
        pieces.forEach { (sq, piece) -> board[sq.index] = piece }
        val inCheck = isKingInCheck(board, sideToMove)
        val base = ChessGameState(
            board = board.toList(),
            sideToMove = sideToMove,
            castlingRights = castlingRights,
            enPassantTarget = enPassantTarget,
            halfMoveClock = halfMoveClock,
            fullMoveNumber = fullMoveNumber,
            inCheck = inCheck
        )
        val key = repetitionKey(base)
        val withKey = base.copy(positionCounts = mapOf(key to 1))
        return evaluateTerminalStatus(withKey)
    }

    fun findKing(board: List<ChessPiece?>, color: ChessColor): Square? {
        for (idx in 0 until 64) {
            val p = board[idx]
            if (p != null && p.color == color && p.type == PieceType.KING) {
                return Square.fromIndex(idx)
            }
        }
        return null
    }

    fun isKingInCheck(board: List<ChessPiece?>, color: ChessColor): Boolean {
        val kingSq = findKing(board, color) ?: return false
        return isSquareAttacked(board, kingSq, color.opposite())
    }

    fun isSquareAttacked(board: List<ChessPiece?>, target: Square, byColor: ChessColor): Boolean {
        val tr = target.rank
        val tf = target.file

        // 1. Pawn attacks: a White pawn attacks (r+1, f±1), so it must sit on (tr-1, tf±1)
        val pawnSourceRank = if (byColor == ChessColor.WHITE) tr - 1 else tr + 1
        if (pawnSourceRank in 0..7) {
            for (df in intArrayOf(-1, 1)) {
                val pf = tf + df
                if (pf in 0..7) {
                    val p = board[pawnSourceRank * 8 + pf]
                    if (p != null && p.color == byColor && p.type == PieceType.PAWN) return true
                }
            }
        }

        // 2. Knight attacks
        for ((dr, df) in KNIGHT_OFFSETS) {
            val nr = tr + dr
            val nf = tf + df
            if (nr in 0..7 && nf in 0..7) {
                val p = board[nr * 8 + nf]
                if (p != null && p.color == byColor && p.type == PieceType.KNIGHT) return true
            }
        }

        // 3. King attacks
        for ((dr, df) in KING_OFFSETS) {
            val kr = tr + dr
            val kf = tf + df
            if (kr in 0..7 && kf in 0..7) {
                val p = board[kr * 8 + kf]
                if (p != null && p.color == byColor && p.type == PieceType.KING) return true
            }
        }

        // 4. Diagonal sliders (Bishop / Queen)
        for ((dr, df) in BISHOP_DIRS) {
            var r = tr + dr
            var f = tf + df
            while (r in 0..7 && f in 0..7) {
                val p = board[r * 8 + f]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.BISHOP || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                f += df
            }
        }

        // 5. Orthogonal sliders (Rook / Queen)
        for ((dr, df) in ROOK_DIRS) {
            var r = tr + dr
            var f = tf + df
            while (r in 0..7 && f in 0..7) {
                val p = board[r * 8 + f]
                if (p != null) {
                    if (p.color == byColor && (p.type == PieceType.ROOK || p.type == PieceType.QUEEN)) {
                        return true
                    }
                    break
                }
                r += dr
                f += df
            }
        }

        return false
    }

    fun legalMoves(state: ChessGameState): List<ChessMove> {
        if (state.isFinished) return emptyList()
        val result = ArrayList<ChessMove>(40)
        for (idx in 0 until 64) {
            val piece = state.board[idx] ?: continue
            if (piece.color != state.sideToMove) continue
            generateLegalMovesForSquare(state, Square.fromIndex(idx), piece, result)
        }
        return result
    }

    fun legalMovesFrom(state: ChessGameState, square: Square): List<ChessMove> {
        if (state.isFinished) return emptyList()
        val piece = state.pieceAt(square) ?: return emptyList()
        if (piece.color != state.sideToMove) return emptyList()
        val result = ArrayList<ChessMove>(20)
        generateLegalMovesForSquare(state, square, piece, result)
        return result
    }

    private fun generateLegalMovesForSquare(
        state: ChessGameState,
        from: Square,
        piece: ChessPiece,
        out: MutableList<ChessMove>
    ) {
        val pseudo = ArrayList<ChessMove>(24)
        when (piece.type) {
            PieceType.PAWN -> generatePawnMoves(state, from, piece.color, pseudo)
            PieceType.KNIGHT -> generateSteppedMoves(state.board, from, piece.color, KNIGHT_OFFSETS, pseudo)
            PieceType.BISHOP -> generateSlidingMoves(state.board, from, piece.color, BISHOP_DIRS, pseudo)
            PieceType.ROOK -> generateSlidingMoves(state.board, from, piece.color, ROOK_DIRS, pseudo)
            PieceType.QUEEN -> generateSlidingMoves(state.board, from, piece.color, QUEEN_DIRS, pseudo)
            PieceType.KING -> {
                generateSteppedMoves(state.board, from, piece.color, KING_OFFSETS, pseudo)
                generateCastlingMoves(state, from, piece.color, pseudo)
            }
        }

        for (move in pseudo) {
            val nextBoard = applyMoveToBoard(state.board, move, piece.color)
            if (!isKingInCheck(nextBoard, piece.color)) {
                out.add(move)
            }
        }
    }

    private fun generatePawnMoves(
        state: ChessGameState,
        from: Square,
        color: ChessColor,
        out: MutableList<ChessMove>
    ) {
        val dir = if (color == ChessColor.WHITE) 1 else -1
        val startRank = if (color == ChessColor.WHITE) 1 else 6
        val promoRank = if (color == ChessColor.WHITE) 7 else 0

        val oneRank = from.rank + dir
        if (oneRank in 0..7) {
            val oneStep = Square(oneRank, from.file)
            if (state.pieceAt(oneStep) == null) {
                addPawnAdvance(from, oneStep, oneRank == promoRank, out)

                val twoRank = from.rank + 2 * dir
                if (from.rank == startRank && twoRank in 0..7) {
                    val twoStep = Square(twoRank, from.file)
                    if (state.pieceAt(twoStep) == null) {
                        out.add(ChessMove(from = from, to = twoStep))
                    }
                }
            }

            // Diagonal captures & en passant
            for (df in intArrayOf(-1, 1)) {
                val targetFile = from.file + df
                if (targetFile !in 0..7) continue
                val targetSq = Square(oneRank, targetFile)
                val occupant = state.pieceAt(targetSq)
                if (occupant != null && occupant.color != color) {
                    addPawnAdvance(from, targetSq, oneRank == promoRank, out)
                } else if (state.enPassantTarget == targetSq) {
                    val capturedPawnSq = Square(from.rank, targetFile)
                    val epPawn = state.pieceAt(capturedPawnSq)
                    if (epPawn != null && epPawn.color != color && epPawn.type == PieceType.PAWN) {
                        out.add(ChessMove(from = from, to = targetSq, isEnPassant = true))
                    }
                }
            }
        }
    }

    private fun addPawnAdvance(
        from: Square,
        to: Square,
        isPromotion: Boolean,
        out: MutableList<ChessMove>
    ) {
        if (isPromotion) {
            for (promo in PieceType.PROMOTION_CHOICES) {
                out.add(ChessMove(from = from, to = to, promotion = promo))
            }
        } else {
            out.add(ChessMove(from = from, to = to))
        }
    }

    private fun generateSteppedMoves(
        board: List<ChessPiece?>,
        from: Square,
        color: ChessColor,
        offsets: Array<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, df) in offsets) {
            val nr = from.rank + dr
            val nf = from.file + df
            if (nr !in 0..7 || nf !in 0..7) continue
            val occupant = board[nr * 8 + nf]
            if (occupant == null || occupant.color != color) {
                out.add(ChessMove(from = from, to = Square(nr, nf)))
            }
        }
    }

    private fun generateSlidingMoves(
        board: List<ChessPiece?>,
        from: Square,
        color: ChessColor,
        dirs: Array<Pair<Int, Int>>,
        out: MutableList<ChessMove>
    ) {
        for ((dr, df) in dirs) {
            var r = from.rank + dr
            var f = from.file + df
            while (r in 0..7 && f in 0..7) {
                val occupant = board[r * 8 + f]
                if (occupant == null) {
                    out.add(ChessMove(from = from, to = Square(r, f)))
                } else {
                    if (occupant.color != color) {
                        out.add(ChessMove(from = from, to = Square(r, f)))
                    }
                    break
                }
                r += dr
                f += df
            }
        }
    }

    private fun generateCastlingMoves(
        state: ChessGameState,
        from: Square,
        color: ChessColor,
        out: MutableList<ChessMove>
    ) {
        val homeRank = if (color == ChessColor.WHITE) 0 else 7
        if (from.rank != homeRank || from.file != 4) return

        val enemy = color.opposite()
        // Cannot castle out of check
        if (isSquareAttacked(state.board, from, enemy)) return

        val canKingSide = if (color == ChessColor.WHITE) {
            state.castlingRights.whiteKingSide
        } else {
            state.castlingRights.blackKingSide
        }
        val canQueenSide = if (color == ChessColor.WHITE) {
            state.castlingRights.whiteQueenSide
        } else {
            state.castlingRights.blackQueenSide
        }

        if (canKingSide) {
            val rook = state.pieceAt(homeRank, 7)
            if (rook != null && rook.color == color && rook.type == PieceType.ROOK &&
                state.pieceAt(homeRank, 5) == null &&
                state.pieceAt(homeRank, 6) == null &&
                !isSquareAttacked(state.board, Square(homeRank, 5), enemy) &&
                !isSquareAttacked(state.board, Square(homeRank, 6), enemy)
            ) {
                out.add(
                    ChessMove(
                        from = from,
                        to = Square(homeRank, 6),
                        isCastleKingSide = true
                    )
                )
            }
        }

        if (canQueenSide) {
            val rook = state.pieceAt(homeRank, 0)
            if (rook != null && rook.color == color && rook.type == PieceType.ROOK &&
                state.pieceAt(homeRank, 1) == null &&
                state.pieceAt(homeRank, 2) == null &&
                state.pieceAt(homeRank, 3) == null &&
                !isSquareAttacked(state.board, Square(homeRank, 3), enemy) &&
                !isSquareAttacked(state.board, Square(homeRank, 2), enemy)
            ) {
                out.add(
                    ChessMove(
                        from = from,
                        to = Square(homeRank, 2),
                        isCastleQueenSide = true
                    )
                )
            }
        }
    }

    private fun applyMoveToBoard(
        board: List<ChessPiece?>,
        move: ChessMove,
        color: ChessColor
    ): List<ChessPiece?> {
        val next = board.toMutableList()
        val moving = next[move.from.index] ?: return next
        next[move.from.index] = null

        if (move.isEnPassant) {
            val capSq = Square(move.from.rank, move.to.file)
            next[capSq.index] = null
        }

        val placed = if (move.promotion != null) {
            ChessPiece(color, move.promotion)
        } else {
            moving
        }
        next[move.to.index] = placed

        if (move.isCastleKingSide) {
            val homeRank = move.from.rank
            val rook = next[homeRank * 8 + 7]
            next[homeRank * 8 + 7] = null
            next[homeRank * 8 + 5] = rook
        } else if (move.isCastleQueenSide) {
            val homeRank = move.from.rank
            val rook = next[homeRank * 8 + 0]
            next[homeRank * 8 + 0] = null
            next[homeRank * 8 + 3] = rook
        }
        return next
    }

    /**
     * Resolves a legal move matching (from, to, promotion) and applies it, returning the updated
     * [ChessGameState] with SAN notation, repetition counts, 50-move clock, and terminal status.
     * Returns null if the move is illegal.
     */
    fun applyMove(state: ChessGameState, move: ChessMove): ChessGameState? {
        if (state.isFinished) return null
        val legalAll = legalMoves(state)
        val matched = legalAll.firstOrNull {
            it.from == move.from && it.to == move.to && it.promotion == move.promotion
        } ?: return null

        val movingPiece = state.pieceAt(matched.from) ?: return null
        val capturedSquare = if (matched.isEnPassant) {
            Square(matched.from.rank, matched.to.file)
        } else {
            matched.to
        }
        val capturedPiece = state.pieceAt(capturedSquare)

        val nextBoard = applyMoveToBoard(state.board, matched, movingPiece.color)
        val nextSide = state.sideToMove.opposite()

        // Castling rights update (moving king/rook OR capturing rook on its home corner)
        var cr = state.castlingRights
        if (movingPiece.type == PieceType.KING) {
            cr = if (movingPiece.color == ChessColor.WHITE) {
                cr.copy(whiteKingSide = false, whiteQueenSide = false)
            } else {
                cr.copy(blackKingSide = false, blackQueenSide = false)
            }
        }
        if (matched.from == Square(0, 0) || matched.to == Square(0, 0)) cr = cr.copy(whiteQueenSide = false)
        if (matched.from == Square(0, 7) || matched.to == Square(0, 7)) cr = cr.copy(whiteKingSide = false)
        if (matched.from == Square(7, 0) || matched.to == Square(7, 0)) cr = cr.copy(blackQueenSide = false)
        if (matched.from == Square(7, 7) || matched.to == Square(7, 7)) cr = cr.copy(blackKingSide = false)

        // En passant target if pawn advanced two squares
        val nextEp = if (movingPiece.type == PieceType.PAWN && abs(matched.to.rank - matched.from.rank) == 2) {
            Square((matched.from.rank + matched.to.rank) / 2, matched.from.file)
        } else {
            null
        }

        val isPawnMoveOrCapture = movingPiece.type == PieceType.PAWN || capturedPiece != null
        val nextHalfMove = if (isPawnMoveOrCapture) 0 else state.halfMoveClock + 1
        val nextFullMove = if (state.sideToMove == ChessColor.BLACK) state.fullMoveNumber + 1 else state.fullMoveNumber

        val nextCapturedByWhite = if (capturedPiece != null && state.sideToMove == ChessColor.WHITE) {
            (state.capturedByWhite + capturedPiece.type).sortedByDescending { it.materialValue }
        } else {
            state.capturedByWhite
        }
        val nextCapturedByBlack = if (capturedPiece != null && state.sideToMove == ChessColor.BLACK) {
            (state.capturedByBlack + capturedPiece.type).sortedByDescending { it.materialValue }
        } else {
            state.capturedByBlack
        }

        val opponentInCheck = isKingInCheck(nextBoard, nextSide)

        val draftNext = ChessGameState(
            board = nextBoard,
            sideToMove = nextSide,
            castlingRights = cr,
            enPassantTarget = nextEp,
            halfMoveClock = nextHalfMove,
            fullMoveNumber = nextFullMove,
            positionCounts = state.positionCounts,
            moveHistory = state.moveHistory,
            capturedByWhite = nextCapturedByWhite,
            capturedByBlack = nextCapturedByBlack,
            lastMove = matched,
            status = ChessGameStatus.Ongoing,
            inCheck = opponentInCheck
        )

        val repKey = repetitionKey(draftNext)
        val nextCounts = state.positionCounts.toMutableMap().apply {
            this[repKey] = (this[repKey] ?: 0) + 1
        }
        val evaluated = evaluateTerminalStatus(draftNext.copy(positionCounts = nextCounts))

        val isCheckmate = evaluated.status is ChessGameStatus.Finished &&
            (evaluated.status as ChessGameStatus.Finished).reason == ChessEndReason.CHECKMATE
        val san = buildSan(
            prevState = state,
            legalAll = legalAll,
            move = matched,
            movingPiece = movingPiece,
            isCapture = capturedPiece != null,
            givesCheck = opponentInCheck,
            givesCheckmate = isCheckmate
        )

        val record = MoveRecord(
            move = matched,
            san = san,
            movedPiece = movingPiece,
            capturedPiece = capturedPiece,
            capturedSquare = if (capturedPiece != null) capturedSquare else null,
            plyIndex = state.moveHistory.size
        )

        return evaluated.copy(moveHistory = state.moveHistory + record)
    }

    /**
     * Replays a list of UCI move strings (e.g. ["e2e4", "e7e5", "g1f3"]) from the initial position.
     * Used for authoritative online room sync.
     */
    fun replayUciMoves(uciMoves: List<String>): ChessGameState {
        var state = initialState()
        for (uci in uciMoves) {
            val parsed = ChessMove.parseUciSquares(uci) ?: break
            val next = applyMove(
                state,
                ChessMove(from = parsed.first, to = parsed.second, promotion = parsed.third)
            ) ?: break
            state = next
        }
        return state
    }

    fun resign(state: ChessGameState, resigningColor: ChessColor): ChessGameState {
        if (state.isFinished) return state
        return state.copy(
            status = ChessGameStatus.Finished(
                winner = resigningColor.opposite(),
                reason = ChessEndReason.RESIGNATION
            )
        )
    }

    fun agreeDraw(state: ChessGameState): ChessGameState {
        if (state.isFinished) return state
        return state.copy(
            status = ChessGameStatus.Finished(
                winner = null,
                reason = ChessEndReason.DRAW_AGREEMENT
            )
        )
    }

    fun flagTimeout(state: ChessGameState, timedOutColor: ChessColor): ChessGameState {
        if (state.isFinished) return state
        return state.copy(
            status = ChessGameStatus.Finished(
                winner = timedOutColor.opposite(),
                reason = ChessEndReason.TIMEOUT
            )
        )
    }

    fun winByDisconnect(state: ChessGameState, disconnectedColor: ChessColor): ChessGameState {
        if (state.isFinished) return state
        return state.copy(
            status = ChessGameStatus.Finished(
                winner = disconnectedColor.opposite(),
                reason = ChessEndReason.OPPONENT_DISCONNECTED
            )
        )
    }

    private fun evaluateTerminalStatus(state: ChessGameState): ChessGameState {
        val nextLegal = legalMoves(state.copy(status = ChessGameStatus.Ongoing))
        if (nextLegal.isEmpty()) {
            return if (state.inCheck) {
                state.copy(
                    status = ChessGameStatus.Finished(
                        winner = state.sideToMove.opposite(),
                        reason = ChessEndReason.CHECKMATE
                    )
                )
            } else {
                state.copy(
                    status = ChessGameStatus.Finished(
                        winner = null,
                        reason = ChessEndReason.STALEMATE
                    )
                )
            }
        }

        if (isInsufficientMaterial(state.board)) {
            return state.copy(
                status = ChessGameStatus.Finished(
                    winner = null,
                    reason = ChessEndReason.INSUFFICIENT_MATERIAL
                )
            )
        }

        val currentKey = repetitionKey(state)
        if ((state.positionCounts[currentKey] ?: 0) >= 3) {
            return state.copy(
                status = ChessGameStatus.Finished(
                    winner = null,
                    reason = ChessEndReason.THREEFOLD_REPETITION
                )
            )
        }

        if (state.halfMoveClock >= 100) {
            return state.copy(
                status = ChessGameStatus.Finished(
                    winner = null,
                    reason = ChessEndReason.FIFTY_MOVE_RULE
                )
            )
        }

        return state
    }

    /**
     * Checks FIDE insufficient mating material:
     * - K vs K
     * - K+N vs K
     * - K+B vs K
     * - K+B(s) vs K+B(s) when every bishop sits on the same square color.
     */
    fun isInsufficientMaterial(board: List<ChessPiece?>): Boolean {
        var knights = 0
        var bishops = 0
        var bishopLightCount = 0
        var bishopDarkCount = 0

        for (idx in 0 until 64) {
            val piece = board[idx] ?: continue
            when (piece.type) {
                PieceType.KING -> Unit
                PieceType.PAWN, PieceType.ROOK, PieceType.QUEEN -> return false
                PieceType.KNIGHT -> knights++
                PieceType.BISHOP -> {
                    bishops++
                    if (Square.fromIndex(idx).isLightSquare) bishopLightCount++ else bishopDarkCount++
                }
            }
        }

        val totalMinors = knights + bishops
        if (totalMinors <= 1) return true
        // Only bishops remain and all bishops share the same square color
        if (knights == 0 && (bishopLightCount == 0 || bishopDarkCount == 0)) return true
        return false
    }

    /**
     * FIDE position key for threefold repetition:
     * piece placement + side to move + castling rights + en passant target (only if a legal EP capture exists).
     */
    fun repetitionKey(state: ChessGameState): String {
        val sb = StringBuilder(80)
        for (idx in 0 until 64) {
            val p = state.board[idx]
            if (p == null) {
                sb.append('.')
            } else {
                val ch = when (p.type) {
                    PieceType.PAWN -> 'p'
                    PieceType.KNIGHT -> 'n'
                    PieceType.BISHOP -> 'b'
                    PieceType.ROOK -> 'r'
                    PieceType.QUEEN -> 'q'
                    PieceType.KING -> 'k'
                }
                sb.append(if (p.color == ChessColor.WHITE) ch.uppercaseChar() else ch)
            }
        }
        sb.append('|')
        sb.append(if (state.sideToMove == ChessColor.WHITE) 'w' else 'b')
        sb.append('|')
        sb.append(state.castlingRights.toFenPart())
        sb.append('|')
        val ep = state.enPassantTarget
        val epEffective = if (ep != null && hasLegalEnPassantCapture(state, ep)) ep.toAlgebraic() else "-"
        sb.append(epEffective)
        return sb.toString()
    }

    private fun hasLegalEnPassantCapture(state: ChessGameState, epTarget: Square): Boolean {
        val color = state.sideToMove
        val pawnRank = if (color == ChessColor.WHITE) epTarget.rank - 1 else epTarget.rank + 1
        if (pawnRank !in 0..7) return false
        for (df in intArrayOf(-1, 1)) {
            val pf = epTarget.file + df
            if (pf !in 0..7) continue
            val fromSq = Square(pawnRank, pf)
            val piece = state.pieceAt(fromSq)
            if (piece != null && piece.color == color && piece.type == PieceType.PAWN) {
                val epMove = ChessMove(from = fromSq, to = epTarget, isEnPassant = true)
                val nextBoard = applyMoveToBoard(state.board, epMove, color)
                if (!isKingInCheck(nextBoard, color)) return true
            }
        }
        return false
    }

    private fun buildSan(
        prevState: ChessGameState,
        legalAll: List<ChessMove>,
        move: ChessMove,
        movingPiece: ChessPiece,
        isCapture: Boolean,
        givesCheck: Boolean,
        givesCheckmate: Boolean
    ): String {
        val suffix = when {
            givesCheckmate -> "#"
            givesCheck -> "+"
            else -> ""
        }
        if (move.isCastleKingSide) return "O-O$suffix"
        if (move.isCastleQueenSide) return "O-O-O$suffix"

        val sb = StringBuilder(8)
        if (movingPiece.type == PieceType.PAWN) {
            if (isCapture) {
                sb.append(move.from.fileChar)
                sb.append('x')
            }
            sb.append(move.to.toAlgebraic())
            move.promotion?.let {
                sb.append('=')
                sb.append(it.sanLetter)
            }
        } else {
            sb.append(movingPiece.type.sanLetter)
            // Disambiguation among other pieces of the same type & color that can legally move to move.to
            val ambiguous = legalAll.filter { other ->
                other.from != move.from &&
                    other.to == move.to &&
                    prevState.pieceAt(other.from)?.type == movingPiece.type
            }
            if (ambiguous.isNotEmpty()) {
                val sameFile = ambiguous.any { it.from.file == move.from.file }
                val sameRank = ambiguous.any { it.from.rank == move.from.rank }
                when {
                    !sameFile -> sb.append(move.from.fileChar)
                    !sameRank -> sb.append(move.from.rankChar)
                    else -> {
                        sb.append(move.from.fileChar)
                        sb.append(move.from.rankChar)
                    }
                }
            }
            if (isCapture) sb.append('x')
            sb.append(move.to.toAlgebraic())
        }
        sb.append(suffix)
        return sb.toString()
    }
}
