package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.data.AnimationSpeed
import com.example.data.AppSettings
import com.example.data.FrameRateOption
import com.example.data.GraphicsQuality
import com.example.data.LocalGraphicsConfig
import com.example.diagnostics.DebugRollOverride
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonCard
import com.example.ui.components.CartoonIconButton
import com.example.ui.graphics.AnimatedAmbientBackground
import com.example.ui.graphics.DisplayCapabilities
import com.example.ui.graphics.FpsCounterOverlay
import com.example.ui.settings.AboutGamesForMCard
import com.example.ui.settings.ChangelogDialog
import com.example.ui.settings.GraphicsSettingsSection
import com.example.ui.settings.SettingAudioCard
import com.example.ui.settings.SettingToggleRow
import com.example.ui.settings.ThemePickerSection
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.LudoThemeId

/**
 * Complete Ludo Settings screen (reachable from Ludo Home and the Ludo in-match pause menu).
 * Stores and controls Ludo-only Theme, Graphics, Animation, Sound, Vibration, and Tutorial settings.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    displayCapabilities: DisplayCapabilities,
    onSelectTheme: (LudoThemeId) -> Unit,
    onSelectGraphicsQuality: (GraphicsQuality) -> Unit,
    onSelectFrameRate: (FrameRateOption) -> Unit,
    onSelectAnimationSpeed: (AnimationSpeed) -> Unit,
    onToggleBoardDepth: (Boolean) -> Unit,
    onToggleTokenGlow: (Boolean) -> Unit,
    onToggleParticleEffects: (Boolean) -> Unit,
    onToggleDice3D: (Boolean) -> Unit,
    onToggleAnimatedBackground: (Boolean) -> Unit,
    onToggleBatterySaver: (Boolean) -> Unit,
    onToggleShowFps: (Boolean) -> Unit,
    onToggleSoundEffects: (Boolean) -> Unit,
    onSoundEffectsVolumeLiveChange: (Float) -> Unit,
    onSoundEffectsVolumeCommit: (Float) -> Unit,
    onToggleVibration: (Boolean) -> Unit,
    onReplayTutorialClick: () -> Unit = {},
    onBackClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val graphics = LocalGraphicsConfig.current
    var showChangelog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBackClick)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .testTag("settings_screen")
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
                        modifier = Modifier.testTag("settings_back_button")
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.settings_ludo_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = theme.text,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Theme, graphics, audio & tutorial",
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.mutedText
                        )
                    }
                }

                // Ludo-only: Visual Theme Picker
                ThemePickerSection(
                    selectedThemeId = settings.themeId,
                    onSelectTheme = onSelectTheme
                )

                // Ludo Graphics, Refresh Rate, Animation Speed, Effects, Battery & FPS
                GraphicsSettingsSection(
                    graphicsState = settings.toGraphicsSettingsState(),
                    displayCapabilities = displayCapabilities,
                    onSelectQuality = onSelectGraphicsQuality,
                    onSelectFrameRate = onSelectFrameRate,
                    onSelectAnimationSpeed = onSelectAnimationSpeed,
                    onToggleBoardDepth = onToggleBoardDepth,
                    onToggleTokenGlow = onToggleTokenGlow,
                    onToggleParticleEffects = onToggleParticleEffects,
                    onToggleDice3D = onToggleDice3D,
                    onToggleAnimatedBackground = onToggleAnimatedBackground,
                    onToggleBatterySaver = onToggleBatterySaver,
                    onToggleShowFps = onToggleShowFps,
                    showDice3D = true,
                    isChess = false
                )

                // Ludo Sound Effects (toggle + live volume slider)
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
                    subtitle = stringResource(R.string.settings_sound_effects_desc),
                    volumeLabel = stringResource(R.string.settings_sound_effects_volume),
                    checked = settings.soundEffectsEnabled,
                    volume = settings.soundEffectsVolume,
                    onCheckedChange = onToggleSoundEffects,
                    onVolumeLiveChange = onSoundEffectsVolumeLiveChange,
                    onVolumeCommit = onSoundEffectsVolumeCommit,
                    toggleTag = "toggle_sound_effects",
                    sliderTag = "slider_sound_effects_volume"
                )

                // Ludo Vibration
                SettingToggleRow(
                    icon = Icons.Filled.Vibration,
                    iconTint = theme.accessibleAccentOn(theme.green, theme.surface),
                    title = stringResource(R.string.settings_vibration),
                    subtitle = stringResource(R.string.settings_vibration_desc),
                    checked = settings.vibrationEnabled,
                    onCheckedChange = onToggleVibration,
                    tag = "toggle_vibration"
                )

                // Ludo-Specific: Replay Interactive Tutorial Card
                CartoonCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val accent = theme.accessibleAccentOn(theme.blue, theme.surface)
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.School,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_tutorial_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = theme.surfaceText
                                )
                                Text(
                                    text = stringResource(R.string.settings_tutorial_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = theme.surfaceMutedText
                                )
                            }
                        }

                        CartoonButton(
                            text = stringResource(R.string.settings_replay_tutorial),
                            onClick = onReplayTutorialClick,
                            tag = "settings_replay_tutorial_button",
                            icon = Icons.Filled.School,
                            minHeight = 48.dp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                AboutGamesForMCard(onOpenChangelog = { showChangelog = true })

                if (BuildConfig.DEBUG) {
                    DebugForceRollCard()
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = "Version ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = theme.mutedText,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("ludo_settings_version_text")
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
private fun DebugForceRollCard() {
    val theme = LocalLudoTheme.current
    val blueOnSurface = theme.accessibleAccentOn(theme.blue, theme.surface)
    val queuedDice by DebugRollOverride.queuedDiceFlow.collectAsStateWithLifecycle()
    var inputText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }

    CartoonCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_debug_force_roll_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.BugReport,
                    contentDescription = null,
                    tint = theme.red,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Debug: force next roll",
                        style = MaterialTheme.typography.titleMedium,
                        color = theme.surfaceText,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Type dice values (e.g. 6,6,5) to reproduce any roll sequence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = theme.surfaceMutedText
                    )
                }
            }

            OutlinedTextField(
                value = inputText,
                onValueChange = {
                    inputText = it
                    statusText = null
                },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "6,6,5",
                        color = theme.surfaceMutedText
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = blueOnSurface,
                    unfocusedBorderColor = theme.chipLine,
                    focusedTextColor = theme.surfaceText,
                    unfocusedTextColor = theme.surfaceText,
                    cursorColor = blueOnSurface
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("debug_force_roll_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CartoonButton(
                    text = "Set Roll",
                    onClick = {
                        val applied = DebugRollOverride.setFromText(inputText)
                        statusText = if (applied.isEmpty()) {
                            "Enter numbers from 1 to 6 separated by commas."
                        } else {
                            "Queued: ${applied.joinToString(", ")}"
                        }
                    },
                    tag = "debug_force_roll_apply",
                    containerColor = theme.blue,
                    contentColor = theme.onPrimaryAction,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f)
                )
                CartoonButton(
                    text = "Clear",
                    onClick = {
                        DebugRollOverride.clear()
                        inputText = ""
                        statusText = "Cleared"
                    },
                    tag = "debug_force_roll_clear",
                    containerColor = theme.surfaceVariant,
                    contentColor = theme.surfaceText,
                    minHeight = 48.dp,
                    modifier = Modifier.weight(1f)
                )
            }

            val summaryLine = when {
                queuedDice.isNotEmpty() -> "Active queue: [${queuedDice.joinToString(", ")}]"
                statusText != null -> statusText
                else -> "No forced dice queued."
            }
            if (summaryLine != null) {
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (queuedDice.isNotEmpty()) blueOnSurface else theme.surfaceMutedText,
                    fontWeight = if (queuedDice.isNotEmpty()) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.testTag("debug_force_roll_status")
                )
            }
        }
    }
}
