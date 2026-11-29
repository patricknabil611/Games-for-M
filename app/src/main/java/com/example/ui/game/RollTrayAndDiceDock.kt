package com.example.ui.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.DieSlot
import com.example.engine.GameState
import com.example.engine.LudoEngine
import com.example.engine.NextRollType
import com.example.engine.PlayerColor
import com.example.engine.PowerUpType
import com.example.engine.RuleSetRegistry
import com.example.engine.TurnPhase
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow
import com.example.ui.theme.powerUpAccentColor
import kotlin.math.sin

enum class TopToastTone {
    NEUTRAL,
    WARNING,
    TRIPLE_SIX,
    MASTER_UNLOCK,
    MAGIC_ROCKET,
    MAGIC_DOUBLE,
    MAGIC_GOLDEN,
    MAGIC_SHIELD,
    MAGIC_BOMB,
    CHAOS,
    ELIMINATION
}

data class TopToastMessage(
    val text: String,
    val tone: TopToastTone = TopToastTone.NEUTRAL,
    val triggerKey: Int
)

/**
 * Compact floating dock containing the active 3D dice (two dice on turn start, single die on bonus roll),
 * the 3-dot "6 counter", selectable Roll Tray chips, and optional Power-Up 2× button.
 * Placed inside a gliding overlay next to the active player's corner card toward the center.
 */
@Composable
fun ActiveDiceAndTrayDock(
    uiState: GameUiState,
    gameState: GameState,
    canRoll: Boolean,
    canInteract: Boolean,
    isOnlineMode: Boolean,
    trayOnLeft: Boolean,
    dieSize: Dp,
    onRollDice: () -> Unit,
    onDiceRollStarted: (() -> Unit)?,
    onDiceRollResult: ((Int) -> Unit)?,
    onDoubleDiceRollResult: ((Int, Int) -> Unit)? = null,
    onSelectDieValue: (Int) -> Unit = {},
    onSelectDieSlot: ((Int) -> Unit)? = null,
    onApplyDoubleDice: (Int) -> Unit = {},
    onApplyDoubleDiceSlot: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activePlayer = gameState.activePlayer
    val isGoldenDice = activePlayer.goldenDiceCharges > 0 && gameState.phase == TurnPhase.AWAITING_ROLL
    // UI decides NOTHING about dice rules: read ONLY gameState.nextRollType!
    val showTwoDice = gameState.nextRollType == NextRollType.TWO_DICE
    val isBonusSingleDie = gameState.nextRollType == NextRollType.BONUS_SINGLE

    // Always drive dice rolls through ViewModel scope so composable disposal/recomposition can never strand isDiceRolling = true.
    val useSelfRollingSingle = false
    val useSelfRollingDouble = false

    val dicePool = gameState.effectiveDicePool()
    val playableSlots = gameState.playableDiceSlots()
    val playableSlotIds = remember(playableSlots) { playableSlots.map { it.id }.toSet() }
    val playableDice = gameState.playableDiceValues()
    val selectedSlot = gameState.effectiveSelectedDieSlot()
    val selectedDie = selectedSlot?.value ?: gameState.effectiveSelectedDieValue()
    val canSelectDie = canInteract &&
        !uiState.isDiceRolling &&
        !uiState.isAnimatingMove &&
        gameState.phase == TurnPhase.AWAITING_MOVE &&
        playableSlotIds.isNotEmpty()

    val canDoubleSelectedDie = remember(gameState, selectedSlot, canSelectDie) {
        if (!canSelectDie || !activePlayer.doubleDiceActive || selectedSlot == null) {
            false
        } else {
            val simEngine = LudoEngine(RuleSetRegistry.forMode(gameState.mode, gameState.matchFormat))
            simEngine.canDoubleSlot(gameState, selectedSlot.id)
        }
    }

    val showBonusChip = gameState.pendingSixBonusRoll ||
        gameState.pendingBonusRolls > 0 ||
        (isBonusSingleDie && gameState.phase == TurnPhase.AWAITING_ROLL)
    val bonusCount = (if (gameState.pendingSixBonusRoll) 1 else 0) + gameState.pendingBonusRolls
    val isTripleSix = gameState.phase == TurnPhase.TURN_CANCELLED_TRIPLE_SIX
    val hasTrayContent = dicePool.isNotEmpty() ||
        isTripleSix ||
        showBonusChip ||
        gameState.wasDiceDoubled ||
        gameState.wasDoubleDiceRoll ||
        canDoubleSelectedDie

    val pairDieSize = (dieSize - 12.dp).coerceAtLeast(40.dp)

    val diceWithCounterComposable: @Composable () -> Unit = {
        Column(
            horizontalAlignment = if (trayOnLeft) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (showTwoDice) {
                LudoDoubleDice3D(
                    firstValue = uiState.displayedDiceValue,
                    secondValue = uiState.displayedSecondDiceValue ?: 6,
                    rollTrigger = uiState.diceRollTrigger,
                    isRolling = uiState.isDiceRolling,
                    canRoll = canRoll,
                    activeColor = activePlayer.color,
                    isGoldenDiceFirst = isGoldenDice,
                    showTapHint = canRoll && !uiState.isDiceRolling,
                    rolledDice = gameState.rolledDice,
                    remainingDice = gameState.remainingDice,
                    selectedDieValue = selectedDie,
                    playableDiceValues = playableDice,
                    canSelectDie = canSelectDie,
                    onSelectDieValue = onSelectDieValue,
                    onRollClick = onRollDice,
                    onRollStarted = if (useSelfRollingDouble) onDiceRollStarted else null,
                    onDoubleRollResult = if (useSelfRollingDouble) onDoubleDiceRollResult else null,
                    dieSize = pairDieSize
                )
            } else {
                LudoDice3D(
                    value = uiState.displayedDiceValue,
                    rollTrigger = uiState.diceRollTrigger,
                    isRolling = uiState.isDiceRolling,
                    canRoll = canRoll,
                    activeColor = activePlayer.color,
                    isGoldenDice = isGoldenDice,
                    showTapHint = canRoll && !uiState.isDiceRolling,
                    onRollClick = onRollDice,
                    onRollStarted = if (useSelfRollingSingle) onDiceRollStarted else null,
                    onRollResult = if (useSelfRollingSingle) onDiceRollResult else null,
                    size = dieSize
                )
            }

            SixesCounterDots(
                sixesCount = gameState.consecutiveSixes,
                isTripleSix = isTripleSix,
                isBonusSingleDie = isBonusSingleDie && gameState.phase == TurnPhase.AWAITING_ROLL
            )
        }
    }

    val trayComposable: @Composable () -> Unit = {
        if (hasTrayContent) {
            val displayPool = if (isTripleSix) {
                listOf(DieSlot(0, 6), DieSlot(1, 6), DieSlot(2, 6))
            } else {
                dicePool
            }
            RollTrayChipBar(
                dicePool = displayPool,
                playableSlotIds = playableSlotIds,
                selectedSlotId = selectedSlot?.id,
                selectedDieValue = selectedDie,
                canSelectDie = canSelectDie,
                onSelectDieSlot = { slot ->
                    if (onSelectDieSlot != null) {
                        onSelectDieSlot(slot.id)
                    } else {
                        onSelectDieValue(slot.value)
                    }
                },
                canDoubleSelectedDie = canDoubleSelectedDie,
                onApplyDoubleDice = {
                    if (selectedSlot != null) {
                        if (onApplyDoubleDiceSlot != null) {
                            onApplyDoubleDiceSlot(selectedSlot.id)
                        } else {
                            onApplyDoubleDice(selectedSlot.value)
                        }
                    }
                },
                isTripleSixShatter = isTripleSix,
                bonusRollCount = if (showBonusChip && !isBonusSingleDie) bonusCount.coerceAtLeast(1) else 0,
                wasDiceDoubled = gameState.wasDiceDoubled || gameState.wasDoubleDiceRoll,
                doubledValue = gameState.lastDiceValue,
                activeColor = activePlayer.color,
                alignEnd = trayOnLeft
            )
        }
    }

    Row(
        modifier = modifier.testTag("active_dice_dock"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (trayOnLeft) {
            trayComposable()
            diceWithCounterComposable()
        } else {
            diceWithCounterComposable()
            trayComposable()
        }
    }
}

/**
 * Compact 3-dot "6 counter" shown right next to the dice so players always see how many 6s
 * have been rolled in the current turn (0..3; turns red when reaching 3).
 */
@Composable
fun SixesCounterDots(
    sixesCount: Int,
    isTripleSix: Boolean,
    isBonusSingleDie: Boolean,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val clamped = sixesCount.coerceIn(0, 3)
    val isDanger = isTripleSix || clamped >= 3
    val litColor = if (isDanger) theme.red else theme.yellow
    val pillBg = if (isDanger) {
        theme.red.copy(alpha = 0.16f)
    } else {
        theme.surface.copy(alpha = 0.92f)
    }
    val pillBorder = if (isDanger) theme.red else theme.chipLine

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = pillBg,
        border = BorderStroke(1.dp, pillBorder),
        modifier = modifier
            .semantics {
                contentDescription = "$clamped of 3 sixes rolled this turn"
            }
            .testTag("sixes_counter_dots")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (isBonusSingleDie) "1× · 6s" else "6s",
                fontFamily = theme.font,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDanger) theme.red else theme.surfaceMutedText
            )
            repeat(3) { idx ->
                val isLit = idx < clamped
                val dotBg = if (isLit) litColor else theme.surfaceVariant
                val dotBorder = if (isLit) {
                    if (isDanger) theme.red else theme.pip.copy(alpha = 0.35f)
                } else {
                    theme.chipLine
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotBg)
                        .border(1.dp, dotBorder, CircleShape)
                        .testTag("six_dot_${idx}_${if (isLit) "lit" else "off"}")
                )
            }
        }
    }
}

/**
 * Themed Roll Tray displaying tappable rolled dice chips (30dp, 9dp corners, 16sp bold)
 * so the player can tap a die to choose which value to use first, plus an optional Magic 2× button.
 */
@Composable
fun RollTrayChipBar(
    dicePool: List<DieSlot>,
    playableSlotIds: Set<Int>,
    selectedSlotId: Int? = null,
    selectedDieValue: Int? = null,
    canSelectDie: Boolean = false,
    onSelectDieSlot: (DieSlot) -> Unit = {},
    canDoubleSelectedDie: Boolean = false,
    onApplyDoubleDice: () -> Unit = {},
    isTripleSixShatter: Boolean,
    bonusRollCount: Int,
    wasDiceDoubled: Boolean,
    doubledValue: Int?,
    activeColor: PlayerColor,
    alignEnd: Boolean = false,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val playerAccent = theme.playerColor(activeColor)

    val shatterProgress = remember { Animatable(0f) }
    LaunchedEffect(isTripleSixShatter) {
        if (isTripleSixShatter) {
            shatterProgress.snapTo(0f)
            shatterProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 980, easing = FastOutSlowInEasing)
            )
        } else {
            shatterProgress.snapTo(0f)
        }
    }

    val unspentCount = dicePool.count { !it.used }
    val showLabel = unspentCount > 0 && !isTripleSixShatter

    Column(
        modifier = modifier.testTag("roll_tray_strip"),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (showLabel) {
            Text(
                text = if (unspentCount > 1 && canSelectDie) "Pick die" else "To move",
                fontFamily = theme.font,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = theme.mutedText
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            dicePool.forEachIndexed { idx, slot ->
                key(slot.id) {
                    val value = slot.value
                    val isRemaining = !slot.used
                    val isPlayable = isRemaining && (playableSlotIds.isEmpty() || slot.id in playableSlotIds)
                    val isUnusable = isRemaining && playableSlotIds.isNotEmpty() && slot.id !in playableSlotIds
                    val isSelected = canSelectDie && isPlayable && selectedSlotId == slot.id

                    val targetAlpha = when {
                        isTripleSixShatter -> {
                            val p = shatterProgress.value
                            if (p < 0.42f) 1f else (1f - ((p - 0.42f) / 0.58f)).coerceIn(0f, 1f)
                        }
                        !isRemaining -> 0.30f
                        isUnusable -> 0.50f
                        else -> 1f
                    }
                    val animatedAlpha by animateFloatAsState(
                        targetValue = targetAlpha,
                        animationSpec = tween(220),
                        label = "trayChipAlpha_${slot.id}"
                    )
                    val animatedScale by animateFloatAsState(
                        targetValue = when {
                            !isRemaining -> 0.84f
                            isSelected -> 1.08f
                            else -> 1f
                        },
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                        label = "trayChipScale_${slot.id}"
                    )

                    val (shatterTx, shatterTy, shatterRot) = if (isTripleSixShatter) {
                        val p = shatterProgress.value
                        if (p < 0.42f) {
                            val shake = sin(p * 62.0).toFloat() * 7.5f
                            Triple(shake, 0f, shake * 1.4f)
                        } else {
                            val burst = (p - 0.42f) / 0.58f
                            val spreadDir = (idx - 1).toFloat()
                            Triple(
                                spreadDir * 24f * burst,
                                (-16f + idx * 10f) * burst + 20f * burst * burst,
                                (spreadDir * 42f + 18f) * burst
                            )
                        }
                    } else {
                        Triple(0f, 0f, 0f)
                    }

                    val bgColor = when {
                        isTripleSixShatter -> theme.red
                        !isRemaining -> theme.surfaceVariant
                        isUnusable -> theme.surfaceVariant
                        isSelected -> playerAccent
                        else -> theme.surface
                    }
                    val borderColor = when {
                        isTripleSixShatter -> theme.red
                        !isRemaining -> theme.chipLine
                        isUnusable -> theme.chipLine
                        isSelected -> playerAccent
                        value == 6 -> theme.yellow
                        else -> theme.chipLine
                    }
                    val textColor = when {
                        isTripleSixShatter -> theme.contrastingTextOn(theme.red)
                        !isRemaining -> theme.surfaceMutedText
                        isUnusable -> theme.surfaceMutedText
                        isSelected -> theme.contrastingTextOn(playerAccent)
                        else -> theme.surfaceText
                    }

                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = bgColor,
                        border = BorderStroke(
                            if (isSelected) 2.dp else if (value == 6 && isPlayable) 1.6.dp else 1.2.dp,
                            borderColor
                        ),
                        modifier = Modifier
                            .size(30.dp)
                            .graphicsLayer {
                                alpha = animatedAlpha
                                scaleX = animatedScale
                                scaleY = animatedScale
                                translationX = shatterTx
                                translationY = shatterTy
                                rotationZ = shatterRot
                            }
                            .then(
                                if (isPlayable && !isTripleSixShatter) {
                                    Modifier.ludoShadow(theme.cardShadow, 9.dp)
                                } else Modifier
                            )
                            .then(
                                if (canSelectDie && isPlayable && !isTripleSixShatter) {
                                    Modifier.clickable { onSelectDieSlot(slot) }
                                } else Modifier
                            )
                            .testTag("roll_tray_chip_${slot.id}_$value")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = value.toString(),
                                fontFamily = theme.font,
                                fontSize = if (value >= 10) 13.sp else 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = textColor
                            )
                        }
                    }
                }
            }

            if (wasDiceDoubled && doubledValue != null && !isTripleSixShatter && !canDoubleSelectedDie) {
                val dblBg = powerUpAccentColor(PowerUpType.DOUBLE_DICE, theme)
                val dblFg = theme.contrastingTextOn(dblBg)
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = dblBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = dblFg,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "2×",
                            fontFamily = theme.font,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = dblFg
                        )
                    }
                }
            }

            if (bonusRollCount > 0 && !isTripleSixShatter) {
                val bonusBg = theme.green
                val bonusFg = theme.contrastingTextOn(bonusBg)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = bonusBg,
                    modifier = Modifier.testTag("bonus_roll_chip")
                ) {
                    Text(
                        text = "+$bonusRollCount",
                        fontFamily = theme.font,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = bonusFg,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }

        if (canDoubleSelectedDie && selectedDieValue != null && !isTripleSixShatter) {
            val dblAccent = powerUpAccentColor(PowerUpType.DOUBLE_DICE, theme)
            val dblFg = theme.contrastingTextOn(dblAccent)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = dblAccent,
                modifier = Modifier
                    .ludoShadow(theme.cardShadow, 999.dp)
                    .clickable { onApplyDoubleDice() }
                    .testTag("double_dice_apply_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = dblFg,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "2× ($selectedDieValue→${(selectedDieValue * 2).coerceAtMost(12)})",
                        fontFamily = theme.font,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = dblFg
                    )
                }
            }
        }
    }
}

/**
 * Compact top-anchored toast banner that NEVER covers the Ludo board and auto-hides after 1.5s.
 */
@Composable
fun TopEventToastBar(
    toast: TopToastMessage?,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = toast != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(180)) { -it / 2 }
        ) {
            toast?.let { msg ->
                val (bg, icon) = when (msg.tone) {
                    TopToastTone.TRIPLE_SIX -> theme.red to Icons.Filled.Casino
                    TopToastTone.MASTER_UNLOCK -> theme.green to Icons.Filled.LockOpen
                    TopToastTone.MAGIC_ROCKET -> powerUpAccentColor(PowerUpType.ROCKET, theme) to Icons.Filled.RocketLaunch
                    TopToastTone.MAGIC_DOUBLE -> powerUpAccentColor(PowerUpType.DOUBLE_DICE, theme) to Icons.Filled.AutoAwesome
                    TopToastTone.MAGIC_GOLDEN -> theme.yellow to Icons.Filled.AutoAwesome
                    TopToastTone.MAGIC_SHIELD -> theme.blue to Icons.Filled.Shield
                    TopToastTone.MAGIC_BOMB -> theme.red to Icons.Filled.LocalFireDepartment
                    TopToastTone.CHAOS -> lerp(theme.blue, theme.red, 0.50f) to Icons.Filled.Whatshot
                    TopToastTone.ELIMINATION -> lerp(theme.red, theme.blue, 0.35f) to Icons.Filled.Gavel
                    TopToastTone.WARNING -> theme.surface to Icons.Filled.Info
                    TopToastTone.NEUTRAL -> theme.surface to Icons.Filled.Info
                }
                val fg = if (bg == theme.surface) theme.surfaceText else theme.contrastingTextOn(bg)

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = bg,
                    modifier = Modifier
                        .ludoShadow(theme.cardShadow, 999.dp)
                        .testTag(
                            if (msg.tone == TopToastTone.TRIPLE_SIX) "triple_six_toast" else "top_event_toast"
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .background(fg.copy(alpha = 0.14f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.labelLarge,
                            color = fg,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
