package com.example.chess.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.LudoHapticsManager
import com.example.audio.SoundManager
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessEngine
import com.example.chess.engine.ChessGameState
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessMove
import com.example.chess.engine.ChessTimeControl
import com.example.chess.engine.PieceType
import com.example.chess.engine.Square
import com.example.chess.online.ChessLeaderboardRepository
import com.example.chess.online.ChessMatchOutcome
import com.example.chess.online.ChessOnlineRepository
import com.example.chess.online.ChessOnlineRoom
import com.example.online.RoomStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Online Chess Hub ViewModel (Create Room / Join Code / Quick Matchmaking)
// ---------------------------------------------------------------------------

data class ChessOnlineHubUiState(
    val selectedTimeControl: ChessTimeControl = ChessTimeControl.MIN_5,
    val activeRooms: List<ChessOnlineRoom> = emptyList(),
    val isBusy: Boolean = false,
    val errorMessage: String? = null
)

class ChessOnlineHubViewModel(
    private val uid: String,
    private val repository: ChessOnlineRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChessOnlineHubUiState())
    val uiState: StateFlow<ChessOnlineHubUiState> = _uiState.asStateFlow()

    init {
        if (uid.isNotBlank()) {
            viewModelScope.launch {
                repository.observeMyActiveRooms(uid)
                    .catch { err ->
                        _uiState.update { it.copy(errorMessage = err.message) }
                    }
                    .collect { rooms ->
                        _uiState.update { it.copy(activeRooms = rooms) }
                    }
            }
        }
    }

    fun selectTimeControl(tc: ChessTimeControl) {
        _uiState.update { it.copy(selectedTimeControl = tc, errorMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun createPrivateRoom(
        nickname: String,
        avatarId: String,
        onCreated: (String) -> Unit
    ) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.createRoom(
                hostUid = uid,
                hostNickname = nickname,
                hostAvatarId = avatarId,
                timeControl = _uiState.value.selectedTimeControl,
                publicMatchmaking = false
            )
            result.onSuccess { room ->
                _uiState.update { it.copy(isBusy = false) }
                onCreated(room.roomCode)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = err.message ?: "Could not create room."
                    )
                }
            }
        }
    }

    fun joinRoomByCode(
        code: String,
        nickname: String,
        avatarId: String,
        onJoined: (String) -> Unit
    ) {
        if (_uiState.value.isBusy) return
        val clean = code.trim().uppercase()
        if (clean.length != 6) {
            _uiState.update { it.copy(errorMessage = "Enter a 6-character room code.") }
            return
        }
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.joinRoomByCode(
                roomCode = clean,
                uid = uid,
                nickname = nickname,
                avatarId = avatarId
            )
            result.onSuccess { room ->
                _uiState.update { it.copy(isBusy = false) }
                onJoined(room.roomCode)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = err.message ?: "Could not join room $clean."
                    )
                }
            }
        }
    }

    fun startQuickMatch(
        nickname: String,
        avatarId: String,
        onMatched: (ChessOnlineRoom) -> Unit
    ) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            val result = repository.findOrCreateQuickMatch(
                uid = uid,
                nickname = nickname,
                avatarId = avatarId,
                timeControl = _uiState.value.selectedTimeControl
            )
            result.onSuccess { room ->
                _uiState.update { it.copy(isBusy = false) }
                onMatched(room)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = err.message ?: "Quick matchmaking failed."
                    )
                }
            }
        }
    }

    class Factory(
        private val uid: String,
        private val repository: ChessOnlineRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChessOnlineHubViewModel(uid, repository) as T
        }
    }
}

// ---------------------------------------------------------------------------
// Online Chess Match & Lobby ViewModel
// ---------------------------------------------------------------------------

data class ChessOnlineGameUiState(
    val roomCode: String = "",
    val room: ChessOnlineRoom? = null,
    val myUid: String = "",
    val myColor: ChessColor? = null,
    val gameState: ChessGameState = ChessEngine.initialState(),
    val whiteTimeMs: Long = 0L,
    val blackTimeMs: Long = 0L,
    val selectedSquare: Square? = null,
    val legalMovesForSelected: List<ChessMove> = emptyList(),
    val pendingPromotion: ChessPendingPromotion? = null,
    val resignConfirmVisible: Boolean = false,
    val isSubmittingMove: Boolean = false,
    val opponentReconnectSecondsLeft: Int? = null,
    val showGameOverDialog: Boolean = false,
    val errorMessage: String? = null,
    val moveAnimEvent: ChessMoveAnimEvent? = null,
    val captureBurstEvent: ChessCaptureBurstEvent? = null,
    val checkFlashEvent: ChessCheckFlashEvent? = null,
    val checkmateBurstEvent: ChessCheckmateBurstEvent? = null
) {
    val whiteName: String get() = room?.whiteNickname?.ifBlank { "White" } ?: "White"
    val blackName: String get() = room?.blackNickname?.ifBlank { "Black" } ?: "Black"

    val incomingDrawOfferFrom: ChessColor?
        get() {
            val offerer = room?.parsedDrawOffer() ?: return null
            return if (offerer != myColor && room.status == RoomStatus.PLAYING) offerer else null
        }

    val myDrawOfferPending: Boolean
        get() = myColor != null && room?.parsedDrawOffer() == myColor && room.status == RoomStatus.PLAYING

    val myRematchVoted: Boolean
        get() = when (myColor) {
            ChessColor.WHITE -> room?.whiteRematchVoted == true
            ChessColor.BLACK -> room?.blackRematchVoted == true
            null -> false
        }

    val interactiveColor: ChessColor?
        get() {
            val r = room ?: return null
            if (r.status != RoomStatus.PLAYING || gameState.isFinished || isSubmittingMove || pendingPromotion != null) {
                return null
            }
            val mine = myColor ?: return null
            return if (gameState.sideToMove == mine) mine else null
        }
}

class ChessOnlineGameViewModel(
    private val roomCode: String,
    private val myUid: String,
    private val myNickname: String,
    private val myAvatarId: String,
    private val repository: ChessOnlineRepository,
    private val leaderboardRepository: ChessLeaderboardRepository,
    private val soundManager: SoundManager,
    private val hapticsManager: LudoHapticsManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ChessOnlineGameUiState(roomCode = roomCode.trim().uppercase(), myUid = myUid)
    )
    val uiState: StateFlow<ChessOnlineGameUiState> = _uiState.asStateFlow()

    private var lastObservedMoveCount = -1
    private var lastObservedMoveSeq = -1
    private var turnAnchorLocalMs: Long = System.currentTimeMillis()
    private var lastRecordedFinishKey: String? = null
    private var eventSeq = 0L
    private var timeoutClaimSentForSeq = -1
    private var disconnectClaimSent = false
    private var disconnectStartLocalMs: Long? = null
    private var lastOppHeartbeatValue: Long = -1L
    private var lastOppHeartbeatSeenLocalMs: Long = System.currentTimeMillis()

    private var heartbeatJob: Job? = null
    private var tickerJob: Job? = null

    init {
        observeRoomUpdates()
        startHeartbeatLoop()
        startClockAndDisconnectLoop()
    }

    private fun observeRoomUpdates() {
        viewModelScope.launch {
            repository.observeRoom(roomCode)
                .catch { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Connection lost.") }
                }
                .collect { room ->
                    if (room == null) {
                        _uiState.update { it.copy(room = null, errorMessage = "Room closed or not found.") }
                        return@collect
                    }
                    applyRoomSnapshot(room)
                }
        }
    }

    private fun applyRoomSnapshot(room: ChessOnlineRoom) {
        val myColor = room.colorForUid(myUid)
        var replayed = ChessEngine.replayUciMoves(room.moves)

        // Overlay authoritative room terminal state (resignation / timeout / draw agreement / disconnect)
        if (room.status == RoomStatus.FINISHED && !replayed.isFinished) {
            val reason = room.parsedEndReason() ?: ChessEndReason.RESIGNATION
            val winner = room.parsedWinner()
            replayed = replayed.copy(
                status = ChessGameStatus.Finished(winner = winner, reason = reason)
            )
        }

        val isNewMatchOrReset = room.status == RoomStatus.PLAYING && room.moveSeq == 0 && lastObservedMoveSeq > 0
        if (isNewMatchOrReset) {
            lastObservedMoveCount = 0
            timeoutClaimSentForSeq = -1
            disconnectClaimSent = false
            disconnectStartLocalMs = null
            lastOppHeartbeatValue = -1L
            lastOppHeartbeatSeenLocalMs = System.currentTimeMillis()
        }

        val nowLocalMs = System.currentTimeMillis()
        if (room.moveSeq != lastObservedMoveSeq || isNewMatchOrReset) {
            lastObservedMoveSeq = room.moveSeq
            turnAnchorLocalMs = nowLocalMs
            timeoutClaimSentForSeq = -1
        }

        // Track opponent heartbeats using local monotonic arrival time (immune to device clock skew)
        if (myColor != null && room.status == RoomStatus.PLAYING) {
            val oppHb = if (myColor == ChessColor.WHITE) room.blackLastHeartbeatMs else room.whiteLastHeartbeatMs
            if (oppHb != lastOppHeartbeatValue) {
                lastOppHeartbeatValue = oppHb
                lastOppHeartbeatSeenLocalMs = nowLocalMs
            }
        }

        // Compute animations & audio only when new moves land
        var moveAnim: ChessMoveAnimEvent? = _uiState.value.moveAnimEvent
        var capEvent: ChessCaptureBurstEvent? = _uiState.value.captureBurstEvent
        var chkEvent: ChessCheckFlashEvent? = _uiState.value.checkFlashEvent
        var mateEvent: ChessCheckmateBurstEvent? = _uiState.value.checkmateBurstEvent

        val prevCount = lastObservedMoveCount
        val newCount = room.moves.size
        lastObservedMoveCount = newCount

        if (prevCount >= 0 && newCount > prevCount) {
            val lastRec = replayed.moveHistory.lastOrNull()
            if (lastRec != null) {
                val destPiece = replayed.pieceAt(lastRec.move.to) ?: lastRec.movedPiece
                moveAnim = ChessMoveAnimEvent(
                    id = ++eventSeq,
                    from = lastRec.move.from,
                    to = lastRec.move.to,
                    piece = destPiece,
                    skipSlide = false
                )
                capEvent = lastRec.capturedSquare?.let {
                    ChessCaptureBurstEvent(id = ++eventSeq, square = it)
                }
                chkEvent = if (replayed.inCheck) {
                    ChessEngine.findKing(replayed.board, replayed.sideToMove)?.let { kSq ->
                        ChessCheckFlashEvent(id = ++eventSeq, kingSquare = kSq)
                    }
                } else {
                    null
                }
                val finished = replayed.status as? ChessGameStatus.Finished
                mateEvent = if (finished?.reason == ChessEndReason.CHECKMATE && finished.winner != null) {
                    ChessCheckmateBurstEvent(id = ++eventSeq, winner = finished.winner)
                } else {
                    null
                }

                when {
                    finished != null -> {
                        soundManager.playWin()
                        hapticsManager.vibrateWin()
                    }
                    capEvent != null -> {
                        soundManager.playCapture()
                        hapticsManager.vibrateCapture()
                    }
                    chkEvent != null -> {
                        soundManager.playTimerWarning()
                        hapticsManager.vibrateDiceRoll()
                    }
                    else -> {
                        soundManager.playTokenMove()
                    }
                }
            }
        }

        val justFinished = room.status == RoomStatus.FINISHED && _uiState.value.room?.status != RoomStatus.FINISHED
        if (justFinished) {
            soundManager.playWin()
            hapticsManager.vibrateWin()
            recordLeaderboardOutcomeIfNeeded(room, myColor, replayed)
        }

        val elapsedTurnMs = (nowLocalMs - turnAnchorLocalMs).coerceAtLeast(0L)
        val displayWhiteTimeMs = if (room.status == RoomStatus.PLAYING && room.timeControl.hasClock && !replayed.isFinished && replayed.sideToMove == ChessColor.WHITE) {
            (room.whiteTimeMs - elapsedTurnMs).coerceAtLeast(0L)
        } else {
            room.whiteTimeMs
        }
        val displayBlackTimeMs = if (room.status == RoomStatus.PLAYING && room.timeControl.hasClock && !replayed.isFinished && replayed.sideToMove == ChessColor.BLACK) {
            (room.blackTimeMs - elapsedTurnMs).coerceAtLeast(0L)
        } else {
            room.blackTimeMs
        }

        _uiState.update { prev ->
            prev.copy(
                room = room,
                myColor = myColor,
                gameState = replayed,
                whiteTimeMs = displayWhiteTimeMs,
                blackTimeMs = displayBlackTimeMs,
                selectedSquare = if (replayed.sideToMove != myColor || replayed.isFinished) null else prev.selectedSquare,
                legalMovesForSelected = if (replayed.sideToMove != myColor || replayed.isFinished) emptyList() else prev.legalMovesForSelected,
                pendingPromotion = if (replayed.isFinished) null else prev.pendingPromotion,
                resignConfirmVisible = if (replayed.isFinished) false else prev.resignConfirmVisible,
                showGameOverDialog = when {
                    isNewMatchOrReset -> false
                    justFinished -> true
                    room.status == RoomStatus.FINISHED -> prev.showGameOverDialog
                    else -> false
                },
                errorMessage = null,
                moveAnimEvent = moveAnim,
                captureBurstEvent = capEvent,
                checkFlashEvent = chkEvent,
                checkmateBurstEvent = mateEvent
            )
        }
    }

    private fun recordLeaderboardOutcomeIfNeeded(
        room: ChessOnlineRoom,
        myColor: ChessColor?,
        replayed: ChessGameState
    ) {
        if (myUid.isBlank() || myColor == null) return
        val finished = replayed.status as? ChessGameStatus.Finished ?: return
        val finishKey = "${room.roomCode}:${room.moveSeq}:${finished.reason.name}:${finished.winner?.name ?: "DRAW"}:${room.whiteUid}:${room.blackUid}"
        if (lastRecordedFinishKey == finishKey) return
        lastRecordedFinishKey = finishKey

        val outcome = when (finished.winner) {
            null -> ChessMatchOutcome.DRAW
            myColor -> ChessMatchOutcome.WIN
            else -> ChessMatchOutcome.LOSS
        }
        viewModelScope.launch {
            leaderboardRepository.recordOnlineChessResult(
                uid = myUid,
                nickname = myNickname,
                avatarId = myAvatarId,
                outcome = outcome
            )
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                val r = _uiState.value.room
                if (r != null && (r.status == RoomStatus.LOBBY || r.status == RoomStatus.PLAYING)) {
                    repository.sendHeartbeat(roomCode, myUid, connected = true)
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun startClockAndDisconnectLoop() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (isActive) {
                delay(150L)
                val cur = _uiState.value
                val room = cur.room ?: continue
                if (room.status != RoomStatus.PLAYING || cur.gameState.isFinished) {
                    if (cur.opponentReconnectSecondsLeft != null) {
                        disconnectStartLocalMs = null
                        _uiState.update { it.copy(opponentReconnectSecondsLeft = null) }
                    }
                    continue
                }

                val nowMs = System.currentTimeMillis()
                val elapsedTurnMs = (nowMs - turnAnchorLocalMs).coerceAtLeast(0L)

                // 1. Live chess clocks
                if (room.timeControl.hasClock) {
                    val active = cur.gameState.sideToMove
                    val liveWhite = if (active == ChessColor.WHITE) {
                        (room.whiteTimeMs - elapsedTurnMs).coerceAtLeast(0L)
                    } else {
                        room.whiteTimeMs
                    }
                    val liveBlack = if (active == ChessColor.BLACK) {
                        (room.blackTimeMs - elapsedTurnMs).coerceAtLeast(0L)
                    } else {
                        room.blackTimeMs
                    }
                    _uiState.update { it.copy(whiteTimeMs = liveWhite, blackTimeMs = liveBlack) }

                    val flagged = (active == ChessColor.WHITE && liveWhite == 0L) ||
                        (active == ChessColor.BLACK && liveBlack == 0L)
                    if (flagged && timeoutClaimSentForSeq != room.moveSeq) {
                        timeoutClaimSentForSeq = room.moveSeq
                        repository.claimTimeout(roomCode, active)
                    }
                }

                // 2. Opponent disconnect detection & reconnect grace window (clock-skew safe)
                val mine = cur.myColor
                if (mine != null) {
                    val oppConnected = if (mine == ChessColor.WHITE) room.blackConnected else room.whiteConnected
                    val heartbeatStale = (nowMs - lastOppHeartbeatSeenLocalMs) > HEARTBEAT_STALE_MS
                    val oppOffline = !oppConnected || heartbeatStale

                    if (oppOffline) {
                        val startedAt = disconnectStartLocalMs ?: nowMs.also { disconnectStartLocalMs = it }
                        val elapsedDisc = nowMs - startedAt
                        val secondsLeft = ((RECONNECT_WINDOW_MS - elapsedDisc + 999L) / 1000L).toInt().coerceAtLeast(0)
                        _uiState.update { it.copy(opponentReconnectSecondsLeft = secondsLeft) }
                        if (secondsLeft == 0 && !disconnectClaimSent) {
                            disconnectClaimSent = true
                            repository.claimDisconnectWin(roomCode, myUid)
                        }
                    } else if (disconnectStartLocalMs != null || cur.opponentReconnectSecondsLeft != null) {
                        disconnectStartLocalMs = null
                        disconnectClaimSent = false
                        _uiState.update { it.copy(opponentReconnectSecondsLeft = null) }
                    }
                }
            }
        }
    }

    fun onSquareTapped(square: Square) {
        val cur = _uiState.value
        val allowed = cur.interactiveColor ?: return
        val selected = cur.selectedSquare
        if (selected != null) {
            if (selected == square) {
                clearSelection()
                return
            }
            val matching = cur.legalMovesForSelected.filter { it.to == square }
            if (matching.isNotEmpty()) {
                executeOrPromote(matching, viaDrag = false)
                return
            }
        }

        val piece = cur.gameState.pieceAt(square)
        if (piece != null && piece.color == allowed) {
            val moves = ChessEngine.legalMovesFrom(cur.gameState, square)
            _uiState.update { it.copy(selectedSquare = square, legalMovesForSelected = moves) }
        } else {
            clearSelection()
        }
    }

    fun onSelectForDrag(square: Square) {
        val cur = _uiState.value
        val allowed = cur.interactiveColor ?: return
        val piece = cur.gameState.pieceAt(square)
        if (piece != null && piece.color == allowed) {
            val moves = ChessEngine.legalMovesFrom(cur.gameState, square)
            _uiState.update { it.copy(selectedSquare = square, legalMovesForSelected = moves) }
        }
    }

    fun onDragMoveAttempt(from: Square, to: Square) {
        val cur = _uiState.value
        val allowed = cur.interactiveColor ?: return
        val piece = cur.gameState.pieceAt(from)
        if (piece == null || piece.color != allowed) {
            clearSelection()
            return
        }
        val matching = ChessEngine.legalMovesFrom(cur.gameState, from).filter { it.to == to }
        if (matching.isNotEmpty()) {
            executeOrPromote(matching, viaDrag = true)
        } else {
            clearSelection()
        }
    }

    fun onPromotionPieceSelected(pieceType: PieceType) {
        val cur = _uiState.value
        val pending = cur.pendingPromotion ?: return
        val move = ChessEngine.legalMovesFrom(cur.gameState, pending.from)
            .firstOrNull { it.to == pending.to && it.promotion == pieceType }
        _uiState.update { it.copy(pendingPromotion = null) }
        if (move != null) {
            submitOnlineMove(move)
        }
    }

    fun dismissPromotionDialog() {
        _uiState.update { it.copy(pendingPromotion = null) }
    }

    private fun executeOrPromote(matching: List<ChessMove>, viaDrag: Boolean) {
        if (matching.any { it.promotion != null }) {
            val sample = matching.first()
            _uiState.update {
                it.copy(
                    pendingPromotion = ChessPendingPromotion(
                        from = sample.from,
                        to = sample.to,
                        color = it.gameState.sideToMove,
                        viaDrag = viaDrag
                    )
                )
            }
        } else {
            submitOnlineMove(matching.first())
        }
    }

    private fun submitOnlineMove(move: ChessMove) {
        if (_uiState.value.isSubmittingMove) return
        val elapsedMs = (System.currentTimeMillis() - turnAnchorLocalMs).coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                isSubmittingMove = true,
                selectedSquare = null,
                legalMovesForSelected = emptyList(),
                errorMessage = null
            )
        }
        viewModelScope.launch {
            val result = repository.submitMove(roomCode, myUid, move, elapsedMs)
            _uiState.update { prev ->
                prev.copy(
                    isSubmittingMove = false,
                    errorMessage = result.exceptionOrNull()?.message
                )
            }
        }
    }

    fun offerDraw() {
        viewModelScope.launch {
            repository.offerDraw(roomCode, myUid)
        }
    }

    fun respondDrawOffer(accept: Boolean) {
        viewModelScope.launch {
            repository.respondDrawOffer(roomCode, myUid, accept)
        }
    }

    fun requestResign() {
        if (_uiState.value.room?.status == RoomStatus.PLAYING) {
            _uiState.update { it.copy(resignConfirmVisible = true) }
        }
    }

    fun cancelResign() {
        _uiState.update { it.copy(resignConfirmVisible = false) }
    }

    fun confirmResign() {
        _uiState.update { it.copy(resignConfirmVisible = false) }
        viewModelScope.launch {
            repository.resign(roomCode, myUid)
        }
    }

    fun voteRematch() {
        viewModelScope.launch {
            repository.voteRematch(roomCode, myUid)
        }
    }

    fun leaveRoom(onLeft: () -> Unit) {
        heartbeatJob?.cancel()
        tickerJob?.cancel()
        viewModelScope.launch {
            repository.leaveRoom(roomCode, myUid)
            onLeft()
        }
    }

    fun dismissGameOverDialog() {
        _uiState.update { it.copy(showGameOverDialog = false) }
    }

    fun reopenGameOverDialog() {
        if (_uiState.value.gameState.isFinished) {
            _uiState.update { it.copy(showGameOverDialog = true) }
        }
    }

    private fun clearSelection() {
        _uiState.update { it.copy(selectedSquare = null, legalMovesForSelected = emptyList()) }
    }

    override fun onCleared() {
        heartbeatJob?.cancel()
        tickerJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val HEARTBEAT_STALE_MS = 18_000L
        private const val RECONNECT_WINDOW_MS = 20_000L
    }

    class Factory(
        private val roomCode: String,
        private val myUid: String,
        private val myNickname: String,
        private val myAvatarId: String,
        private val repository: ChessOnlineRepository,
        private val leaderboardRepository: ChessLeaderboardRepository,
        private val soundManager: SoundManager,
        private val hapticsManager: LudoHapticsManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChessOnlineGameViewModel(
                roomCode = roomCode,
                myUid = myUid,
                myNickname = myNickname,
                myAvatarId = myAvatarId,
                repository = repository,
                leaderboardRepository = leaderboardRepository,
                soundManager = soundManager,
                hapticsManager = hapticsManager
            ) as T
        }
    }
}
