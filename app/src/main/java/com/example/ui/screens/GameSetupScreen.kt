package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessAlarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.bot.MatchSeatPlanner
import com.example.bot.SeatConfig
import com.example.bot.SeatOccupancy
import com.example.data.PlayerAvatarCodec
import com.example.engine.BotDifficulty
import com.example.engine.GameModeId
import com.example.engine.MatchFormat
import com.example.engine.PlayerColor
import com.example.engine.PlayerSetup
import com.example.engine.TurnTimerOption
import com.example.ui.components.AvatarCustomizerDialog
import com.example.ui.components.CartoonButton
import com.example.ui.components.CartoonCard
import com.example.ui.components.CartoonIconButton
import com.example.ui.components.PlayerAvatarBadge
import com.example.ui.game.ModeRulesDialog
import com.example.ui.theme.LocalLudoTheme
import com.example.ui.theme.ludoShadow
import com.example.ui.theme.modeAccentColor

private data class SetupSeatDraft(
    val seatIndex: Int,
    val color: PlayerColor,
    val occupancy: SeatOccupancy? = null,
    val nickname: String = "",
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val avatarId: String = ""
)

private fun buildUnsetSeats(count: Int, isTeam: Boolean): List<SetupSeatDraft> {
    val colors = if (isTeam) {
        listOf(PlayerColor.RED, PlayerColor.GREEN, PlayerColor.YELLOW, PlayerColor.BLUE)
    } else {
        MatchSeatPlanner.colorsForPlayerCount(count)
    }
    return colors.mapIndexed { idx, color ->
        SetupSeatDraft(
            seatIndex = idx,
            color = color,
            occupancy = null,
            nickname = "",
            botDifficulty = BotDifficulty.MEDIUM,
            avatarId = ""
        )
    }
}

@Composable
fun GameSetupScreen(
    selectedMode: GameModeId,
    initialFormat: MatchFormat = MatchFormat.FOUR_PLAYERS,
    initialTimer: TurnTimerOption = TurnTimerOption.FIFTEEN,
    defaultProfileNickname: String = "",
    defaultProfileAvatarId: String = "",
    showPowerUpGuide: Boolean = false,
    onDismissPowerUpGuide: () -> Unit = {},
    onBackClick: () -> Unit,
    onStartMatch: (List<PlayerSetup>, GameModeId, MatchFormat, Int, Int) -> Unit
) {
    val theme = LocalLudoTheme.current
    val isTeamMatch = initialFormat == MatchFormat.TEAMS_2V2

    // Step 1: null until player picks 2, 3, or 4. Teams (2v2) locks to 4 and skips Step 1.
    var selectedPlayerCount by remember(selectedMode, initialFormat) {
        mutableStateOf<Int?>(if (isTeamMatch) 4 else null)
    }
    var selectedTimer by remember(selectedMode, initialTimer) { mutableStateOf(initialTimer) }
    var timedMinutes by remember(selectedMode) { mutableIntStateOf(5) }
    var editingAvatarSeatIndex by remember { mutableStateOf<Int?>(null) }
    var showRulesSheet by remember { mutableStateOf(false) }

    val seat1Name = defaultProfileNickname.trim().take(14)
        .takeIf { it.isNotBlank() && !it.equals("Player", ignoreCase = true) }
        ?: "Player 1"
    val seat1Avatar = defaultProfileAvatarId.ifBlank {
        PlayerAvatarCodec.resolve(null, PlayerColor.RED, isBot = false, seed = 0).encode()
    }

    val seats = remember(selectedMode, initialFormat) {
        mutableStateListOf<SetupSeatDraft>().apply {
            if (isTeamMatch) {
                addAll(buildUnsetSeats(4, isTeam = true))
            }
        }
    }

    fun selectPlayerCount(count: Int) {
        if (count !in selectedMode.minPlayers..selectedMode.maxPlayers) return
        selectedPlayerCount = count
        editingAvatarSeatIndex = null
        seats.clear()
        seats.addAll(buildUnsetSeats(count, isTeam = false))
    }

    fun returnToStepOne() {
        selectedPlayerCount = null
        editingAvatarSeatIndex = null
        seats.clear()
    }

    fun setSeatRole(idx: Int, role: SeatOccupancy) {
        if (idx !in seats.indices) return
        val current = seats[idx]
        if (current.occupancy == role) return

        val isDefaultOrBlankName = current.nickname.isBlank() ||
            current.nickname.startsWith("Player ") ||
            current.nickname.startsWith("Bot ") ||
            current.nickname == seat1Name

        val nextName = when (role) {
            SeatOccupancy.HUMAN -> when {
                !isDefaultOrBlankName -> current.nickname
                idx == 0 -> seat1Name
                else -> "Player ${idx + 1}"
            }
            SeatOccupancy.BOT -> when {
                !isDefaultOrBlankName -> current.nickname
                else -> "Bot ${idx + 1}"
            }
            SeatOccupancy.EMPTY -> ""
        }

        val nextAvatar = when (role) {
            SeatOccupancy.HUMAN -> {
                if (idx == 0) {
                    seat1Avatar
                } else {
                    val presetIdx = idx % PlayerAvatarCodec.CURATED_PRESETS.size
                    PlayerAvatarCodec.CURATED_PRESETS[presetIdx].config.encode()
                }
            }
            SeatOccupancy.BOT -> {
                PlayerAvatarCodec.resolve(null, current.color, isBot = true, seed = idx).encode()
            }
            SeatOccupancy.EMPTY -> ""
        }

        seats[idx] = current.copy(
            occupancy = role,
            nickname = nextName,
            avatarId = if (current.avatarId.isBlank() || current.occupancy != role) nextAvatar else current.avatarId
        )
    }

    fun setOneVsOneSeatColor(seatIdx: Int, chosenColor: PlayerColor) {
        if (seats.size != 2 || seatIdx !in 0..1) return
        val otherIdx = 1 - seatIdx
        val targetSeat = seats[seatIdx]
        val otherSeat = seats[otherIdx]
        if (targetSeat.color == chosenColor) return
        val oppositeColor = chosenColor.opposite()

        fun refreshAvatarForColor(seat: SetupSeatDraft, idx: Int, newColor: PlayerColor): String {
            return when {
                seat.occupancy == SeatOccupancy.BOT ->
                    PlayerAvatarCodec.resolve(null, newColor, isBot = true, seed = idx).encode()
                idx == 0 && seat.occupancy == SeatOccupancy.HUMAN && defaultProfileAvatarId.isBlank() &&
                    seat.avatarId == seat1Avatar ->
                    PlayerAvatarCodec.resolve(null, newColor, isBot = false, seed = 0).encode()
                else -> seat.avatarId
            }
        }

        seats[seatIdx] = targetSeat.copy(
            color = chosenColor,
            avatarId = refreshAvatarForColor(targetSeat, seatIdx, chosenColor)
        )
        seats[otherIdx] = otherSeat.copy(
            color = oppositeColor,
            avatarId = refreshAvatarForColor(otherSeat, otherIdx, oppositeColor)
        )
    }

    val resolvedFormat: MatchFormat = when {
        isTeamMatch -> MatchFormat.TEAMS_2V2
        selectedPlayerCount == 2 -> MatchFormat.ONE_VS_ONE
        selectedPlayerCount == 3 -> MatchFormat.THREE_PLAYERS
        else -> MatchFormat.FOUR_PLAYERS
    }

    val handleBack: () -> Unit = {
        if (!isTeamMatch && selectedPlayerCount != null) {
            returnToStepOne()
        } else {
            onBackClick()
        }
    }

    BackHandler(enabled = !isTeamMatch && selectedPlayerCount != null) {
        returnToStepOne()
    }

    val modeAccent = modeAccentColor(selectedMode, theme)
    val readableBlueOnSurface = theme.accessibleAccentOn(theme.blue, theme.surface)
    val allSeatsAssigned = seats.isNotEmpty() && seats.all {
        it.occupancy == SeatOccupancy.HUMAN || it.occupancy == SeatOccupancy.BOT
    }
    val unsetSeatCount = seats.count { it.occupancy == null }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.bg)
            .safeDrawingPadding()
            .testTag("game_setup_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 580.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CartoonIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        onClick = handleBack,
                        modifier = Modifier.testTag("setup_back_button")
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.setup_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = theme.text,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    onClick = { showRulesSheet = true },
                    shape = RoundedCornerShape(999.dp),
                    color = theme.surface,
                    modifier = Modifier
                        .ludoShadow(theme.cardShadow, 999.dp)
                        .testTag("setup_mode_rules_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = modeIcon(selectedMode),
                            contentDescription = null,
                            tint = theme.accessibleAccentOn(modeAccent, theme.surface),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = selectedMode.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = "How to play ${selectedMode.title}",
                            tint = theme.surfaceMutedText,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            if (selectedPlayerCount == null) {
                // =============================================================
                // STEP 1: Choose Number of Players (2, 3, or 4) — nothing else!
                // =============================================================
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .testTag("setup_step_player_count"),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = theme.surface,
                        border = BorderStroke(1.dp, theme.chipLine)
                    ) {
                        Text(
                            text = "Step 1 of 2",
                            style = MaterialTheme.typography.labelMedium,
                            color = readableBlueOnSurface,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }

                    Text(
                        text = "Choose Number of Players",
                        style = MaterialTheme.typography.headlineSmall,
                        color = theme.text,
                        fontWeight = FontWeight.ExtraBold
                    )

                    Text(
                        text = if (selectedMode == GameModeId.ELIMINATION) {
                            "Elimination mode requires 4 players."
                        } else {
                            "Pick how many players will join this match before setting up each seat."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = theme.mutedText
                    )

                    Spacer(Modifier.height(4.dp))

                    listOf(2, 3, 4).forEach { count ->
                        val allowed = count in selectedMode.minPlayers..selectedMode.maxPlayers
                        val colors = if (count == 2) {
                            listOf(PlayerColor.RED, PlayerColor.BLUE, PlayerColor.YELLOW, PlayerColor.GREEN)
                        } else {
                            MatchSeatPlanner.colorsForPlayerCount(count)
                        }
                        val subtitle = when (count) {
                            2 -> "Head-to-head • Pick your color (Red, Blue, Yellow or Green)"
                            3 -> "3-player match • Red, Green & Yellow"
                            else -> "Full 4-corner board • Red, Green, Yellow & Blue"
                        }

                        PlayerCountOptionCard(
                            count = count,
                            subtitle = if (allowed) subtitle else "Requires 4 players in ${selectedMode.title}",
                            colors = colors,
                            enabled = allowed,
                            onClick = { selectPlayerCount(count) }
                        )
                    }
                }
            } else {
                // =============================================================
                // STEP 2 & 3: Configure exact N seats + Start enabled when all set
                // =============================================================
                val activeCount = selectedPlayerCount!!

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .testTag("setup_step_seats"),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Player count switcher (or locked 2v2 Teams banner)
                    CartoonCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isTeamMatch) Icons.Filled.Lock else Icons.Filled.Groups,
                                    contentDescription = null,
                                    tint = readableBlueOnSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = if (isTeamMatch) "2v2 Team Match (4 Players)" else "Number of Players",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = theme.surfaceText,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (!isTeamMatch) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = theme.surfaceVariant
                                ) {
                                    Text(
                                        text = "Step 2 of 2",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = readableBlueOnSurface,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (isTeamMatch) {
                            Text(
                                text = "Locked to 4 players: Team A (Red + Yellow) vs Team B (Green + Blue). Partners sit in opposite corners.",
                                style = MaterialTheme.typography.bodySmall,
                                color = theme.surfaceMutedText
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(2, 3, 4).forEach { count ->
                                    val allowed = count in selectedMode.minPlayers..selectedMode.maxPlayers
                                    val selected = activeCount == count
                                    Surface(
                                        onClick = {
                                            if (allowed && count != activeCount) {
                                                selectPlayerCount(count)
                                            }
                                        },
                                        enabled = allowed,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("change_player_count_$count"),
                                        shape = RoundedCornerShape(14.dp),
                                        color = when {
                                            !allowed -> theme.surfaceVariant.copy(alpha = 0.45f)
                                            selected -> theme.primaryActionBg
                                            else -> theme.surfaceVariant
                                        },
                                        border = BorderStroke(
                                            1.5.dp,
                                            if (selected && allowed) theme.blue else theme.chipLine
                                        )
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "$count Players",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = when {
                                                    !allowed -> theme.surfaceMutedText.copy(alpha = 0.5f)
                                                    selected -> theme.onPrimaryAction
                                                    else -> theme.surfaceText
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Changing player count resets all seats.",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.surfaceMutedText
                            )
                        }
                    }

                    // Exact N Seats Configuration
                    CartoonCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Assign Seats ($activeCount)",
                            style = MaterialTheme.typography.titleLarge,
                            color = theme.surfaceText
                        )
                        val allowOneVsOneColorPicker = activeCount == 2 && !isTeamMatch
                        Text(
                            text = if (allowOneVsOneColorPicker) {
                                "Pick your color and choose Human or Bot for each seat before starting."
                            } else {
                                "Choose Human or Bot for every seat before starting."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = theme.surfaceMutedText
                        )
                        Spacer(Modifier.height(12.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            seats.forEachIndexed { idx, seat ->
                                SeatConfigurationCard(
                                    idx = idx,
                                    seat = seat,
                                    isTeamMatch = isTeamMatch,
                                    allowColorPicker = allowOneVsOneColorPicker,
                                    onSelectColor = { chosen -> setOneVsOneSeatColor(idx, chosen) },
                                    onSelectRole = { role -> setSeatRole(idx, role) },
                                    onNicknameChange = { input ->
                                        if (input.length <= 14) {
                                            seats[idx] = seat.copy(nickname = input)
                                        }
                                    },
                                    onDifficultyChange = { diff ->
                                        seats[idx] = seat.copy(botDifficulty = diff)
                                    },
                                    onEditAvatarClick = { editingAvatarSeatIndex = idx }
                                )
                            }
                        }
                    }

                    // Match Duration (Timed mode only)
                    if (selectedMode == GameModeId.TIMED) {
                        CartoonCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Timer,
                                    contentDescription = null,
                                    tint = readableBlueOnSurface,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = "Match Duration",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = theme.surfaceText
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                listOf(5, 10).forEach { mins ->
                                    val chosen = timedMinutes == mins
                                    Surface(
                                        onClick = { timedMinutes = mins },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("timed_duration_${mins}m"),
                                        shape = RoundedCornerShape(14.dp),
                                        color = if (chosen) theme.primaryActionBg else theme.surfaceVariant,
                                        border = BorderStroke(1.5.dp, if (chosen) theme.blue else theme.chipLine)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "$mins Minutes",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (chosen) theme.onPrimaryAction else theme.surfaceText
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Turn Timer Setting
                    CartoonCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AccessAlarm,
                                contentDescription = null,
                                tint = readableBlueOnSurface,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Turn Timer",
                                style = MaterialTheme.typography.titleLarge,
                                color = theme.surfaceText
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Auto-rolls or plays the best move on timeout — you always keep control of your seat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = theme.surfaceMutedText
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TurnTimerOption.entries.forEach { option ->
                                val chosen = selectedTimer == option
                                Surface(
                                    onClick = { selectedTimer = option },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("turn_timer_${option.name.lowercase()}"),
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (chosen) theme.primaryActionBg else theme.surfaceVariant,
                                    border = BorderStroke(1.5.dp, if (chosen) theme.blue else theme.chipLine)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = option.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (chosen) theme.onPrimaryAction else theme.surfaceText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (!allSeatsAssigned) {
                    Text(
                        text = "Choose Human or Bot for $unsetSeatCount remaining ${if (unsetSeatCount == 1) "seat" else "seats"} to start",
                        style = MaterialTheme.typography.labelMedium,
                        color = theme.mutedText,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .testTag("setup_seats_remaining_hint")
                    )
                }

                CartoonButton(
                    text = stringResource(R.string.setup_start_game),
                    onClick = {
                        if (!allSeatsAssigned) return@CartoonButton
                        val seatConfigs = seats.map { draft ->
                            SeatConfig(
                                seatIndex = draft.seatIndex,
                                occupancy = draft.occupancy ?: SeatOccupancy.BOT,
                                nickname = draft.nickname,
                                color = draft.color,
                                botDifficulty = draft.botDifficulty,
                                avatarId = draft.avatarId
                            )
                        }
                        val resolvedSetups = MatchSeatPlanner.buildMatchSetups(
                            seats = seatConfigs,
                            matchFormat = resolvedFormat,
                            mode = selectedMode
                        )
                        onStartMatch(
                            resolvedSetups,
                            selectedMode,
                            resolvedFormat,
                            timedMinutes * 60,
                            selectedTimer.seconds
                        )
                    },
                    enabled = allSeatsAssigned,
                    tag = "setup_start_match_button",
                    icon = Icons.Filled.PlayArrow,
                    minHeight = 56.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (showPowerUpGuide || showRulesSheet) {
            ModeRulesDialog(
                mode = selectedMode,
                matchFormat = resolvedFormat,
                onDismiss = {
                    showRulesSheet = false
                    if (showPowerUpGuide) onDismissPowerUpGuide()
                }
            )
        }

        editingAvatarSeatIndex?.let { seatIdx ->
            val targetSeat = seats.getOrNull(seatIdx)
            if (targetSeat != null && targetSeat.occupancy != null) {
                val initialConfig = PlayerAvatarCodec.resolve(
                    raw = targetSeat.avatarId,
                    fallbackColor = targetSeat.color,
                    isBot = targetSeat.occupancy == SeatOccupancy.BOT,
                    seed = seatIdx
                )
                AvatarCustomizerDialog(
                    initialAvatar = initialConfig,
                    title = stringResource(R.string.avatar_studio_title),
                    subtitle = targetSeat.nickname.ifBlank { "${targetSeat.color.displayName} Seat" },
                    onDismiss = { editingAvatarSeatIndex = null },
                    onSave = { picked ->
                        seats[seatIdx] = targetSeat.copy(avatarId = picked.encode())
                        editingAvatarSeatIndex = null
                    }
                )
            }
        }
    }
}

@Composable
private fun PlayerCountOptionCard(
    count: Int,
    subtitle: String,
    colors: List<PlayerColor>,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val shape = RoundedCornerShape(20.dp)
    val badgeBg = if (enabled) theme.primaryActionBg else theme.surfaceVariant
    val badgeFg = if (enabled) theme.onPrimaryAction else theme.surfaceMutedText

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .ludoShadow(theme.cardShadow, 20.dp)
            .testTag("player_count_option_$count"),
        shape = shape,
        color = if (enabled) theme.surface else theme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.5.dp, if (enabled) theme.chipLine else theme.chipLine.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                    color = badgeFg,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$count Players",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (enabled) theme.surfaceText else theme.surfaceMutedText,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = theme.surfaceMutedText
                )
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { color ->
                        val palette = theme.playerPalette(color)
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (enabled) palette.primary else palette.primary.copy(alpha = 0.35f)
                                )
                                .border(1.dp, theme.tokenEdge, CircleShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeatConfigurationCard(
    idx: Int,
    seat: SetupSeatDraft,
    isTeamMatch: Boolean,
    allowColorPicker: Boolean = false,
    onSelectColor: (PlayerColor) -> Unit = {},
    onSelectRole: (SeatOccupancy) -> Unit,
    onNicknameChange: (String) -> Unit,
    onDifficultyChange: (BotDifficulty) -> Unit,
    onEditAvatarClick: () -> Unit
) {
    val theme = LocalLudoTheme.current
    val palette = theme.playerPalette(seat.color)
    val isUnset = seat.occupancy == null
    val teamTag = if (isTeamMatch) {
        if (seat.color == PlayerColor.RED || seat.color == PlayerColor.YELLOW) {
            "Team A • Red & Yellow"
        } else {
            "Team B • Green & Blue"
        }
    } else null

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isUnset) theme.surfaceVariant else palette.light,
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isUnset) theme.chipLine else palette.primary.copy(alpha = 0.65f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setup_seat_card_$idx")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isUnset) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(palette.primary)
                                .border(2.dp, theme.tokenEdge, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.onPrimary,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    } else {
                        val seatAvatar = PlayerAvatarCodec.resolve(
                            raw = seat.avatarId,
                            fallbackColor = seat.color,
                            isBot = seat.occupancy == SeatOccupancy.BOT,
                            seed = idx
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onEditAvatarClick)
                                .testTag("seat_${idx}_avatar_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            PlayerAvatarBadge(
                                avatar = seatAvatar,
                                size = 44.dp,
                                contentDescription = stringResource(
                                    R.string.avatar_customize_seat_subtitle,
                                    seat.nickname.ifBlank { seat.color.displayName }
                                ),
                                showEditBadge = true
                            )
                        }
                    }

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${seat.color.displayName} Seat",
                                style = MaterialTheme.typography.titleMedium,
                                color = theme.surfaceText,
                                fontWeight = FontWeight.Bold
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(palette.primary)
                            )
                        }
                        if (teamTag != null) {
                            Text(
                                text = teamTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.accessibleAccentOn(
                                    palette.primary,
                                    if (isUnset) theme.surfaceVariant else palette.light
                                ),
                                fontWeight = FontWeight.Bold
                            )
                        } else if (isUnset) {
                            Text(
                                text = "Select Human or Bot",
                                style = MaterialTheme.typography.labelSmall,
                                color = theme.surfaceMutedText
                            )
                        }
                    }
                }
            }

            if (allowColorPicker) {
                Spacer(Modifier.height(10.dp))
                val colorOrder = listOf(
                    PlayerColor.RED,
                    PlayerColor.BLUE,
                    PlayerColor.YELLOW,
                    PlayerColor.GREEN
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    colorOrder.forEach { optionColor ->
                        val optionPalette = theme.playerPalette(optionColor)
                        val isSelected = seat.color == optionColor
                        Surface(
                            onClick = { onSelectColor(optionColor) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .semantics {
                                    contentDescription = "Choose ${optionColor.displayName} for seat ${idx + 1}"
                                }
                                .testTag("seat_${idx}_color_${optionColor.name.lowercase()}"),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) optionPalette.primary else theme.surface,
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) optionPalette.primary else theme.chipLine
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = optionPalette.onPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(optionPalette.primary)
                                            .border(1.dp, theme.tokenEdge, CircleShape)
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = optionColor.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) optionPalette.onPrimary else theme.surfaceText,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Human vs Bot selection row (minimum 48dp touch height)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    Triple(SeatOccupancy.HUMAN, "Human", Icons.Filled.Person),
                    Triple(SeatOccupancy.BOT, "Bot", Icons.Filled.SmartToy)
                ).forEach { (role, label, icon) ->
                    val chosen = seat.occupancy == role
                    Surface(
                        onClick = { onSelectRole(role) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("seat_${idx}_${role.name.lowercase()}"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (chosen) palette.primary else theme.surface,
                        border = BorderStroke(
                            width = if (chosen) 2.dp else 1.dp,
                            color = if (chosen) palette.primary else theme.chipLine
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (chosen) Icons.Filled.Check else icon,
                                contentDescription = null,
                                tint = if (chosen) palette.onPrimary else theme.surfaceText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (chosen) palette.onPrimary else theme.surfaceText
                            )
                        }
                    }
                }
            }

            if (!isUnset) {
                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = seat.nickname,
                    onValueChange = onNicknameChange,
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.setup_nickname_hint),
                            color = theme.surfaceMutedText
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = theme.surface,
                        unfocusedContainerColor = theme.surface,
                        focusedBorderColor = palette.primary,
                        unfocusedBorderColor = theme.chipLine,
                        focusedTextColor = theme.surfaceText,
                        unfocusedTextColor = theme.surfaceText
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nickname_input_$idx")
                )

                if (seat.occupancy == SeatOccupancy.BOT) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Bot Difficulty",
                            style = MaterialTheme.typography.labelMedium,
                            color = theme.surfaceText,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BotDifficulty.entries.forEach { diff ->
                                val chosen = seat.botDifficulty == diff
                                Surface(
                                    onClick = { onDifficultyChange(diff) },
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("seat_${idx}_diff_${diff.name.lowercase()}"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (chosen) palette.primary else theme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (chosen) palette.primary else theme.chipLine
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = diff.displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (chosen) palette.onPrimary else theme.surfaceText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
