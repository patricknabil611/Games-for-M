package com.example.chess.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.chess.data.ChessPieceSet
import com.example.chess.engine.ChessColor
import com.example.chess.engine.ChessEndReason
import com.example.chess.engine.ChessGameStatus
import com.example.chess.engine.ChessPiece
import com.example.chess.engine.PieceType
import com.example.data.LocalGraphicsConfig
import com.example.ui.components.CartoonButton
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow

@Composable
fun PawnPromotionDialog(
    color: ChessColor,
    pieceSet: ChessPieceSet,
    onSelectPiece: (PieceType) -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, theme.chipLine),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 24.dp)
                .testTag("chess_promotion_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Promote Pawn",
                    style = MaterialTheme.typography.headlineSmall,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Choose a piece for ${color.displayName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = theme.surfaceMutedText
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PieceType.PROMOTION_CHOICES.forEach { choice ->
                        val shape = RoundedCornerShape(16.dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .border(1.5.dp, theme.blue.copy(alpha = 0.45f), shape)
                                .clickable { onSelectPiece(choice) }
                                .testTag("chess_promo_${choice.name.lowercase()}"),
                            shape = shape,
                            color = theme.surfaceVariant
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ChessPieceIcon(
                                    piece = ChessPiece(color, choice),
                                    pieceSet = pieceSet,
                                    showGlow = graphics.tokenGlowEnabled,
                                    showShadow = graphics.boardDepthEnabled,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = choice.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = theme.surfaceText,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChessDrawOfferDialog(
    offeringPlayerName: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val blueOnSurface = theme.accessibleAccentOn(theme.blue, theme.surface)

    Dialog(onDismissRequest = onDecline) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, theme.chipLine),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 24.dp)
                .testTag("chess_draw_offer_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(theme.blue.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Handshake,
                        contentDescription = null,
                        tint = blueOnSurface,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Text(
                    text = "Draw Offered",
                    style = MaterialTheme.typography.headlineSmall,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "$offeringPlayerName is offering a draw. Do you accept?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = theme.surfaceMutedText,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CartoonButton(
                        text = "Decline",
                        onClick = onDecline,
                        tag = "chess_draw_decline_button",
                        containerColor = theme.surfaceVariant,
                        contentColor = theme.surfaceText,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CartoonButton(
                        text = "Accept",
                        onClick = onAccept,
                        tag = "chess_draw_accept_button",
                        containerColor = theme.green,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun ChessResignConfirmDialog(
    playerName: String,
    onConfirmResign: () -> Unit,
    onCancel: () -> Unit
) {
    val theme = LocalLudoTheme.current

    Dialog(onDismissRequest = onCancel) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, theme.chipLine),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 24.dp)
                .testTag("chess_resign_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(theme.red.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Flag,
                        contentDescription = null,
                        tint = theme.red,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Text(
                    text = "Resign Match?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "Resign as $playerName? Your opponent will win this game.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = theme.surfaceMutedText,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CartoonButton(
                        text = "Cancel",
                        onClick = onCancel,
                        tag = "chess_resign_cancel_button",
                        containerColor = theme.surfaceVariant,
                        contentColor = theme.surfaceText,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                    CartoonButton(
                        text = "Resign",
                        onClick = onConfirmResign,
                        tag = "chess_resign_confirm_button",
                        containerColor = theme.red,
                        minHeight = 48.dp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
fun ChessGameOverDialog(
    status: ChessGameStatus.Finished,
    whiteName: String,
    blackName: String,
    totalMoves: Int,
    rematchButtonLabel: String = "Rematch",
    rematchEnabled: Boolean = true,
    onRematchClick: () -> Unit,
    onBackToMenuClick: () -> Unit,
    onInspectBoardClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val isDraw = status.winner == null
    val headline = when (status.winner) {
        ChessColor.WHITE -> "$whiteName Wins!"
        ChessColor.BLACK -> "$blackName Wins!"
        null -> "Draw"
    }
    val subReason = when (status.reason) {
        ChessEndReason.CHECKMATE -> "by Checkmate"
        ChessEndReason.STALEMATE -> "by Stalemate"
        ChessEndReason.THREEFOLD_REPETITION -> "by Threefold Repetition"
        ChessEndReason.FIFTY_MOVE_RULE -> "by 50-Move Rule"
        ChessEndReason.INSUFFICIENT_MATERIAL -> "by Insufficient Material"
        ChessEndReason.DRAW_AGREEMENT -> "by Mutual Agreement"
        ChessEndReason.RESIGNATION -> "by Resignation"
        ChessEndReason.TIMEOUT -> "on Time"
        ChessEndReason.OPPONENT_DISCONNECTED -> "Opponent Disconnected"
    }
    val accent = if (isDraw) theme.blue else theme.yellow
    val accentOnCard = theme.accessibleAccentOn(accent, theme.surface)
    val badgeBg = lerp(theme.surface, accent, if (theme.isDarkSurface) 0.24f else 0.16f)

    Dialog(onDismissRequest = onInspectBoardClick) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = theme.surface,
            border = BorderStroke(2.dp, accent.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 28.dp)
                .testTag("chess_game_over_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isDraw) Icons.Filled.Handshake else Icons.Filled.EmojiEvents,
                        contentDescription = null,
                        tint = accentOnCard,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = headline,
                    style = MaterialTheme.typography.headlineMedium,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("chess_result_headline")
                )

                Spacer(Modifier.height(6.dp))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg
                ) {
                    Text(
                        text = subReason,
                        style = MaterialTheme.typography.labelLarge,
                        color = accentOnCard,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 5.dp)
                            .testTag("chess_result_reason")
                    )
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "$whiteName (White) vs $blackName (Black) • $totalMoves moves",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.surfaceMutedText,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(20.dp))

                CartoonButton(
                    text = rematchButtonLabel,
                    onClick = onRematchClick,
                    tag = "chess_rematch_button",
                    icon = Icons.Filled.Refresh,
                    containerColor = theme.green,
                    enabled = rematchEnabled,
                    minHeight = 52.dp,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                CartoonButton(
                    text = "Back to Menu",
                    onClick = onBackToMenuClick,
                    tag = "chess_back_to_menu_button",
                    containerColor = theme.primaryActionBg,
                    contentColor = theme.onPrimaryAction,
                    minHeight = 50.dp,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                CartoonButton(
                    text = "View Final Board",
                    onClick = onInspectBoardClick,
                    tag = "chess_inspect_board_button",
                    icon = Icons.Filled.Visibility,
                    containerColor = theme.surfaceVariant,
                    contentColor = theme.surfaceText,
                    minHeight = 48.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
