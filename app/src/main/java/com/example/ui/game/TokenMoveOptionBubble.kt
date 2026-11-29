package com.example.ui.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.DieSlot
import com.example.engine.GameState
import com.example.engine.LegalMove
import com.example.engine.LudoBoardGeometry
import com.example.engine.LudoEngine
import com.example.engine.PlayerColor
import com.example.engine.PowerUpType
import com.example.engine.RuleSetRegistry
import com.example.engine.TokenRef
import com.example.engine.TurnPhase
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow
import kotlin.math.roundToInt

/**
 * One selectable move option shown inside the floating bubble above a tapped token.
 * Supports 1-, 2-, 3-, or 4-die sequential combinations on the same token.
 */
data class TokenMoveOption(
    val id: String,
    val label: String,
    val totalSteps: Int,
    val moves: List<LegalMove>,
    val destinationRow: Float,
    val destinationCol: Float,
    val color: PlayerColor,
    val isCapture: Boolean,
    val reachesHome: Boolean,
    val leavesBase: Boolean
) {
    val isCombined: Boolean get() = moves.size > 1
}

/**
 * Preview marker rendered on the board canvas while hovering/pressing a move option.
 */
data class GhostDestinationState(
    val row: Float,
    val col: Float,
    val color: PlayerColor,
    val stepsLabel: String,
    val isCapture: Boolean
)

/**
 * Pure resolver computing single-die and multi-die (up to 4 dice) move options for a tapped token,
 * supporting duplicate values in the dice pool (e.g. [6, 6, 5] or [6, 3, 6, 5]) by unique [DieSlot.id].
 */
object TokenMoveOptionResolver {

    private data class OptionDedupKey(
        val stepCount: Int,
        val finalProgress: Int,
        val finalOuterWrap51: Boolean,
        val totalSteps: Int,
        val isCapture: Boolean,
        val reachesHome: Boolean
    )

    fun optionsForToken(
        state: GameState,
        tokenRef: TokenRef
    ): List<TokenMoveOption> {
        if (state.phase != TurnPhase.AWAITING_MOVE || state.isMatchFinished) return emptyList()
        if (state.legalMoves.isEmpty()) return emptyList()

        val initialTokenMoves = state.legalMoves.filter {
            it.color == tokenRef.color && it.includesToken(tokenRef.tokenId)
        }
        if (initialTokenMoves.isEmpty()) return emptyList()

        val unspentSlots = state.unspentDiceSlots()
        if (unspentSlots.isEmpty()) {
            // Fallback for any synthetic state without dicePool
            val seenValues = LinkedHashSet<Int>()
            return initialTokenMoves.mapNotNull { move ->
                if (!seenValues.add(move.dieValueUsed)) return@mapNotNull null
                buildOption(tokenRef, listOf(move))
            }
        }

        val ruleSet = RuleSetRegistry.forMode(state.mode, state.matchFormat)
        val simEngine = LudoEngine(ruleSet)

        val collected = LinkedHashMap<OptionDedupKey, TokenMoveOption>()
        val maxDepth = unspentSlots.size.coerceAtMost(4)

        fun dfs(
            currentState: GameState,
            pathMoves: List<LegalMove>,
            usedSlotIds: Set<Int>
        ) {
            if (pathMoves.size >= maxDepth) return
            val availableSlots = currentState.unspentDiceSlots().filter { it.id !in usedSlotIds }
            if (availableSlots.isEmpty()) return

            // Branch once per distinct die value at this depth while binding a concrete unique slot.id
            val triedValuesAtDepth = HashSet<Int>()
            for (slot in availableSlots) {
                if (!triedValuesAtDepth.add(slot.value)) continue

                val matchingMove = currentState.legalMoves.firstOrNull { m ->
                    m.color == tokenRef.color &&
                        m.includesToken(tokenRef.tokenId) &&
                        m.dieSlotId == slot.id
                } ?: currentState.legalMoves.firstOrNull { m ->
                    m.color == tokenRef.color &&
                        m.includesToken(tokenRef.tokenId) &&
                        m.dieValueUsed == slot.value
                } ?: continue

                val nextPath = pathMoves + matchingMove
                val option = buildOption(tokenRef, nextPath)
                if (option != null) {
                    val lastMove = nextPath.lastOrNull()
                    if (lastMove != null) {
                        val dedupKey = OptionDedupKey(
                            stepCount = nextPath.size,
                            finalProgress = lastMove.toProgress,
                            finalOuterWrap51 = lastMove.toOuterWrap51,
                            totalSteps = option.totalSteps,
                            isCapture = option.isCapture,
                            reachesHome = option.reachesHome
                        )
                        collected.putIfAbsent(dedupKey, option)
                    }
                }

                // Do not chain past Home arrival, non-deterministic Rocket, Bomb placement, or Bomb explosion
                val canChainFurther = !matchingMove.reachesHome &&
                    matchingMove.collectedPowerUp != PowerUpType.ROCKET &&
                    matchingMove.collectedPowerUp != PowerUpType.BOMB_TRAP &&
                    matchingMove.triggeredBomb == null &&
                    nextPath.size < maxDepth

                if (canChainFurther) {
                    val simOutcome = runCatching {
                        simEngine.applyMove(currentState, matchingMove)
                    }.getOrNull()
                    if (simOutcome != null) {
                        val nextState = simOutcome.state
                        if (nextState.phase == TurnPhase.AWAITING_MOVE &&
                            !nextState.isMatchFinished &&
                            !simOutcome.awaitingBombPlacement &&
                            nextState.activePlayer.color == state.activePlayer.color
                        ) {
                            dfs(
                                currentState = nextState,
                                pathMoves = nextPath,
                                usedSlotIds = usedSlotIds + slot.id
                            )
                        }
                    }
                }
            }
        }

        dfs(
            currentState = state,
            pathMoves = emptyList(),
            usedSlotIds = emptySet()
        )

        return collected.values.sortedWith(
            compareBy<TokenMoveOption> { it.moves.size }
                .thenBy { it.totalSteps }
                .thenBy { it.id }
        )
    }

    private fun buildOption(
        tokenRef: TokenRef,
        moves: List<LegalMove>
    ): TokenMoveOption? {
        val lastMove = moves.lastOrNull() ?: return null
        val firstMove = moves.firstOrNull() ?: return null
        val totalSteps = moves.sumOf { it.dieValueUsed }
        val (destRow, destCol) = LudoBoardGeometry.tokenBoardPosition(
            color = lastMove.color,
            tokenId = tokenRef.tokenId,
            progress = lastMove.toProgress,
            outerWrap51 = lastMove.toOuterWrap51
        )
        val seqId = moves.joinToString("_") { "${it.dieSlotId}x${it.dieValueUsed}" }
        val optionId = "${lastMove.color.name}_${tokenRef.tokenId}_${seqId}_p${lastMove.toProgress}_${if (lastMove.toOuterWrap51) 1 else 0}"
        val label = if (moves.size == 1) {
            "${firstMove.dieValueUsed}"
        } else {
            "$totalSteps"
        }
        return TokenMoveOption(
            id = optionId,
            label = label,
            totalSteps = totalSteps,
            moves = moves,
            destinationRow = destRow,
            destinationCol = destCol,
            color = lastMove.color,
            isCapture = moves.any { it.capturedTokens.isNotEmpty() },
            reachesHome = lastMove.reachesHome,
            leavesBase = firstMove.leavesBase
        )
    }

    /**
     * Auto-move eligibility:
     * 1. Exactly 1 distinct legal move exists across the whole roll tray, OR
     * 2. All controlled tokens are still in base and the active player can only leave base (all
     *    legal moves are `leavesBase`), so picking any token out is functionally identical.
     */
    fun findAutoMove(state: GameState): LegalMove? {
        if (state.phase != TurnPhase.AWAITING_MOVE || state.isMatchFinished) return null
        if (state.legalMoves.isEmpty()) return null
        // When Magic Double Dice is ready to apply, let the player choose whether to double a die first
        if (state.activePlayer.doubleDiceActive) return null

        val preferredSlotId = state.effectiveSelectedDieSlot()?.id
        val preferredMove = preferredSlotId?.let { id ->
            state.legalMoves.firstOrNull { it.dieSlotId == id }
        } ?: state.legalMoves.firstOrNull() ?: return null

        val distinctOutcomes = state.legalMoves.map { m ->
            Triple(m.color, m.tokenId, Pair(m.toProgress, m.dieValueUsed))
        }.distinct()
        if (distinctOutcomes.size == 1) {
            return preferredMove
        }

        val controlledColor = preferredMove.color
        val controlledPlayer = state.playerByColor(controlledColor) ?: return null
        val allRemainingInBase = controlledPlayer.tokens.all { it.isInBase || it.isHome }
        if (allRemainingInBase && state.legalMoves.all { it.leavesBase }) {
            return preferredMove
        }
        return null
    }
}

/**
 * Floating pill bubble anchored above a tapped token showing selectable move-step chips.
 */
@Composable
fun TokenMoveOptionBubble(
    options: List<TokenMoveOption>,
    anchorPx: Offset,
    containerSizePx: IntSize,
    onPreviewOption: (TokenMoveOption?) -> Unit,
    onSelectOption: (TokenMoveOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalLudoTheme.current
    val density = LocalDensity.current
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    val gapAbovePx = with(density) { 42.dp.toPx() }
    val edgeMarginPx = with(density) { 8.dp.toPx() }

    val clampedOffset = remember(anchorPx, containerSizePx, bubbleSize) {
        if (containerSizePx.width <= 0 || containerSizePx.height <= 0) {
            IntOffset(0, 0)
        } else {
            val bw = bubbleSize.width.coerceAtLeast(1)
            val bh = bubbleSize.height.coerceAtLeast(1)
            val rawX = anchorPx.x - bw / 2f
            val preferredAboveY = anchorPx.y - bh - gapAbovePx
            val rawY = if (preferredAboveY >= edgeMarginPx) {
                preferredAboveY
            } else {
                anchorPx.y + gapAbovePx * 0.72f
            }
            val maxX = (containerSizePx.width - bw - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val maxY = (containerSizePx.height - bh - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            IntOffset(
                x = rawX.coerceIn(edgeMarginPx, maxX).roundToInt(),
                y = rawY.coerceIn(edgeMarginPx, maxY).roundToInt()
            )
        }
    }

    AnimatedVisibility(
        visible = options.isNotEmpty(),
        enter = fadeIn() + scaleIn(
            initialScale = 0.80f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ),
        exit = fadeOut() + scaleOut(targetScale = 0.86f),
        modifier = modifier
            .offset { clampedOffset }
            .onSizeChanged { bubbleSize = it }
    ) {
        val playerAccent = options.firstOrNull()?.color?.let { theme.playerColor(it) } ?: theme.blue
        val compact = options.size >= 4
        val rows = if (options.size > 4) options.chunked(3) else listOf(options)

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = theme.surface,
            border = BorderStroke(1.5.dp, playerAccent.copy(alpha = 0.70f)),
            modifier = Modifier
                .ludoShadow(theme.cardShadow, 18.dp)
                .testTag("token_move_option_bubble")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = if (compact) 6.dp else 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rows.forEach { rowOptions ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        rowOptions.forEach { option ->
                            key(option.id) {
                                MoveOptionChip(
                                    option = option,
                                    accentColor = playerAccent,
                                    compact = compact,
                                    onPreviewStart = { onPreviewOption(option) },
                                    onPreviewEnd = { onPreviewOption(null) },
                                    onClick = { onSelectOption(option) }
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
private fun MoveOptionChip(
    option: TokenMoveOption,
    accentColor: androidx.compose.ui.graphics.Color,
    compact: Boolean,
    onPreviewStart: () -> Unit,
    onPreviewEnd: () -> Unit,
    onClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    var pressed by remember(option.id) { mutableStateOf(false) }

    val chipBg = when {
        pressed -> accentColor
        option.isCombined -> accentColor.copy(alpha = 0.16f)
        else -> theme.surfaceVariant
    }
    val chipBorder = when {
        option.isCapture -> theme.red
        option.reachesHome -> theme.green
        option.isCombined -> accentColor
        else -> theme.chipLine
    }
    val chipTextColor = if (pressed) {
        theme.contrastingTextOn(accentColor)
    } else {
        theme.surfaceText
    }
    val iconTint = if (pressed) {
        theme.contrastingTextOn(accentColor)
    } else if (option.isCapture) {
        theme.accessibleAccentOn(theme.red, chipBg)
    } else {
        theme.accessibleAccentOn(theme.green, chipBg)
    }

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = chipBg,
        border = BorderStroke(if (option.isCombined || pressed) 1.8.dp else 1.2.dp, chipBorder),
        modifier = Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = if (compact) 46.dp else 50.dp)
            .pointerInput(option.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onPreviewStart()
                    val up = waitForUpOrCancellation()
                    pressed = false
                    onPreviewEnd()
                    if (up != null) {
                        onClick()
                    }
                }
            }
            .testTag("move_option_chip_${option.totalSteps}")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (option.isCapture) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = "Capture",
                        tint = iconTint,
                        modifier = Modifier.size(13.dp)
                    )
                } else if (option.reachesHome) {
                    Icon(
                        imageVector = Icons.Filled.EmojiEvents,
                        contentDescription = "Home",
                        tint = iconTint,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = if (compact) 14.sp else 16.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = chipTextColor
                )
            }
        }
    }
}
