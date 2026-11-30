package com.example.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.chess.online.ChessLeaderboardRepository
import com.example.chess.online.ChessLeaderboardSnapshot
import com.example.engine.GameModeId
import com.example.online.LeaderboardSnapshot
import com.example.online.OnlineProfileAndLeaderboardRepository
import com.example.online.friendlyNetworkErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LeaderboardGameTab {
    LUDO,
    CHESS
}

enum class LeaderboardTab {
    ALL_TIME,
    THIS_WEEK
}

sealed interface LeaderboardUiState {
    data object Loading : LeaderboardUiState
    data class Success(val snapshot: LeaderboardSnapshot) : LeaderboardUiState
    data class Error(val message: String) : LeaderboardUiState
}

sealed interface ChessLeaderboardUiState {
    data object Loading : ChessLeaderboardUiState
    data class Success(val snapshot: ChessLeaderboardSnapshot) : ChessLeaderboardUiState
    data class Error(val message: String) : ChessLeaderboardUiState
}

/**
 * Auth-scoped ViewModel (keyed by uid) for the Google-only Global Leaderboard
 * supporting both Ludo and Chess tabs, All-Time & This Week tabs, and sticky player rank card.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LeaderboardViewModel(
    private val uid: String,
    private val repo: OnlineProfileAndLeaderboardRepository,
    private val chessRepo: ChessLeaderboardRepository? = null,
    initialGameTab: LeaderboardGameTab = LeaderboardGameTab.LUDO
) : ViewModel() {

    private val _selectedGameTab = MutableStateFlow(initialGameTab)
    val selectedGameTab: StateFlow<LeaderboardGameTab> = _selectedGameTab.asStateFlow()

    private val _selectedTab = MutableStateFlow(LeaderboardTab.ALL_TIME)
    val selectedTab: StateFlow<LeaderboardTab> = _selectedTab.asStateFlow()

    private val _selectedMode = MutableStateFlow<GameModeId?>(null)
    val selectedMode: StateFlow<GameModeId?> = _selectedMode.asStateFlow()

    private val _uiState = MutableStateFlow<LeaderboardUiState>(LeaderboardUiState.Loading)
    val uiState: StateFlow<LeaderboardUiState> = _uiState.asStateFlow()

    private val _chessUiState = MutableStateFlow<ChessLeaderboardUiState>(ChessLeaderboardUiState.Loading)
    val chessUiState: StateFlow<ChessLeaderboardUiState> = _chessUiState.asStateFlow()

    init {
        // Ludo leaderboard stream (unchanged)
        viewModelScope.launch {
            combine(_selectedTab, _selectedMode) { tab, mode -> tab to mode }
                .flatMapLatest { (tab, mode) ->
                    _uiState.value = LeaderboardUiState.Loading
                    repo.observeLeaderboard(
                        myUid = uid,
                        weekly = tab == LeaderboardTab.THIS_WEEK,
                        modeFilter = mode
                    )
                }
                .catch { error ->
                    if (error is CancellationException) {
                        throw error
                    } else {
                        _uiState.update {
                            LeaderboardUiState.Error(
                                friendlyNetworkErrorMessage(
                                    error,
                                    "Unable to load leaderboard. Check your internet connection."
                                )
                            )
                        }
                    }
                }
                .collect { snapshot ->
                    _uiState.value = LeaderboardUiState.Success(snapshot)
                }
        }

        // Chess leaderboard stream
        if (chessRepo != null) {
            viewModelScope.launch {
                _selectedTab
                    .flatMapLatest { tab ->
                        _chessUiState.value = ChessLeaderboardUiState.Loading
                        chessRepo.observeChessLeaderboard(
                            myUid = uid,
                            weekly = tab == LeaderboardTab.THIS_WEEK
                        )
                    }
                    .catch { error ->
                        if (error is CancellationException) {
                            throw error
                        } else {
                            _chessUiState.update {
                                ChessLeaderboardUiState.Error(
                                    friendlyNetworkErrorMessage(
                                        error,
                                        "Unable to load Chess leaderboard. Check your internet connection."
                                    )
                                )
                            }
                        }
                    }
                    .collect { snapshot ->
                        _chessUiState.value = ChessLeaderboardUiState.Success(snapshot)
                    }
            }
        } else {
            _chessUiState.value = ChessLeaderboardUiState.Success(ChessLeaderboardSnapshot())
        }
    }

    fun selectGameTab(gameTab: LeaderboardGameTab) {
        if (_selectedGameTab.value != gameTab) {
            _selectedGameTab.value = gameTab
        }
    }

    fun selectTab(tab: LeaderboardTab) {
        if (_selectedTab.value != tab) {
            _selectedTab.value = tab
            if (tab == LeaderboardTab.THIS_WEEK) {
                _selectedMode.value = null
            }
        }
    }

    fun selectModeFilter(mode: GameModeId?) {
        if (_selectedMode.value != mode) {
            _selectedMode.value = mode
            if (mode != null) {
                _selectedTab.value = LeaderboardTab.ALL_TIME
            }
        }
    }

    class Factory(
        private val uid: String,
        private val repo: OnlineProfileAndLeaderboardRepository,
        private val chessRepo: ChessLeaderboardRepository? = null,
        private val initialGameTab: LeaderboardGameTab = LeaderboardGameTab.LUDO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LeaderboardViewModel(uid, repo, chessRepo, initialGameTab) as T
        }
    }
}
