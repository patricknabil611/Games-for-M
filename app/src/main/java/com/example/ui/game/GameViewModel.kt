package com.example.ui.game

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.audio.LudoHapticsManager
import com.example.audio.SoundManager
import com.example.bot.BotDecisionEngine
import com.example.bot.LudoBotBrain
import com.example.data.SavedGameRepository
import com.example.diagnostics.CrashLogManager
import com.example.diagnostics.DebugRollOverride
import com.example.engine.BotDifficulty
import com.example.engine.ChaosEventType
import com.example.engine.GameModeId
import com.example.engine.GameState
import com.example.engine.LegalMove
import com.example.engine.LudoBoardGeometry
import com.example.engine.LudoEngine
import com.example.engine.LudoRuleSet
import com.example.engine.MatchFormat
import com.example.engine.MoveOutcome
import com.example.engine.NextRollType
import com.example.engine.PlayerColor
import com.example.engine.PlayerSetup
import com.example.engine.PowerUpType
import com.example.engine.RollOutcome
import com.example.engine.RuleSetRegistry
import com.example.engine.StuckStateRecoveryAction
import com.example.engine.TokenRef
import com.example.engine.TurnEndRevealReason
import com.example.engine.TurnManager
import com.example.engine.TurnPhase
import com.example.engine.TurnStateMachine
import com.example.engine.TurnTimerController
import com.example.engine.TurnTimerOption
import com.example.engine.TurnTransitionEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

data class CaptureBurstState(
    val color: PlayerColor,
    val row: Float,
    val col: Float,
    val triggerKey: Int,
    val capturerColor: PlayerColor = color
)

data class ChaosAnnouncementState(
    val event: ChaosEventType,
    val detail: String,
    val triggerKey: Int
)

sealed interface PowerUpTargetingState {
    val powerUpType: PowerUpType

    data class ShieldTarget(val validTokenIds: List<Int>) : PowerUpTargetingState {
        override val powerUpType: PowerUpType = PowerUpType.SHIELD
    }

    data class BombPlacement(val validTrackIndices: Set<Int>) : PowerUpTargetingState {
        override val powerUpType: PowerUpType = PowerUpType.BOMB_TRAP
    }
}

data class PowerUpBannerState(
    val type: PowerUpType?,
    val isExplosion: Boolean = false,
    val eyebrow: String,
    val title: String,
    val detail: String,
    val triggerKey: Int
)

data class FlyingCapturedToken(
    val color: PlayerColor,
    val tokenId: Int,
    val row: Float,
    val col: Float,
    val scale: Float = 1f
)

data class GameUiState(
    val gameState: GameState,
    val isPaused: Boolean = false,
    val isGuideOverlayVisible: Boolean = false,
    val remainingSeconds: Int = TurnTimerOption.DEFAULT_SECONDS,
    val timerProgress: Float = 1f,
    val isDiceRolling: Boolean = false,
    val displayedDiceValue: Int = 6,
    val displayedSecondDiceValue: Int? = null,
    val diceRollTrigger: Int = 0,
    val isAnimatingMove: Boolean = false,
    val animatingToken: TokenRef? = null,
    val animatingRow: Float = 0f,
    val animatingCol: Float = 0f,
    val hopScale: Float = 1f,
    val flyingCapturedTokens: List<FlyingCapturedToken> = emptyList(),
    val captureBurst: CaptureBurstState? = null,
    val bombExplosionBurst: CaptureBurstState? = null,
    val homeConfettiTrigger: Int = 0,
    val homeConfettiColor: PlayerColor? = null,
    val topToast: TopToastMessage? = null,
    val activeChaosBanner: ChaosAnnouncementState? = null,
    val activePowerUpBanner: PowerUpBannerState? = null,
    val eliminatedBannerColor: PlayerColor? = null,
    val powerUpTargeting: PowerUpTargetingState? = null,
    val allTokensHomeCelebration: AllTokensHomeCelebrationState? = null,
    val turnTransitionOverlay: TurnTransitionBannerState? = null
) {
    companion object {
        const val TURN_DURATION_SECONDS = TurnTimerOption.DEFAULT_SECONDS
    }
}

class GameViewModel(
    private val soundManager: SoundManager,
    private val hapticsManager: LudoHapticsManager,
    private val botDecisionEngine: BotDecisionEngine = LudoBotBrain(),
    private val diceRandom: Random = Random.Default,
    private val savedGameRepository: SavedGameRepository? = null,
    private val crashLogger: (Throwable, String) -> Unit = { _, _ -> }
) : ViewModel() {

    private fun exceptionHandler(source: String): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            crashLogger(throwable, source)
            _uiState.update {
                it.copy(
                    isDiceRolling = false,
                    isAnimatingMove = false,
                    animatingToken = null,
                    flyingCapturedTokens = emptyList(),
                    hopScale = 1f,
                    turnTransitionOverlay = null
                )
            }
            pendingTurnEndNextState = null
        }

    private fun syncCrashSnapshot(state: GameState) {
        CrashLogManager.updateGameState(state)
    }

    private var currentRuleSet: LudoRuleSet = RuleSetRegistry.forMode(GameModeId.CLASSIC, MatchFormat.ONE_VS_ONE)
    private var engine = LudoEngine(currentRuleSet)
    private var lastSetups: List<PlayerSetup> = listOf(
        PlayerSetup(0, "Player 1", PlayerColor.RED),
        PlayerSetup(1, "Player 2", PlayerColor.YELLOW)
    )
    private var lastMode: GameModeId = GameModeId.CLASSIC
    private var lastMatchFormat: MatchFormat = MatchFormat.ONE_VS_ONE
    private var lastTimedDurationSeconds: Int = 300
    private var lastTurnTimerSeconds: Int = TurnTimerOption.DEFAULT_SECONDS

    @Volatile
    private var animationSpeedMultiplier: Float = 1.0f

    fun updateAnimationSpeedMultiplier(multiplier: Float) {
        animationSpeedMultiplier = multiplier.coerceIn(0.4f, 2.0f)
    }

    private fun scaleAnimMs(baseMs: Long, minMs: Long = 16L): Long =
        kotlin.math.round(baseMs * animationSpeedMultiplier.toDouble()).toLong().coerceAtLeast(minMs)

    /**
     * Wall-clock time-based interpolation loop (~120Hz step resolution) that takes the exact
     * same real duration on 60Hz, 90Hz, and 120Hz displays while remaining fast and deterministic
     * under coroutine virtual-time unit tests.
     */
    private suspend fun runTimeBasedAnimation(
        baseDurationMs: Long,
        onProgress: (Float) -> Unit
    ) {
        val totalMs = scaleAnimMs(baseDurationMs).coerceAtLeast(16L)
        val startNs = System.nanoTime()
        var elapsedVirtualMs = 0L
        val tickMs = 8L
        while (elapsedVirtualMs < totalMs) {
            val realElapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            val effectiveMs = maxOf(elapsedVirtualMs, realElapsedMs)
            val t = (effectiveMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
            onProgress(t)
            if (effectiveMs >= totalMs) break
            val sleepMs = minOf(tickMs, (totalMs - effectiveMs).coerceAtLeast(1L))
            delay(sleepMs)
            elapsedVirtualMs += sleepMs
        }
        onProgress(1f)
    }

    private val _uiState = MutableStateFlow(
        GameUiState(
            gameState = engine.createGame(
                playerSetups = lastSetups,
                mode = lastMode,
                matchFormat = lastMatchFormat,
                timedDurationSeconds = lastTimedDurationSeconds,
                turnTimerSeconds = lastTurnTimerSeconds
            )
        )
    )
    val uiState: StateFlow<GameUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var timedClockJob: Job? = null
    private var turnActionJob: Job? = null
    private var botTurnJob: Job? = null
    private var bannerJob: Job? = null
    private var powerUpBannerJob: Job? = null
    private var topToastJob: Job? = null
    private var powerUpBannerCounter: Int = 0
    private var topToastCounter: Int = 0
    private var celebrationCounter: Int = 0
    private var turnTransitionCounter: Int = 0
    private var pendingTurnEndNextState: GameState? = null
    private val turnStateMachine: TurnStateMachine = TurnStateMachine()
    private val turnTimer: TurnTimerController = TurnTimerController()

    fun startMatch(
        setups: List<PlayerSetup>,
        mode: GameModeId = GameModeId.CLASSIC,
        matchFormat: MatchFormat = if (setups.size <= 2) MatchFormat.ONE_VS_ONE else MatchFormat.FOUR_PLAYERS,
        timedDurationSeconds: Int = 300,
        turnTimerSeconds: Int = TurnTimerOption.DEFAULT_SECONDS
    ) {
        lastSetups = setups
        lastMode = mode
        lastMatchFormat = matchFormat
        lastTimedDurationSeconds = timedDurationSeconds
        lastTurnTimerSeconds = turnTimerSeconds
        currentRuleSet = RuleSetRegistry.forMode(mode, matchFormat)
        engine = LudoEngine(currentRuleSet)

        turnActionJob?.cancel()
        botTurnJob?.cancel()
        timerJob?.cancel()
        timedClockJob?.cancel()
        bannerJob?.cancel()
        powerUpBannerJob?.cancel()
        pendingTurnEndNextState = null

        val initialState = engine.createGame(
            playerSetups = setups,
            mode = mode,
            matchFormat = matchFormat,
            timedDurationSeconds = timedDurationSeconds,
            turnTimerSeconds = turnTimerSeconds
        )
        val initialTimerSec = turnTimerSeconds.coerceAtLeast(0)
        val transition = turnStateMachine.onEvent(
            TurnTransitionEvent.MatchStarted(initialState, System.currentTimeMillis()),
            engine
        )
        val timerSnap = turnTimer.resetForTurn(
            turnKey = transition.turnId,
            totalSeconds = initialTimerSec
        )
        _uiState.value = GameUiState(
            gameState = initialState,
            isPaused = false,
            remainingSeconds = timerSnap.remainingSeconds,
            timerProgress = timerSnap.progress,
            displayedDiceValue = 6,
            displayedSecondDiceValue = if (initialState.nextRollType == NextRollType.TWO_DICE && currentRuleSet.diceCount >= 2) 6 else null
        )
        syncCrashSnapshot(initialState)
        startTimerLoop()
        if (mode == GameModeId.TIMED) {
            startTimedMatchClockLoop()
        }
        persistCurrentState(initialState)
        scheduleBotTurnIfNeeded()
    }

    fun resumeSavedMatch(savedState: GameState) {
        currentRuleSet = RuleSetRegistry.forMode(savedState.mode, savedState.matchFormat)
        engine = LudoEngine(currentRuleSet)
        val repaired = engine.validateAndRepairState(savedState)
        if (repaired.isMatchFinished) {
            clearSavedState()
            return
        }
        lastSetups = repaired.players.map { it.setup }
        lastMode = repaired.mode
        lastMatchFormat = repaired.matchFormat
        lastTimedDurationSeconds = repaired.timedDurationSeconds
        lastTurnTimerSeconds = repaired.turnTimerSeconds

        turnActionJob?.cancel()
        botTurnJob?.cancel()
        timerJob?.cancel()
        timedClockJob?.cancel()
        bannerJob?.cancel()
        powerUpBannerJob?.cancel()
        pendingTurnEndNextState = null

        val timerSec = repaired.turnTimerSeconds.coerceAtLeast(0)
        val transition = turnStateMachine.onEvent(
            TurnTransitionEvent.MatchStarted(repaired, System.currentTimeMillis()),
            engine
        )
        val timerSnap = turnTimer.resetForTurn(
            turnKey = transition.turnId,
            totalSeconds = timerSec
        )
        val pendingBombTargeting = if (repaired.phase == TurnPhase.AWAITING_BOMB_PLACEMENT &&
            !repaired.activePlayer.setup.isBot
        ) {
            repaired.powerUpState.pendingBombPlacement?.let {
                PowerUpTargetingState.BombPlacement(it.validTrackIndices.toSet())
            }
        } else null

        _uiState.value = GameUiState(
            gameState = repaired,
            isPaused = false,
            remainingSeconds = timerSnap.remainingSeconds,
            timerProgress = timerSnap.progress,
            displayedDiceValue = repaired.lastDiceValue ?: repaired.lastRawDiceValue ?: 6,
            displayedSecondDiceValue = if (repaired.nextRollType == NextRollType.BONUS_SINGLE) {
                null
            } else {
                repaired.lastSecondDiceValue ?: if (currentRuleSet.diceCount >= 2) 6 else null
            },
            powerUpTargeting = pendingBombTargeting
        )
        syncCrashSnapshot(repaired)
        startTimerLoop()
        if (repaired.mode == GameModeId.TIMED) {
            startTimedMatchClockLoop()
        }
        scheduleBotTurnIfNeeded()
    }

    private fun persistCurrentState(state: GameState) {
        syncCrashSnapshot(state)
        val repo = savedGameRepository ?: return
        viewModelScope.launch(exceptionHandler("persistCurrentState")) {
            if (state.isMatchFinished) repo.clearSavedGame() else repo.saveGame(state)
        }
    }

    private fun clearSavedState() {
        val repo = savedGameRepository ?: return
        viewModelScope.launch(exceptionHandler("clearSavedState")) { repo.clearSavedGame() }
    }

    fun rematch() {
        startMatch(
            setups = lastSetups,
            mode = lastMode,
            matchFormat = lastMatchFormat,
            timedDurationSeconds = lastTimedDurationSeconds,
            turnTimerSeconds = lastTurnTimerSeconds
        )
    }

    fun pauseGame() {
        _uiState.update { it.copy(isPaused = true) }
    }

    fun resumeGame() {
        _uiState.update { it.copy(isPaused = false) }
        val current = _uiState.value
        if (!current.gameState.isMatchFinished) {
            if (timerJob?.isActive != true) {
                startTimerLoop()
            }
            if (current.gameState.activePlayer.setup.isBot &&
                botTurnJob?.isActive != true &&
                turnActionJob?.isActive != true
            ) {
                scheduleBotTurnIfNeeded()
            }
        }
    }

    fun setGuideOverlayVisible(visible: Boolean) {
        _uiState.update { it.copy(isGuideOverlayVisible = visible) }
    }

    fun dismissAllTokensHomeCelebration() {
        _uiState.update { it.copy(allTokensHomeCelebration = null) }
    }

    fun saveCurrentProgressIfActive() {
        val state = _uiState.value.gameState
        if (!state.isMatchFinished) {
            persistCurrentState(state)
        }
    }

    fun stopMatch() {
        timerJob?.cancel()
        timedClockJob?.cancel()
        turnActionJob?.cancel()
        botTurnJob?.cancel()
        bannerJob?.cancel()
        powerUpBannerJob?.cancel()
        pendingTurnEndNextState = null
        turnStateMachine.onEvent(TurnTransitionEvent.ResetToIdle)
        _uiState.update {
            it.copy(
                isDiceRolling = false,
                isAnimatingMove = false,
                animatingToken = null,
                flyingCapturedTokens = emptyList(),
                hopScale = 1f,
                turnTransitionOverlay = null
            )
        }
        persistCurrentState(_uiState.value.gameState)
    }

    fun onBombSquareSelected(trackIndex: Int) {
        val current = _uiState.value
        val state = current.gameState
        if (!currentRuleSet.magicItemsEnabled ||
            current.isPaused ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            state.phase != TurnPhase.AWAITING_BOMB_PLACEMENT ||
            state.activePlayer.setup.isBot
        ) {
            return
        }
        val pending = state.powerUpState.pendingBombPlacement ?: return
        if (trackIndex !in pending.validTrackIndices) return

        turnActionJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("onBombSquareSelected")) {
            commitPendingBombPlacement(trackIndex)
        }
    }

    private suspend fun commitPendingBombPlacement(trackIndex: Int) {
        val prevState = _uiState.value.gameState
        val ownerName = prevState.activePlayer.nickname
        val updated = engine.placePendingBomb(prevState, trackIndex)
        soundManager.playPowerUpActivate(PowerUpType.BOMB_TRAP)
        hapticsManager.vibratePowerUpActivate(PowerUpType.BOMB_TRAP)
        showTopToast(
            text = "$ownerName hid a Bomb Trap!",
            tone = TopToastTone.MAGIC_BOMB
        )
        handlePostBombState(prevState, updated)
    }

    private suspend fun handlePostBombState(prevState: GameState, updated: GameState) {
        if (updated.phase == TurnPhase.AWAITING_MOVE && updated.activePlayerIndex == prevState.activePlayerIndex) {
            val timerSnap = commitStateAndSyncTimer(updated)
            _uiState.update {
                it.copy(
                    gameState = updated,
                    powerUpTargeting = null,
                    remainingSeconds = timerSnap?.remainingSeconds ?: it.remainingSeconds,
                    timerProgress = timerSnap?.progress ?: it.timerProgress
                )
            }
            persistCurrentState(updated)
            continueRemainingMovesIfAutoOrBot()
        } else {
            if (!updated.isMatchFinished && updated.activePlayerIndex != prevState.activePlayerIndex) {
                revealTurnCompleteAndCommit(
                    prevState = prevState,
                    nextState = updated,
                    reasonText = "Bomb placed · Turn complete"
                )
            } else {
                applyTurnTransitionSideEffects(nextState = updated)
            }
            scheduleBotTurnIfNeeded()
        }
    }

    fun onHumanDiceRollStarted() {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.phase != TurnPhase.AWAITING_ROLL ||
            current.gameState.activePlayer.setup.isBot
        ) {
            return
        }
        soundManager.playDiceRoll()
        hapticsManager.vibrateDiceRoll()
        _uiState.update {
            it.copy(
                isDiceRolling = true,
                powerUpTargeting = null
            )
        }
    }

    fun onHumanDiceRollCompleted(rolledValue: Int) {
        val current = _uiState.value
        if (current.gameState.isMatchFinished ||
            current.gameState.phase != TurnPhase.AWAITING_ROLL ||
            current.gameState.activePlayer.setup.isBot
        ) {
            _uiState.update { it.copy(isDiceRolling = false) }
            return
        }
        val cleanFace = if (current.gameState.activePlayer.goldenDiceCharges > 0) {
            6
        } else {
            rolledValue.coerceIn(1, 6)
        }

        _uiState.update {
            it.copy(
                isDiceRolling = false,
                displayedDiceValue = cleanFace,
                displayedSecondDiceValue = null
            )
        }

        turnActionJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("onHumanDiceRollCompleted")) {
            commitRollOutcome(
                rolledValues = listOf(cleanFace),
                isBot = false,
                autoPlayedOnTimeout = false
            )
        }
    }

    fun onHumanDoubleDiceRollCompleted(dieA: Int, dieB: Int) {
        val current = _uiState.value
        if (current.gameState.isMatchFinished ||
            current.gameState.phase != TurnPhase.AWAITING_ROLL ||
            current.gameState.activePlayer.setup.isBot
        ) {
            _uiState.update { it.copy(isDiceRolling = false) }
            return
        }
        val cleanA = if (current.gameState.activePlayer.goldenDiceCharges > 0) {
            6
        } else {
            dieA.coerceIn(1, 6)
        }
        val cleanB = dieB.coerceIn(1, 6)

        _uiState.update {
            it.copy(
                isDiceRolling = false,
                displayedDiceValue = cleanA,
                displayedSecondDiceValue = cleanB
            )
        }

        turnActionJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("onHumanDoubleDiceRollCompleted")) {
            commitRollOutcome(
                rolledValues = listOf(cleanA, cleanB),
                isBot = false,
                autoPlayedOnTimeout = false
            )
        }
    }

    fun onApplyDoubleDice(dieValue: Int) {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot ||
            current.gameState.phase != TurnPhase.AWAITING_MOVE
        ) {
            return
        }
        val updated = engine.applyDoubleDiceToDie(current.gameState, dieValue)
        if (updated !== current.gameState) {
            soundManager.playPowerUpActivate(PowerUpType.DOUBLE_DICE)
            hapticsManager.vibratePowerUpActivate(PowerUpType.DOUBLE_DICE)
            val doubled = (dieValue * 2).coerceAtMost(12)
            showTopToast(
                text = "Double Dice! $dieValue → $doubled",
                tone = TopToastTone.MAGIC_DOUBLE
            )
            _uiState.update {
                it.copy(
                    gameState = updated,
                    displayedDiceValue = updated.lastDiceValue ?: it.displayedDiceValue,
                    displayedSecondDiceValue = updated.lastSecondDiceValue
                )
            }
            persistCurrentState(updated)
        }
    }

    fun onApplyDoubleDiceSlot(dieSlotId: Int) {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot ||
            current.gameState.phase != TurnPhase.AWAITING_MOVE
        ) {
            return
        }
        val originalValue = current.gameState.unspentDiceSlots().firstOrNull { it.id == dieSlotId }?.value ?: return
        val updated = engine.applyDoubleDiceToSlot(current.gameState, dieSlotId)
        if (updated !== current.gameState) {
            soundManager.playPowerUpActivate(PowerUpType.DOUBLE_DICE)
            hapticsManager.vibratePowerUpActivate(PowerUpType.DOUBLE_DICE)
            val doubled = (originalValue * 2).coerceAtMost(12)
            showTopToast(
                text = "Double Dice! $originalValue → $doubled",
                tone = TopToastTone.MAGIC_DOUBLE
            )
            _uiState.update {
                it.copy(
                    gameState = updated,
                    displayedDiceValue = updated.lastDiceValue ?: it.displayedDiceValue,
                    displayedSecondDiceValue = updated.lastSecondDiceValue
                )
            }
            persistCurrentState(updated)
        }
    }

    fun onSelectDieValue(dieValue: Int) {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot ||
            current.gameState.phase != TurnPhase.AWAITING_MOVE
        ) {
            return
        }
        val updated = engine.selectDieValue(current.gameState, dieValue)
        if (updated !== current.gameState) {
            _uiState.update { it.copy(gameState = updated) }
            syncCrashSnapshot(updated)
        }
    }

    fun onSelectDieSlot(dieSlotId: Int) {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot ||
            current.gameState.phase != TurnPhase.AWAITING_MOVE
        ) {
            return
        }
        val updated = engine.selectDieSlot(current.gameState, dieSlotId)
        if (updated !== current.gameState) {
            _uiState.update { it.copy(gameState = updated) }
            syncCrashSnapshot(updated)
        }
    }

    fun onRollDiceTapped() {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.phase != TurnPhase.AWAITING_ROLL ||
            current.gameState.activePlayer.setup.isBot
        ) {
            return
        }

        _uiState.update { it.copy(powerUpTargeting = null) }
        turnActionJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("onRollDiceTapped")) {
            executeDiceRollAndTurnFlow(isBot = false, autoPlayedOnTimeout = false)
        }
    }

    fun onTokenTapped(tokenRef: TokenRef) {
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot
        ) {
            return
        }
        val guard = TurnManager.validateTokenTap(
            state = current.gameState,
            ruleSet = currentRuleSet,
            tokenRef = tokenRef,
            actingColor = current.gameState.activePlayer.color
        )
        if (!guard.isAllowed) return

        val move = current.gameState.resolveMoveForToken(tokenRef) ?: return
        onMoveSelected(move)
    }

    /**
     * Executes a specific chosen [LegalMove] immediately with double-tap protection.
     */
    fun onMoveSelected(move: LegalMove) {
        onMoveSequenceSelected(listOf(move))
    }

    /**
     * Executes 1 or more sequential legal moves (e.g. combined [6+6+5]) on the same token.
     * Matches each step by unique DieSlot id first (fallback to dieValueUsed) and synchronously
     * locks `isAnimatingMove` to guarantee no double moves on rapid tapping.
     */
    fun onMoveSequenceSelected(moves: List<LegalMove>) {
        val firstRequested = moves.firstOrNull() ?: return
        val current = _uiState.value
        if (current.isPaused ||
            current.isGuideOverlayVisible ||
            current.allTokensHomeCelebration != null ||
            current.turnTransitionOverlay != null ||
            current.isDiceRolling ||
            current.isAnimatingMove ||
            current.gameState.activePlayer.setup.isBot ||
            current.gameState.phase != TurnPhase.AWAITING_MOVE
        ) {
            return
        }

        val firstMove = matchLegalMove(current.gameState.legalMoves, firstRequested) ?: return

        // Synchronous double-tap lock before coroutine begins
        _uiState.update { it.copy(isAnimatingMove = true) }

        turnActionJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("onMoveSequenceSelected")) {
            try {
                val activeIdxAtStart = _uiState.value.gameState.activePlayerIndex
                animateAndCommitMove(
                    move = firstMove,
                    skipAutoContinue = moves.size > 1
                )
                if (moves.size > 1) {
                    for (stepIdx in 1 until moves.size) {
                        val snap = _uiState.value.gameState
                        if (snap.isMatchFinished ||
                            snap.phase != TurnPhase.AWAITING_MOVE ||
                            snap.activePlayerIndex != activeIdxAtStart
                        ) {
                            break
                        }
                        val target = moves.getOrNull(stepIdx) ?: break
                        val nextLegal = matchLegalMove(snap.legalMoves, target) ?: break
                        animateAndCommitMove(
                            move = nextLegal,
                            skipAutoContinue = stepIdx < moves.lastIndex
                        )
                    }
                }
                scheduleBotTurnIfNeeded()
            } finally {
                _uiState.update {
                    it.copy(
                        isAnimatingMove = false,
                        animatingToken = null,
                        flyingCapturedTokens = emptyList(),
                        hopScale = 1f
                    )
                }
            }
        }
    }

    private fun matchLegalMove(legalMoves: List<LegalMove>, requested: LegalMove): LegalMove? {
        if (requested.dieSlotId >= 0) {
            legalMoves.firstOrNull {
                it.color == requested.color &&
                    it.includesToken(requested.tokenId) &&
                    it.dieSlotId == requested.dieSlotId
            }?.let { return it }
        }
        return legalMoves.firstOrNull {
            it.color == requested.color &&
                it.includesToken(requested.tokenId) &&
                it.dieValueUsed == requested.dieValueUsed
        }
    }

    fun endMatchEarly() {
        val current = _uiState.value
        if (!current.gameState.hasWinner || current.gameState.isMatchFinished) return
        timerJob?.cancel()
        timedClockJob?.cancel()
        turnActionJob?.cancel()
        botTurnJob?.cancel()
        val finalState = engine.endMatchEarly(current.gameState)
        soundManager.playWin()
        hapticsManager.vibrateWin()
        _uiState.update {
            it.copy(
                gameState = finalState,
                isPaused = false,
                isAnimatingMove = false,
                isDiceRolling = false,
                animatingToken = null,
                powerUpTargeting = null,
                turnTransitionOverlay = null
            )
        }
        pendingTurnEndNextState = null
        clearSavedState()
    }

    private fun scheduleBotTurnIfNeeded() {
        val s = _uiState.value.gameState
        if (s.isMatchFinished || !s.activePlayer.setup.isBot) {
            return
        }

        botTurnJob?.cancel()
        botTurnJob = viewModelScope.launch(exceptionHandler("scheduleBotTurnIfNeeded")) {
            while (_uiState.value.activeChaosBanner != null ||
                _uiState.value.eliminatedBannerColor != null ||
                _uiState.value.isGuideOverlayVisible ||
                _uiState.value.allTokensHomeCelebration != null ||
                _uiState.value.turnTransitionOverlay != null
            ) {
                delay(120L)
            }
            delayWhileUnpaused(1050L)

            val current = _uiState.value
            val gs = current.gameState
            if (gs.isMatchFinished || !gs.activePlayer.setup.isBot) {
                return@launch
            }

            when (gs.phase) {
                TurnPhase.AWAITING_ROLL -> {
                    executeDiceRollAndTurnFlow(isBot = true, autoPlayedOnTimeout = false)
                }

                TurnPhase.AWAITING_BOMB_PLACEMENT -> {
                    val pending = gs.powerUpState.pendingBombPlacement
                    if (pending != null && pending.validTrackIndices.isNotEmpty()) {
                        val chosenSquare = botDecisionEngine.choosePendingBombSquare(
                            state = gs,
                            ruleSet = currentRuleSet,
                            validTrackIndices = pending.validTrackIndices,
                            difficulty = gs.activePlayer.setup.botDifficulty
                        )
                        commitPendingBombPlacement(chosenSquare)
                    } else {
                        val next = engine.advanceTurnAfterSkip(gs)
                        applyTurnTransitionSideEffects(next)
                        scheduleBotTurnIfNeeded()
                    }
                }

                TurnPhase.AWAITING_MOVE -> {
                    var workingState = gs
                    if (workingState.activePlayer.doubleDiceActive && botDecisionEngine is LudoBotBrain) {
                        val doubleTarget = botDecisionEngine.chooseDoubleDiceTarget(
                            state = workingState,
                            engine = engine,
                            difficulty = workingState.activePlayer.setup.botDifficulty
                        )
                        if (doubleTarget != null) {
                            workingState = applyBotDoubleDice(workingState, doubleTarget)
                        }
                    }
                    if (workingState.legalMoves.isNotEmpty()) {
                        val chosenMove = botDecisionEngine.chooseMove(
                            state = workingState,
                            ruleSet = currentRuleSet,
                            legalMoves = workingState.legalMoves,
                            difficulty = workingState.activePlayer.setup.botDifficulty
                        )
                        animateAndCommitMove(chosenMove)
                        scheduleBotTurnIfNeeded()
                    } else {
                        val next = engine.advanceTurnAfterSkip(workingState)
                        applyTurnTransitionSideEffects(next)
                        scheduleBotTurnIfNeeded()
                    }
                }

                else -> Unit
            }
        }
    }

    private suspend fun applyBotDoubleDice(state: GameState, targetDie: Int): GameState {
        val doubledState = engine.applyDoubleDiceToDie(state, targetDie)
        if (doubledState !== state) {
            soundManager.playPowerUpActivate(PowerUpType.DOUBLE_DICE)
            hapticsManager.vibratePowerUpActivate(PowerUpType.DOUBLE_DICE)
            val doubledVal = (targetDie * 2).coerceAtMost(12)
            showTopToast(
                text = "${state.activePlayer.nickname} doubled $targetDie → $doubledVal!",
                tone = TopToastTone.MAGIC_DOUBLE
            )
            _uiState.update {
                it.copy(
                    gameState = doubledState,
                    displayedDiceValue = doubledState.lastDiceValue ?: it.displayedDiceValue,
                    displayedSecondDiceValue = doubledState.lastSecondDiceValue
                )
            }
            persistCurrentState(doubledState)
            delayWhileUnpaused(420L)
        }
        return doubledState
    }

    private suspend fun executeDiceRollAndTurnFlow(
        isBot: Boolean,
        autoPlayedOnTimeout: Boolean
    ) {
        val currentState = _uiState.value.gameState
        if (currentState.isMatchFinished || currentState.phase != TurnPhase.AWAITING_ROLL) return

        val isTwoDiceRoll = currentState.nextRollType == NextRollType.TWO_DICE && currentRuleSet.diceCount >= 2
        val hasGoldenDice = currentState.activePlayer.goldenDiceCharges > 0
        val rolledA: Int
        val rolledB: Int?
        if (isTwoDiceRoll) {
            val forcedPair = DebugRollOverride.consumePairOrNull { DiceCube3DEngine.rollRandomFace(diceRandom) }
            rolledA = if (hasGoldenDice) 6 else (forcedPair?.first ?: DiceCube3DEngine.rollRandomFace(diceRandom))
            rolledB = forcedPair?.second ?: DiceCube3DEngine.rollRandomFace(diceRandom)
        } else {
            val forcedSingle = DebugRollOverride.consumeSingleOrNull()
            rolledA = if (hasGoldenDice) 6 else (forcedSingle ?: DiceCube3DEngine.rollRandomFace(diceRandom))
            rolledB = null
        }

        soundManager.playDiceRoll()
        hapticsManager.vibrateDiceRoll()
        turnStateMachine.onEvent(
            TurnTransitionEvent.RollAnimationStarted(currentState, System.currentTimeMillis()),
            engine
        )

        try {
            _uiState.update {
                it.copy(
                    isDiceRolling = true,
                    powerUpTargeting = null,
                    displayedDiceValue = rolledA,
                    displayedSecondDiceValue = rolledB,
                    diceRollTrigger = it.diceRollTrigger + 1
                )
            }

            delay(DiceCube3DEngine.scaledRollDurationMs(animationSpeedMultiplier).toLong() + 30L)
        } finally {
            _uiState.update {
                it.copy(
                    isDiceRolling = false,
                    displayedDiceValue = rolledA,
                    displayedSecondDiceValue = rolledB
                )
            }
        }

        val values = if (isTwoDiceRoll && rolledB != null) listOf(rolledA, rolledB) else listOf(rolledA)
        commitRollOutcome(
            rolledValues = values,
            isBot = isBot,
            autoPlayedOnTimeout = autoPlayedOnTimeout
        )
    }

    private suspend fun commitRollOutcome(
        rolledValues: List<Int>,
        isBot: Boolean,
        autoPlayedOnTimeout: Boolean
    ) {
        val outcome = engine.applyRoll(_uiState.value.gameState, rolledValues)
        handleRollOutcome(outcome, isBot, autoPlayedOnTimeout)
    }

    private fun nextPlayerForSkip(state: GameState): Pair<String, PlayerColor> {
        val nextIdx = TurnManager.nextEligiblePlayerIndex(
            players = state.players,
            currentIndex = state.activePlayerIndex,
            finishOrder = state.finishOrder,
            ruleSet = currentRuleSet
        )
        val nextPlayer = state.players.getOrNull(nextIdx)
        return (nextPlayer?.nickname ?: "Next player") to (nextPlayer?.color ?: state.activePlayer.color)
    }

    private suspend fun handleRollOutcome(
        outcome: RollOutcome,
        isBot: Boolean,
        autoPlayedOnTimeout: Boolean
    ) {
        _uiState.update {
            it.copy(
                gameState = outcome.state,
                displayedDiceValue = outcome.state.lastDiceValue ?: it.displayedDiceValue,
                displayedSecondDiceValue = if (outcome.state.nextRollType == NextRollType.BONUS_SINGLE) {
                    null
                } else {
                    outcome.state.lastSecondDiceValue
                }
            )
        }
        persistCurrentState(outcome.state)

        when (outcome) {
            is RollOutcome.RollAgainStacked -> {
                commitStateAndApplyTimerToUi(outcome.state)
                val rolledText = outcome.state.rolledDice.joinToString(" & ")
                showTopToast(
                    text = if (isBot || autoPlayedOnTimeout) {
                        "${outcome.state.activePlayer.nickname} rolled $rolledText — Bonus die!"
                    } else {
                        "Bonus roll! Tap the die"
                    },
                    tone = TopToastTone.NEUTRAL,
                    durationMs = 1500L
                )
                if (isBot || autoPlayedOnTimeout) {
                    delayWhileUnpaused(1250L)
                    executeDiceRollAndTurnFlow(isBot = isBot, autoPlayedOnTimeout = autoPlayedOnTimeout)
                }
            }

            is RollOutcome.TripleSixCancelled -> {
                val (nextName, nextColor) = nextPlayerForSkip(outcome.state)
                val msg = "3 sixes – turn lost! Next: $nextName"
                val revealState = outcome.state.copy(lastEventMessage = msg)
                turnStateMachine.onEvent(
                    TurnTransitionEvent.RevealTurnEndStarted(
                        state = revealState,
                        reason = TurnEndRevealReason.TRIPLE_SIX,
                        nowMs = System.currentTimeMillis()
                    ),
                    engine
                )
                val transitionMs = scaleAnimMs(TURN_TRANSITION_DELAY_MS, minMs = 600L)
                turnTransitionCounter += 1
                val banner = TurnTransitionBannerState(
                    currentPlayerName = outcome.state.activePlayer.nickname,
                    currentPlayerColor = outcome.state.activePlayer.color,
                    diceValues = listOf(6, 6, 6),
                    reasonText = "3 sixes – turn lost!",
                    nextPlayerName = nextName,
                    nextPlayerColor = nextColor,
                    isTripleSix = true,
                    durationMs = transitionMs,
                    triggerKey = turnTransitionCounter
                )
                _uiState.update {
                    it.copy(
                        gameState = revealState,
                        isDiceRolling = false,
                        isAnimatingMove = false,
                        turnTransitionOverlay = banner
                    )
                }
                try {
                    delayWhileUnpaused(transitionMs)
                } catch (e: CancellationException) {
                    _uiState.update { it.copy(turnTransitionOverlay = null) }
                    throw e
                }
                val next = engine.advanceTurnAfterSkip(_uiState.value.gameState)
                applyTurnTransitionSideEffects(next, fromRevealFinish = true)
                scheduleBotTurnIfNeeded()
            }

            is RollOutcome.NoLegalMoves -> {
                val (nextName, nextColor) = nextPlayerForSkip(outcome.state)
                val diceValues = outcome.state.rolledDice.ifEmpty {
                    listOfNotNull(outcome.state.lastDiceValue, outcome.state.lastSecondDiceValue)
                }
                val reasonText = if (outcome.state.lastEventMessage.contains("No 6!", ignoreCase = true)) {
                    "No 6!"
                } else {
                    "No legal moves!"
                }
                val baseMsg = outcome.state.lastEventMessage.ifBlank {
                    val activeName = outcome.state.activePlayer.nickname
                    val diceStr = diceValues.joinToString(" & ")
                    "$activeName rolled $diceStr — $reasonText"
                }
                val msg = "$baseMsg Next: $nextName"
                val revealState = outcome.state.copy(lastEventMessage = msg)
                turnStateMachine.onEvent(
                    TurnTransitionEvent.RevealTurnEndStarted(
                        state = revealState,
                        reason = TurnEndRevealReason.NO_LEGAL_MOVES,
                        nowMs = System.currentTimeMillis()
                    ),
                    engine
                )
                val transitionMs = scaleAnimMs(TURN_TRANSITION_DELAY_MS, minMs = 600L)
                turnTransitionCounter += 1
                val banner = TurnTransitionBannerState(
                    currentPlayerName = outcome.state.activePlayer.nickname,
                    currentPlayerColor = outcome.state.activePlayer.color,
                    diceValues = diceValues,
                    reasonText = reasonText,
                    nextPlayerName = nextName,
                    nextPlayerColor = nextColor,
                    isTripleSix = false,
                    durationMs = transitionMs,
                    triggerKey = turnTransitionCounter
                )
                _uiState.update {
                    it.copy(
                        gameState = revealState,
                        isDiceRolling = false,
                        isAnimatingMove = false,
                        turnTransitionOverlay = banner
                    )
                }
                try {
                    delayWhileUnpaused(transitionMs)
                } catch (e: CancellationException) {
                    _uiState.update { it.copy(turnTransitionOverlay = null) }
                    throw e
                }
                val next = engine.advanceTurnAfterSkip(_uiState.value.gameState)
                applyTurnTransitionSideEffects(next, fromRevealFinish = true)
                scheduleBotTurnIfNeeded()
            }

            is RollOutcome.SingleLegalMove -> {
                commitStateAndApplyTimerToUi(outcome.state)
                // Give players time to clearly read the landed dice before auto-moving
                delayWhileUnpaused(if (isBot) 1300L else 1100L)
                var snap = _uiState.value.gameState
                if ((isBot || autoPlayedOnTimeout) && snap.activePlayer.doubleDiceActive && botDecisionEngine is LudoBotBrain) {
                    val diff = if (isBot) snap.activePlayer.setup.botDifficulty else BotDifficulty.HARD
                    botDecisionEngine.chooseDoubleDiceTarget(snap, engine, diff)?.let { targetDie ->
                        snap = applyBotDoubleDice(snap, targetDie)
                    }
                }
                if (!snap.isMatchFinished && snap.phase == TurnPhase.AWAITING_MOVE && snap.legalMoves.isNotEmpty()) {
                    if (!isBot && !autoPlayedOnTimeout && snap.activePlayer.doubleDiceActive) {
                        return
                    }
                    val toPlay = matchLegalMove(snap.legalMoves, outcome.move)
                        ?: snap.legalMoves.firstOrNull()
                        ?: return
                    animateAndCommitMove(toPlay, autoChainOnTimeout = autoPlayedOnTimeout)
                    scheduleBotTurnIfNeeded()
                }
            }

            is RollOutcome.MultipleLegalMoves -> {
                commitStateAndApplyTimerToUi(outcome.state)
                if (isBot || autoPlayedOnTimeout) {
                    delayWhileUnpaused(if (isBot) 1300L else 700L)
                    var snapshot = _uiState.value.gameState
                    val difficulty = if (isBot) snapshot.activePlayer.setup.botDifficulty else BotDifficulty.HARD
                    if (!snapshot.isMatchFinished &&
                        snapshot.phase == TurnPhase.AWAITING_MOVE &&
                        snapshot.activePlayer.doubleDiceActive &&
                        botDecisionEngine is LudoBotBrain
                    ) {
                        botDecisionEngine.chooseDoubleDiceTarget(snapshot, engine, difficulty)?.let { targetDie ->
                            snapshot = applyBotDoubleDice(snapshot, targetDie)
                        }
                    }
                    if (!snapshot.isMatchFinished &&
                        snapshot.phase == TurnPhase.AWAITING_MOVE &&
                        snapshot.legalMoves.isNotEmpty()
                    ) {
                        val chosenMove = botDecisionEngine.chooseMove(
                            state = snapshot,
                            ruleSet = currentRuleSet,
                            legalMoves = snapshot.legalMoves,
                            difficulty = difficulty
                        )
                        animateAndCommitMove(chosenMove, autoChainOnTimeout = autoPlayedOnTimeout)
                        scheduleBotTurnIfNeeded()
                    }
                } else {
                    // Auto-move when all tokens are in base and a 6 is rolled (skipped if Double Dice ready)
                    val autoMove = TokenMoveOptionResolver.findAutoMove(outcome.state)
                    if (autoMove != null) {
                        delayWhileUnpaused(1100L)
                        val snap = _uiState.value.gameState
                        val verified = TokenMoveOptionResolver.findAutoMove(snap)
                        if (verified != null && !_uiState.value.isAnimatingMove) {
                            animateAndCommitMove(verified)
                            scheduleBotTurnIfNeeded()
                        }
                    }
                }
            }
        }
    }

    private suspend fun delayWhileUnpaused(totalMs: Long) {
        var remaining = totalMs
        val slice = 80L
        while (remaining > 0L) {
            if (_uiState.value.isPaused ||
                _uiState.value.isGuideOverlayVisible ||
                _uiState.value.allTokensHomeCelebration != null
            ) {
                delay(slice)
            } else {
                val step = minOf(slice, remaining)
                delay(step)
                remaining -= step
            }
        }
    }

    private suspend fun animateAndCommitMove(
        move: LegalMove,
        autoChainOnTimeout: Boolean = false,
        skipAutoContinue: Boolean = false
    ) {
        val tokenRef = TokenRef(move.color, move.tokenId)
        var prevProgress = move.fromProgress
        var prevWrap51 = move.fromOuterWrap51
        turnStateMachine.onEvent(
            TurnTransitionEvent.MoveAnimationStarted(_uiState.value.gameState, System.currentTimeMillis()),
            engine
        )

        val prevState: GameState
        val outcome: MoveOutcome
        val resolvedMove: LegalMove
        try {
            // Square-by-square hop (~110 ms per step) with small arc and soft tick
            for (step in move.stepPath) {
                val (fromR, fromC) = LudoBoardGeometry.tokenBoardPosition(
                    move.color, move.tokenId, prevProgress, prevWrap51
                )
                val (toR, toC) = LudoBoardGeometry.tokenBoardPosition(
                    move.color, move.tokenId, step.progress, step.outerWrap51
                )

                soundManager.playTokenMove()

                val stepDurationMs = when {
                    move.leavesBase -> 145L
                    move.stepPath.size > 6 -> 86L
                    else -> 110L
                }
                runTimeBasedAnimation(stepDurationMs) { t ->
                    val arc = kotlin.math.sin(t * Math.PI).toFloat()
                    val interpR = fromR + (toR - fromR) * t - arc * 0.24f
                    val interpC = fromC + (toC - fromC) * t
                    _uiState.update {
                        it.copy(
                            isAnimatingMove = true,
                            animatingToken = tokenRef,
                            animatingRow = interpR,
                            animatingCol = interpC,
                            hopScale = 1f + arc * 0.28f
                        )
                    }
                }
                prevProgress = step.progress
                prevWrap51 = step.outerWrap51
            }

            // Smooth curved Arrow shortcut slide (Arrow mode)
            val arrowDest = move.arrowToTrackIndex
            if (arrowDest != null) {
                val (startR, startC) = LudoBoardGeometry.tokenBoardPosition(
                    move.color, move.tokenId, prevProgress, prevWrap51
                )
                val (destR, destC) = LudoBoardGeometry.outerTrackCenter(arrowDest)
                soundManager.playPowerUpActivate(PowerUpType.ROCKET)
                hapticsManager.vibratePowerUpActivate(PowerUpType.ROCKET)
                animateCurvedGlide(
                    tokenRef = tokenRef,
                    startR = startR,
                    startC = startC,
                    destR = destR,
                    destC = destC,
                    durationMs = 264L,
                    bowTowardCenter = true
                )
            }

            // Portal teleport animation (Chaos mode)
            val portalDest = move.teleportedToTrackIndex
            if (portalDest != null) {
                val (destR, destC) = LudoBoardGeometry.outerTrackCenter(portalDest)
                soundManager.playTokenHome()
                _uiState.update {
                    it.copy(
                        animatingRow = destR,
                        animatingCol = destC,
                        hopScale = 1.42f
                    )
                }
                delay(scaleAnimMs(170L, minMs = 60L))
            }

            // Commit move to pure deterministic engine so Rocket boost & final outcomes are known
            prevState = _uiState.value.gameState
            outcome = engine.applyMove(prevState, move)
            resolvedMove = outcome.move
        } catch (e: CancellationException) {
            _uiState.update {
                it.copy(
                    isAnimatingMove = false,
                    animatingToken = null,
                    flyingCapturedTokens = emptyList(),
                    hopScale = 1f
                )
            }
            throw e
        }

        // Smooth Rocket glide if Magic Rocket launched the token forward
        if (outcome.rocketBoostSteps > 0 && outcome.triggeredBomb == null) {
            val (startR, startC) = LudoBoardGeometry.tokenBoardPosition(
                move.color, move.tokenId, move.toProgress, move.toOuterWrap51
            )
            val (destR, destC) = LudoBoardGeometry.tokenBoardPosition(
                move.color, move.tokenId, resolvedMove.toProgress, resolvedMove.toOuterWrap51
            )
            soundManager.playPowerUpActivate(PowerUpType.ROCKET)
            hapticsManager.vibratePowerUpActivate(PowerUpType.ROCKET)
            animateCurvedGlide(
                tokenRef = tokenRef,
                startR = startR,
                startC = startC,
                destR = destR,
                destC = destC,
                durationMs = 273L,
                bowTowardCenter = false
            )
        }

        // Bomb trap detonation effect + top toast
        val hitBomb = outcome.triggeredBomb
        if (hitBomb != null) {
            val (bombR, bombC) = LudoBoardGeometry.outerTrackCenter(hitBomb.trackIndex)
            soundManager.playBombExplosion()
            hapticsManager.vibrateBombExplosion()
            _uiState.update {
                it.copy(
                    bombExplosionBurst = CaptureBurstState(
                        color = move.color,
                        row = bombR,
                        col = bombC,
                        triggerKey = (it.bombExplosionBurst?.triggerKey ?: 0) + 1
                    )
                )
            }
            val victimName = prevState.playerByColor(move.color)?.nickname ?: move.color.displayName
            val bomberName = prevState.playerByColor(hitBomb.ownerColor)?.nickname
                ?: hitBomb.ownerColor.displayName
            showTopToast(
                text = "Bomb! $victimName hit $bomberName's trap",
                tone = TopToastTone.MAGIC_BOMB
            )
            animateCapturedTokensReturnToBase(
                victims = listOf(TokenRef(move.color, move.tokenId)),
                originRow = bombR,
                originCol = bombC
            )
        }

        // Instant Magic item top toast & sound
        val pickedUp = outcome.collectedPowerUp
        if (pickedUp != null && hitBomb == null) {
            soundManager.playPowerUpPickup(pickedUp)
            hapticsManager.vibratePowerUpPickup(pickedUp)
            val pickerName = prevState.activePlayer.nickname
            val (toastText, toastTone) = when (pickedUp) {
                PowerUpType.ROCKET -> "$pickerName Rocket +${outcome.rocketBoostSteps}!" to TopToastTone.MAGIC_ROCKET
                PowerUpType.DOUBLE_DICE -> "$pickerName got Double Dice (2× one die)!" to TopToastTone.MAGIC_DOUBLE
                PowerUpType.GOLDEN_DICE -> "$pickerName got Golden Dice (guaranteed 6)!" to TopToastTone.MAGIC_GOLDEN
                PowerUpType.SHIELD -> "$pickerName shielded for 2 turns!" to TopToastTone.MAGIC_SHIELD
                PowerUpType.BOMB_TRAP -> if (outcome.awaitingBombPlacement) {
                    "Bomb Trap — tap a glowing square ahead!" to TopToastTone.MAGIC_BOMB
                } else {
                    "No open square ahead for Bomb Trap" to TopToastTone.NEUTRAL
                }
            }
            showTopToast(text = toastText, tone = toastTone)
        }

        // Capture impact flash + sound + captured token(s) flying back to base
        val firstCaptured = resolvedMove.capturedTokens.firstOrNull()
        if (firstCaptured != null) {
            val (hitR, hitC) = LudoBoardGeometry.tokenBoardPosition(
                move.color, move.tokenId, resolvedMove.toProgress, resolvedMove.toOuterWrap51
            )
            soundManager.playCapture()
            hapticsManager.vibrateCapture()
            _uiState.update {
                it.copy(
                    captureBurst = CaptureBurstState(
                        color = firstCaptured.color,
                        row = hitR,
                        col = hitC,
                        triggerKey = (it.captureBurst?.triggerKey ?: 0) + 1,
                        capturerColor = move.color
                    )
                )
            }
            animateCapturedTokensReturnToBase(
                victims = resolvedMove.capturedTokens,
                originRow = hitR,
                originCol = hitC
            )
        }

        if (outcome.unlockedMasterHome) {
            showTopToast(
                text = "${prevState.activePlayer.nickname} unlocked Home!",
                tone = TopToastTone.MASTER_UNLOCK
            )
        }

        if (resolvedMove.reachesHome) {
            soundManager.playTokenHome()
            _uiState.update {
                it.copy(
                    homeConfettiTrigger = it.homeConfettiTrigger + 1,
                    homeConfettiColor = move.color
                )
            }
        }

        val celebration = CelebrationSequenceHelper.detectAllFourTokensHome(
            prevState = prevState,
            nextState = outcome.state,
            nextTriggerKey = celebrationCounter + 1
        )?.also { celebrationCounter += 1 }

        if (outcome.state.isMatchFinished) {
            timerJob?.cancel()
            timedClockJob?.cancel()
            turnStateMachine.onEvent(
                TurnTransitionEvent.StateCommitted(outcome.state, System.currentTimeMillis()),
                engine
            )
            soundManager.playWin()
            hapticsManager.vibrateWin()
            pendingTurnEndNextState = null
            _uiState.update {
                it.copy(
                    gameState = outcome.state,
                    isAnimatingMove = false,
                    animatingToken = null,
                    flyingCapturedTokens = emptyList(),
                    hopScale = 1f,
                    powerUpTargeting = null,
                    turnTransitionOverlay = null,
                    allTokensHomeCelebration = celebration ?: it.allTokensHomeCelebration
                )
            }
            clearSavedState()
        } else if (outcome.awaitingBombPlacement) {
            val pending = outcome.state.powerUpState.pendingBombPlacement
            val isBotPlayer = outcome.state.activePlayer.setup.isBot
            val timerSnap = commitStateAndSyncTimer(outcome.state)
            _uiState.update {
                it.copy(
                    gameState = outcome.state,
                    isAnimatingMove = false,
                    animatingToken = null,
                    flyingCapturedTokens = emptyList(),
                    hopScale = 1f,
                    remainingSeconds = timerSnap?.remainingSeconds ?: it.remainingSeconds,
                    timerProgress = timerSnap?.progress ?: it.timerProgress,
                    powerUpTargeting = if (!isBotPlayer && pending != null) {
                        PowerUpTargetingState.BombPlacement(pending.validTrackIndices.toSet())
                    } else null,
                    allTokensHomeCelebration = celebration ?: it.allTokensHomeCelebration
                )
            }
            persistCurrentState(outcome.state)
            if ((isBotPlayer || autoChainOnTimeout) && pending != null && pending.validTrackIndices.isNotEmpty()) {
                delayWhileUnpaused(650L)
                val diff = if (isBotPlayer) outcome.state.activePlayer.setup.botDifficulty else BotDifficulty.HARD
                val bestSq = botDecisionEngine.choosePendingBombSquare(
                    state = outcome.state,
                    ruleSet = currentRuleSet,
                    validTrackIndices = pending.validTrackIndices,
                    difficulty = diff
                )
                commitPendingBombPlacement(bestSq)
            }
        } else if (outcome.hasRemainingDiceMoves) {
            if (celebration != null) {
                soundManager.playWin()
                hapticsManager.vibrateWin()
            }
            val timerSnap = commitStateAndSyncTimer(outcome.state)
            _uiState.update {
                it.copy(
                    gameState = outcome.state,
                    isAnimatingMove = false,
                    animatingToken = null,
                    flyingCapturedTokens = emptyList(),
                    hopScale = 1f,
                    remainingSeconds = timerSnap?.remainingSeconds ?: it.remainingSeconds,
                    timerProgress = timerSnap?.progress ?: it.timerProgress,
                    powerUpTargeting = null,
                    allTokensHomeCelebration = celebration ?: it.allTokensHomeCelebration
                )
            }
            persistCurrentState(outcome.state)
            if (!skipAutoContinue) {
                continueRemainingMovesIfAutoOrBot(autoChainOnTimeout = autoChainOnTimeout)
            }
        } else {
            if (celebration != null) {
                soundManager.playWin()
                hapticsManager.vibrateWin()
            }
            if (outcome.state.activePlayerIndex != prevState.activePlayerIndex) {
                revealTurnCompleteAndCommit(
                    prevState = prevState,
                    nextState = outcome.state,
                    reasonText = "Turn complete",
                    chaosEvent = outcome.triggeredChaosEvent,
                    eliminatedColor = outcome.eliminatedPlayer,
                    celebration = celebration
                )
            } else {
                applyTurnTransitionSideEffects(
                    nextState = outcome.state,
                    chaosEvent = outcome.triggeredChaosEvent,
                    eliminatedColor = outcome.eliminatedPlayer,
                    celebration = celebration
                )
            }
        }
    }

    private suspend fun revealTurnCompleteAndCommit(
        prevState: GameState,
        nextState: GameState,
        reasonText: String,
        chaosEvent: ChaosEventType? = null,
        eliminatedColor: PlayerColor? = null,
        celebration: AllTokensHomeCelebrationState? = null
    ) {
        val diceValues = prevState.rolledDice.ifEmpty {
            listOfNotNull(prevState.lastDiceValue, prevState.lastSecondDiceValue)
        }
        val revealDisplayState = nextState.copy(
            activePlayerIndex = prevState.activePlayerIndex,
            phase = TurnPhase.NO_LEGAL_MOVES,
            rolledDice = diceValues,
            lastDiceValue = prevState.lastDiceValue ?: diceValues.firstOrNull(),
            lastSecondDiceValue = prevState.lastSecondDiceValue ?: diceValues.getOrNull(1),
            legalMoves = emptyList(),
            lastEventMessage = "$reasonText · Next: ${nextState.activePlayer.nickname}"
        )
        pendingTurnEndNextState = nextState
        turnStateMachine.onEvent(
            TurnTransitionEvent.RevealTurnEndStarted(
                state = revealDisplayState,
                reason = TurnEndRevealReason.TURN_COMPLETE,
                nowMs = System.currentTimeMillis()
            ),
            engine
        )
        val transitionMs = scaleAnimMs(TURN_TRANSITION_DELAY_MS, minMs = 600L)
        turnTransitionCounter += 1
        val banner = TurnTransitionBannerState(
            currentPlayerName = prevState.activePlayer.nickname,
            currentPlayerColor = prevState.activePlayer.color,
            diceValues = diceValues,
            reasonText = reasonText,
            nextPlayerName = nextState.activePlayer.nickname,
            nextPlayerColor = nextState.activePlayer.color,
            isTripleSix = false,
            durationMs = transitionMs,
            triggerKey = turnTransitionCounter
        )
        _uiState.update {
            it.copy(
                gameState = revealDisplayState,
                isDiceRolling = false,
                isAnimatingMove = false,
                animatingToken = null,
                flyingCapturedTokens = emptyList(),
                hopScale = 1f,
                powerUpTargeting = null,
                turnTransitionOverlay = banner,
                allTokensHomeCelebration = celebration ?: it.allTokensHomeCelebration
            )
        }
        try {
            delayWhileUnpaused(transitionMs)
        } catch (e: CancellationException) {
            pendingTurnEndNextState = null
            _uiState.update { it.copy(turnTransitionOverlay = null) }
            throw e
        }
        pendingTurnEndNextState = null
        applyTurnTransitionSideEffects(
            nextState = nextState,
            chaosEvent = chaosEvent,
            eliminatedColor = eliminatedColor,
            celebration = celebration,
            fromRevealFinish = true
        )
    }

    private suspend fun animateCurvedGlide(
        tokenRef: TokenRef,
        startR: Float,
        startC: Float,
        destR: Float,
        destC: Float,
        durationMs: Long,
        bowTowardCenter: Boolean
    ) {
        val midR = (startR + destR) * 0.5f
        val midC = (startC + destC) * 0.5f
        val ctrlR = if (bowTowardCenter) midR + (7.5f - midR) * 0.24f else midR - 0.55f
        val ctrlC = if (bowTowardCenter) midC + (7.5f - midC) * 0.24f else midC
        runTimeBasedAnimation(durationMs) { rawT ->
            val t = 1f - (1f - rawT) * (1f - rawT) // smooth ease-out
            val inv = 1f - t
            val r = inv * inv * startR + 2f * inv * t * ctrlR + t * t * destR
            val c = inv * inv * startC + 2f * inv * t * ctrlC + t * t * destC
            val arc = kotlin.math.sin(rawT * Math.PI).toFloat()
            _uiState.update {
                it.copy(
                    isAnimatingMove = true,
                    animatingToken = tokenRef,
                    animatingRow = r,
                    animatingCol = c,
                    hopScale = 1.06f + arc * 0.38f
                )
            }
        }
    }

    private suspend fun animateCapturedTokensReturnToBase(
        victims: List<TokenRef>,
        originRow: Float,
        originCol: Float
    ) {
        if (victims.isEmpty()) return
        val targets = victims.map { v ->
            val (br, bc) = LudoBoardGeometry.baseTokenCenter(v.color, v.tokenId)
            Triple(v, br, bc)
        }
        runTimeBasedAnimation(264L) { rawT ->
            val t = 1f - (1f - rawT) * (1f - rawT)
            val lift = kotlin.math.sin(rawT * Math.PI).toFloat()
            val flying = targets.map { (v, destR, destC) ->
                FlyingCapturedToken(
                    color = v.color,
                    tokenId = v.tokenId,
                    row = originRow + (destR - originRow) * t - lift * 0.9f,
                    col = originCol + (destC - originCol) * t,
                    scale = 1f + lift * 0.25f
                )
            }
            _uiState.update { it.copy(flyingCapturedTokens = flying) }
        }
        _uiState.update { it.copy(flyingCapturedTokens = emptyList()) }
    }

    private suspend fun continueRemainingMovesIfAutoOrBot(autoChainOnTimeout: Boolean = false) {
        val current = _uiState.value.gameState
        if (current.isMatchFinished || current.phase != TurnPhase.AWAITING_MOVE) return
        val isBotTurn = current.activePlayer.setup.isBot
        if (isBotTurn || autoChainOnTimeout) {
            delayWhileUnpaused(if (isBotTurn) 950L else 500L)
            val snapshot = _uiState.value.gameState
            if (!snapshot.isMatchFinished &&
                snapshot.phase == TurnPhase.AWAITING_MOVE &&
                snapshot.legalMoves.isNotEmpty()
            ) {
                val diff = if (isBotTurn) snapshot.activePlayer.setup.botDifficulty else BotDifficulty.HARD
                val nextMove = if (snapshot.legalMoves.size == 1) {
                    snapshot.legalMoves.firstOrNull() ?: return
                } else {
                    botDecisionEngine.chooseMove(
                        state = snapshot,
                        ruleSet = currentRuleSet,
                        legalMoves = snapshot.legalMoves,
                        difficulty = diff
                    )
                }
                animateAndCommitMove(nextMove, autoChainOnTimeout = autoChainOnTimeout)
            }
        } else {
            val autoMove = TokenMoveOptionResolver.findAutoMove(current)
            if (autoMove != null) {
                delayWhileUnpaused(850L)
                val snapshot = _uiState.value.gameState
                val verified = TokenMoveOptionResolver.findAutoMove(snapshot)
                if (verified != null && !_uiState.value.isAnimatingMove) {
                    animateAndCommitMove(verified)
                }
            }
        }
    }

    fun showTopToast(
        text: String,
        tone: TopToastTone = TopToastTone.NEUTRAL,
        durationMs: Long = 1500L
    ) {
        topToastCounter += 1
        val key = topToastCounter
        topToastJob?.cancel()
        topToastJob = viewModelScope.launch(exceptionHandler("showTopToast")) {
            _uiState.update {
                it.copy(
                    topToast = TopToastMessage(
                        text = text,
                        tone = tone,
                        triggerKey = key
                    )
                )
            }
            delay(durationMs)
            _uiState.update { current ->
                if (current.topToast?.triggerKey == key) {
                    current.copy(topToast = null)
                } else current
            }
        }
    }

    private fun showPowerUpBanner(
        type: PowerUpType?,
        isExplosion: Boolean = false,
        eyebrow: String,
        title: String,
        detail: String,
        durationMs: Long
    ) {
        powerUpBannerCounter += 1
        val key = powerUpBannerCounter
        powerUpBannerJob?.cancel()
        powerUpBannerJob = viewModelScope.launch(exceptionHandler("showPowerUpBanner")) {
            _uiState.update {
                it.copy(
                    activePowerUpBanner = PowerUpBannerState(
                        type = type,
                        isExplosion = isExplosion,
                        eyebrow = eyebrow,
                        title = title,
                        detail = detail,
                        triggerKey = key
                    )
                )
            }
            delay(durationMs)
            _uiState.update { current ->
                if (current.activePowerUpBanner?.triggerKey == key) {
                    current.copy(activePowerUpBanner = null)
                } else current
            }
        }
    }

    private fun commitStateAndSyncTimer(
        state: GameState,
        fromRevealFinish: Boolean = false
    ): com.example.engine.TurnTimerSnapshot? {
        val nowMs = System.currentTimeMillis()
        val event = if (fromRevealFinish) {
            TurnTransitionEvent.RevealTurnEndFinished(state, nowMs)
        } else {
            TurnTransitionEvent.StateCommitted(state, nowMs)
        }
        val transition = turnStateMachine.onEvent(event, engine)
        return if (transition.shouldResetTimer) {
            turnTimer.resetForTurn(
                turnKey = transition.turnId,
                totalSeconds = state.turnTimerSeconds
            )
        } else {
            null
        }
    }

    private fun commitStateAndApplyTimerToUi(state: GameState) {
        val snap = commitStateAndSyncTimer(state) ?: return
        _uiState.update {
            it.copy(
                remainingSeconds = snap.remainingSeconds,
                timerProgress = snap.progress
            )
        }
    }

    private fun applyTurnTransitionSideEffects(
        nextState: GameState,
        chaosEvent: ChaosEventType? = null,
        eliminatedColor: PlayerColor? = null,
        celebration: AllTokensHomeCelebrationState? = null,
        fromRevealFinish: Boolean = false
    ) {
        val safeNext = engine.validateAndRepairState(nextState)
        val prevAnnouncementId = _uiState.value.gameState.chaosState.announcementId
        val newAnnouncementId = safeNext.chaosState.announcementId
        val resolvedChaos = chaosEvent
            ?: if (newAnnouncementId > prevAnnouncementId) safeNext.chaosState.activeAnnouncement else null

        val prevElimCount = _uiState.value.gameState.eliminatedOrder.size
        val resolvedElim = eliminatedColor
            ?: if (safeNext.eliminatedOrder.size > prevElimCount) safeNext.eliminatedOrder.lastOrNull() else null

        val timerSnap = commitStateAndSyncTimer(safeNext, fromRevealFinish = fromRevealFinish)
        pendingTurnEndNextState = null
        _uiState.update {
            it.copy(
                gameState = safeNext,
                isDiceRolling = false,
                isAnimatingMove = false,
                animatingToken = null,
                flyingCapturedTokens = emptyList(),
                hopScale = 1f,
                remainingSeconds = timerSnap?.remainingSeconds ?: it.remainingSeconds,
                timerProgress = timerSnap?.progress ?: it.timerProgress,
                displayedSecondDiceValue = if (safeNext.nextRollType == NextRollType.BONUS_SINGLE) {
                    null
                } else {
                    safeNext.lastSecondDiceValue ?: if (currentRuleSet.diceCount >= 2) 6 else null
                },
                powerUpTargeting = null,
                turnTransitionOverlay = null,
                allTokensHomeCelebration = celebration ?: it.allTokensHomeCelebration
            )
        }
        persistCurrentState(safeNext)

        if (resolvedChaos != null) {
            soundManager.playTokenHome()
            hapticsManager.vibrateCapture()
            showTopToast(
                text = "${resolvedChaos.title} ${safeNext.chaosState.announcementDetail}",
                tone = TopToastTone.CHAOS
            )
        } else if (resolvedElim != null) {
            soundManager.playCapture()
            hapticsManager.vibrateCapture()
            val elimName = safeNext.playerByColor(resolvedElim)?.nickname ?: resolvedElim.displayName
            showTopToast(
                text = "$elimName eliminated!",
                tone = TopToastTone.ELIMINATION
            )
        }
    }

    /**
     * Unified turn timer & stuck-state watchdog loop.
     * - Always runs while the match is active (even when turn timer is Off) so the
     *   [TurnStateMachine] watchdog detects and recovers any stuck animation/reveal/phase.
     * - Delegates countdown, pause preservation, 3-2-1 warnings, and timeout dispatch
     *   with retry backoff to [TurnTimerController].
     */
    private fun startTimerLoop() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch(exceptionHandler("startTimerLoop")) {
            val tickMs = 100L
            while (true) {
                delay(tickMs)
                val s = _uiState.value
                val gs = s.gameState
                if (gs.isMatchFinished) break

                val nowMs = System.currentTimeMillis()
                val userOverlayPaused = s.isPaused ||
                    s.isGuideOverlayVisible ||
                    s.allTokensHomeCelebration != null ||
                    s.activeChaosBanner != null ||
                    s.eliminatedBannerColor != null

                if (!userOverlayPaused) {
                    val watchdogRes = turnStateMachine.onEvent(
                        TurnTransitionEvent.WatchdogTick(
                            state = gs,
                            isUiDiceRolling = s.isDiceRolling,
                            isUiAnimatingMove = s.isAnimatingMove,
                            nowMs = nowMs
                        ),
                        engine
                    )
                    val recovery = watchdogRes.recoveryAction
                    if (recovery != null) {
                        handleWatchdogRecovery(recovery, watchdogRes.turnId)
                        continue
                    }
                }

                val totalSeconds = gs.turnTimerSeconds
                if (totalSeconds <= 0) continue

                val timerPaused = userOverlayPaused ||
                    s.isDiceRolling ||
                    s.isAnimatingMove ||
                    s.turnTransitionOverlay != null ||
                    turnStateMachine.state.isTimerPaused ||
                    gs.phase == TurnPhase.NO_LEGAL_MOVES ||
                    gs.phase == TurnPhase.TURN_CANCELLED_TRIPLE_SIX

                val snap = turnTimer.tick(
                    deltaMs = tickMs,
                    isPaused = timerPaused,
                    nowMs = nowMs
                )

                if (snap.warningSecondTriggered != null) {
                    soundManager.playTimerWarning()
                }

                _uiState.update {
                    if (it.remainingSeconds != snap.remainingSeconds || it.timerProgress != snap.progress) {
                        it.copy(
                            remainingSeconds = snap.remainingSeconds,
                            timerProgress = snap.progress
                        )
                    } else it
                }

                if (snap.shouldTriggerTimeout) {
                    handleTurnTimerAutoPlay()
                }
            }
        }
    }

    private fun handleWatchdogRecovery(
        recovery: StuckStateRecoveryAction,
        recoveredTurnId: Long
    ) {
        val currentState = _uiState.value.gameState
        when (recovery) {
            is StuckStateRecoveryAction.ClearStuckRollAnimation,
            is StuckStateRecoveryAction.ClearStuckMoveAnimation -> {
                val snap = turnTimer.resetForTurn(recoveredTurnId, currentState.turnTimerSeconds)
                _uiState.update {
                    it.copy(
                        isDiceRolling = false,
                        isAnimatingMove = false,
                        animatingToken = null,
                        flyingCapturedTokens = emptyList(),
                        hopScale = 1f,
                        turnTransitionOverlay = null,
                        remainingSeconds = snap.remainingSeconds,
                        timerProgress = snap.progress
                    )
                }
                scheduleBotTurnIfNeeded()
            }

            is StuckStateRecoveryAction.FinishStuckReveal,
            is StuckStateRecoveryAction.AdvanceStalledTurn -> {
                turnActionJob?.cancel()
                val next = pendingTurnEndNextState ?: engine.advanceTurnAfterSkip(currentState)
                pendingTurnEndNextState = null
                applyTurnTransitionSideEffects(next, fromRevealFinish = true)
                scheduleBotTurnIfNeeded()
            }

            is StuckStateRecoveryAction.RepairCorruptGameState -> {
                turnActionJob?.cancel()
                applyTurnTransitionSideEffects(recovery.repairedState)
                scheduleBotTurnIfNeeded()
            }
        }
    }

    private fun handleTurnTimerAutoPlay() {
        val snapshot = _uiState.value.gameState
        if (snapshot.isMatchFinished) return
        turnActionJob?.cancel()
        botTurnJob?.cancel()
        turnActionJob = viewModelScope.launch(exceptionHandler("handleTurnTimerAutoPlay")) {
            when (snapshot.phase) {
                TurnPhase.AWAITING_ROLL -> {
                    executeDiceRollAndTurnFlow(
                        isBot = snapshot.activePlayer.setup.isBot,
                        autoPlayedOnTimeout = true
                    )
                }

                TurnPhase.AWAITING_BOMB_PLACEMENT -> {
                    val pending = snapshot.powerUpState.pendingBombPlacement
                    if (pending != null && pending.validTrackIndices.isNotEmpty()) {
                        val bestSquare = botDecisionEngine.choosePendingBombSquare(
                            state = snapshot,
                            ruleSet = currentRuleSet,
                            validTrackIndices = pending.validTrackIndices,
                            difficulty = BotDifficulty.HARD
                        )
                        commitPendingBombPlacement(bestSquare)
                    } else {
                        val next = engine.advanceTurnAfterSkip(snapshot)
                        applyTurnTransitionSideEffects(next)
                        scheduleBotTurnIfNeeded()
                    }
                }

                TurnPhase.AWAITING_MOVE -> {
                    if (snapshot.legalMoves.isNotEmpty()) {
                        val bestMove = botDecisionEngine.chooseMove(
                            state = snapshot,
                            ruleSet = currentRuleSet,
                            legalMoves = snapshot.legalMoves,
                            difficulty = BotDifficulty.HARD
                        )
                        animateAndCommitMove(bestMove, autoChainOnTimeout = true)
                        scheduleBotTurnIfNeeded()
                    } else {
                        val next = engine.advanceTurnAfterSkip(snapshot)
                        applyTurnTransitionSideEffects(next)
                        scheduleBotTurnIfNeeded()
                    }
                }

                TurnPhase.NO_LEGAL_MOVES,
                TurnPhase.TURN_CANCELLED_TRIPLE_SIX -> {
                    val next = engine.advanceTurnAfterSkip(snapshot)
                    applyTurnTransitionSideEffects(next, fromRevealFinish = true)
                    scheduleBotTurnIfNeeded()
                }

                TurnPhase.MATCH_FINISHED -> Unit
            }
        }
    }

    private fun startTimedMatchClockLoop() {
        timedClockJob?.cancel()
        timedClockJob = viewModelScope.launch(exceptionHandler("startTimedMatchClockLoop")) {
            while (true) {
                delay(1000L)
                val s = _uiState.value
                if (s.gameState.isMatchFinished) break
                if (s.isPaused || s.isGuideOverlayVisible || s.allTokensHomeCelebration != null) continue

                val ticked = engine.tickTimedClock(_uiState.value.gameState, secondsElapsed = 1)
                if (ticked.isMatchFinished) {
                    timerJob?.cancel()
                    turnActionJob?.cancel()
                    botTurnJob?.cancel()
                    soundManager.playWin()
                    hapticsManager.vibrateWin()
                    pendingTurnEndNextState = null
                    _uiState.update {
                        it.copy(
                            gameState = ticked,
                            isAnimatingMove = false,
                            isDiceRolling = false,
                            animatingToken = null,
                            powerUpTargeting = null,
                            turnTransitionOverlay = null
                        )
                    }
                    syncCrashSnapshot(ticked)
                    clearSavedState()
                    break
                } else {
                    _uiState.update { it.copy(gameState = ticked) }
                    syncCrashSnapshot(ticked)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        timedClockJob?.cancel()
        turnActionJob?.cancel()
        botTurnJob?.cancel()
        bannerJob?.cancel()
        powerUpBannerJob?.cancel()
        topToastJob?.cancel()
    }

    class Factory(
        private val soundManager: SoundManager,
        private val hapticsManager: LudoHapticsManager,
        private val savedGameRepository: SavedGameRepository? = null,
        private val crashLogger: (Throwable, String) -> Unit = { _, _ -> }
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return GameViewModel(
                soundManager = soundManager,
                hapticsManager = hapticsManager,
                savedGameRepository = savedGameRepository,
                crashLogger = crashLogger
            ) as T
        }
    }
}
