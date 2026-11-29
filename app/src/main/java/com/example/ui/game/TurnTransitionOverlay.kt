package com.example.ui.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.PlayerColor
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow

const val TURN_TRANSITION_DELAY_MS: Long = 2_000L

/**
 * UI state for the clear turn-transition overlay shown during the 2-second delay
 * before control passes to the next player so everyone can read the dice result.
 */
data class TurnTransitionBannerState(
    val currentPlayerName: String,
    val currentPlayerColor: PlayerColor,
    val diceValues: List<Int>,
    val reasonText: String,
    val nextPlayerName: String,
    val nextPlayerColor: PlayerColor,
    val isTripleSix: Boolean = false,
    val durationMs: Long = TURN_TRANSITION_DELAY_MS,
    val triggerKey: Int
)

/**
 * Always-visible compact active-player header chip displayed above the board so the
 * current player's name (and landed dice values, when rolled) are immediately readable.
 */
@Composable
fun CurrentPlayerTurnBadge(
    playerName: String,
    playerColor: PlayerColor,
    rolledDice: List<Int>,
    isRolling: Boolean,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val accent = theme.playerColor(playerColor)
    val accentSoft = theme.playerPalette(playerColor).highlight

    Surface(
        modifier = modifier
            .ludoShadow(theme.cardShadow, 999.dp)
            .testTag("current_player_turn_badge")
            .semantics {
                contentDescription = "$playerName's turn"
            },
        shape = RoundedCornerShape(999.dp),
        color = theme.surface,
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .border(2.dp, accentSoft, CircleShape)
            )
            Text(
                text = "$playerName's Turn",
                fontFamily = theme.font,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = theme.surfaceText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp)
            )
            if (!isRolling && rolledDice.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = rolledDice.joinToString(" · "),
                        fontFamily = theme.font,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent
                    )
                }
            }
        }
    }
}

/**
 * Clear, high-contrast centered board overlay shown for 2 seconds before switching
 * to the next player's turn. Displays the current player's name, crisp visual dice
 * faces of the rolled result, why the turn ended, who is up next, and a smooth
 * 2-second countdown progress bar.
 */
@Composable
fun TurnTransitionOverlay(
    banner: TurnTransitionBannerState?,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val graphics = com.example.data.LocalGraphicsConfig.current
    val fadeMs = graphics.scaleInt(180, minMs = 60)

    AnimatedVisibility(
        visible = banner != null,
        enter = fadeIn(animationSpec = tween(fadeMs)) + scaleIn(
            initialScale = 0.90f,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessMediumLow
            )
        ),
        exit = fadeOut(animationSpec = tween(fadeMs)) + scaleOut(
            targetScale = 0.94f,
            animationSpec = tween(fadeMs)
        ),
        modifier = modifier
    ) {
        if (banner != null) {
            val currentAccent = if (banner.isTripleSix) theme.red else theme.playerColor(banner.currentPlayerColor)
            val nextAccent = theme.playerColor(banner.nextPlayerColor)
            val progress = remember(banner.triggerKey) { Animatable(1f) }

            LaunchedEffect(banner.triggerKey) {
                progress.snapTo(1f)
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = banner.durationMs.coerceAtLeast(300L).toInt(),
                        easing = LinearEasing
                    )
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(min = 248.dp, max = 328.dp)
                        .ludoShadow(theme.cardShadow, 24.dp)
                        .testTag("turn_transition_overlay")
                        .semantics {
                            contentDescription = "${banner.currentPlayerName} rolled ${
                                banner.diceValues.joinToString(" and ")
                            }. ${banner.reasonText}. Next player: ${banner.nextPlayerName}."
                        },
                    shape = RoundedCornerShape(24.dp),
                    color = theme.surface.copy(alpha = 0.97f),
                    border = BorderStroke(2.dp, currentAccent.copy(alpha = 0.85f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Current player badge + name
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(currentAccent)
                                    .border(
                                        2.dp,
                                        theme.playerPalette(banner.currentPlayerColor).highlight,
                                        CircleShape
                                    )
                            )
                            Text(
                                text = banner.currentPlayerName,
                                fontFamily = theme.font,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = theme.surfaceText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Large crisp dice faces so the rolled result is unmistakable
                        if (banner.diceValues.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.testTag("turn_transition_dice_row")
                            ) {
                                banner.diceValues.take(3).forEach { dieVal ->
                                    MiniOverlayDieFace(
                                        value = dieVal,
                                        accentColor = currentAccent,
                                        size = 46.dp
                                    )
                                }
                            }
                        }

                        // Clear reason text ("No 6!", "No legal moves!", "3 sixes – turn lost!", "Turn complete")
                        Text(
                            text = banner.reasonText,
                            fontFamily = theme.font,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (banner.isTripleSix) theme.red else theme.surfaceText,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Next player pill
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = theme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = nextAccent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Next:",
                                    fontFamily = theme.font,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = theme.surfaceMutedText
                                )
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(nextAccent)
                                )
                                Text(
                                    text = banner.nextPlayerName,
                                    fontFamily = theme.font,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = theme.surfaceText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Smooth 2-second visual delay bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(theme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(nextAccent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniOverlayDieFace(
    value: Int,
    accentColor: Color,
    size: Dp
) {
    val theme = LocalLudoTheme.current
    val faceColor = theme.dieFace
    val pipColor = if (value == 6) accentColor else theme.pip

    Surface(
        modifier = Modifier
            .size(size)
            .ludoShadow(theme.dieShadow, 12.dp),
        shape = RoundedCornerShape(12.dp),
        color = faceColor,
        border = BorderStroke(1.8.dp, accentColor.copy(alpha = 0.55f))
    ) {
        if (value in 1..6) {
            Canvas(modifier = Modifier.size(size)) {
                val r = this.size.minDimension * 0.095f
                val left = this.size.width * 0.27f
                val midX = this.size.width * 0.5f
                val right = this.size.width * 0.73f
                val top = this.size.height * 0.27f
                val midY = this.size.height * 0.5f
                val bottom = this.size.height * 0.73f

                val pips = when (value) {
                    1 -> listOf(Offset(midX, midY))
                    2 -> listOf(Offset(left, top), Offset(right, bottom))
                    3 -> listOf(Offset(left, top), Offset(midX, midY), Offset(right, bottom))
                    4 -> listOf(
                        Offset(left, top), Offset(right, top),
                        Offset(left, bottom), Offset(right, bottom)
                    )
                    5 -> listOf(
                        Offset(left, top), Offset(right, top),
                        Offset(midX, midY),
                        Offset(left, bottom), Offset(right, bottom)
                    )
                    else -> listOf(
                        Offset(left, top), Offset(right, top),
                        Offset(left, midY), Offset(right, midY),
                        Offset(left, bottom), Offset(right, bottom)
                    )
                }
                pips.forEach { pt ->
                    drawCircle(color = pipColor, radius = r, center = pt)
                }
            }
        } else {
            // Supports doubled Magic dice values (e.g. 8, 10, 12)
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = value.toString(),
                    fontFamily = theme.font,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor
                )
            }
        }
    }
}
