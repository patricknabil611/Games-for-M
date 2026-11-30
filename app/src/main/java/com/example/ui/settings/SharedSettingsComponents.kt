package com.example.ui.settings

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonCard
import com.example.ui.theme.AllLudoThemes
import com.example.ui.theme.BaseCornerStyle
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.LudoTheme
import com.example.ui.theme.LudoThemeId
import com.example.ui.theme.ludoShadow
import kotlin.math.roundToInt

@Composable
fun ThemePickerSection(
    selectedThemeId: LudoThemeId,
    onSelectTheme: (LudoThemeId) -> Unit
) {
    val activeTheme = LocalLudoTheme.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_theme_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Palette,
                contentDescription = null,
                tint = activeTheme.accessibleAccentOn(activeTheme.blue, activeTheme.bg),
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Theme",
                style = MaterialTheme.typography.titleLarge,
                color = activeTheme.text,
                fontWeight = FontWeight.Bold
            )
        }

        val rows = AllLudoThemes.chunked(2)
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEach { candidate ->
                    ThemePreviewCard(
                        previewTheme = candidate,
                        selected = candidate.id == selectedThemeId,
                        activeTheme = activeTheme,
                        onClick = { onSelectTheme(candidate.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    previewTheme: LudoTheme,
    selected: Boolean,
    activeTheme: LudoTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor by animateColorAsState(
        targetValue = if (selected) activeTheme.blue else activeTheme.chipLine,
        animationSpec = tween(250),
        label = "themeCardBorder"
    )
    val shape = RoundedCornerShape(18.dp)

    Surface(
        modifier = modifier
            .ludoShadow(activeTheme.cardShadow, 18.dp)
            .clip(shape)
            .border(
                width = if (selected) 2.5.dp else 1.dp,
                color = borderColor,
                shape = shape
            )
            .clickable(onClick = onClick)
            .testTag("theme_card_${previewTheme.id.name.lowercase()}"),
        shape = shape,
        color = activeTheme.surface
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.22f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(previewTheme.bg),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp)
                ) {
                    val boardSide = size.minDimension
                    val left = (size.width - boardSide) / 2f
                    val top = (size.height - boardSide) / 2f
                    val framePad = if (previewTheme.frame != null) boardSide * 0.06f else 0f

                    previewTheme.frame?.let { frameColor ->
                        drawRoundRect(
                            color = frameColor,
                            topLeft = Offset(left, top),
                            size = Size(boardSide, boardSide),
                            cornerRadius = CornerRadius(boardSide * 0.14f)
                        )
                    }

                    val innerLeft = left + framePad
                    val innerTop = top + framePad
                    val innerSide = boardSide - framePad * 2f

                    drawRoundRect(
                        color = previewTheme.board,
                        topLeft = Offset(innerLeft, innerTop),
                        size = Size(innerSide, innerSide),
                        cornerRadius = CornerRadius(innerSide * 0.11f)
                    )

                    val cell = innerSide / 7f

                    for (r in 0..6) {
                        for (c in 0..6) {
                            val inCross = r in 2..4 || c in 2..4
                            if (!inCross) continue
                            val cx = innerLeft + c * cell
                            val cy = innerTop + r * cell
                            val fill = when {
                                r == 3 && c in 1..2 -> previewTheme.red
                                c == 3 && r in 1..2 -> previewTheme.green
                                r == 3 && c in 4..5 -> previewTheme.yellow
                                c == 3 && r in 4..5 -> previewTheme.blue
                                r == 3 && c == 3 -> previewTheme.crownIcon
                                else -> previewTheme.cell
                            }
                            drawRect(
                                color = fill,
                                topLeft = Offset(cx, cy),
                                size = Size(cell, cell)
                            )
                            drawRect(
                                color = previewTheme.gridLine,
                                topLeft = Offset(cx, cy),
                                size = Size(cell, cell),
                                style = Stroke(width = 0.75.dp.toPx())
                            )
                        }
                    }

                    val corners = listOf(
                        Triple(0f, 0f, previewTheme.red),
                        Triple(5f * cell, 0f, previewTheme.green),
                        Triple(5f * cell, 5f * cell, previewTheme.yellow),
                        Triple(0f, 5f * cell, previewTheme.blue)
                    )
                    val baseSize = cell * 2f
                    corners.forEach { (dx, dy, color) ->
                        val baseFill = if (previewTheme.baseStyle == BaseCornerStyle.TINT) {
                            color.copy(alpha = 0.18f)
                        } else {
                            color
                        }
                        drawRoundRect(
                            color = baseFill,
                            topLeft = Offset(innerLeft + dx, innerTop + dy),
                            size = Size(baseSize, baseSize),
                            cornerRadius = CornerRadius(baseSize * 0.18f)
                        )
                        val pad = baseSize * 0.22f
                        drawRoundRect(
                            color = previewTheme.baseInner,
                            topLeft = Offset(innerLeft + dx + pad, innerTop + dy + pad),
                            size = Size(baseSize - pad * 2f, baseSize - pad * 2f),
                            cornerRadius = CornerRadius(baseSize * 0.14f)
                        )
                    }

                    val tokenR = cell * 0.38f
                    val t1 = Offset(innerLeft + 2.5f * cell, innerTop + 1.5f * cell)
                    val t2 = Offset(innerLeft + 4.5f * cell, innerTop + 4.5f * cell)
                    listOf(t1 to previewTheme.red, t2 to previewTheme.blue).forEach { (center, col) ->
                        drawCircle(color = previewTheme.tokenEdge, radius = tokenR, center = center)
                        drawCircle(color = col, radius = tokenR * 0.78f, center = center)
                        drawCircle(color = Color.White.copy(alpha = 0.5f), radius = tokenR * 0.28f, center = center)
                    }
                }

                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(activeTheme.blue),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected theme",
                            tint = activeTheme.contrastingTextOn(activeTheme.blue),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Text(
                text = previewTheme.displayName,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = previewTheme.font,
                    fontSize = 14.sp
                ),
                color = activeTheme.surfaceText,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
        }
    }
}

@Composable
fun SettingAudioCard(
    iconForLevel: (Boolean, Float) -> ImageVector,
    iconTint: Color,
    sliderAccent: Color,
    title: String,
    subtitle: String,
    volumeLabel: String,
    checked: Boolean,
    volume: Float,
    onCheckedChange: (Boolean) -> Unit,
    onVolumeLiveChange: (Float) -> Unit,
    onVolumeCommit: (Float) -> Unit,
    toggleTag: String,
    sliderTag: String
) {
    val theme = LocalLudoTheme.current
    val displayedTarget = if (checked) volume.coerceIn(0f, 1f) else 0f
    var sliderPosition by remember { mutableFloatStateOf(displayedTarget) }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(displayedTarget, isDragging) {
        if (!isDragging) {
            sliderPosition = displayedTarget
        }
    }

    val effectiveChecked = if (isDragging) sliderPosition > 0f else checked
    val percent = (sliderPosition * 100f).roundToInt().coerceIn(0, 100)
    val mutedLabel = stringResource(R.string.settings_volume_muted)
    val badgeText = if (percent == 0) mutedLabel else "$percent%"
    val activeIcon = iconForLevel(effectiveChecked, sliderPosition)

    CartoonCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(iconTint.copy(alpha = if (effectiveChecked && percent > 0) 0.16f else 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = activeIcon,
                        contentDescription = null,
                        tint = if (effectiveChecked && percent > 0) iconTint else theme.surfaceMutedText,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = theme.surfaceText
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = theme.surfaceMutedText
                    )
                }

                Switch(
                    checked = effectiveChecked,
                    onCheckedChange = { nextChecked ->
                        isDragging = false
                        onCheckedChange(nextChecked)
                    },
                    modifier = Modifier.testTag(toggleTag),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = theme.contrastingTextOn(theme.green),
                        checkedTrackColor = theme.green,
                        uncheckedThumbColor = theme.surface,
                        uncheckedTrackColor = theme.timerTrack
                    )
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = theme.surfaceVariant,
                border = BorderStroke(1.dp, theme.chipLine)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = volumeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = theme.surfaceMutedText,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (percent > 0) sliderAccent.copy(alpha = 0.14f) else theme.timerTrack
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (percent > 0) sliderAccent else theme.surfaceMutedText,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .widthIn(min = 50.dp)
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeMute,
                            contentDescription = null,
                            tint = theme.surfaceMutedText,
                            modifier = Modifier.size(18.dp)
                        )

                        Slider(
                            value = sliderPosition,
                            onValueChange = { next ->
                                val clamped = next.coerceIn(0f, 1f)
                                isDragging = true
                                sliderPosition = clamped
                                onVolumeLiveChange(clamped)
                            },
                            onValueChangeFinished = {
                                isDragging = false
                                onVolumeCommit(sliderPosition)
                            },
                            valueRange = 0f..1f,
                            modifier = Modifier
                                .weight(1f)
                                .testTag(sliderTag)
                                .semantics {
                                    contentDescription = "$volumeLabel $badgeText"
                                },
                            colors = SliderDefaults.colors(
                                thumbColor = sliderAccent,
                                activeTrackColor = sliderAccent,
                                inactiveTrackColor = theme.timerTrack
                            )
                        )

                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = if (percent > 0) sliderAccent else theme.surfaceMutedText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val theme = LocalLudoTheme.current
    CartoonCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = theme.surfaceText
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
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
}

@Composable
fun AboutGamesForMCard(
    onOpenChangelog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val accent = theme.accessibleAccentOn(theme.blue, theme.surface)

    CartoonCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.about_app_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = theme.surfaceText
                    )
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = theme.surfaceMutedText
                    )
                }
            }

            CartoonButton(
                text = "Release Notes",
                onClick = onOpenChangelog,
                tag = "settings_changelog_button",
                icon = Icons.Filled.Info,
                containerColor = theme.surfaceVariant,
                contentColor = theme.surfaceText,
                minHeight = 48.dp,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun ChangelogDialog(
    onDismiss: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val blueOnSurface = theme.accessibleAccentOn(theme.blue, theme.surface)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, theme.chipLine),
            modifier = Modifier
                .fillMaxWidth()
                .ludoShadow(theme.cardShadow, 24.dp)
                .testTag("changelog_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Release Notes",
                    style = MaterialTheme.typography.headlineSmall,
                    color = theme.surfaceText,
                    fontWeight = FontWeight.ExtraBold
                )

                ReleaseNoteCard(
                    version = "Version 28.05.92.18",
                    accentColor = blueOnSurface,
                    highlightTitle = true,
                    bullets = listOf(
                        "Welcome to Games for M: Choose a Game hub with Ludo and full Chess, Last Played highlight, Switch Game navigation, and the new Crowned M app icon.",
                        "Full Chess Suite: Standard chess rules (castling, en passant, promotion, checkmate, stalemate, threefold repetition, 50-move rule, insufficient material), Pass & Play with auto-flip, vs Bot (Easy / Medium / Hard), 7 board themes, 3 piece sets, time controls, Online rooms & matchmaking, and a Chess Leaderboard tab.",
                        "Independent Game Settings: Ludo and Chess each have their own Graphics Quality, Refresh Rate, Animation Speed, Effects/Glow, Sound, and Vibration settings saved separately."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.17",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Independent Tokens Only: Removed token pairing (Joint Tokens) and Blockade walls — tokens sharing a square always stay separate and move individually.",
                        "Streamlined Mode Lineup: Removed Blockades mode and updated Bomber mode to feature Magic items, Arrow shortcuts, and Chaos events."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.16",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "High Refresh Rate (60 / 90 / 120Hz): Automatically detects your display's refresh rates with time-based animations and an optional live FPS counter.",
                        "Graphics Upgrade & Settings: Added Graphics Quality presets (Low / Balanced / High / Ultra), Animation Speed (Slow / Normal / Fast), Board Depth & Shadows, Neon Token Glow & Move Trails, Enhanced Capture Sparks, Lit 3D Dice with bounce, Subtle Animated Background, and Battery Saver."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.15",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Streamlined Mode Selection: Removed Master mode to keep the mode lineup cleaner."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.14",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "New \"Bomber\" Game Mode: Classic 4-token Ludo rules loaded with Magic items (Rockets, Double Dice, Golden 6, Shields & Bomb Traps), curved Arrow Shortcuts, and wild Chaos Events every 3 rounds!"
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.13",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Bottom-Anchored Player Perspective: The board, player card, and dice tray orient automatically so your color sits at the bottom-left corner for one-thumb reach.",
                        "1v1 Color Selection: Pick Red, Blue, Yellow, or Green for your seat in both local and online 1v1 matches."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.12",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Clear Turn Transition Overlay & 2-Second Delay: Centered turn-transition card displaying the current player's name, rolled dice faces, turn-end reason, next player badge, and a 2-second progress bar before switching turns.",
                        "Always-Visible Active Player Turn Badge across both local and online matches."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.11",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Robust Turn-Management State Machine & Watchdog: Automatically detects and recovers from any stuck roll, move, reveal, or invalid phase.",
                        "Deterministic Turn Timer with 3-tier online timeout failover."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.10",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Fixed Mid-Game Freeze & Stuck Timer in 1v1 and added clear 2.5s roll reveal banners."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.9",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Exact Two-Dice & Bonus Roll Flow, unique die slot IDs, saved-state repair, and crash recovery."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.8",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Two-Dice Turns, Bonus Single Die & 3-Sixes Counter, Double Dice Power-Up, and Step-by-Step Game Setup."
                    )
                )

                ReleaseNoteCard(
                    version = "v28.05.92.7",
                    accentColor = blueOnSurface,
                    bullets = listOf(
                        "Four Visual Themes: Arcade Light, Candy Pop, Night Arcade, and Royal Lounge with instant cross-fade switching.",
                        "Borderless Square Board & External Player Cards with countdown rings and gliding dice."
                    )
                )

                CartoonButton(
                    text = "Close",
                    onClick = onDismiss,
                    tag = "changelog_close_button",
                    minHeight = 48.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ReleaseNoteCard(
    version: String,
    accentColor: Color,
    bullets: List<String>,
    highlightTitle: Boolean = false
) {
    val theme = LocalLudoTheme.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = theme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = version,
                style = MaterialTheme.typography.titleMedium,
                color = accentColor,
                fontWeight = if (highlightTitle) FontWeight.ExtraBold else FontWeight.Bold
            )
            bullets.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.surfaceText
                )
            }
        }
    }
}
