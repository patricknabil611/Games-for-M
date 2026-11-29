package com.example.diagnostics

import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Debug-only roll queue allowing QA/developers to force specific upcoming dice values
 * (e.g. "6,6,5") from Settings to reproduce bugs deterministically.
 * Completely inactive in release builds.
 */
object DebugRollOverride {
    private val lock = Any()
    private val _queuedDice = MutableStateFlow<List<Int>>(emptyList())
    val queuedDiceFlow: StateFlow<List<Int>> = _queuedDice.asStateFlow()

    fun parseValues(raw: String): List<Int> {
        if (!BuildConfig.DEBUG) return emptyList()
        return raw.split(',', ' ', ';', '\n', '\t')
            .mapNotNull { token -> token.trim().toIntOrNull()?.takeIf { it in 1..6 } }
    }

    fun setFromText(raw: String): List<Int> {
        if (!BuildConfig.DEBUG) return emptyList()
        val parsed = parseValues(raw)
        synchronized(lock) {
            _queuedDice.value = parsed
        }
        return parsed
    }

    fun setQueue(values: List<Int>) {
        if (!BuildConfig.DEBUG) return
        val sanitized = values.filter { it in 1..6 }
        synchronized(lock) {
            _queuedDice.value = sanitized
        }
    }

    fun clear() {
        synchronized(lock) {
            _queuedDice.value = emptyList()
        }
    }

    fun hasQueuedDice(): Boolean {
        if (!BuildConfig.DEBUG) return false
        return _queuedDice.value.isNotEmpty()
    }

    /**
     * Pops up to [count] queued values for the next roll.
     * Returns null if not in debug mode or the queue is empty.
     * If fewer than [count] values remain in the queue, fills remaining slots with [fallbackRandom].
     */
    fun consumeNext(count: Int, fallbackRandom: () -> Int): List<Int>? {
        if (!BuildConfig.DEBUG || count <= 0) return null
        synchronized(lock) {
            val current = _queuedDice.value
            if (current.isEmpty()) return null
            val taken = current.take(count)
            _queuedDice.value = current.drop(taken.size)
            if (taken.size == count) return taken
            return taken + List(count - taken.size) { fallbackRandom().coerceIn(1, 6) }
        }
    }

    fun consumeSingleOrNull(): Int? {
        if (!BuildConfig.DEBUG) return null
        return consumeNext(1) { 1 }?.firstOrNull()
    }

    fun consumePairOrNull(fallbackRandom: () -> Int): Pair<Int, Int>? {
        if (!BuildConfig.DEBUG) return null
        val values = consumeNext(2, fallbackRandom) ?: return null
        if (values.size < 2) return null
        return values[0] to values[1]
    }
}
