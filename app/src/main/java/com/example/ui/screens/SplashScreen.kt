package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.LocalGraphicsConfig
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    val scale = remember { Animatable(0.75f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, tween(graphics.scaleInt(340, minMs = 180)))
        scale.animateTo(1f, spring(dampingRatio = 0.58f, stiffness = 360f))
        delay(graphics.scaleInt(1150, minMs = 650).toLong())
        onSplashFinished()
    }

    val titleColor = theme.accessibleAccentOn(theme.blue, theme.bg)
    val badgeBg = lerp(theme.surface, theme.yellow, if (theme.isDarkSurface) 0.22f else 0.16f)
    val ludoTileBg = lerp(theme.surfaceVariant, theme.green, if (theme.isDarkSurface) 0.16f else 0.08f)
    val chessTileBg = lerp(theme.surfaceVariant, theme.blue, if (theme.isDarkSurface) 0.16f else 0.08f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSplashFinished
            )
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        AnimatedAmbientBackground(enabled = graphics.animatedBackgroundEnabled)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .safeDrawingPadding()
                .padding(24.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value
                }
        ) {
            // Multi-game Night Arcade Emblem Card (Ludo + Chess)
            Box(
                modifier = Modifier
                    .ludoShadow(theme.cardShadow, 32.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(theme.surface)
                    .border(2.dp, theme.chipLine, RoundedCornerShape(32.dp))
                    .padding(18.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(ludoTileBg)
                            .border(1.5.dp, theme.green.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LudoGameEmblem(
                            showGlow = graphics.tokenGlowEnabled,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(92.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(chessTileBg)
                            .border(1.5.dp, theme.blue.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ChessGameEmblem(
                            showGlow = graphics.tokenGlowEnabled,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displayLarge,
                color = titleColor,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .ludoShadow(theme.cardShadow, 999.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(badgeBg)
                    .border(1.dp, theme.chipLine, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.splash_tagline),
                    style = MaterialTheme.typography.titleMedium,
                    color = theme.surfaceText,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                text = "Tap anywhere to start",
                style = MaterialTheme.typography.labelMedium,
                color = theme.mutedText
            )
        }
    }
}
