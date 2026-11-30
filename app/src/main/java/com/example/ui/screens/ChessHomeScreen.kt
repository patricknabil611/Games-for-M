package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.chess.data.ChessSettings
import com.example.chess.engine.ChessSideChoice
import com.example.chess.engine.ChessTimeControl
import com.example.chess.ui.ChessBoardMiniPreview
import com.example.chess.ui.ChessTimeControlSelector
import com.example.data.LocalGraphicsConfig
import com.example.engine.BotDifficulty
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonCard
import com.example.ui.components.CartoonIconButton
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.theme.LocalLudoTheme

private enum class ChessHomeTab(val label: String, val icon: ImageVector) {
    PASS_AND_PLAY("Pass & Play", Icons.Filled.People),
    VS_BOT("vs Bot", Icons.Filled.SmartToy),
    ONLINE("Online", Icons.Filled.Public)
}

/**
 * Full Chess Home screen for Games for M:
 * - Pass & Play (with auto-flip toggle and time controls)
 * - Play vs Bot (White / Black / Random + Easy / Medium / Hard + time controls)
 * - Online Chess (private rooms, quick matchmaking, clocks, leaderboard)
 * - Live board theme preview & Chess Settings shortcut
 * - Switch Game back to Games for M hub
 */
@Composable
fun ChessHomeScreen(
    chessSettings: ChessSettings,
    onToggleAutoFlip: (Boolean) -> Unit,
    onStartPassAndPlay: (ChessTimeControl) -> Unit,
    onStartVsBot: (BotDifficulty, ChessSideChoice, ChessTimeControl) -> Unit,
    onOpenOnlineChess: () -> Unit,
    onOpenChessSettings: () -> Unit,
    onOpenChessLeaderboard: () -> Unit,
    onSwitchGameClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current

    var selectedTab by rememberSaveable { mutableStateOf(ChessHomeTab.PASS_AND_PLAY) }
    var selectedTimeControl by rememberSaveable { mutableStateOf(ChessTimeControl.MIN_5) }
    var selectedBotDifficulty by rememberSaveable { mutableStateOf(BotDifficulty.MEDIUM) }
    var selectedSide by rememberSaveable { mutableStateOf(ChessSideChoice.WHITE) }

    BackHandler(onBack = onSwitchGameClick)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("chess_home_screen")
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
                    .widthIn(max = 580.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top Header: Switch Game Back + Title + Leaderboard + Chess Settings
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CartoonIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_switch_game),
                            onClick = onSwitchGameClick,
                            modifier = Modifier.testTag("chess_back_button")
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.game_chess_title),
                                style = MaterialTheme.typography.headlineLarge,
                                color = theme.text,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "${chessSettings.boardTheme.displayName} • ${chessSettings.pieceSet.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.mutedText
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CartoonIconButton(
                            icon = Icons.Filled.EmojiEvents,
                            contentDescription = "Chess Leaderboard",
                            onClick = onOpenChessLeaderboard,
                            iconTint = theme.accessibleAccentOn(theme.yellow, theme.surface),
                            modifier = Modifier.testTag("chess_home_leaderboard_button")
                        )
                        CartoonIconButton(
                            icon = Icons.Filled.Settings,
                            contentDescription = "Chess Settings",
                            onClick = onOpenChessSettings,
                            modifier = Modifier.testTag("chess_settings_button")
                        )
                    }
                }

                // Compact Live Board Showcase Card (tapping opens Themes & Pieces)
                CartoonCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenChessSettings),
                    borderColor = theme.blue.copy(alpha = 0.35f),
                    cornerRadius = 22.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        ChessBoardMiniPreview(
                            themeSpec = chessSettings.themeSpec,
                            pieceSet = chessSettings.pieceSet,
                            showCoordinates = chessSettings.showCoordinates,
                            modifier = Modifier
                                .width(132.dp)
                                .aspectRatio(1.5f)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Board & Pieces",
                                style = MaterialTheme.typography.titleMedium,
                                color = theme.surfaceText,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "${chessSettings.boardTheme.displayName} board with ${chessSettings.pieceSet.displayName} pieces",
                                style = MaterialTheme.typography.bodySmall,
                                color = theme.surfaceMutedText
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Palette,
                                    contentDescription = null,
                                    tint = theme.accessibleAccentOn(theme.blue, theme.surface),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Customize themes",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = theme.accessibleAccentOn(theme.blue, theme.surface),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Mode Switcher Tabs: Pass & Play | vs Bot | Online
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = theme.surface,
                    border = BorderStroke(1.2.dp, theme.chipLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        ChessHomeTab.entries.forEach { tab ->
                            val isSelected = selectedTab == tab
                            val tabShape = RoundedCornerShape(14.dp)
                            val tabBg = if (isSelected) theme.blue else Color.Transparent
                            val tabFg = if (isSelected) Color.White else theme.surfaceText
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(tabShape)
                                    .background(tabBg)
                                    .clickable { selectedTab = tab }
                                    .testTag("chess_tab_${tab.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = null,
                                        tint = tabFg,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = tabFg,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Mode Configuration Card
                CartoonCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = theme.blue.copy(alpha = 0.35f),
                    cornerRadius = 24.dp
                ) {
                    when (selectedTab) {
                        ChessHomeTab.PASS_AND_PLAY -> {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Pass & Play",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "Two players on one device with full chess rules, move notation, and undo.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = theme.surfaceMutedText
                                    )
                                }

                                ChessTimeControlSelector(
                                    selected = selectedTimeControl,
                                    onSelect = { selectedTimeControl = it }
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(theme.surfaceVariant)
                                        .clickable { onToggleAutoFlip(!chessSettings.autoFlipPassAndPlay) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ScreenRotation,
                                            contentDescription = null,
                                            tint = theme.accessibleAccentOn(theme.blue, theme.surfaceVariant),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Auto-Flip Board",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = theme.surfaceText,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "Rotate view after every turn",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = theme.surfaceMutedText
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = chessSettings.autoFlipPassAndPlay,
                                        onCheckedChange = onToggleAutoFlip,
                                        modifier = Modifier.testTag("chess_home_auto_flip_switch"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = theme.blue
                                        )
                                    )
                                }

                                CartoonButton(
                                    text = "Start Pass & Play",
                                    onClick = { onStartPassAndPlay(selectedTimeControl) },
                                    tag = "chess_start_pass_play_button",
                                    icon = Icons.Filled.PlayArrow,
                                    containerColor = theme.green,
                                    minHeight = 54.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        ChessHomeTab.VS_BOT -> {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Play vs Bot",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "Challenge the chess engine at your chosen skill level. Undo is allowed.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = theme.surfaceMutedText
                                    )
                                }

                                // Play As (White / Random / Black)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Play As",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ChessSideChoice.entries.forEach { side ->
                                            val isSel = selectedSide == side
                                            val shape = RoundedCornerShape(14.dp)
                                            Surface(
                                                shape = shape,
                                                color = if (isSel) theme.blue else theme.surfaceVariant,
                                                border = BorderStroke(
                                                    1.2.dp,
                                                    if (isSel) theme.blue else theme.chipLine
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(shape)
                                                    .clickable { selectedSide = side }
                                                    .testTag("chess_side_${side.name.lowercase()}")
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = side.label,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = if (isSel) Color.White else theme.surfaceText,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Bot Difficulty (same enum & names as Ludo bots!)
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "Bot Difficulty",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        BotDifficulty.entries.forEach { diff ->
                                            val isSel = selectedBotDifficulty == diff
                                            val diffColor = when (diff) {
                                                BotDifficulty.EASY -> theme.green
                                                BotDifficulty.MEDIUM -> theme.blue
                                                BotDifficulty.HARD -> theme.red
                                            }
                                            val shape = RoundedCornerShape(14.dp)
                                            Surface(
                                                shape = shape,
                                                color = if (isSel) diffColor else theme.surfaceVariant,
                                                border = BorderStroke(
                                                    1.2.dp,
                                                    if (isSel) diffColor else theme.chipLine
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(48.dp)
                                                    .clip(shape)
                                                    .clickable { selectedBotDifficulty = diff }
                                                    .testTag("chess_bot_${diff.name.lowercase()}")
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = diff.displayName,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = if (isSel) Color.White else theme.surfaceText,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    val diffDesc = when (selectedBotDifficulty) {
                                        BotDifficulty.EASY -> "Casual opponent — plays fast and makes occasional mistakes."
                                        BotDifficulty.MEDIUM -> "Balanced club player — looks ahead for solid tactics."
                                        BotDifficulty.HARD -> "Sharp tactical engine — deeper search with capture calculation."
                                    }
                                    Text(
                                        text = diffDesc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = theme.surfaceMutedText
                                    )
                                }

                                ChessTimeControlSelector(
                                    selected = selectedTimeControl,
                                    onSelect = { selectedTimeControl = it }
                                )

                                CartoonButton(
                                    text = "Start vs ${selectedBotDifficulty.displayName} Bot",
                                    onClick = {
                                        onStartVsBot(selectedBotDifficulty, selectedSide, selectedTimeControl)
                                    },
                                    tag = "chess_start_vs_bot_button",
                                    icon = Icons.Filled.SmartToy,
                                    containerColor = theme.blue,
                                    minHeight = 54.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        ChessHomeTab.ONLINE -> {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Online Chess",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "Create or join a private room with a code, or jump into quick matchmaking with timed clocks and leaderboard tracking.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = theme.surfaceMutedText
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.18f else 0.08f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "• Random White/Black assignment\n• Timed clocks & disconnect protection\n• No undo in online games",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = theme.surfaceText,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }

                                CartoonButton(
                                    text = "Play Online",
                                    onClick = onOpenOnlineChess,
                                    tag = "chess_open_online_button",
                                    icon = Icons.Filled.Public,
                                    containerColor = theme.blue,
                                    minHeight = 54.dp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }

                // Switch Game footer action
                CartoonButton(
                    text = stringResource(R.string.switch_game),
                    onClick = onSwitchGameClick,
                    tag = "chess_switch_game_button",
                    icon = Icons.Filled.GridView,
                    containerColor = theme.surfaceVariant,
                    contentColor = theme.surfaceText,
                    minHeight = 48.dp,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(14.dp))
            }

            FpsCounterOverlay(
                enabled = graphics.showFpsCounter,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 8.dp)
            )
        }
    }
}
