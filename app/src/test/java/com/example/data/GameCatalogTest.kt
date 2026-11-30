package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCatalogTest {

    @Test
    fun `fromStorageKey parses valid game ids case-insensitively`() {
        assertEquals(GameId.LUDO, GameId.fromStorageKey("LUDO"))
        assertEquals(GameId.LUDO, GameId.fromStorageKey("ludo"))
        assertEquals(GameId.CHESS, GameId.fromStorageKey("CHESS"))
        assertEquals(GameId.CHESS, GameId.fromStorageKey("Chess"))
    }

    @Test
    fun `fromStorageKey returns null for null blank or unknown keys`() {
        assertNull(GameId.fromStorageKey(null))
        assertNull(GameId.fromStorageKey(""))
        assertNull(GameId.fromStorageKey("   "))
        assertNull(GameId.fromStorageKey("CHECKERS"))
    }

    @Test
    fun `catalog defines Ludo as playable and Chess as coming soon`() {
        assertEquals(2, GameId.entries.size)
        assertTrue(GameId.LUDO.isPlayable)
        assertFalse(GameId.CHESS.isPlayable)
    }

    @Test
    fun `AppSettings defaults have null lastPlayedGame and preserve shared Ultra graphics defaults`() {
        val defaults = AppSettings()
        assertNull(defaults.lastPlayedGame)
        assertEquals(GraphicsQuality.ULTRA, defaults.graphicsQuality)
        assertEquals(AnimationSpeed.NORMAL, defaults.animationSpeed)
        assertTrue(defaults.soundEffectsEnabled)
        assertTrue(defaults.vibrationEnabled)
        assertTrue(defaults.tokenGlowEnabled)
        assertTrue(defaults.animatedBackgroundEnabled)
    }
}
