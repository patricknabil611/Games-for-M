package com.example.engine

/**
 * Immutable snapshot produced by [TurnTimerController] on every reset or tick.
 */
data class TurnTimerSnapshot(
    val turnKey: Long,
    val totalSeconds: Int,
    val remainingMs: Long,
    val remainingSeconds: Int,
    val progress: Float,
    val overdueMs: Long,
    val isEnabled: Boolean,
    val isPaused: Boolean,
    val isExpired: Boolean,
    val warningSecondTriggered: Int? = null,
    val shouldTriggerTimeout: Boolean = false
)

/**
 * Deterministic turn timer controller shared by local and online matches.
 *
 * Responsibilities:
 * - Resets remaining time, progress ring, warning chimes (3-2-1), and timeout guards atomically
 *   whenever a player or phase transition occurs (`turnKey` changes).
 * - Freezes cleanly while paused (pause dialog, overlays, dice tumble, token hop, or turn-end reveal)
 *   without losing remaining time.
 * - Tracks overdue duration past `0ms` and enforces safe retry backoff so a failed or contended
 *   timeout action never deadlocks a turn.
 * - Provides clock-skew-safe elapsed calculation for online rooms so device clock drift cannot
 *   instantly expire or freeze a player's turn.
 */
class TurnTimerController(
    private val timeoutRetryBackoffMs: Long = DEFAULT_TIMEOUT_RETRY_BACKOFF_MS,
    private val failedAttemptRetryDelayMs: Long = DEFAULT_FAILED_ATTEMPT_RETRY_DELAY_MS
) {
    companion object {
        const val DEFAULT_TIMEOUT_RETRY_BACKOFF_MS: Long = 3_500L
        const val DEFAULT_FAILED_ATTEMPT_RETRY_DELAY_MS: Long = 1_500L

        /**
         * Computes initial elapsed ms for an online turn without falling victim to client-vs-server
         * clock skew:
         * - During live play (`isInitialJoinOrReconnect == false`), a newly observed `turnSeq` always
         *   starts fresh at `0L` elapsed on the local monotonic countdown.
         * - On initial room join / reconnect (`isInitialJoinOrReconnect == true`), uses the server
         *   timestamp clamped to `[0, totalMs]` so joining mid-turn reflects the remaining clock.
         */
        fun computeInitialElapsedMsForOnlineTurn(
            turnStartedAtServerMs: Long?,
            nowMs: Long,
            totalSeconds: Int,
            isInitialJoinOrReconnect: Boolean
        ): Long {
            val totalMs = totalSeconds.coerceAtLeast(0) * 1000L
            if (totalMs <= 0L || !isInitialJoinOrReconnect || turnStartedAtServerMs == null) {
                return 0L
            }
            return (nowMs - turnStartedAtServerMs).coerceIn(0L, totalMs)
        }
    }

    var currentTurnKey: Long = -1L
        private set
    var totalSeconds: Int = 0
        private set
    var remainingMs: Long = 0L
        private set
    var overdueMs: Long = 0L
        private set

    private var lastWarnedSecond: Int = -1
    private var timeoutDispatchedForKey: Long = -1L
    private var lastTimeoutDispatchAtMs: Long = 0L

    /**
     * Atomically resets the timer for a new player/phase turn key.
     */
    fun resetForTurn(
        turnKey: Long,
        totalSeconds: Int,
        elapsedAlreadyMs: Long = 0L
    ): TurnTimerSnapshot {
        val safeSec = totalSeconds.coerceAtLeast(0)
        val totalMs = safeSec * 1000L
        currentTurnKey = turnKey
        this.totalSeconds = safeSec
        remainingMs = if (totalMs > 0L) {
            (totalMs - elapsedAlreadyMs.coerceAtLeast(0L)).coerceIn(0L, totalMs)
        } else {
            0L
        }
        overdueMs = 0L
        lastWarnedSecond = -1
        timeoutDispatchedForKey = -1L
        lastTimeoutDispatchAtMs = 0L
        return buildSnapshot(
            isPaused = false,
            warningSecond = null,
            shouldTriggerTimeout = false
        )
    }

    /**
     * Advances the countdown by [deltaMs] unless [isPaused] is true or timer is disabled.
     * Emits [TurnTimerSnapshot.shouldTriggerTimeout] when remaining time reaches 0 and no
     * recent timeout request is already in flight for [currentTurnKey].
     */
    fun tick(
        deltaMs: Long,
        isPaused: Boolean,
        nowMs: Long
    ): TurnTimerSnapshot {
        val safeDelta = deltaMs.coerceAtLeast(0L)
        val totalMs = totalSeconds * 1000L
        if (totalMs <= 0L) {
            return TurnTimerSnapshot(
                turnKey = currentTurnKey,
                totalSeconds = 0,
                remainingMs = 0L,
                remainingSeconds = 0,
                progress = 1f,
                overdueMs = 0L,
                isEnabled = false,
                isPaused = isPaused,
                isExpired = false,
                warningSecondTriggered = null,
                shouldTriggerTimeout = false
            )
        }

        if (isPaused) {
            return buildSnapshot(
                isPaused = true,
                warningSecond = null,
                shouldTriggerTimeout = false
            )
        }

        if (remainingMs > 0L) {
            val nextRem = (remainingMs - safeDelta).coerceAtLeast(0L)
            val overflow = (safeDelta - remainingMs).coerceAtLeast(0L)
            remainingMs = nextRem
            if (nextRem == 0L && overflow > 0L) {
                overdueMs += overflow
            }
        } else {
            overdueMs += safeDelta
        }

        val wholeSecs = computeWholeSeconds(remainingMs, totalSeconds)
        var warningSecond: Int? = null
        if (wholeSecs in 1..3 && wholeSecs != lastWarnedSecond) {
            lastWarnedSecond = wholeSecs
            warningSecond = wholeSecs
        }

        val isExpired = remainingMs <= 0L
        val canDispatchTimeout = isExpired && (
            timeoutDispatchedForKey != currentTurnKey ||
                (nowMs - lastTimeoutDispatchAtMs) >= timeoutRetryBackoffMs
            )

        if (canDispatchTimeout) {
            timeoutDispatchedForKey = currentTurnKey
            lastTimeoutDispatchAtMs = nowMs
        }

        return buildSnapshot(
            isPaused = false,
            warningSecond = warningSecond,
            shouldTriggerTimeout = canDispatchTimeout
        )
    }

    /**
     * Records that a dispatched timeout request failed (e.g. Firestore contention/offline)
     * so the next retry becomes eligible after [failedAttemptRetryDelayMs].
     */
    fun markTimeoutAttemptFailed(turnKey: Long, nowMs: Long) {
        if (turnKey == currentTurnKey && timeoutDispatchedForKey == turnKey) {
            lastTimeoutDispatchAtMs = nowMs - (timeoutRetryBackoffMs - failedAttemptRetryDelayMs).coerceAtLeast(0L)
        }
    }

    /**
     * Clears any in-flight timeout dispatch marker for [turnKey] immediately.
     */
    fun clearTimeoutDispatch(turnKey: Long) {
        if (turnKey == currentTurnKey) {
            timeoutDispatchedForKey = -1L
            lastTimeoutDispatchAtMs = 0L
        }
    }

    private fun buildSnapshot(
        isPaused: Boolean,
        warningSecond: Int?,
        shouldTriggerTimeout: Boolean
    ): TurnTimerSnapshot {
        val totalMs = totalSeconds * 1000L
        val enabled = totalMs > 0L
        val wholeSecs = if (enabled) computeWholeSeconds(remainingMs, totalSeconds) else 0
        val progress = if (enabled) {
            (remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        return TurnTimerSnapshot(
            turnKey = currentTurnKey,
            totalSeconds = totalSeconds,
            remainingMs = remainingMs,
            remainingSeconds = wholeSecs,
            progress = progress,
            overdueMs = overdueMs,
            isEnabled = enabled,
            isPaused = isPaused,
            isExpired = enabled && remainingMs <= 0L,
            warningSecondTriggered = warningSecond,
            shouldTriggerTimeout = shouldTriggerTimeout
        )
    }

    private fun computeWholeSeconds(remMs: Long, totalSec: Int): Int =
        ((remMs + 999L) / 1000L).toInt().coerceIn(0, totalSec)
}
