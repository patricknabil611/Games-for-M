package com.example.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AnimationSpeed
import com.example.data.FrameRateOption
import com.example.data.GraphicsQuality
import com.example.data.GraphicsSettingsState
import com.example.ui.graphics.DisplayCapabilities
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow

/**
 * Full "Graphics" section shared identically by Ludo Settings and Chess Settings.
 *
 * All three segmented controls (Graphics quality, Frame rate, Animation speed) share the exact
 * same full-width [GraphicsSegmentedControl] component so their edges, height (40dp), padding,
 * corner radius, and text styling align identically.
 */
@Composable
fun GraphicsSettingsSection(
    graphicsState: GraphicsSettingsState,
    displayCapabilities: DisplayCapabilities,
    onSelectQuality: (GraphicsQuality) -> Unit,
    onSelectFrameRate: (FrameRateOption) -> Unit,
    onSelectAnimationSpeed: (AnimationSpeed) -> Unit,
    onToggleBoardDepth: (Boolean) -> Unit,
    onToggleTokenGlow: (Boolean) -> Unit,
    onToggleParticleEffects: (Boolean) -> Unit,
    onToggleDice3D: (Boolean) -> Unit = {},
    onToggleAnimatedBackground: (Boolean) -> Unit,
    onToggleBatterySaver: (Boolean) -> Unit,
    onToggleShowFps: (Boolean) -> Unit,
    showDice3D: Boolean = true,
    isChess: Boolean = false,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val accentBlue = theme.accessibleAccentOn(theme.blue, theme.bg)

    val selectedQuality: GraphicsQuality? =
        if (graphicsState.graphicsQuality == GraphicsQuality.CUSTOM) null else graphicsState.graphicsQuality
    val effectiveFrameRate = graphicsState.effectiveFrameRate(
        supportedOptions = displayCapabilities.supportedOptions,
        maxSupportedHz = displayCapabilities.maxRefreshRateHz
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_graphics_section"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 2.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = null,
                tint = accentBlue,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = "Graphics",
                style = MaterialTheme.typography.titleLarge,
                color = theme.text,
                fontWeight = FontWeight.ExtraBold
            )
        }

        // 1) Graphics quality
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GraphicsSubSectionLabel("Graphics quality")
            GraphicsSegmentedControl(
                options = GraphicsQuality.selectablePresets,
                selectedOption = selectedQuality,
                labelFor = { it.label },
                tagFor = { "graphics_quality_${it.name.lowercase()}" },
                onSelect = onSelectQuality,
                modifier = Modifier.testTag("segmented_graphics_quality")
            )
            Text(
                text = graphicsState.graphicsQuality.description,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = theme.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = 2.dp, top = 2.dp)
                    .testTag("graphics_quality_description")
            )
        }

        // 2) Frame rate
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GraphicsSubSectionLabel("Frame rate")
            GraphicsSegmentedControl(
                options = displayCapabilities.supportedOptions,
                selectedOption = effectiveFrameRate,
                labelFor = { it.label },
                tagFor = { "frame_rate_${it.name.lowercase()}" },
                onSelect = onSelectFrameRate,
                modifier = Modifier.testTag("segmented_frame_rate")
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .padding(start = 2.dp, top = 2.dp)
                    .testTag("frame_rate_capability_hint")
            ) {
                Icon(
                    imageVector = Icons.Filled.Smartphone,
                    contentDescription = null,
                    tint = theme.mutedText,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Your screen supports up to ${displayCapabilities.maxRefreshRateHz}Hz",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = theme.mutedText
                )
            }
        }

        // 3) Animation speed (full-width section, identical control geometry)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GraphicsSubSectionLabel("Animation speed")
            GraphicsSegmentedControl(
                options = AnimationSpeed.orderedOptions,
                selectedOption = graphicsState.animationSpeed,
                labelFor = { it.label },
                tagFor = { "animation_speed_${it.name.lowercase()}" },
                onSelect = onSelectAnimationSpeed,
                modifier = Modifier.testTag("segmented_animation_speed")
            )
        }

        // 4) Effects card
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GraphicsSubSectionLabel("Effects")
            GraphicsSwitchCard(modifier = Modifier.testTag("graphics_effects_card")) {
                GraphicsSwitchRow(
                    title = "Board depth and shadows",
                    subtitle = if (isChess) "Soft shadows under pieces and board" else "Soft shadows under tokens and tiles",
                    checked = graphicsState.boardDepthEnabled,
                    onCheckedChange = onToggleBoardDepth,
                    tag = "toggle_board_depth"
                )
                GraphicsRowDivider()
                GraphicsSwitchRow(
                    title = if (isChess) "Neon piece glow" else "Neon token glow",
                    subtitle = if (isChess) "Glowing outlines and neon piece accents" else "Glowing outlines, pulse on your turn",
                    checked = graphicsState.tokenGlowEnabled,
                    onCheckedChange = onToggleTokenGlow,
                    tag = "toggle_token_glow"
                )
                GraphicsRowDivider()
                GraphicsSwitchRow(
                    title = "Particle effects",
                    subtitle = if (isChess) "Capture sparks, check flash & checkmate burst" else "Capture bursts, confetti, sparks",
                    checked = graphicsState.particleEffectsEnabled,
                    onCheckedChange = onToggleParticleEffects,
                    tag = "toggle_particle_effects"
                )
                if (showDice3D) {
                    GraphicsRowDivider()
                    GraphicsSwitchRow(
                        title = "3D dice",
                        subtitle = "Rolling cube with lighting",
                        checked = graphicsState.dice3DEnabled,
                        onCheckedChange = onToggleDice3D,
                        tag = "toggle_dice_3d"
                    )
                }
                GraphicsRowDivider()
                GraphicsSwitchRow(
                    title = "Animated background",
                    subtitle = "Slow drifting light behind the board",
                    checked = graphicsState.animatedBackgroundEnabled,
                    onCheckedChange = onToggleAnimatedBackground,
                    tag = "toggle_animated_background"
                )
            }
        }

        // 5) Battery and info card
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GraphicsSubSectionLabel("Battery and info")
            GraphicsSwitchCard(modifier = Modifier.testTag("graphics_battery_info_card")) {
                GraphicsSwitchRow(
                    title = "Battery saver",
                    subtitle = "Caps to 60Hz and lowers effects",
                    checked = graphicsState.batterySaverEnabled,
                    onCheckedChange = onToggleBatterySaver,
                    tag = "toggle_battery_saver"
                )
                GraphicsRowDivider()
                GraphicsSwitchRow(
                    title = "Show FPS counter",
                    subtitle = "Small number in the corner",
                    checked = graphicsState.showFpsCounter,
                    onCheckedChange = onToggleShowFps,
                    tag = "toggle_show_fps"
                )
            }
        }
    }
}

@Composable
private fun GraphicsSubSectionLabel(text: String) {
    val theme = LocalLudoTheme.current
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        ),
        color = theme.text,
        modifier = Modifier.padding(start = 2.dp)
    )
}

/**
 * Shared full-width segmented control used identically for Graphics quality, Frame rate,
 * and Animation speed.
 */
@Composable
private fun <T> GraphicsSegmentedControl(
    options: List<T>,
    selectedOption: T?,
    labelFor: (T) -> String,
    tagFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val trackShape = RoundedCornerShape(12.dp)
    val pillShape = RoundedCornerShape(9.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(trackShape)
            .background(theme.surfaceVariant)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { option ->
            val isSelected = option == selectedOption
            val label = labelFor(option)

            val pillBg by animateColorAsState(
                targetValue = if (isSelected) theme.surface else Color.Transparent,
                animationSpec = tween(durationMillis = 150),
                label = "seg_pill_bg"
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) theme.surfaceText else theme.surfaceMutedText,
                animationSpec = tween(durationMillis = 150),
                label = "seg_pill_text"
            )
            val interactionSource = remember(option) { MutableInteractionSource() }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (isSelected) {
                            Modifier.shadow(
                                elevation = 2.dp,
                                shape = pillShape,
                                ambientColor = theme.surfaceText.copy(alpha = 0.20f),
                                spotColor = theme.surfaceText.copy(alpha = 0.20f)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(pillShape)
                    .background(pillBg)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = { onSelect(option) }
                    )
                    .semantics {
                        selected = isSelected
                        contentDescription = label
                    }
                    .testTag(tagFor(option)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                        letterSpacing = 0.sp
                    ),
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GraphicsSwitchCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val theme = LocalLudoTheme.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .ludoShadow(theme.cardShadow, 18.dp),
        shape = RoundedCornerShape(18.dp),
        color = theme.surface,
        border = BorderStroke(1.dp, theme.chipLine)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun GraphicsRowDivider() {
    val theme = LocalLudoTheme.current
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 1.dp,
        color = theme.chipLine.copy(alpha = 0.55f)
    )
}

@Composable
private fun GraphicsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    val theme = LocalLudoTheme.current
    val activeAccent = theme.accessibleAccentOn(theme.blue, theme.surface)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clickable(
                role = Role.Switch,
                onClick = { onCheckedChange(!checked) }
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = theme.surfaceText
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                color = theme.surfaceMutedText
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = theme.onPrimaryAction,
                checkedTrackColor = activeAccent,
                uncheckedThumbColor = theme.surface,
                uncheckedTrackColor = theme.surfaceVariant,
                uncheckedBorderColor = theme.chipLine
            ),
            modifier = Modifier
                .semantics { contentDescription = title }
                .testTag(tag)
        )
    }
}
