package com.example.chess.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.chess.data.ChessBoardThemeSpec
import com.example.chess.data.ChessBoardThemes
import com.example.chess.data.ChessPieceSet
import com.example.chess.data.ChessSettingsViewModel
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessPiece
import com.example.chess.engine.PieceType
import com.example.data.LocalGraphicsConfig
import com.example.ui.components.CartoonCard
import com.example.ui.components.CartoonIconButton
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.settings.AboutGamesForMCard
import com.example.ui.settings.ChangelogDialog
import com.example.ui.settings.GraphicsSettingsSection
import com.example.ui.settings.SettingAudioCard
import com.example.ui.settings.SettingToggleRow
import com.example.ui.theme.LocalLudoTheme

/**
 * Complete Chess Settings screen sharing the same layout and visual style as Ludo Settings.
 * Stores and controls Chess-only board/piece options alongside independent Chess Graphics,
 * Animation, Sound, and Vibration settings.
 */
@Composable
fun ChessSettingsScreen(
    viewModel: ChessSettingsViewModel,
    onSoundEffectsVolumeLiveChange: (Float) -> Unit,
    onSoundEffectsVolumeCommit: (Float) -> Unit,
    onBackClick: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    var showChangelog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBackClick)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("chess_settings_screen")
    ) {
        AnimatedAmbientBackground(enabled = graphics.animatedBackgroundEnabled)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CartoonIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        onClick = onBackClick,
                        modifier = Modifier.testTag("chess_settings_back_button")
                    )
                    Column {
                        Text(
                            text = "Chess Settings",
                            style = MaterialTheme.typography.headlineMedium,
                            color = theme.text,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Boards, pieces, graphics & audio",
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.mutedText
                        )
                    }
                }

                // Live Board Preview Card (Chess-only)
                CartoonCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = theme.blue.copy(alpha = 0.35f),
                    cornerRadius = 24.dp
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Live Board Preview",
                                style = MaterialTheme.typography.titleMedium,
                                color = theme.surfaceText,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "${settings.boardTheme.displayName} • ${settings.pieceSet.displayName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = theme.accessibleAccentOn(theme.blue, theme.surface),
                                fontWeight = FontWeight.Bold
                            )
                        }

                        ChessBoardMiniPreview(
                            themeSpec = settings.themeSpec,
                            pieceSet = settings.pieceSet,
                            showCoordinates = settings.showCoordinates,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.5f)
                        )
                    }
                }

                // Board Theme Picker (7 themes, Chess-only)
                CartoonCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Board Theme",
                            style = MaterialTheme.typography.titleMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )

                        val rows = ChessBoardThemes.all.chunked(2)
                        rows.forEach { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                pair.forEach { spec ->
                                    BoardThemeOptionCard(
                                        spec = spec,
                                        selected = settings.boardTheme == spec.id,
                                        onClick = { viewModel.setBoardTheme(spec.id) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                // Piece Set Picker (3 sets: Classic, Modern Flat, Neon — Chess-only)
                CartoonCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Piece Set",
                            style = MaterialTheme.typography.titleMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )

                        ChessPieceSet.entries.forEach { pieceSet ->
                            PieceSetOptionRow(
                                pieceSet = pieceSet,
                                selected = settings.pieceSet == pieceSet,
                                onClick = { viewModel.setPieceSet(pieceSet) }
                            )
                        }
                    }
                }

                // Board & Gameplay Toggles (Chess-only)
                CartoonCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Board Options",
                            style = MaterialTheme.typography.titleMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )

                        ChessSettingsToggleRow(
                            icon = Icons.Filled.GridOn,
                            title = "Show Coordinates",
                            subtitle = "Display rank (1–8) and file (a–h) labels",
                            checked = settings.showCoordinates,
                            tag = "chess_toggle_coordinates",
                            onCheckedChange = viewModel::setShowCoordinates
                        )

                        ChessSettingsToggleRow(
                            icon = Icons.Filled.ScreenRotation,
                            title = "Auto-Flip Board",
                            subtitle = "Rotate the board automatically each turn in Pass & Play",
                            checked = settings.autoFlipPassAndPlay,
                            tag = "chess_toggle_auto_flip",
                            onCheckedChange = viewModel::setAutoFlipPassAndPlay
                        )
                    }
                }

                // Chess Graphics, Refresh Rate, Animation Speed, Effects, Battery & FPS
                GraphicsSettingsSection(
                    graphicsState = settings.toGraphicsSettingsState(),
                    displayCapabilities = viewModel.displayCapabilities,
                    onSelectQuality = viewModel::setGraphicsQuality,
                    onSelectFrameRate = viewModel::setFrameRate,
                    onSelectAnimationSpeed = viewModel::setAnimationSpeed,
                    onToggleBoardDepth = viewModel::setBoardDepthEnabled,
                    onToggleTokenGlow = viewModel::setTokenGlowEnabled,
                    onToggleParticleEffects = viewModel::setParticleEffectsEnabled,
                    onToggleAnimatedBackground = viewModel::setAnimatedBackgroundEnabled,
                    onToggleBatterySaver = viewModel::setBatterySaverEnabled,
                    onToggleShowFps = viewModel::setShowFpsCounter,
                    showDice3D = false,
                    isChess = true
                )

                // Chess Sound Effects (toggle + live volume slider)
                SettingAudioCard(
                    iconForLevel = { enabled, level ->
                        when {
                            !enabled || level <= 0.001f -> Icons.AutoMirrored.Filled.VolumeOff
                            level < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown
                            else -> Icons.AutoMirrored.Filled.VolumeUp
                        }
                    },
                    iconTint = theme.accessibleAccentOn(theme.blue, theme.surface),
                    sliderAccent = theme.accessibleAccentOn(theme.blue, theme.surfaceVariant),
                    title = stringResource(R.string.settings_sound_effects),
                    subtitle = "Piece moves, captures, checks & game alerts",
                    volumeLabel = stringResource(R.string.settings_sound_effects_volume),
                    checked = settings.soundEffectsEnabled,
                    volume = settings.soundEffectsVolume,
                    onCheckedChange = viewModel::setSoundEffects,
                    onVolumeLiveChange = onSoundEffectsVolumeLiveChange,
                    onVolumeCommit = onSoundEffectsVolumeCommit,
                    toggleTag = "chess_toggle_sound_effects",
                    sliderTag = "chess_slider_sound_effects_volume"
                )

                // Chess Vibration
                SettingToggleRow(
                    icon = Icons.Filled.Vibration,
                    iconTint = theme.accessibleAccentOn(theme.green, theme.surface),
                    title = stringResource(R.string.settings_vibration),
                    subtitle = "Haptic feedback on moves, captures & checks",
                    checked = settings.vibrationEnabled,
                    onCheckedChange = viewModel::setVibration,
                    tag = "chess_toggle_vibration"
                )

                AboutGamesForMCard(onOpenChangelog = { showChangelog = true })

                Spacer(Modifier.height(4.dp))

                Text(
                    text = "Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.mutedText,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("chess_settings_version_text")
                )

                Spacer(Modifier.height(8.dp))
            }

            FpsCounterOverlay(
                enabled = graphics.showFpsCounter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 8.dp)
            )
        }
    }

    if (showChangelog) {
        ChangelogDialog(onDismiss = { showChangelog = false })
    }
}

@Composable
private fun BoardThemeOptionCard(
    spec: ChessBoardThemeSpec,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val shape = RoundedCornerShape(16.dp)
    val cardBg = if (selected) {
        lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.22f else 0.11f)
    } else {
        theme.surfaceVariant
    }

    Surface(
        shape = shape,
        color = cardBg,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) theme.blue else theme.chipLine
        ),
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("chess_theme_${spec.id.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 2x2 checkered swatch framed by theme's board frame
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(spec.boardFrame)
                    .border(1.5.dp, spec.frameBorder, RoundedCornerShape(9.dp))
                    .padding(3.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(5.dp))
                ) {
                    val half = size.width / 2f
                    drawRect(spec.lightSquare, Offset(0f, 0f), Size(half, half))
                    drawRect(spec.darkSquare, Offset(half, 0f), Size(half, half))
                    drawRect(spec.darkSquare, Offset(0f, half), Size(half, half))
                    drawRect(spec.lastMoveLight, Offset(half, half), Size(half, half))
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = spec.id.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(theme.blue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PieceSetOptionRow(
    pieceSet: ChessPieceSet,
    selected: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val shape = RoundedCornerShape(16.dp)
    val bg = if (selected) {
        lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.22f else 0.11f)
    } else {
        theme.surfaceVariant
    }

    Surface(
        shape = shape,
        color = bg,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) theme.blue else theme.chipLine),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag("chess_pieceset_${pieceSet.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ChessPieceIcon(
                    piece = ChessPiece(ChessColor.WHITE, PieceType.KING),
                    pieceSet = pieceSet,
                    showGlow = graphics.tokenGlowEnabled,
                    showShadow = graphics.boardDepthEnabled,
                    modifier = Modifier.size(34.dp)
                )
                ChessPieceIcon(
                    piece = ChessPiece(ChessColor.BLACK, PieceType.KNIGHT),
                    pieceSet = pieceSet,
                    showGlow = graphics.tokenGlowEnabled,
                    showShadow = graphics.boardDepthEnabled,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pieceSet.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = pieceSet.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.surfaceMutedText
                )
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(theme.blue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ChessSettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    val theme = LocalLudoTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(theme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = theme.accessibleAccentOn(theme.blue, theme.surfaceVariant),
                modifier = Modifier.size(22.dp)
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = theme.surfaceText,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = theme.surfaceMutedText
            )
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = theme.contrastingTextOn(theme.green),
                checkedTrackColor = theme.green,
                uncheckedThumbColor = theme.surface,
                uncheckedTrackColor = theme.timerTrack
            )
        )
    }
}
