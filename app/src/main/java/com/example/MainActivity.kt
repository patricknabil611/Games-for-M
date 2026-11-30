package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.audio.LudoHapticsManager
import com.example.audio.SoundManager
import com.example.data.FrameRateOption
import com.example.data.GameId
import com.example.data.GraphicsConfig
import com.example.data.LocalGraphicsConfig
import com.example.data.MatchHistoryRepository
import com.example.data.SavedGameRepository
import com.example.data.SettingsRepository
import com.example.diagnostics.CrashLogManager
import com.example.engine.GameModeId
import com.example.engine.MatchFormat
import com.example.engine.TurnTimerOption
import com.example.online.AuthManager
import com.example.online.GuestProfileRepository
import com.example.online.OnlineProfileAndLeaderboardRepository
import com.example.online.OnlineRoomRepository
import com.example.online.RoomStatus
import com.example.online.isDeviceOnline
import com.example.ui.components.CrashLogDialog
import com.example.ui.game.GameViewModel
import com.example.ui.graphics.DisplayRefreshRateHelper
import com.example.ui.online.LeaderboardViewModel
import com.example.ui.online.OnlineAuthViewModel
import com.example.ui.online.OnlineGameViewModel
import com.example.ui.online.OnlineHubViewModel
import com.example.ui.online.StatsHistoryViewModel
import com.example.ui.screens.ChessHomeScreen
import com.example.ui.screens.GameBoardScreen
import com.example.ui.screens.GamePickerScreen
import com.example.ui.screens.GameSetupScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LeaderboardScreen
import com.example.ui.screens.ModeSelectionScreen
import com.example.ui.screens.OnlineAuthScreen
import com.example.ui.screens.OnlineHubScreen
import com.example.ui.screens.OnlineLobbyScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.StatsHistoryScreen
import com.example.ui.screens.TutorialScreen
import com.example.ui.screens.WinnerScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.LudoForMTheme
import com.example.ui.theme.LudoThemeId
import com.example.ui.theme.toLudoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

import com.example.chess.data.ChessSettingsRepository
import com.example.chess.data.ChessSettingsViewModel
import com.example.chess.online.ChessLeaderboardRepository
import com.example.chess.online.ChessOnlineRepository
import com.example.chess.ui.ChessLocalGameScreen
import com.example.chess.ui.ChessLocalMode
import com.example.chess.ui.ChessLocalViewModel
import com.example.chess.ui.ChessOnlineGameScreen
import com.example.chess.ui.ChessOnlineGameViewModel
import com.example.chess.ui.ChessOnlineHubScreen
import com.example.chess.ui.ChessOnlineHubViewModel
import com.example.chess.ui.ChessOnlineLobbyScreen
import com.example.chess.ui.ChessSettingsScreen
import com.example.ui.online.LeaderboardGameTab

object LudoRoutes {
    const val SPLASH = "splash"
    const val GAME_PICKER = "game_picker"
    const val CHESS_HOME = "chess_home"
    const val CHESS_GAME = "chess_game"
    const val CHESS_SETTINGS = "chess_settings"
    const val CHESS_ONLINE_HUB = "chess_online_hub"
    const val CHESS_ONLINE_LOBBY = "chess_online_lobby/{roomCode}"
    const val CHESS_ONLINE_GAME = "chess_online_game/{roomCode}"
    const val PICKER_AUTH = "picker_auth"
    const val HOME = "home"
    const val MODES = "modes"
    const val SETUP = "setup"
    const val GAME = "game"
    const val WINNER = "winner"
    const val SETTINGS = "settings"
    const val TUTORIAL = "tutorial"
    const val TUTORIAL_FIRST_LAUNCH = "tutorial_first_launch"
    const val STATS = "stats"
    const val ONLINE_AUTH = "online_auth"
    const val ONLINE_HUB = "online_hub"
    const val ONLINE_LOBBY = "online_lobby/{roomCode}"
    const val ONLINE_GAME = "online_game/{roomCode}"
    const val LEADERBOARD = "leaderboard"
    const val LEADERBOARD_CHESS = "leaderboard_chess"

    fun onlineLobby(roomCode: String) = "online_lobby/${roomCode.trim().uppercase()}"
    fun onlineGame(roomCode: String) = "online_game/${roomCode.trim().uppercase()}"
    fun chessOnlineLobby(roomCode: String) = "chess_online_lobby/${roomCode.trim().uppercase()}"
    fun chessOnlineGame(roomCode: String) = "chess_online_game/${roomCode.trim().uppercase()}"

    fun isChessRoute(route: String?): Boolean =
        route != null && (route.startsWith("chess_") || route == LEADERBOARD_CHESS)

    fun isHubRoute(route: String?): Boolean =
        route == null || route == SPLASH || route == GAME_PICKER || route == PICKER_AUTH
}

class MainActivity : ComponentActivity() {
    private var currentFrameRateOption: FrameRateOption = FrameRateOption.HZ_120

    override fun onResume() {
        super.onResume()
        DisplayRefreshRateHelper.applyFrameRate(this, currentFrameRateOption)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Read display refresh rate capabilities and persisted theme/frame rate before the first frame.
        val appContext = applicationContext
        val displayCapabilities = DisplayRefreshRateHelper.readCapabilities(this)
        val preloadedSettingsRepo = SettingsRepository(
            context = appContext,
            defaultMaxRefreshRateHz = displayCapabilities.maxRefreshRateHz,
            defaultSupportedFixedHz = displayCapabilities.supportedFixedHz
        )
        val (initialThemeId, initialFrameRate) = runBlocking(Dispatchers.IO) {
            preloadedSettingsRepo.readInitialThemeId() to preloadedSettingsRepo.readInitialFrameRate()
        }
        val coercedInitialFrameRate = FrameRateOption.coerceToSupported(
            option = initialFrameRate,
            supportedOptions = displayCapabilities.supportedOptions,
            maxSupportedHz = displayCapabilities.maxRefreshRateHz
        )
        currentFrameRateOption = coercedInitialFrameRate
        DisplayRefreshRateHelper.applyFrameRate(this, coercedInitialFrameRate)

        val initialTheme = initialThemeId.toLudoTheme()
        val initialBarArgb = initialTheme.bg.toArgb()
        val initialBarStyle = if (initialTheme.isLightSystemBars) {
            SystemBarStyle.light(scrim = initialBarArgb, darkScrim = initialBarArgb)
        } else {
            SystemBarStyle.dark(scrim = initialBarArgb)
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle
        )

        setContent {
            val activity = this
            val context = LocalContext.current.applicationContext
            val coroutineScope = rememberCoroutineScope()

            val settingsRepository = remember { preloadedSettingsRepo }
            val savedGameRepository = remember { SavedGameRepository(context) }
            val matchHistoryRepository = remember { MatchHistoryRepository(context) }
            val ludoSoundManager = remember { SoundManager(context) }
            val ludoHapticsManager = remember { LudoHapticsManager(context) }
            val chessSoundManager = remember { SoundManager(context) }
            val chessHapticsManager = remember { LudoHapticsManager(context) }

            val authManager = remember { AuthManager(context) }
            val guestRepo = remember { GuestProfileRepository(context) }
            val profileRepo = remember { OnlineProfileAndLeaderboardRepository(context) }
            val roomRepo = remember { OnlineRoomRepository(context) }
            val chessSettingsRepo = remember {
                ChessSettingsRepository(
                    context = context,
                    defaultMaxRefreshRateHz = displayCapabilities.maxRefreshRateHz,
                    defaultSupportedFixedHz = displayCapabilities.supportedFixedHz
                )
            }
            val chessOnlineRepo = remember { ChessOnlineRepository(context) }
            val chessLeaderboardRepo = remember { ChessLeaderboardRepository(context) }

            val crashLogger: (Throwable, String) -> Unit = remember(context) {
                { throwable, source ->
                    CrashLogManager.writeCrashLog(
                        context = context,
                        throwable = throwable,
                        source = source
                    )
                }
            }
            var pendingCrashLog by remember {
                mutableStateOf(CrashLogManager.readCrashLog(context))
            }

            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(
                    repository = settingsRepository,
                    initialThemeId = initialThemeId,
                    displayCapabilities = displayCapabilities
                )
            )
            val gameViewModel: GameViewModel = viewModel(
                factory = GameViewModel.Factory(
                    ludoSoundManager,
                    ludoHapticsManager,
                    savedGameRepository,
                    crashLogger
                )
            )
            val authViewModel: OnlineAuthViewModel = viewModel(
                factory = OnlineAuthViewModel.Factory(authManager, guestRepo, profileRepo)
            )
            val chessSettingsViewModel: ChessSettingsViewModel = viewModel(
                factory = ChessSettingsViewModel.Factory(chessSettingsRepo, displayCapabilities)
            )
            val chessLocalViewModel: ChessLocalViewModel = viewModel(
                factory = ChessLocalViewModel.Factory(chessSoundManager, chessHapticsManager)
            )

            val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
            val chessSettings by chessSettingsViewModel.settings.collectAsStateWithLifecycle()
            val gameUiState by gameViewModel.uiState.collectAsStateWithLifecycle()
            val authState by authViewModel.uiState.collectAsStateWithLifecycle()
            val savedGameSummary by savedGameRepository.savedGameSummaryFlow
                .collectAsStateWithLifecycle(initialValue = null)

            var selectedMode by remember { mutableStateOf(GameModeId.CLASSIC) }
            var selectedFormat by remember { mutableStateOf(MatchFormat.FOUR_PLAYERS) }
            var selectedTimer by remember { mutableStateOf(TurnTimerOption.FIFTEEN) }

            var attemptedOnlineAutoReconnect by rememberSaveable { mutableStateOf(false) }
            val navController = rememberNavController()
            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route
            val isChessRoute = LudoRoutes.isChessRoute(currentRoute)
            val isHubRoute = LudoRoutes.isHubRoute(currentRoute)

            val ludoGraphicsConfig = remember(settings) { settings.toGraphicsConfig() }
            val chessGraphicsConfig = remember(chessSettings) { chessSettings.toGraphicsConfig() }
            val hubGraphicsConfig = remember { GraphicsConfig() }

            val activeThemeId = if (isChessRoute || isHubRoute) LudoThemeId.DEFAULT else settings.themeId
            val activeGraphicsConfig = when {
                isChessRoute -> chessGraphicsConfig
                isHubRoute -> hubGraphicsConfig
                else -> ludoGraphicsConfig
            }
            val activeFrameRate = remember(isChessRoute, isHubRoute, settings, chessSettings, displayCapabilities) {
                when {
                    isChessRoute -> chessSettings.effectiveFrameRate(
                        supportedOptions = displayCapabilities.supportedOptions,
                        maxSupportedHz = displayCapabilities.maxRefreshRateHz
                    )
                    isHubRoute -> displayCapabilities.defaultFrameRate
                    else -> settings.effectiveFrameRate(
                        supportedOptions = displayCapabilities.supportedOptions,
                        maxSupportedHz = displayCapabilities.maxRefreshRateHz
                    )
                }
            }

            LudoForMTheme(themeId = activeThemeId) {
                CompositionLocalProvider(LocalGraphicsConfig provides activeGraphicsConfig) {
                pendingCrashLog?.let { crashText ->
                    CrashLogDialog(
                        crashLogText = crashText,
                        onDismissAndDelete = {
                            CrashLogManager.deleteCrashLog(context)
                            pendingCrashLog = null
                        }
                    )
                }

                LaunchedEffect(Unit) {
                    authViewModel.attemptAutoSignInOnce(activity)
                }

                // Ludo-only settings effects
                LaunchedEffect(settings) {
                    ludoSoundManager.updateSettings(
                        soundEffects = settings.soundEffectsEnabled,
                        soundEffectsVolume = settings.soundEffectsVolume
                    )
                    ludoHapticsManager.updateEnabled(settings.vibrationEnabled)
                    gameViewModel.updateAnimationSpeedMultiplier(settings.animationSpeed.durationMultiplier)
                }

                // Chess-only settings effects
                LaunchedEffect(chessSettings) {
                    chessSoundManager.updateSettings(
                        soundEffects = chessSettings.soundEffectsEnabled,
                        soundEffectsVolume = chessSettings.soundEffectsVolume
                    )
                    chessHapticsManager.updateEnabled(chessSettings.vibrationEnabled)
                }

                // Apply the active game's refresh rate without cross-game bleed
                LaunchedEffect(activeFrameRate) {
                    currentFrameRateOption = activeFrameRate
                    DisplayRefreshRateHelper.applyFrameRate(activity, activeFrameRate)
                }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, navController) {
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                ludoSoundManager.setForeground(true)
                                chessSoundManager.setForeground(true)
                            }
                            Lifecycle.Event.ON_PAUSE -> {
                                ludoSoundManager.setForeground(false)
                                chessSoundManager.setForeground(false)
                                if (navController.currentBackStackEntry?.destination?.route == LudoRoutes.GAME) {
                                    gameViewModel.saveCurrentProgressIfActive()
                                }
                            }
                            else -> Unit
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                        ludoSoundManager.release()
                        chessSoundManager.release()
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = LudoRoutes.SPLASH,
                    enterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(240)
                        ) + fadeIn(animationSpec = tween(220))
                    },
                    exitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(240),
                            targetOffset = { it / 4 }
                        ) + fadeOut(animationSpec = tween(180))
                    },
                    popEnterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(240),
                            initialOffset = { it / 4 }
                        ) + fadeIn(animationSpec = tween(220))
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(240)
                        ) + fadeOut(animationSpec = tween(180))
                    }
                ) {
                    composable(
                        route = LudoRoutes.SPLASH,
                        enterTransition = { fadeIn(tween(200)) },
                        exitTransition = { fadeOut(tween(240)) }
                    ) {
                        SplashScreen(
                            onSplashFinished = {
                                navController.navigate(LudoRoutes.GAME_PICKER) {
                                    popUpTo(LudoRoutes.SPLASH) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(
                        route = LudoRoutes.GAME_PICKER,
                        enterTransition = { fadeIn(tween(220)) },
                        exitTransition = { fadeOut(tween(180)) }
                    ) {
                        GamePickerScreen(
                            authState = authState,
                            lastPlayedGame = settings.lastPlayedGame,
                            onSelectLudo = {
                                settingsViewModel.setLastPlayedGame(GameId.LUDO)
                                navController.navigate(LudoRoutes.HOME)
                            },
                            onSelectChess = {
                                settingsViewModel.setLastPlayedGame(GameId.CHESS)
                                navController.navigate(LudoRoutes.CHESS_HOME)
                            },
                            onAccountClick = {
                                if (authState.isSignedInWithGoogle) {
                                    navController.navigate(LudoRoutes.STATS)
                                } else {
                                    navController.navigate(LudoRoutes.PICKER_AUTH)
                                }
                            }
                        )
                    }

                    composable(LudoRoutes.PICKER_AUTH) {
                        val user = authState.firebaseUser
                        LaunchedEffect(user?.uid) {
                            if (user != null) {
                                navController.popBackStack()
                            }
                        }
                        OnlineAuthScreen(
                            authState = authState,
                            onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                            onContinueAsGuest = { nickname ->
                                authViewModel.continueAsGuest(nickname) {
                                    navController.popBackStack()
                                }
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable(LudoRoutes.CHESS_HOME) {
                        ChessHomeScreen(
                            chessSettings = chessSettings,
                            onToggleAutoFlip = chessSettingsViewModel::setAutoFlipPassAndPlay,
                            onStartPassAndPlay = { timeControl ->
                                chessLocalViewModel.startNewMatch(
                                    mode = ChessLocalMode.PASS_AND_PLAY,
                                    timeControl = timeControl
                                )
                                navController.navigate(LudoRoutes.CHESS_GAME)
                            },
                            onStartVsBot = { difficulty, sideChoice, timeControl ->
                                chessLocalViewModel.startNewMatch(
                                    mode = ChessLocalMode.VS_BOT,
                                    timeControl = timeControl,
                                    botDifficulty = difficulty,
                                    sideChoice = sideChoice
                                )
                                navController.navigate(LudoRoutes.CHESS_GAME)
                            },
                            onOpenOnlineChess = {
                                navController.navigate(LudoRoutes.CHESS_ONLINE_HUB)
                            },
                            onOpenChessSettings = {
                                navController.navigate(LudoRoutes.CHESS_SETTINGS)
                            },
                            onOpenChessLeaderboard = {
                                navController.navigate(LudoRoutes.LEADERBOARD_CHESS)
                            },
                            onSwitchGameClick = {
                                if (!navController.popBackStack(LudoRoutes.GAME_PICKER, inclusive = false)) {
                                    navController.navigate(LudoRoutes.GAME_PICKER) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }

                    composable(LudoRoutes.CHESS_GAME) {
                        ChessLocalGameScreen(
                            viewModel = chessLocalViewModel,
                            chessSettings = chessSettings,
                            onToggleAutoFlip = chessSettingsViewModel::setAutoFlipPassAndPlay,
                            onOpenChessSettings = { navController.navigate(LudoRoutes.CHESS_SETTINGS) },
                            onBackToMenu = {
                                chessLocalViewModel.stopMatch()
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(LudoRoutes.CHESS_SETTINGS) {
                        ChessSettingsScreen(
                            viewModel = chessSettingsViewModel,
                            onSoundEffectsVolumeLiveChange = { vol ->
                                chessSoundManager.updateSettings(
                                    soundEffects = vol > 0f,
                                    soundEffectsVolume = vol
                                )
                            },
                            onSoundEffectsVolumeCommit = { vol ->
                                chessSoundManager.updateSettings(
                                    soundEffects = vol > 0f,
                                    soundEffectsVolume = vol
                                )
                                chessSettingsViewModel.setSoundEffectsVolume(vol)
                                if (vol > 0f) {
                                    chessSoundManager.playTokenMove()
                                }
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable(LudoRoutes.CHESS_ONLINE_HUB) {
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                subtitleOverride = "Sign in with Google to play Online Chess, match with friends, and climb the Chess Leaderboard.",
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.CHESS_HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid) {
                                val chessHubVm: ChessOnlineHubViewModel = viewModel(
                                    key = "chess_online_hub_${currentUser.uid}",
                                    factory = ChessOnlineHubViewModel.Factory(currentUser.uid, chessOnlineRepo)
                                )
                                ChessOnlineHubScreen(
                                    viewModel = chessHubVm,
                                    playerNickname = authState.effectiveNickname,
                                    playerAvatarId = authState.effectiveAvatarId,
                                    onOpenLobby = { code ->
                                        navController.navigate(LudoRoutes.chessOnlineLobby(code))
                                    },
                                    onOpenActiveMatch = { code ->
                                        navController.navigate(LudoRoutes.chessOnlineGame(code))
                                    },
                                    onOpenLeaderboard = {
                                        navController.navigate(LudoRoutes.LEADERBOARD_CHESS)
                                    },
                                    onBackClick = { navController.popBackStack() }
                                )
                            }
                        }
                    }

                    composable(
                        route = LudoRoutes.CHESS_ONLINE_LOBBY,
                        arguments = listOf(navArgument("roomCode") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val roomCode = backStackEntry.arguments?.getString("roomCode").orEmpty()
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.CHESS_HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid, roomCode) {
                                val chessGameVm: ChessOnlineGameViewModel = viewModel(
                                    key = "chess_online_lobby_${currentUser.uid}_$roomCode",
                                    factory = ChessOnlineGameViewModel.Factory(
                                        roomCode = roomCode,
                                        myUid = currentUser.uid,
                                        myNickname = authState.effectiveNickname,
                                        myAvatarId = authState.effectiveAvatarId,
                                        repository = chessOnlineRepo,
                                        leaderboardRepository = chessLeaderboardRepo,
                                        soundManager = chessSoundManager,
                                        hapticsManager = chessHapticsManager
                                    )
                                )
                                ChessOnlineLobbyScreen(
                                    viewModel = chessGameVm,
                                    onMatchStarted = { code ->
                                        navController.navigate(LudoRoutes.chessOnlineGame(code)) {
                                            popUpTo(LudoRoutes.CHESS_ONLINE_HUB)
                                        }
                                    },
                                    onLeaveLobby = { navController.popBackStack() }
                                )
                            }
                        }
                    }

                    composable(
                        route = LudoRoutes.CHESS_ONLINE_GAME,
                        arguments = listOf(navArgument("roomCode") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val roomCode = backStackEntry.arguments?.getString("roomCode").orEmpty()
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.CHESS_HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid, roomCode) {
                                val chessGameVm: ChessOnlineGameViewModel = viewModel(
                                    key = "chess_online_game_${currentUser.uid}_$roomCode",
                                    factory = ChessOnlineGameViewModel.Factory(
                                        roomCode = roomCode,
                                        myUid = currentUser.uid,
                                        myNickname = authState.effectiveNickname,
                                        myAvatarId = authState.effectiveAvatarId,
                                        repository = chessOnlineRepo,
                                        leaderboardRepository = chessLeaderboardRepo,
                                        soundManager = chessSoundManager,
                                        hapticsManager = chessHapticsManager
                                    )
                                )
                                ChessOnlineGameScreen(
                                    viewModel = chessGameVm,
                                    chessSettings = chessSettings,
                                    onOpenChessSettings = { navController.navigate(LudoRoutes.CHESS_SETTINGS) },
                                    onExitMatch = {
                                        if (!navController.popBackStack(LudoRoutes.CHESS_ONLINE_HUB, inclusive = false)) {
                                            navController.popBackStack(LudoRoutes.CHESS_HOME, inclusive = false)
                                        }
                                    }
                                )
                            }
                        }
                    }

                    composable(LudoRoutes.TUTORIAL_FIRST_LAUNCH) {
                        TutorialScreen(
                            isFirstLaunch = true,
                            onCompleteOrSkip = {
                                settingsViewModel.markTutorialSeen()
                                navController.navigate(LudoRoutes.HOME) {
                                    popUpTo(LudoRoutes.TUTORIAL_FIRST_LAUNCH) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(LudoRoutes.HOME) {
                        val signedInUid = authState.firebaseUser?.uid
                        LaunchedEffect(signedInUid, settings.isLoaded) {
                            if (!attemptedOnlineAutoReconnect &&
                                settings.isLoaded &&
                                signedInUid != null &&
                                isDeviceOnline(context)
                            ) {
                                attemptedOnlineAutoReconnect = true
                                val runningRoom = roomRepo.findRunningRoomForUser(
                                    uid = signedInUid,
                                    preferredRoomCode = settings.activeOnlineRoomCode
                                )
                                if (runningRoom != null) {
                                    settingsViewModel.setActiveOnlineRoomCode(runningRoom.roomCode)
                                    navController.navigate(LudoRoutes.onlineGame(runningRoom.roomCode))
                                } else if (settings.activeOnlineRoomCode.isNotBlank()) {
                                    settingsViewModel.setActiveOnlineRoomCode("")
                                }
                            }
                        }

                        HomeScreen(
                            authState = authState,
                            savedGameSummary = savedGameSummary,
                            onResumeSavedGame = {
                                coroutineScope.launch {
                                    val saved = savedGameRepository.loadSavedGame()
                                    if (saved != null && !saved.isMatchFinished) {
                                        gameViewModel.resumeSavedMatch(saved)
                                        navController.navigate(LudoRoutes.GAME)
                                    } else {
                                        savedGameRepository.clearSavedGame()
                                    }
                                }
                            },
                            onDiscardSavedGame = {
                                coroutineScope.launch { savedGameRepository.clearSavedGame() }
                            },
                            onPlayClick = { navController.navigate(LudoRoutes.MODES) },
                            onPlayOnlineClick = { navController.navigate(LudoRoutes.ONLINE_HUB) },
                            onLeaderboardClick = { navController.navigate(LudoRoutes.LEADERBOARD) },
                            onStatsClick = { navController.navigate(LudoRoutes.STATS) },
                            onTutorialClick = { navController.navigate(LudoRoutes.TUTORIAL) },
                            onAccountClick = {
                                if (authState.isSignedInWithGoogle) {
                                    navController.navigate(LudoRoutes.STATS)
                                } else {
                                    navController.navigate(LudoRoutes.ONLINE_AUTH)
                                }
                            },
                            onSettingsClick = { navController.navigate(LudoRoutes.SETTINGS) },
                            onSwitchGameClick = {
                                if (!navController.popBackStack(LudoRoutes.GAME_PICKER, inclusive = false)) {
                                    navController.navigate(LudoRoutes.GAME_PICKER) {
                                        launchSingleTop = true
                                    }
                                }
                            }
                        )
                    }

                    composable(LudoRoutes.TUTORIAL) {
                        TutorialScreen(
                            isFirstLaunch = false,
                            onCompleteOrSkip = {
                                settingsViewModel.markTutorialSeen()
                                navController.popBackStack()
                            },
                            onPlayNowClick = {
                                settingsViewModel.markTutorialSeen()
                                navController.navigate(LudoRoutes.MODES) {
                                    popUpTo(LudoRoutes.HOME)
                                }
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable(LudoRoutes.STATS) {
                        val scopeUid = authState.firebaseUser?.uid
                        key(scopeUid ?: "guest_stats") {
                            val statsVm: StatsHistoryViewModel = viewModel(
                                key = "stats_history_${scopeUid ?: "guest"}",
                                factory = StatsHistoryViewModel.Factory(scopeUid, matchHistoryRepository)
                            )
                            val historyState by statsVm.uiState.collectAsStateWithLifecycle()

                            StatsHistoryScreen(
                                authState = authState,
                                historyState = historyState,
                                onEditNickname = { newName -> authViewModel.updateNickname(newName) },
                                onEditAvatar = { newAvatar -> authViewModel.updateAvatar(newAvatar) },
                                onUpgradeOrSignInClick = { navController.navigate(LudoRoutes.ONLINE_AUTH) },
                                onBackClick = { navController.popBackStack() }
                            )
                        }
                    }

                    composable(LudoRoutes.ONLINE_AUTH) {
                        val user = authState.firebaseUser
                        LaunchedEffect(user?.uid) {
                            if (user != null) {
                                navController.navigate(LudoRoutes.ONLINE_HUB) {
                                    popUpTo(LudoRoutes.ONLINE_AUTH) { inclusive = true }
                                }
                            }
                        }
                        OnlineAuthScreen(
                            authState = authState,
                            onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                            onContinueAsGuest = { nickname ->
                                authViewModel.continueAsGuest(nickname) {
                                    navController.popBackStack()
                                }
                            },
                            onBackClick = { navController.popBackStack() }
                        )
                    }

                    composable(LudoRoutes.ONLINE_HUB) {
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid) {
                                val hubViewModel: OnlineHubViewModel = viewModel(
                                    key = "online_hub_${currentUser.uid}",
                                    factory = OnlineHubViewModel.Factory(currentUser.uid, roomRepo)
                                )
                                val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()

                                val startedCode = hubState.currentLobbyRoom
                                    ?.takeIf { it.status == RoomStatus.PLAYING }
                                    ?.roomCode
                                LaunchedEffect(startedCode) {
                                    if (startedCode != null) {
                                        navController.navigate(LudoRoutes.onlineGame(startedCode))
                                    }
                                }

                                OnlineHubScreen(
                                    authState = authState,
                                    hubState = hubState,
                                    onCreatePrivateRoom = { mode, matchFormat, timedSec, turnTimerSec, preferredColor ->
                                        hubViewModel.createPrivateRoom(
                                            nickname = authState.effectiveNickname,
                                            mode = mode,
                                            matchFormat = matchFormat,
                                            timedDurationSeconds = timedSec,
                                            turnTimerSeconds = turnTimerSec,
                                            avatarId = authState.effectiveAvatarId,
                                            preferredHostColor = preferredColor
                                        ) { code ->
                                            navController.navigate(LudoRoutes.onlineLobby(code))
                                        }
                                    },
                                    onJoinByCode = { code ->
                                        hubViewModel.joinRoomByCode(
                                            roomCode = code,
                                            nickname = authState.effectiveNickname,
                                            avatarId = authState.effectiveAvatarId
                                        ) { room ->
                                            if (room.status == RoomStatus.PLAYING) {
                                                navController.navigate(LudoRoutes.onlineGame(room.roomCode))
                                            } else {
                                                navController.navigate(LudoRoutes.onlineLobby(room.roomCode))
                                            }
                                        }
                                    },
                                    onStartMatchmaking = { mode, matchFormat, timedSec, turnTimerSec, preferredColor ->
                                        hubViewModel.startMatchmaking(
                                            nickname = authState.effectiveNickname,
                                            mode = mode,
                                            matchFormat = matchFormat,
                                            timedDurationSeconds = timedSec,
                                            turnTimerSeconds = turnTimerSec,
                                            avatarId = authState.effectiveAvatarId,
                                            preferredHostColor = preferredColor
                                        )
                                    },
                                    onCancelMatchmaking = { hubViewModel.cancelMatchmaking() },
                                    onFillMatchmakingWithBots = { hubViewModel.fillMatchmakingWithBotsAndStart() },
                                    onRejoinRoom = { room ->
                                        if (room.status == RoomStatus.PLAYING) {
                                            navController.navigate(LudoRoutes.onlineGame(room.roomCode))
                                        } else {
                                            navController.navigate(LudoRoutes.onlineLobby(room.roomCode))
                                        }
                                    },
                                    onOpenLeaderboard = { navController.navigate(LudoRoutes.LEADERBOARD) },
                                    onSignOut = {
                                        authViewModel.signOut()
                                        navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                    },
                                    onBackClick = { navController.popBackStack() }
                                )
                            }
                        }
                    }

                    composable(
                        route = LudoRoutes.ONLINE_LOBBY,
                        arguments = listOf(navArgument("roomCode") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val roomCode = backStackEntry.arguments?.getString("roomCode").orEmpty()
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid, roomCode) {
                                val hubViewModel: OnlineHubViewModel = viewModel(
                                    key = "online_lobby_${currentUser.uid}_$roomCode",
                                    factory = OnlineHubViewModel.Factory(currentUser.uid, roomRepo)
                                )
                                val hubState by hubViewModel.uiState.collectAsStateWithLifecycle()

                                LaunchedEffect(roomCode) {
                                    hubViewModel.observeLobby(roomCode, isMatchmaking = false)
                                }

                                val lobbyRoom = hubState.currentLobbyRoom
                                LaunchedEffect(lobbyRoom?.status) {
                                    when (lobbyRoom?.status) {
                                        RoomStatus.PLAYING -> {
                                            navController.navigate(LudoRoutes.onlineGame(roomCode)) {
                                                popUpTo(LudoRoutes.ONLINE_HUB)
                                            }
                                        }
                                        RoomStatus.CLOSED -> {
                                            navController.popBackStack()
                                        }
                                        else -> Unit
                                    }
                                }

                                OnlineLobbyScreen(
                                    room = lobbyRoom,
                                    myUid = currentUser.uid,
                                    isBusy = hubState.isBusy,
                                    errorMessage = hubState.errorMessage,
                                    onSetSeatBot = { idx, diff -> hubViewModel.setLobbySeatBot(idx, diff) },
                                    onStartMatch = { hubViewModel.startLobbyMatch(fillOpenWithBots = true) },
                                    onLeaveLobby = {
                                        hubViewModel.leaveLobby {
                                            navController.popBackStack()
                                        }
                                    }
                                )
                            }
                        }
                    }

                    composable(
                        route = LudoRoutes.ONLINE_GAME,
                        arguments = listOf(navArgument("roomCode") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val roomCode = backStackEntry.arguments?.getString("roomCode").orEmpty()
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid, roomCode) {
                                val onlineGameVm: OnlineGameViewModel = viewModel(
                                    key = "online_game_${currentUser.uid}_$roomCode",
                                    factory = OnlineGameViewModel.Factory(
                                        uid = currentUser.uid,
                                        roomCode = roomCode,
                                        myNickname = authState.effectiveNickname,
                                        roomRepo = roomRepo,
                                        profileRepo = profileRepo,
                                        soundManager = ludoSoundManager,
                                        hapticsManager = ludoHapticsManager,
                                        matchHistoryRepo = matchHistoryRepository,
                                        crashLogger = crashLogger
                                    )
                                )
                                val wrapper by onlineGameVm.state.collectAsStateWithLifecycle()

                                LaunchedEffect(settings.animationSpeed) {
                                    onlineGameVm.updateAnimationSpeedMultiplier(
                                        settings.animationSpeed.durationMultiplier
                                    )
                                }

                                LaunchedEffect(roomCode) {
                                    settingsViewModel.setActiveOnlineRoomCode(roomCode)
                                }

                                LaunchedEffect(wrapper.isRoomClosed, wrapper.room?.status) {
                                    if (wrapper.isRoomClosed) {
                                        settingsViewModel.setActiveOnlineRoomCode("")
                                        if (!navController.popBackStack(LudoRoutes.ONLINE_HUB, inclusive = false)) {
                                            navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                        }
                                    } else if (wrapper.room?.status == RoomStatus.FINISHED) {
                                        settingsViewModel.setActiveOnlineRoomCode("")
                                    }
                                }

                                val roomStatus = wrapper.room?.status
                                val showingHomeCelebration = wrapper.gameUiState.allTokensHomeCelebration != null
                                if (roomStatus == RoomStatus.FINISHED && !showingHomeCelebration) {
                                    WinnerScreen(
                                        gameState = wrapper.gameUiState.gameState,
                                        onlineRematchUi = wrapper.rematchUi,
                                        onRematchClick = { onlineGameVm.voteRematch() },
                                        onHomeClick = {
                                            settingsViewModel.setActiveOnlineRoomCode("")
                                            onlineGameVm.leaveOnlineMatch {
                                                if (!navController.popBackStack(LudoRoutes.ONLINE_HUB, inclusive = false)) {
                                                    navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                                }
                                            }
                                        }
                                    )
                                } else {
                                    var manualGuideOpen by remember { mutableStateOf(false) }
                                    val activeMode = wrapper.gameUiState.gameState.mode
                                    val showBoardGuide = wrapper.room != null && (
                                        manualGuideOpen || (
                                            settings.isLoaded && !settings.hasSeenModeGuide(activeMode)
                                            )
                                        )
                                    GameBoardScreen(
                                        uiState = wrapper.gameUiState,
                                        showPowerUpGuide = showBoardGuide,
                                        onOpenPowerUpGuide = { manualGuideOpen = true },
                                        onDismissPowerUpGuide = {
                                            manualGuideOpen = false
                                            if (!settings.hasSeenModeGuide(activeMode)) {
                                                settingsViewModel.markModeGuideSeen(activeMode)
                                            }
                                        },
                                        onOpenSettings = { navController.navigate(LudoRoutes.SETTINGS) },
                                        onBombSquareSelected = { onlineGameVm.onBombSquareSelected(it) },
                                        isOnlineMode = true,
                                        onlineRoomCode = roomCode,
                                        isLocalPlayersTurn = wrapper.isLocalPlayersTurn,
                                        localViewerColor = wrapper.localColor,
                                        onlineLoading = wrapper.room == null && !wrapper.isRoomClosed,
                                        onlineErrorMessage = wrapper.errorMessage,
                                        onRollDice = { onlineGameVm.onRollDiceTapped() },
                                        onSelectDieValue = { onlineGameVm.onSelectDieValue(it) },
                                        onSelectDieSlot = { onlineGameVm.onSelectDieSlot(it) },
                                        onApplyDoubleDice = { onlineGameVm.onApplyDoubleDice(it) },
                                        onApplyDoubleDiceSlot = { onlineGameVm.onApplyDoubleDiceSlot(it) },
                                        onTokenTapped = { onlineGameVm.onTokenTapped(it) },
                                        onMoveSelected = { onlineGameVm.onMoveSelected(it) },
                                        onMoveSequenceSelected = { onlineGameVm.onMoveSequenceSelected(it) },
                                        onPause = { onlineGameVm.pauseMenuOpen(true) },
                                        onResume = { onlineGameVm.pauseMenuOpen(false) },
                                        onRestart = {},
                                        onEndMatchEarly = {},
                                        onQuitToMenu = {
                                            settingsViewModel.setActiveOnlineRoomCode("")
                                            onlineGameVm.leaveOnlineMatch {
                                                if (!navController.popBackStack(LudoRoutes.ONLINE_HUB, inclusive = false)) {
                                                    navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                                }
                                            }
                                        },
                                        onMatchFinished = { },
                                        onDismissAllTokensHomeCelebration = {
                                            onlineGameVm.dismissAllTokensHomeCelebration()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    composable(LudoRoutes.LEADERBOARD) {
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                subtitleOverride = "Global Leaderboard is exclusively for Google Accounts. Sign in with Google to view Top 100 rankings and your global rank!",
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid) {
                                val leaderboardVm: LeaderboardViewModel = viewModel(
                                    key = "leaderboard_${currentUser.uid}",
                                    factory = LeaderboardViewModel.Factory(
                                        uid = currentUser.uid,
                                        repo = profileRepo,
                                        chessRepo = chessLeaderboardRepo,
                                        initialGameTab = LeaderboardGameTab.LUDO
                                    )
                                )
                                val selectedGameTab by leaderboardVm.selectedGameTab.collectAsStateWithLifecycle()
                                val selectedTab by leaderboardVm.selectedTab.collectAsStateWithLifecycle()
                                val selectedModeFilter by leaderboardVm.selectedMode.collectAsStateWithLifecycle()
                                val lbState by leaderboardVm.uiState.collectAsStateWithLifecycle()
                                val chessLbState by leaderboardVm.chessUiState.collectAsStateWithLifecycle()

                                LeaderboardScreen(
                                    selectedTab = selectedTab,
                                    uiState = lbState,
                                    myUid = currentUser.uid,
                                    onSelectTab = leaderboardVm::selectTab,
                                    onBackClick = { navController.popBackStack() },
                                    selectedMode = selectedModeFilter,
                                    onSelectModeFilter = leaderboardVm::selectModeFilter,
                                    selectedGameTab = selectedGameTab,
                                    onSelectGameTab = leaderboardVm::selectGameTab,
                                    chessUiState = chessLbState
                                )
                            }
                        }
                    }

                    composable(LudoRoutes.LEADERBOARD_CHESS) {
                        val currentUser = authState.firebaseUser
                        if (currentUser == null) {
                            OnlineAuthScreen(
                                authState = authState,
                                subtitleOverride = "Global Leaderboard is exclusively for Google Accounts. Sign in with Google to view Chess and Ludo rankings!",
                                onGoogleSignIn = { act -> authViewModel.signInWithGoogle(act) },
                                onContinueAsGuest = { nickname ->
                                    authViewModel.continueAsGuest(nickname) {
                                        navController.popBackStack(LudoRoutes.CHESS_HOME, inclusive = false)
                                    }
                                },
                                onBackClick = { navController.popBackStack() }
                            )
                        } else {
                            key(currentUser.uid, "chess") {
                                val leaderboardVm: LeaderboardViewModel = viewModel(
                                    key = "leaderboard_chess_${currentUser.uid}",
                                    factory = LeaderboardViewModel.Factory(
                                        uid = currentUser.uid,
                                        repo = profileRepo,
                                        chessRepo = chessLeaderboardRepo,
                                        initialGameTab = LeaderboardGameTab.CHESS
                                    )
                                )
                                val selectedGameTab by leaderboardVm.selectedGameTab.collectAsStateWithLifecycle()
                                val selectedTab by leaderboardVm.selectedTab.collectAsStateWithLifecycle()
                                val selectedModeFilter by leaderboardVm.selectedMode.collectAsStateWithLifecycle()
                                val lbState by leaderboardVm.uiState.collectAsStateWithLifecycle()
                                val chessLbState by leaderboardVm.chessUiState.collectAsStateWithLifecycle()

                                LeaderboardScreen(
                                    selectedTab = selectedTab,
                                    uiState = lbState,
                                    myUid = currentUser.uid,
                                    onSelectTab = leaderboardVm::selectTab,
                                    onBackClick = { navController.popBackStack() },
                                    selectedMode = selectedModeFilter,
                                    onSelectModeFilter = leaderboardVm::selectModeFilter,
                                    selectedGameTab = selectedGameTab,
                                    onSelectGameTab = leaderboardVm::selectGameTab,
                                    chessUiState = chessLbState
                                )
                            }
                        }
                    }

                    composable(LudoRoutes.MODES) {
                        ModeSelectionScreen(
                            initialMode = selectedMode,
                            initialFormat = selectedFormat,
                            initialTimer = selectedTimer,
                            onBackClick = { navController.popBackStack() },
                            onStartSelected = { mode, format, timer ->
                                selectedMode = mode
                                selectedFormat = format
                                selectedTimer = timer
                                navController.navigate(LudoRoutes.SETUP)
                            }
                        )
                    }

                    composable(LudoRoutes.SETUP) {
                        GameSetupScreen(
                            selectedMode = selectedMode,
                            initialFormat = selectedFormat,
                            initialTimer = selectedTimer,
                            defaultProfileNickname = authState.effectiveNickname,
                            defaultProfileAvatarId = authState.effectiveAvatarId,
                            showPowerUpGuide = false,
                            onDismissPowerUpGuide = { settingsViewModel.markPowerUpGuideSeen() },
                            onBackClick = { navController.popBackStack() },
                            onStartMatch = { setups, mode, matchFormat, timedDurationSec, turnTimerSec ->
                                gameViewModel.startMatch(
                                    setups = setups,
                                    mode = mode,
                                    matchFormat = matchFormat,
                                    timedDurationSeconds = timedDurationSec,
                                    turnTimerSeconds = turnTimerSec
                                )
                                navController.navigate(LudoRoutes.GAME) {
                                    popUpTo(LudoRoutes.HOME)
                                }
                            }
                        )
                    }

                    composable(LudoRoutes.GAME) {
                        var manualGuideOpen by remember { mutableStateOf(false) }
                        val activeMode = gameUiState.gameState.mode
                        val showModeRulesGuide = manualGuideOpen || (
                            settings.isLoaded && !settings.hasSeenModeGuide(activeMode)
                            )
                        LaunchedEffect(showModeRulesGuide) {
                            gameViewModel.setGuideOverlayVisible(showModeRulesGuide)
                        }

                        GameBoardScreen(
                            uiState = gameUiState,
                            showPowerUpGuide = showModeRulesGuide,
                            onOpenPowerUpGuide = { manualGuideOpen = true },
                            onDismissPowerUpGuide = {
                                manualGuideOpen = false
                                if (!settings.hasSeenModeGuide(activeMode)) {
                                    settingsViewModel.markModeGuideSeen(activeMode)
                                }
                            },
                            onOpenSettings = { navController.navigate(LudoRoutes.SETTINGS) },
                            onBombSquareSelected = { trackIdx -> gameViewModel.onBombSquareSelected(trackIdx) },
                            onRollDice = { gameViewModel.onRollDiceTapped() },
                            onDiceRollStarted = { gameViewModel.onHumanDiceRollStarted() },
                            onDiceRollResult = { rolled ->
                                gameViewModel.onHumanDiceRollCompleted(rolled)
                            },
                            onDoubleDiceRollResult = { dieA, dieB ->
                                gameViewModel.onHumanDoubleDiceRollCompleted(dieA, dieB)
                            },
                            onSelectDieValue = { dieVal -> gameViewModel.onSelectDieValue(dieVal) },
                            onSelectDieSlot = { slotId -> gameViewModel.onSelectDieSlot(slotId) },
                            onApplyDoubleDice = { dieVal -> gameViewModel.onApplyDoubleDice(dieVal) },
                            onApplyDoubleDiceSlot = { slotId -> gameViewModel.onApplyDoubleDiceSlot(slotId) },
                            onTokenTapped = { tokenRef -> gameViewModel.onTokenTapped(tokenRef) },
                            onMoveSelected = { move -> gameViewModel.onMoveSelected(move) },
                            onMoveSequenceSelected = { seq -> gameViewModel.onMoveSequenceSelected(seq) },
                            onPause = { gameViewModel.pauseGame() },
                            onResume = { gameViewModel.resumeGame() },
                            onRestart = { gameViewModel.rematch() },
                            onEndMatchEarly = { gameViewModel.endMatchEarly() },
                            onQuitToMenu = {
                                gameViewModel.stopMatch()
                                navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                            },
                            onMatchFinished = {
                                val finalState = gameUiState.gameState
                                val winnerColor = finalState.finishOrder.firstOrNull()
                                val firstHuman = finalState.players.firstOrNull { !it.setup.isBot }
                                if (firstHuman != null && winnerColor != null) {
                                    val humanWon = firstHuman.color == winnerColor ||
                                        (finalState.isTeamMatch && firstHuman.color == winnerColor.opposite())
                                    authViewModel.recordLocalMatchOutcomeForGuest(won = humanWon)
                                }
                                coroutineScope.launch {
                                    savedGameRepository.clearSavedGame()
                                    matchHistoryRepository.recordMatch(
                                        entry = MatchHistoryRepository.buildEntryFromGameState(
                                            finalState = finalState,
                                            onlineMatch = false,
                                            localColor = firstHuman?.color
                                        ),
                                        authenticatedUid = authState.firebaseUser?.uid
                                    )
                                }
                                navController.navigate(LudoRoutes.WINNER) {
                                    popUpTo(LudoRoutes.GAME) { inclusive = true }
                                }
                            },
                            onDismissAllTokensHomeCelebration = {
                                gameViewModel.dismissAllTokensHomeCelebration()
                            }
                        )
                    }

                    composable(LudoRoutes.WINNER) {
                        WinnerScreen(
                            gameState = gameUiState.gameState,
                            onRematchClick = {
                                gameViewModel.rematch()
                                navController.navigate(LudoRoutes.GAME) {
                                    popUpTo(LudoRoutes.WINNER) { inclusive = true }
                                }
                            },
                            onHomeClick = {
                                gameViewModel.stopMatch()
                                navController.popBackStack(LudoRoutes.HOME, inclusive = false)
                            }
                        )
                    }

                    composable(LudoRoutes.SETTINGS) {
                        SettingsScreen(
                            settings = settings,
                            displayCapabilities = displayCapabilities,
                            onSelectTheme = settingsViewModel::setTheme,
                            onSelectGraphicsQuality = settingsViewModel::setGraphicsQuality,
                            onSelectFrameRate = settingsViewModel::setFrameRate,
                            onSelectAnimationSpeed = settingsViewModel::setAnimationSpeed,
                            onToggleBoardDepth = settingsViewModel::setBoardDepthEnabled,
                            onToggleTokenGlow = settingsViewModel::setTokenGlowEnabled,
                            onToggleParticleEffects = settingsViewModel::setParticleEffectsEnabled,
                            onToggleDice3D = settingsViewModel::setDice3DEnabled,
                            onToggleAnimatedBackground = settingsViewModel::setAnimatedBackgroundEnabled,
                            onToggleBatterySaver = settingsViewModel::setBatterySaverEnabled,
                            onToggleShowFps = settingsViewModel::setShowFpsCounter,
                            onToggleSoundEffects = settingsViewModel::setSoundEffects,
                            onSoundEffectsVolumeLiveChange = { vol ->
                                ludoSoundManager.updateSettings(
                                    soundEffects = vol > 0f,
                                    soundEffectsVolume = vol
                                )
                            },
                            onSoundEffectsVolumeCommit = { vol ->
                                ludoSoundManager.updateSettings(
                                    soundEffects = vol > 0f,
                                    soundEffectsVolume = vol
                                )
                                settingsViewModel.setSoundEffectsVolume(vol)
                                if (vol > 0f) {
                                    ludoSoundManager.playTokenMove()
                                }
                            },
                            onToggleVibration = settingsViewModel::setVibration,
                            onReplayTutorialClick = { navController.navigate(LudoRoutes.TUTORIAL) },
                            onBackClick = { navController.popBackStack() }
                        )
                    }
                }
                }
            }
        }
    }
}
