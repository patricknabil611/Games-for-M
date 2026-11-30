package com.example.data

/**
 * Top-level games available inside Games for M.
 */
enum class GameId(
    val displayName: String,
    val isPlayable: Boolean
) {
    LUDO(displayName = "Ludo", isPlayable = true),
    CHESS(displayName = "Chess", isPlayable = false);

    companion object {
        fun fromStorageKey(raw: String?): GameId? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }
    }
}
