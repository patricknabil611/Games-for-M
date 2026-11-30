package com.example.chess.data

import androidx.compose.ui.graphics.Color
import com.example.data.AnimationSpeed
import com.example.data.FrameRateOption
import com.example.data.GraphicsConfig
import com.example.data.GraphicsQuality
import com.example.data.GraphicsSettingsState

enum class ChessBoardThemeId(val displayName: String) {
    NEON_ARCADE("Neon Arcade"),
    CLASSIC_WOOD("Classic Wood"),
    TOURNAMENT_GREEN("Tournament Green"),
    OCEAN_BLUE("Ocean Blue"),
    MARBLE("Marble"),
    CANDY_PASTEL("Candy Pastel"),
    MIDNIGHT_DARK("Midnight Dark");

    companion object {
        val DEFAULT: ChessBoardThemeId = NEON_ARCADE

        fun fromStorageKey(raw: String?): ChessBoardThemeId {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DEFAULT
        }
    }
}

enum class ChessPieceSet(
    val displayName: String,
    val description: String
) {
    CLASSIC("Classic", "Traditional sculpted silhouettes"),
    MODERN_FLAT("Modern Flat", "Crisp minimalist geometry"),
    NEON("Neon", "Luminous arcade glow accents");

    companion object {
        val DEFAULT: ChessPieceSet = CLASSIC

        fun fromStorageKey(raw: String?): ChessPieceSet {
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DEFAULT
        }
    }
}

data class ChessBoardThemeSpec(
    val id: ChessBoardThemeId,
    val lightSquare: Color,
    val darkSquare: Color,
    val boardFrame: Color,
    val frameBorder: Color,
    val lastMoveLight: Color,
    val lastMoveDark: Color,
    val selectedSquare: Color,
    val legalDot: Color,
    val checkHighlight: Color,
    val coordinateOnLight: Color,
    val coordinateOnDark: Color,
    val isDarkBoard: Boolean
)

object ChessBoardThemes {
    private val specs: Map<ChessBoardThemeId, ChessBoardThemeSpec> = mapOf(
        ChessBoardThemeId.NEON_ARCADE to ChessBoardThemeSpec(
            id = ChessBoardThemeId.NEON_ARCADE,
            lightSquare = Color(0xFFF6F8FF),
            darkSquare = Color(0xFFC9DBFF),
            boardFrame = Color(0xFFE7EEFF),
            frameBorder = Color(0xFF4F8CFF),
            lastMoveLight = Color(0xFFFFF0A8),
            lastMoveDark = Color(0xFF8EC5FF),
            selectedSquare = Color(0xFF2F80FF),
            legalDot = Color(0xFF1F6FEB),
            checkHighlight = Color(0xFFFF3B5C),
            coordinateOnLight = Color(0xFF4B6799),
            coordinateOnDark = Color(0xFF274478),
            isDarkBoard = false
        ),
        ChessBoardThemeId.CLASSIC_WOOD to ChessBoardThemeSpec(
            id = ChessBoardThemeId.CLASSIC_WOOD,
            lightSquare = Color(0xFFF0D9B5),
            darkSquare = Color(0xFFB58863),
            boardFrame = Color(0xFF5E3A21),
            frameBorder = Color(0xFF3E2412),
            lastMoveLight = Color(0xFFF7EC7A),
            lastMoveDark = Color(0xFFDAC34B),
            selectedSquare = Color(0xFFE69F24),
            legalDot = Color(0xFF4A2C14),
            checkHighlight = Color(0xFFE53935),
            coordinateOnLight = Color(0xFF8D5F3C),
            coordinateOnDark = Color(0xFFF5E6CE),
            isDarkBoard = false
        ),
        ChessBoardThemeId.TOURNAMENT_GREEN to ChessBoardThemeSpec(
            id = ChessBoardThemeId.TOURNAMENT_GREEN,
            lightSquare = Color(0xFFEEEED2),
            darkSquare = Color(0xFF769656),
            boardFrame = Color(0xFF3D562A),
            frameBorder = Color(0xFF2B3E1D),
            lastMoveLight = Color(0xFFF6F669),
            lastMoveDark = Color(0xFFBACA2B),
            selectedSquare = Color(0xFF4CAF50),
            legalDot = Color(0xFF2E4D1B),
            checkHighlight = Color(0xFFE53935),
            coordinateOnLight = Color(0xFF5D7A41),
            coordinateOnDark = Color(0xFFEEEED2),
            isDarkBoard = false
        ),
        ChessBoardThemeId.OCEAN_BLUE to ChessBoardThemeSpec(
            id = ChessBoardThemeId.OCEAN_BLUE,
            lightSquare = Color(0xFFE4F0F8),
            darkSquare = Color(0xFF5A8BB0),
            boardFrame = Color(0xFF234B6E),
            frameBorder = Color(0xFF16344F),
            lastMoveLight = Color(0xFFAEEBFF),
            lastMoveDark = Color(0xFF3CBCE8),
            selectedSquare = Color(0xFF0288D1),
            legalDot = Color(0xFF0E3A5C),
            checkHighlight = Color(0xFFFF4D67),
            coordinateOnLight = Color(0xFF3B6A8E),
            coordinateOnDark = Color(0xFFE4F0F8),
            isDarkBoard = false
        ),
        ChessBoardThemeId.MARBLE to ChessBoardThemeSpec(
            id = ChessBoardThemeId.MARBLE,
            lightSquare = Color(0xFFF4F4F6),
            darkSquare = Color(0xFF9EA6B5),
            boardFrame = Color(0xFF4A515E),
            frameBorder = Color(0xFF333944),
            lastMoveLight = Color(0xFFE3ECFF),
            lastMoveDark = Color(0xFF7B98D4),
            selectedSquare = Color(0xFF4E6EB8),
            legalDot = Color(0xFF354156),
            checkHighlight = Color(0xFFE53935),
            coordinateOnLight = Color(0xFF646D7E),
            coordinateOnDark = Color(0xFFF4F4F6),
            isDarkBoard = false
        ),
        ChessBoardThemeId.CANDY_PASTEL to ChessBoardThemeSpec(
            id = ChessBoardThemeId.CANDY_PASTEL,
            lightSquare = Color(0xFFFFF4F7),
            darkSquare = Color(0xFFF2B6D2),
            boardFrame = Color(0xFFD77BA8),
            frameBorder = Color(0xFFB85B89),
            lastMoveLight = Color(0xFFFFF2B2),
            lastMoveDark = Color(0xFFFFD185),
            selectedSquare = Color(0xFFE84D98),
            legalDot = Color(0xFF8C3665),
            checkHighlight = Color(0xFFFF2E63),
            coordinateOnLight = Color(0xFFA8547E),
            coordinateOnDark = Color(0xFFFFFFFF),
            isDarkBoard = false
        ),
        ChessBoardThemeId.MIDNIGHT_DARK to ChessBoardThemeSpec(
            id = ChessBoardThemeId.MIDNIGHT_DARK,
            lightSquare = Color(0xFF35405B),
            darkSquare = Color(0xFF1D2438),
            boardFrame = Color(0xFF111626),
            frameBorder = Color(0xFF4D9BFF),
            lastMoveLight = Color(0xFF465F94),
            lastMoveDark = Color(0xFF2B4173),
            selectedSquare = Color(0xFF4D9BFF),
            legalDot = Color(0xFF5CE1E6),
            checkHighlight = Color(0xFFFF4D6D),
            coordinateOnLight = Color(0xFFAFC4EE),
            coordinateOnDark = Color(0xFF7D92BF),
            isDarkBoard = true
        )
    )

    fun specFor(id: ChessBoardThemeId): ChessBoardThemeSpec =
        specs[id] ?: specs.getValue(ChessBoardThemeId.NEON_ARCADE)

    val all: List<ChessBoardThemeSpec> = ChessBoardThemeId.entries.map { specFor(it) }
}

data class ChessSettings(
    // Chess-only settings
    val boardTheme: ChessBoardThemeId = ChessBoardThemeId.DEFAULT,
    val pieceSet: ChessPieceSet = ChessPieceSet.DEFAULT,
    val showCoordinates: Boolean = true,
    val autoFlipPassAndPlay: Boolean = true,
    // Independent Chess graphics, animation, sound & vibration settings (same defaults as Ludo)
    val graphicsQuality: GraphicsQuality = GraphicsQuality.ULTRA,
    val frameRate: FrameRateOption = FrameRateOption.HZ_120,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val boardDepthEnabled: Boolean = true,
    val tokenGlowEnabled: Boolean = true,
    val particleEffectsEnabled: Boolean = true,
    val animatedBackgroundEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = false,
    val showFpsCounter: Boolean = false,
    val soundEffectsEnabled: Boolean = true,
    val soundEffectsVolume: Float = 1f,
    val vibrationEnabled: Boolean = true
) {
    val themeSpec: ChessBoardThemeSpec get() = ChessBoardThemes.specFor(boardTheme)

    fun toGraphicsConfig(): GraphicsConfig = GraphicsConfig(
        boardDepthEnabled = if (batterySaverEnabled) false else boardDepthEnabled,
        tokenGlowEnabled = if (batterySaverEnabled) false else tokenGlowEnabled,
        particleEffectsEnabled = if (batterySaverEnabled) true else particleEffectsEnabled,
        dice3DEnabled = false,
        animatedBackgroundEnabled = if (batterySaverEnabled) false else animatedBackgroundEnabled,
        animationSpeed = animationSpeed,
        showFpsCounter = showFpsCounter
    )

    fun toGraphicsSettingsState(): GraphicsSettingsState = GraphicsSettingsState(
        graphicsQuality = graphicsQuality,
        frameRate = frameRate,
        animationSpeed = animationSpeed,
        boardDepthEnabled = boardDepthEnabled,
        tokenGlowEnabled = tokenGlowEnabled,
        particleEffectsEnabled = particleEffectsEnabled,
        dice3DEnabled = false,
        animatedBackgroundEnabled = animatedBackgroundEnabled,
        batterySaverEnabled = batterySaverEnabled,
        showFpsCounter = showFpsCounter
    )

    fun effectiveFrameRate(
        supportedOptions: List<FrameRateOption>,
        maxSupportedHz: Int
    ): FrameRateOption {
        if (batterySaverEnabled) return FrameRateOption.HZ_60
        return FrameRateOption.coerceToSupported(frameRate, supportedOptions, maxSupportedHz)
    }
}
