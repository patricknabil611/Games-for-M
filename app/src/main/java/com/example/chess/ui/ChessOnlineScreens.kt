package com.example.chess.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.chess.engine.ChessTimeControl
import com.example.data.LocalGraphicsConfig
import com.example.online.RoomStatus
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonCard
import com.example.ui.components.CartoonIconButton
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.theme.LocalLudoTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChessTimeControlSelector(
    selected: ChessTimeControl,
    onSelect: (ChessTimeControl) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Timer,
                contentDescription = null,
                tint = theme.accessibleAccentOn(theme.blue, theme.surface),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Time Control",
                style = MaterialTheme.typography.titleSmall,
                color = theme.surfaceText,
                fontWeight = FontWeight.ExtraBold
            )
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChessTimeControl.entries.forEach { tc ->
                val isSelected = selected == tc
                val shape = RoundedCornerShape(12.dp)
                val bg = if (isSelected) theme.blue else theme.surfaceVariant
                val fg = if (isSelected) Color.White else theme.surfaceText
                Surface(
                    shape = shape,
                    color = bg,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) theme.blue else theme.chipLine
                    ),
                    modifier = Modifier
                        .clip(shape)
                        .clickable { onSelect(tc) }
                        .testTag("chess_tc_${tc.name.lowercase()}")
                ) {
                    Text(
                        text = tc.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun ChessOnlineHubScreen(
    viewModel: ChessOnlineHubViewModel,
    playerNickname: String,
    playerAvatarId: String,
    onOpenLobby: (String) -> Unit,
    onOpenActiveMatch: (String) -> Unit,
    onOpenLeaderboard: () -> Unit,
    onBackClick: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    var roomCodeInput by remember { mutableStateOf("") }

    BackHandler(onBack = onBackClick)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("chess_online_hub_screen")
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
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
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
                            contentDescription = "Back",
                            onClick = onBackClick,
                            modifier = Modifier.testTag("chess_online_back_button")
                        )
                        Column {
                            Text(
                                text = "Online Chess",
                                style = MaterialTheme.typography.headlineMedium,
                                color = theme.text,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = "Playing as $playerNickname",
                                style = MaterialTheme.typography.bodySmall,
                                color = theme.mutedText
                            )
                        }
                    }

                    CartoonIconButton(
                        icon = Icons.Filled.EmojiEvents,
                        contentDescription = "Chess Leaderboard",
                        onClick = onOpenLeaderboard,
                        iconTint = theme.accessibleAccentOn(theme.yellow, theme.surface),
                        modifier = Modifier.testTag("chess_online_leaderboard_button")
                    )
                }

                // Active match rejoin banner
                uiState.activeRooms.firstOrNull()?.let { active ->
                    CartoonCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = theme.green.copy(alpha = 0.6f),
                        cornerRadius = 22.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (active.status == RoomStatus.PLAYING) "Active Match in Progress" else "Open Lobby",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = theme.accessibleAccentOn(theme.green, theme.surface),
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = "Room ${active.roomCode} • ${active.timeControl.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = theme.surfaceMutedText
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            CartoonButton(
                                text = "Rejoin",
                                onClick = {
                                    if (active.status == RoomStatus.PLAYING) {
                                        onOpenActiveMatch(active.roomCode)
                                    } else {
                                        onOpenLobby(active.roomCode)
                                    }
                                },
                                tag = "chess_rejoin_room_button",
                                icon = Icons.Filled.PlayArrow,
                                containerColor = theme.green,
                                minHeight = 48.dp
                            )
                        }
                    }
                }

                // Error banner
                uiState.errorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = lerp(theme.surface, theme.red, 0.16f),
                        border = BorderStroke(1.dp, theme.red.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                // Shared Time Control Picker
                CartoonCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    ChessTimeControlSelector(
                        selected = uiState.selectedTimeControl,
                        onSelect = viewModel::selectTimeControl
                    )
                }

                // Quick Matchmaking Card
                CartoonCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = theme.blue.copy(alpha = 0.45f),
                    cornerRadius = 24.dp
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Quick Matchmaking",
                            style = MaterialTheme.typography.titleLarge,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Match with an online player using ${uiState.selectedTimeControl.label}. Colors are assigned randomly.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.surfaceMutedText
                        )
                        CartoonButton(
                            text = if (uiState.isBusy) "Searching..." else "Find Match",
                            onClick = {
                                viewModel.startQuickMatch(playerNickname, playerAvatarId) { room ->
                                    if (room.status == RoomStatus.PLAYING) {
                                        onOpenActiveMatch(room.roomCode)
                                    } else {
                                        onOpenLobby(room.roomCode)
                                    }
                                }
                            },
                            tag = "chess_quick_match_button",
                            icon = Icons.Filled.Bolt,
                            containerColor = theme.blue,
                            enabled = !uiState.isBusy,
                            minHeight = 52.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Play with Friends (Private Room) Card
                CartoonCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 24.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "Play with a Friend",
                            style = MaterialTheme.typography.titleLarge,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Create a private room code to share, or enter your friend's 6-character code.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.surfaceMutedText
                        )

                        CartoonButton(
                            text = "Create Private Room",
                            onClick = {
                                viewModel.createPrivateRoom(playerNickname, playerAvatarId) { code ->
                                    onOpenLobby(code)
                                }
                            },
                            tag = "chess_create_private_room_button",
                            icon = Icons.Filled.GroupAdd,
                            containerColor = theme.green,
                            enabled = !uiState.isBusy,
                            minHeight = 50.dp,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = roomCodeInput,
                                onValueChange = { raw ->
                                    roomCodeInput = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                                    viewModel.clearError()
                                },
                                placeholder = { Text("ROOM CODE") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = theme.blue,
                                    unfocusedBorderColor = theme.chipLine,
                                    focusedTextColor = theme.surfaceText,
                                    unfocusedTextColor = theme.surfaceText
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chess_join_code_input")
                            )

                            CartoonButton(
                                text = "Join",
                                onClick = {
                                    viewModel.joinRoomByCode(roomCodeInput, playerNickname, playerAvatarId) { code ->
                                        onOpenActiveMatch(code)
                                    }
                                },
                                tag = "chess_join_room_button",
                                icon = Icons.Filled.Login,
                                containerColor = theme.primaryActionBg,
                                contentColor = theme.onPrimaryAction,
                                enabled = !uiState.isBusy && roomCodeInput.length == 6,
                                minHeight = 54.dp
                            )
                        }
                    }
                }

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

@Composable
fun ChessOnlineLobbyScreen(
    viewModel: ChessOnlineGameViewModel,
    onMatchStarted: (String) -> Unit,
    onLeaveLobby: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val room = uiState.room
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(room?.status) {
        if (room != null && room.status == RoomStatus.PLAYING) {
            onMatchStarted(room.roomCode)
        }
    }

    val leaveAction = {
        viewModel.leaveRoom(onLeaveLobby)
    }
    BackHandler(onBack = leaveAction)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("chess_online_lobby_screen")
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
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CartoonIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Leave Lobby",
                        onClick = leaveAction,
                        modifier = Modifier.testTag("chess_lobby_back_button")
                    )
                    Text(
                        text = if (room?.publicMatchmaking == true) "Quick Matchmaking" else "Private Chess Room",
                        style = MaterialTheme.typography.headlineSmall,
                        color = theme.text,
                        fontWeight = FontWeight.ExtraBold
                    )
                }

                Spacer(Modifier.height(32.dp))

                CartoonCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = theme.blue.copy(alpha = 0.45f),
                    cornerRadius = 28.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(lerp(theme.surface, theme.blue, 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = theme.blue,
                                strokeWidth = 4.dp,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Text(
                            text = if (room?.publicMatchmaking == true) {
                                "Searching for an opponent..."
                            } else {
                                "Waiting for your friend to join"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )

                        // Time control badge
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = lerp(theme.surface, theme.blue, 0.14f)
                        ) {
                            Text(
                                text = "Time Control: ${room?.timeControl?.label ?: "..."} • Random Colors",
                                style = MaterialTheme.typography.labelLarge,
                                color = theme.accessibleAccentOn(theme.blue, theme.surface),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }

                        // Room Code Display
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = theme.surfaceVariant,
                            border = BorderStroke(1.5.dp, theme.chipLine),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 14.dp, horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "ROOM CODE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.surfaceMutedText,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = uiState.roomCode,
                                    style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 5.sp),
                                    color = theme.surfaceText,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.testTag("chess_lobby_room_code")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CartoonButton(
                                text = if (copiedFeedback) "Copied!" else "Copy Code",
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    clipboard?.setPrimaryClip(ClipData.newPlainText("Chess Room Code", uiState.roomCode))
                                    copiedFeedback = true
                                },
                                tag = "chess_lobby_copy_button",
                                icon = Icons.Filled.ContentCopy,
                                containerColor = theme.blue,
                                minHeight = 48.dp,
                                modifier = Modifier.weight(1f)
                            )

                            CartoonButton(
                                text = "Share",
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "Join my Chess match in Games for M! Room code: ${uiState.roomCode}"
                                        )
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(shareIntent, "Share Chess Room Code"))
                                    }
                                },
                                tag = "chess_lobby_share_button",
                                icon = Icons.Filled.Share,
                                containerColor = theme.green,
                                minHeight = 48.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        CartoonButton(
                            text = "Cancel & Leave",
                            onClick = leaveAction,
                            tag = "chess_lobby_cancel_button",
                            containerColor = theme.surfaceVariant,
                            contentColor = theme.surfaceText,
                            minHeight = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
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
