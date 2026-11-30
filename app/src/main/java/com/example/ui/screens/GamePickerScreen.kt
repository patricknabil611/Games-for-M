package com.example.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.GameId
import com.example.data.LocalGraphicsConfig
import com.example.ui.components.PlayerAvatarBadge
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.online.OnlineAuthUiState
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow

/**
 * Top-level "Choose a Game" screen shown after the splash screen.
 * Highlights the user's last played game without auto-opening it.
 */
@Composable
fun GamePickerScreen(
    authState: OnlineAuthUiState = OnlineAuthUiState(),
    lastPlayedGame: GameId? = null,
    onSelectLudo: () -> Unit,
    onSelectChess: () -> Unit,
    onAccountClick: () -> Unit = {}
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val signedInPillBg = lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.18f else 0.08f)
    val brandAccent = theme.accessibleAccentOn(theme.blue, theme.bg)

    // Subtle breathing glow for highlighted / neon artwork when glow is enabled.
    val glowAlpha = if (graphics.tokenGlowEnabled) {
        val transition = rememberInfiniteTransition(label = "pickerGlow")
        val anim by transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.42f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = graphics.scaleInt(2200, minMs = 900),
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pickerGlowPulse"
        )
        anim
    } else {
        0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("game_picker_screen")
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
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Bar: Account/Guest Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onAccountClick,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .ludoShadow(theme.cardShadow, 999.dp)
                            .testTag("picker_account_pill"),
                        shape = RoundedCornerShape(999.dp),
                        color = if (authState.isSignedInWithGoogle) signedInPillBg else theme.surface,
                        border = BorderStroke(
                            width = if (authState.isSignedInWithGoogle) 2.dp else 1.dp,
                            color = if (authState.isSignedInWithGoogle) theme.blue else theme.chipLine
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PlayerAvatarBadge(
                                avatar = authState.effectiveAvatar,
                                size = 28.dp,
                                contentDescription = stringResource(R.string.cd_player_avatar),
                                modifier = Modifier.testTag("picker_profile_avatar")
                            )
                            Text(
                                text = when {
                                    authState.isSignedInWithGoogle -> authState.effectiveNickname
                                    authState.guestProfile.guestModeActive -> "Guest: ${authState.guestProfile.nickname}"
                                    else -> stringResource(R.string.home_sign_in_badge)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = theme.surfaceText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                // Brand Badge + "Choose a Game" Header
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = lerp(theme.surface, theme.blue, if (theme.isDarkSurface) 0.16f else 0.08f),
                    border = BorderStroke(1.dp, theme.chipLine)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(theme.red))
                        Box(Modifier.size(7.dp).clip(CircleShape).background(theme.green))
                        Box(Modifier.size(7.dp).clip(CircleShape).background(theme.yellow))
                        Box(Modifier.size(7.dp).clip(CircleShape).background(theme.blue))
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.labelMedium,
                            color = brandAccent,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.picker_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = theme.text,
                    fontWeight = FontWeight.ExtraBold
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = stringResource(R.string.picker_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = theme.mutedText
                )

                Spacer(Modifier.height(24.dp))

                // Card 1: Ludo
                GameChoiceCard(
                    title = stringResource(R.string.game_ludo_title),
                    tagline = stringResource(R.string.game_ludo_tagline),
                    accentColor = theme.green,
                    isLastPlayed = lastPlayedGame == GameId.LUDO,
                    isComingSoon = false,
                    glowAlpha = glowAlpha,
                    showGlow = graphics.tokenGlowEnabled,
                    onClick = onSelectLudo,
                    tag = "game_card_ludo",
                    illustration = {
                        LudoGameEmblem(
                            showGlow = graphics.tokenGlowEnabled,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                )

                Spacer(Modifier.height(16.dp))

                // Card 2: Chess
                GameChoiceCard(
                    title = stringResource(R.string.game_chess_title),
                    tagline = stringResource(R.string.game_chess_tagline),
                    accentColor = theme.blue,
                    isLastPlayed = lastPlayedGame == GameId.CHESS,
                    isComingSoon = false,
                    glowAlpha = glowAlpha,
                    showGlow = graphics.tokenGlowEnabled,
                    onClick = onSelectChess,
                    tag = "game_card_chess",
                    illustration = {
                        ChessGameEmblem(
                            showGlow = graphics.tokenGlowEnabled,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                )

                Spacer(Modifier.height(28.dp))

                Text(
                    text = "Games for M • Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.mutedText
                )

                Spacer(Modifier.height(12.dp))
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
private fun GameChoiceCard(
    title: String,
    tagline: String,
    accentColor: Color,
    isLastPlayed: Boolean,
    isComingSoon: Boolean,
    glowAlpha: Float,
    showGlow: Boolean,
    onClick: () -> Unit,
    tag: String,
    illustration: @Composable () -> Unit
) {
    val theme = LocalLudoTheme.current
    val shape = RoundedCornerShape(26.dp)
    val cardBg = if (isLastPlayed) {
        lerp(theme.surface, accentColor, if (theme.isDarkSurface) 0.14f else 0.06f)
    } else {
        theme.surface
    }
    val borderColor = if (isLastPlayed) {
        accentColor.copy(alpha = 0.85f)
    } else {
        theme.chipLine
    }
    val borderWidth = if (isLastPlayed) 2.5.dp else 1.2.dp
    val accentOnCard = theme.accessibleAccentOn(accentColor, cardBg)
    val artBackdrop = lerp(theme.surfaceVariant, accentColor, if (theme.isDarkSurface) 0.16f else 0.09f)

    Box(modifier = Modifier.fillMaxWidth()) {
        // Soft outer neon glow aura when this card is the last played game
        if (isLastPlayed && showGlow && glowAlpha > 0f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = glowAlpha }
                    .clip(shape)
                    .border(5.dp, accentColor, shape)
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 26.dp)
                .clip(shape)
                .border(borderWidth, borderColor, shape)
                .clickable(onClick = onClick)
                .testTag(tag),
            shape = shape,
            color = cardBg
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Illustration showcase tile
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(artBackdrop)
                        .border(
                            width = 1.5.dp,
                            color = accentColor.copy(alpha = if (isLastPlayed) 0.55f else 0.25f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    illustration()
                }

                // Name, badge, tagline, CTA pill
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.ExtraBold
                        )

                        if (isLastPlayed) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accentColor.copy(alpha = if (theme.isDarkSurface) 0.26f else 0.16f),
                                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                                modifier = Modifier.testTag("${tag}_last_played_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = accentOnCard,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.picker_last_played_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = accentOnCard,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = tagline,
                        style = MaterialTheme.typography.bodyMedium,
                        color = theme.surfaceMutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(2.dp))

                    val pillBg = if (isComingSoon) {
                        theme.surfaceVariant
                    } else {
                        accentColor
                    }
                    val pillText = if (isComingSoon) {
                        accentOnCard
                    } else {
                        theme.contrastingTextOn(accentColor)
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = pillBg,
                        border = if (isComingSoon) BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)) else null
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isComingSoon) Icons.Filled.Schedule else Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = pillText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    if (isComingSoon) R.string.picker_coming_soon_badge
                                    else R.string.picker_play_cta
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = pillText,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Custom Night Arcade Ludo emblem: borderless 4-color mini grid, glowing tokens, and a crisp die.
 * Uses only [LocalLudoTheme] palette tokens so it adapts cleanly across all 4 themes.
 */
@Composable
fun LudoGameEmblem(
    showGlow: Boolean,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current

    Canvas(modifier = modifier) {
        val side = size.minDimension
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f

        // 4 vibrant corner quadrants
        val qSize = side * 0.36f
        val gap = side * 0.28f
        val radius = CornerRadius(side * 0.10f)

        val corners = listOf(
            Triple(left, top, theme.red),
            Triple(left + qSize + gap, top, theme.green),
            Triple(left + qSize + gap, top + qSize + gap, theme.yellow),
            Triple(left, top + qSize + gap, theme.blue)
        )

        corners.forEach { (cx, cy, color) ->
            if (showGlow) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = 0.30f),
                        1f to Color.Transparent
                    ),
                    radius = qSize * 0.85f,
                    center = Offset(cx + qSize * 0.5f, cy + qSize * 0.5f)
                )
            }
            drawRoundRect(
                color = color.copy(alpha = 0.22f),
                topLeft = Offset(cx, cy),
                size = Size(qSize, qSize),
                cornerRadius = radius
            )
            // Glowing neon token inside each quadrant
            val center = Offset(cx + qSize * 0.5f, cy + qSize * 0.5f)
            val tokenR = qSize * 0.34f
            drawCircle(color = theme.tokenEdge, radius = tokenR, center = center)
            drawCircle(color = color, radius = tokenR * 0.78f, center = center)
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = tokenR * 0.26f,
                center = Offset(center.x - tokenR * 0.22f, center.y - tokenR * 0.22f)
            )
        }

        // Center glowing die
        val dieSize = side * 0.40f
        val dieLeft = left + (side - dieSize) / 2f
        val dieTop = top + (side - dieSize) / 2f
        if (showGlow) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to theme.blue.copy(alpha = 0.26f),
                    1f to Color.Transparent
                ),
                radius = dieSize * 0.85f,
                center = Offset(size.width / 2f, size.height / 2f)
            )
        }
        drawRoundRect(
            color = theme.dieFace,
            topLeft = Offset(dieLeft, dieTop),
            size = Size(dieSize, dieSize),
            cornerRadius = CornerRadius(dieSize * 0.22f)
        )
        drawRoundRect(
            color = theme.chipLine,
            topLeft = Offset(dieLeft, dieTop),
            size = Size(dieSize, dieSize),
            cornerRadius = CornerRadius(dieSize * 0.22f),
            style = Stroke(width = 1.5.dp.toPx())
        )

        // 5 pips on the die
        val pipR = dieSize * 0.085f
        val o1 = dieSize * 0.26f
        val o2 = dieSize * 0.50f
        val o3 = dieSize * 0.74f
        val pips = listOf(
            Offset(dieLeft + o1, dieTop + o1),
            Offset(dieLeft + o3, dieTop + o1),
            Offset(dieLeft + o2, dieTop + o2),
            Offset(dieLeft + o1, dieTop + o3),
            Offset(dieLeft + o3, dieTop + o3)
        )
        pips.forEach { pt ->
            drawCircle(color = theme.pip, radius = pipR, center = pt)
        }
    }
}

/**
 * Custom Night Arcade Chess emblem: subtle glowing 4x4 checkerboard + stylized Chess King silhouette.
 * Uses only [LocalLudoTheme] palette tokens so it adapts cleanly across all 4 themes.
 */
@Composable
fun ChessGameEmblem(
    showGlow: Boolean,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current

    Canvas(modifier = modifier) {
        val side = size.minDimension
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f

        // Subtle 4x4 checkerboard backdrop
        val cell = side / 4f
        for (r in 0..3) {
            for (c in 0..3) {
                val isDarkSquare = (r + c) % 2 == 1
                val sqColor = if (isDarkSquare) {
                    theme.blue.copy(alpha = if (theme.isDarkSurface) 0.24f else 0.14f)
                } else {
                    theme.surface.copy(alpha = if (theme.isDarkSurface) 0.16f else 0.75f)
                }
                drawRoundRect(
                    color = sqColor,
                    topLeft = Offset(left + c * cell + 1f, top + r * cell + 1f),
                    size = Size(cell - 2f, cell - 2f),
                    cornerRadius = CornerRadius(cell * 0.16f)
                )
            }
        }

        // Soft neon halo behind the Chess King
        val cx = size.width / 2f
        val cy = size.height / 2f
        if (showGlow) {
            drawCircle(
                brush = Brush.radialGradient(
                    0f to theme.blue.copy(alpha = 0.34f),
                    0.6f to theme.yellow.copy(alpha = 0.14f),
                    1f to Color.Transparent
                ),
                radius = side * 0.48f,
                center = Offset(cx, cy)
            )
        }

        // Stylized Chess King piece (cross + crown + tapered body + base)
        val pieceFill = theme.blue
        val pieceHighlight = theme.yellow
        val outlineColor = theme.tokenEdge

        // Cross at top of crown
        val crossTopY = top + side * 0.10f
        val crossBotY = top + side * 0.26f
        val crossMidY = top + side * 0.17f
        val crossHalfW = side * 0.08f
        drawLine(
            color = pieceHighlight,
            start = Offset(cx, crossTopY),
            end = Offset(cx, crossBotY),
            strokeWidth = side * 0.06f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = pieceHighlight,
            start = Offset(cx - crossHalfW, crossMidY),
            end = Offset(cx + crossHalfW, crossMidY),
            strokeWidth = side * 0.055f,
            cap = StrokeCap.Round
        )

        // Crown & body path
        val kingPath = Path().apply {
            // Crown top flare
            moveTo(cx - side * 0.22f, top + side * 0.33f)
            quadraticTo(cx, top + side * 0.22f, cx + side * 0.22f, top + side * 0.33f)
            // Taper inward to collar
            lineTo(cx + side * 0.14f, top + side * 0.50f)
            // Taper outward to lower body
            lineTo(cx + side * 0.24f, top + side * 0.76f)
            lineTo(cx - side * 0.24f, top + side * 0.76f)
            lineTo(cx - side * 0.14f, top + side * 0.50f)
            close()
        }
        drawPath(path = kingPath, color = pieceFill)
        drawPath(
            path = kingPath,
            color = outlineColor,
            style = Stroke(width = 2.dp.toPx())
        )

        // Collar ring
        drawRoundRect(
            color = pieceHighlight,
            topLeft = Offset(cx - side * 0.17f, top + side * 0.48f),
            size = Size(side * 0.34f, side * 0.065f),
            cornerRadius = CornerRadius(side * 0.03f)
        )

        // Pedestal base
        drawRoundRect(
            color = pieceFill,
            topLeft = Offset(cx - side * 0.30f, top + side * 0.76f),
            size = Size(side * 0.60f, side * 0.13f),
            cornerRadius = CornerRadius(side * 0.065f)
        )
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(cx - side * 0.30f, top + side * 0.76f),
            size = Size(side * 0.60f, side * 0.13f),
            cornerRadius = CornerRadius(side * 0.065f),
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
