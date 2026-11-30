package com.example.chess.online

import android.content.Context
import com.example.R
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessEngine
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessTimeControl
import com.example.online.OperationType
import com.example.online.RoomStatus
import com.example.online.handleFirestoreError
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlin.random.Random

/**
 * Firestore repository for 1v1 online Chess rooms (/chessRooms/{roomCode}).
 * Supports private room codes, quick matchmaking, random color assignment, synced clocks with
 * increment, draw offers, resignations, disconnect reconnect window, and rematch voting.
 * Undo is strictly disallowed in online rooms.
 */
class ChessOnlineRepository(
    private val firestore: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val roomsCol get() = firestore.collection("chessRooms")

    fun observeRoom(roomCode: String): Flow<ChessOnlineRoom?> = callbackFlow {
        val code = roomCode.trim().uppercase()
        val path = "chessRooms/$code"
        val registration = roomsCol.document(code).addSnapshotListener { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.GET, path)
                close(err)
                return@addSnapshotListener
            }
            trySend(snap?.let(::parseRoom))
        }
        awaitClose { registration.remove() }
    }

    fun observeMyActiveRooms(uid: String): Flow<List<ChessOnlineRoom>> = callbackFlow {
        if (uid.isBlank()) {
            trySend(emptyList())
            awaitClose {}
            return@callbackFlow
        }
        val registration = roomsCol
            .whereArrayContains("memberUids", uid)
            .addSnapshotListener { snaps, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "chessRooms")
                    close(err)
                    return@addSnapshotListener
                }
                val rooms = snaps?.documents.orEmpty()
                    .mapNotNull(::parseRoom)
                    .filter { it.status == RoomStatus.LOBBY || it.status == RoomStatus.PLAYING }
                    .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                trySend(rooms)
            }
        awaitClose { registration.remove() }
    }

    suspend fun createRoom(
        hostUid: String,
        hostNickname: String,
        hostAvatarId: String,
        timeControl: ChessTimeControl,
        publicMatchmaking: Boolean
    ): Result<ChessOnlineRoom> {
        if (hostUid.isBlank()) return Result.failure(IllegalArgumentException("Sign in required"))
        val cleanNick = hostNickname.trim().take(24).ifBlank { "Player" }
        val cleanAvatar = hostAvatarId.trim().take(64)
        val initialTime = timeControl.initialTimeMs

        repeat(6) {
            val code = generateRoomCode()
            val ref = roomsCol.document(code)
            try {
                val created = firestore.runTransaction { tx ->
                    if (tx.get(ref).exists()) return@runTransaction null
                    val nowMs = System.currentTimeMillis()
                    val payload = mapOf(
                        "roomCode" to code,
                        "hostUid" to hostUid,
                        "status" to RoomStatus.LOBBY.name,
                        "publicMatchmaking" to publicMatchmaking,
                        "timeControl" to timeControl.name,
                        "memberUids" to listOf(hostUid),
                        "whiteUid" to hostUid,
                        "whiteNickname" to cleanNick,
                        "whiteAvatarId" to cleanAvatar,
                        "whiteConnected" to true,
                        "whiteLastHeartbeatMs" to nowMs,
                        "whiteTimeMs" to initialTime,
                        "whiteRematchVoted" to false,
                        "blackUid" to "",
                        "blackNickname" to "",
                        "blackAvatarId" to "",
                        "blackConnected" to false,
                        "blackLastHeartbeatMs" to 0L,
                        "blackTimeMs" to initialTime,
                        "blackRematchVoted" to false,
                        "moves" to emptyList<String>(),
                        "moveSeq" to 0,
                        "drawOfferBy" to "",
                        "winnerColor" to "",
                        "endReason" to "",
                        "lastActionSummary" to "Waiting for opponent",
                        "turnStartedAt" to FieldValue.serverTimestamp(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    tx.set(ref, payload)
                    ChessOnlineRoom(
                        docId = code,
                        roomCode = code,
                        hostUid = hostUid,
                        status = RoomStatus.LOBBY,
                        publicMatchmaking = publicMatchmaking,
                        timeControl = timeControl,
                        memberUids = listOf(hostUid),
                        whiteUid = hostUid,
                        whiteNickname = cleanNick,
                        whiteAvatarId = cleanAvatar,
                        whiteConnected = true,
                        whiteLastHeartbeatMs = nowMs,
                        whiteTimeMs = initialTime,
                        blackTimeMs = initialTime
                    )
                }.await()
                if (created != null) return Result.success(created)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, "chessRooms/$code")
                return Result.failure(e)
            }
        }
        return Result.failure(IllegalStateException("Could not allocate unique room code"))
    }

    /**
     * Joins a private or public Chess lobby and randomly assigns White & Black, starting the match!
     */
    suspend fun joinRoomByCode(
        roomCode: String,
        uid: String,
        nickname: String,
        avatarId: String
    ): Result<ChessOnlineRoom> {
        val code = roomCode.trim().uppercase()
        if (code.length != 6) return Result.failure(IllegalArgumentException("Enter a valid 6-character room code"))
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Sign in required"))
        val cleanNick = nickname.trim().take(24).ifBlank { "Player" }
        val cleanAvatar = avatarId.trim().take(64)

        return try {
            val joined = firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val snap = tx.get(ref)
                val room = parseRoom(snap)
                    ?: throw IllegalStateException("Room $code not found.")

                if (uid in room.memberUids) {
                    return@runTransaction room
                }
                if (room.status != RoomStatus.LOBBY || room.memberUids.size >= 2) {
                    throw IllegalStateException("Room is already full or started.")
                }

                val nowMs = System.currentTimeMillis()
                val hostIsWhite = Random.nextBoolean()
                val hostUid = room.whiteUid.ifBlank { room.hostUid }
                val hostNick = room.whiteNickname.ifBlank { "Host" }
                val hostAvatar = room.whiteAvatarId
                val initialTime = room.timeControl.initialTimeMs

                val wUid = if (hostIsWhite) hostUid else uid
                val wNick = if (hostIsWhite) hostNick else cleanNick
                val wAvatar = if (hostIsWhite) hostAvatar else cleanAvatar
                val bUid = if (hostIsWhite) uid else hostUid
                val bNick = if (hostIsWhite) cleanNick else hostNick
                val bAvatar = if (hostIsWhite) cleanAvatar else hostAvatar

                val nextMembers = (room.memberUids + uid).distinct().take(2)
                tx.update(
                    ref,
                    mapOf(
                        "memberUids" to nextMembers,
                        "status" to RoomStatus.PLAYING.name,
                        "whiteUid" to wUid,
                        "whiteNickname" to wNick,
                        "whiteAvatarId" to wAvatar,
                        "whiteConnected" to true,
                        "whiteLastHeartbeatMs" to nowMs,
                        "whiteTimeMs" to initialTime,
                        "blackUid" to bUid,
                        "blackNickname" to bNick,
                        "blackAvatarId" to bAvatar,
                        "blackConnected" to true,
                        "blackLastHeartbeatMs" to nowMs,
                        "blackTimeMs" to initialTime,
                        "lastActionSummary" to "Match started • $wNick (White) vs $bNick (Black)",
                        "turnStartedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )

                room.copy(
                    status = RoomStatus.PLAYING,
                    memberUids = nextMembers,
                    whiteUid = wUid,
                    whiteNickname = wNick,
                    whiteAvatarId = wAvatar,
                    whiteConnected = true,
                    whiteLastHeartbeatMs = nowMs,
                    whiteTimeMs = initialTime,
                    blackUid = bUid,
                    blackNickname = bNick,
                    blackAvatarId = bAvatar,
                    blackConnected = true,
                    blackLastHeartbeatMs = nowMs,
                    blackTimeMs = initialTime
                )
            }.await()
            Result.success(joined)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    /**
     * Quick matchmaking: searches open public lobbies matching [timeControl] and joins one,
     * or creates a new public matchmaking lobby waiting for an opponent.
     */
    suspend fun findOrCreateQuickMatch(
        uid: String,
        nickname: String,
        avatarId: String,
        timeControl: ChessTimeControl
    ): Result<ChessOnlineRoom> {
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Sign in required"))
        return try {
            val openSnaps = roomsCol
                .whereEqualTo("status", RoomStatus.LOBBY.name)
                .whereEqualTo("publicMatchmaking", true)
                .get()
                .await()

            val nowMs = System.currentTimeMillis()
            val candidate = openSnaps.documents
                .mapNotNull(::parseRoom)
                .filter { room ->
                    room.timeControl == timeControl &&
                        room.memberUids.size == 1 &&
                        uid !in room.memberUids &&
                        // Skip stale abandoned lobbies older than 3 minutes
                        (nowMs - room.whiteLastHeartbeatMs) < 180_000L
                }
                .minByOrNull { it.createdAt?.seconds ?: Long.MAX_VALUE }

            if (candidate != null) {
                val joined = joinRoomByCode(candidate.roomCode, uid, nickname, avatarId)
                if (joined.isSuccess) return joined
            }

            createRoom(
                hostUid = uid,
                hostNickname = nickname,
                hostAvatarId = avatarId,
                timeControl = timeControl,
                publicMatchmaking = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "chessRooms")
            Result.failure(e)
        }
    }

    suspend fun submitMove(
        roomCode: String,
        uid: String,
        move: ChessMove,
        elapsedTurnMs: Long
    ): Result<Unit> {
        val code = roomCode.trim().uppercase()
        return try {
            firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val snap = tx.get(ref)
                val room = parseRoom(snap) ?: throw IllegalStateException("Room missing")
                if (room.status != RoomStatus.PLAYING) return@runTransaction

                val myColor = room.colorForUid(uid) ?: throw IllegalStateException("Not a player")
                val currentState = ChessEngine.replayUciMoves(room.moves)
                if (currentState.sideToMove != myColor || currentState.isFinished) return@runTransaction

                val nextState = ChessEngine.applyMove(currentState, move)
                    ?: throw IllegalStateException("Illegal move")

                val boundedElapsed = elapsedTurnMs.coerceAtLeast(0L)
                val inc = room.timeControl.incrementMs
                var nextWhiteTime = room.whiteTimeMs
                var nextBlackTime = room.blackTimeMs

                if (room.timeControl.hasClock) {
                    if (myColor == ChessColor.WHITE) {
                        nextWhiteTime = (room.whiteTimeMs - boundedElapsed).coerceAtLeast(0L)
                        if (nextWhiteTime == 0L) {
                            // Flagged right before move landed
                            tx.update(
                                ref,
                                mapOf(
                                    "status" to RoomStatus.FINISHED.name,
                                    "whiteTimeMs" to 0L,
                                    "winnerColor" to ChessColor.BLACK.name,
                                    "endReason" to ChessEndReason.TIMEOUT.name,
                                    "lastActionSummary" to "White ran out of time",
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                            return@runTransaction
                        }
                        if (!nextState.isFinished) nextWhiteTime += inc
                    } else {
                        nextBlackTime = (room.blackTimeMs - boundedElapsed).coerceAtLeast(0L)
                        if (nextBlackTime == 0L) {
                            tx.update(
                                ref,
                                mapOf(
                                    "status" to RoomStatus.FINISHED.name,
                                    "blackTimeMs" to 0L,
                                    "winnerColor" to ChessColor.WHITE.name,
                                    "endReason" to ChessEndReason.TIMEOUT.name,
                                    "lastActionSummary" to "Black ran out of time",
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                            return@runTransaction
                        }
                        if (!nextState.isFinished) nextBlackTime += inc
                    }
                }

                val nowMs = System.currentTimeMillis()
                val nextMoves = room.moves + move.toUci()
                val san = nextState.moveHistory.lastOrNull()?.san ?: move.toUci()
                val finished = nextState.status as? ChessGameStatus.Finished
                val nextStatus = if (finished != null) RoomStatus.FINISHED.name else RoomStatus.PLAYING.name
                val nextWinner = when {
                    finished == null -> ""
                    finished.winner == null -> "DRAW"
                    else -> finished.winner.name
                }
                val nextEndReason = finished?.reason?.name.orEmpty()

                val updates = mutableMapOf<String, Any>(
                    "status" to nextStatus,
                    "moves" to nextMoves,
                    "moveSeq" to (room.moveSeq + 1),
                    "drawOfferBy" to "",
                    "winnerColor" to nextWinner,
                    "endReason" to nextEndReason,
                    "lastActionSummary" to "${myColor.displayName} played $san",
                    "whiteTimeMs" to nextWhiteTime,
                    "blackTimeMs" to nextBlackTime,
                    "turnStartedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (myColor == ChessColor.WHITE) {
                    updates["whiteConnected"] = true
                    updates["whiteLastHeartbeatMs"] = nowMs
                } else {
                    updates["blackConnected"] = true
                    updates["blackLastHeartbeatMs"] = nowMs
                }
                tx.update(ref, updates)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    suspend fun sendHeartbeat(roomCode: String, uid: String, connected: Boolean = true): Result<Unit> {
        val code = roomCode.trim().uppercase()
        return try {
            firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val room = parseRoom(tx.get(ref)) ?: return@runTransaction
                if (room.status != RoomStatus.PLAYING && room.status != RoomStatus.LOBBY) return@runTransaction
                val nowMs = System.currentTimeMillis()
                when (room.colorForUid(uid)) {
                    ChessColor.WHITE -> tx.update(
                        ref,
                        mapOf(
                            "whiteConnected" to connected,
                            "whiteLastHeartbeatMs" to nowMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    ChessColor.BLACK -> tx.update(
                        ref,
                        mapOf(
                            "blackConnected" to connected,
                            "blackLastHeartbeatMs" to nowMs,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    null -> Unit
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    suspend fun offerDraw(roomCode: String, uid: String): Result<Unit> =
        updatePlayingRoom(roomCode) { room ->
            val myColor = room.colorForUid(uid) ?: return@updatePlayingRoom null
            mapOf(
                "drawOfferBy" to myColor.name,
                "lastActionSummary" to "${myColor.displayName} offered a draw",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

    suspend fun respondDrawOffer(roomCode: String, uid: String, accept: Boolean): Result<Unit> =
        updatePlayingRoom(roomCode) { room ->
            val myColor = room.colorForUid(uid) ?: return@updatePlayingRoom null
            val offerer = room.parsedDrawOffer() ?: return@updatePlayingRoom null
            if (offerer == myColor) return@updatePlayingRoom null
            if (accept) {
                mapOf(
                    "status" to RoomStatus.FINISHED.name,
                    "drawOfferBy" to "",
                    "winnerColor" to "DRAW",
                    "endReason" to ChessEndReason.DRAW_AGREEMENT.name,
                    "lastActionSummary" to "Draw agreed",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            } else {
                mapOf(
                    "drawOfferBy" to "",
                    "lastActionSummary" to "${myColor.displayName} declined draw offer",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            }
        }

    suspend fun resign(roomCode: String, uid: String): Result<Unit> =
        updatePlayingRoom(roomCode) { room ->
            val myColor = room.colorForUid(uid) ?: return@updatePlayingRoom null
            val winner = myColor.opposite()
            mapOf(
                "status" to RoomStatus.FINISHED.name,
                "drawOfferBy" to "",
                "winnerColor" to winner.name,
                "endReason" to ChessEndReason.RESIGNATION.name,
                "lastActionSummary" to "${myColor.displayName} resigned",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

    suspend fun claimTimeout(roomCode: String, timedOutColor: ChessColor): Result<Unit> =
        updatePlayingRoom(roomCode) { room ->
            if (!room.timeControl.hasClock) return@updatePlayingRoom null
            val winner = timedOutColor.opposite()
            val updates = mutableMapOf<String, Any>(
                "status" to RoomStatus.FINISHED.name,
                "drawOfferBy" to "",
                "winnerColor" to winner.name,
                "endReason" to ChessEndReason.TIMEOUT.name,
                "lastActionSummary" to "${timedOutColor.displayName} ran out of time",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (timedOutColor == ChessColor.WHITE) updates["whiteTimeMs"] = 0L else updates["blackTimeMs"] = 0L
            updates
        }

    suspend fun claimDisconnectWin(roomCode: String, uid: String): Result<Unit> =
        updatePlayingRoom(roomCode) { room ->
            val myColor = room.colorForUid(uid) ?: return@updatePlayingRoom null
            mapOf(
                "status" to RoomStatus.FINISHED.name,
                "drawOfferBy" to "",
                "winnerColor" to myColor.name,
                "endReason" to ChessEndReason.OPPONENT_DISCONNECTED.name,
                "lastActionSummary" to "${myColor.opposite().displayName} disconnected",
                "updatedAt" to FieldValue.serverTimestamp()
            )
        }

    suspend fun voteRematch(roomCode: String, uid: String): Result<Unit> {
        val code = roomCode.trim().uppercase()
        return try {
            firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val room = parseRoom(tx.get(ref)) ?: return@runTransaction
                if (room.status != RoomStatus.FINISHED) return@runTransaction
                val myColor = room.colorForUid(uid) ?: return@runTransaction

                val nextWhiteVote = room.whiteRematchVoted || myColor == ChessColor.WHITE
                val nextBlackVote = room.blackRematchVoted || myColor == ChessColor.BLACK

                if (nextWhiteVote && nextBlackVote) {
                    val nowMs = System.currentTimeMillis()
                    val swap = Random.nextBoolean()
                    val newWhiteUid = if (swap) room.blackUid else room.whiteUid
                    val newWhiteNick = if (swap) room.blackNickname else room.whiteNickname
                    val newWhiteAvatar = if (swap) room.blackAvatarId else room.whiteAvatarId
                    val newBlackUid = if (swap) room.whiteUid else room.blackUid
                    val newBlackNick = if (swap) room.whiteNickname else room.blackNickname
                    val newBlackAvatar = if (swap) room.whiteAvatarId else room.blackAvatarId
                    val initialTime = room.timeControl.initialTimeMs

                    tx.update(
                        ref,
                        mapOf(
                            "status" to RoomStatus.PLAYING.name,
                            "whiteUid" to newWhiteUid,
                            "whiteNickname" to newWhiteNick,
                            "whiteAvatarId" to newWhiteAvatar,
                            "whiteConnected" to true,
                            "whiteLastHeartbeatMs" to nowMs,
                            "whiteTimeMs" to initialTime,
                            "whiteRematchVoted" to false,
                            "blackUid" to newBlackUid,
                            "blackNickname" to newBlackNick,
                            "blackAvatarId" to newBlackAvatar,
                            "blackConnected" to true,
                            "blackLastHeartbeatMs" to nowMs,
                            "blackTimeMs" to initialTime,
                            "blackRematchVoted" to false,
                            "moves" to emptyList<String>(),
                            "moveSeq" to 0,
                            "drawOfferBy" to "",
                            "winnerColor" to "",
                            "endReason" to "",
                            "lastActionSummary" to "Rematch started!",
                            "turnStartedAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "whiteRematchVoted" to nextWhiteVote,
                            "blackRematchVoted" to nextBlackVote,
                            "lastActionSummary" to "${myColor.displayName} wants a rematch",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    suspend fun leaveRoom(roomCode: String, uid: String): Result<Unit> {
        val code = roomCode.trim().uppercase()
        return try {
            firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val room = parseRoom(tx.get(ref)) ?: return@runTransaction
                when (room.status) {
                    RoomStatus.LOBBY -> {
                        if (room.hostUid == uid || room.memberUids.size <= 1) {
                            tx.update(
                                ref,
                                mapOf(
                                    "status" to RoomStatus.CLOSED.name,
                                    "memberUids" to emptyList<String>(),
                                    "lastActionSummary" to "Lobby closed",
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                    RoomStatus.PLAYING -> {
                        // Mark player disconnected so opponent's reconnect window starts cleanly
                        val myColor = room.colorForUid(uid) ?: return@runTransaction
                        if (myColor == ChessColor.WHITE) {
                            tx.update(
                                ref,
                                mapOf(
                                    "whiteConnected" to false,
                                    "lastActionSummary" to "White disconnected",
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else {
                            tx.update(
                                ref,
                                mapOf(
                                    "blackConnected" to false,
                                    "lastActionSummary" to "Black disconnected",
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                    }
                    RoomStatus.FINISHED -> {
                        val remaining = room.memberUids.filter { it != uid }
                        tx.update(
                            ref,
                            mapOf(
                                "memberUids" to remaining,
                                "status" to if (remaining.isEmpty()) RoomStatus.CLOSED.name else RoomStatus.FINISHED.name,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    RoomStatus.CLOSED -> Unit
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    private suspend fun updatePlayingRoom(
        roomCode: String,
        builder: (ChessOnlineRoom) -> Map<String, Any>?
    ): Result<Unit> {
        val code = roomCode.trim().uppercase()
        return try {
            firestore.runTransaction { tx ->
                val ref = roomsCol.document(code)
                val room = parseRoom(tx.get(ref)) ?: return@runTransaction
                if (room.status != RoomStatus.PLAYING) return@runTransaction
                val updates = builder(room) ?: return@runTransaction
                tx.update(ref, updates)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chessRooms/$code")
            Result.failure(e)
        }
    }

    private fun parseRoom(doc: DocumentSnapshot): ChessOnlineRoom? {
        if (!doc.exists()) return null
        val est = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        val rawMembers = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val rawMoves = (doc.get("moves") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val statusStr = doc.getString("status") ?: RoomStatus.LOBBY.name
        val status = RoomStatus.entries.firstOrNull { it.name == statusStr } ?: RoomStatus.LOBBY
        return ChessOnlineRoom(
            docId = doc.id,
            roomCode = doc.getString("roomCode") ?: doc.id,
            hostUid = doc.getString("hostUid").orEmpty(),
            status = status,
            publicMatchmaking = doc.getBoolean("publicMatchmaking") ?: false,
            timeControl = ChessTimeControl.fromStorageKey(doc.getString("timeControl")),
            memberUids = rawMembers,
            whiteUid = doc.getString("whiteUid").orEmpty(),
            whiteNickname = doc.getString("whiteNickname").orEmpty(),
            whiteAvatarId = doc.getString("whiteAvatarId").orEmpty(),
            whiteConnected = doc.getBoolean("whiteConnected") ?: false,
            whiteLastHeartbeatMs = (doc.get("whiteLastHeartbeatMs") as? Number)?.toLong() ?: 0L,
            whiteTimeMs = (doc.get("whiteTimeMs") as? Number)?.toLong() ?: 0L,
            whiteRematchVoted = doc.getBoolean("whiteRematchVoted") ?: false,
            blackUid = doc.getString("blackUid").orEmpty(),
            blackNickname = doc.getString("blackNickname").orEmpty(),
            blackAvatarId = doc.getString("blackAvatarId").orEmpty(),
            blackConnected = doc.getBoolean("blackConnected") ?: false,
            blackLastHeartbeatMs = (doc.get("blackLastHeartbeatMs") as? Number)?.toLong() ?: 0L,
            blackTimeMs = (doc.get("blackTimeMs") as? Number)?.toLong() ?: 0L,
            blackRematchVoted = doc.getBoolean("blackRematchVoted") ?: false,
            moves = rawMoves,
            moveSeq = (doc.get("moveSeq") as? Number)?.toInt() ?: 0,
            drawOfferBy = doc.getString("drawOfferBy").orEmpty(),
            winnerColor = doc.getString("winnerColor").orEmpty(),
            endReason = doc.getString("endReason").orEmpty(),
            lastActionSummary = doc.getString("lastActionSummary").orEmpty(),
            turnStartedAt = doc.getTimestamp("turnStartedAt", est) ?: Timestamp.now(),
            createdAt = doc.getTimestamp("createdAt", est) ?: Timestamp.now(),
            updatedAt = doc.getTimestamp("updatedAt", est) ?: Timestamp.now()
        )
    }

    private fun generateRoomCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(6) {
            repeat(6) { append(alphabet[Random.nextInt(alphabet.length)]) }
        }
    }
}
