package com.example.callog.presentation.screens.logs

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.presentation.audio.DockedRecordingMiniPlayer
import com.example.callog.presentation.audio.RecordingPlaybackState
import com.example.callog.presentation.audio.rememberRecordingPlaybackController
import com.example.callog.presentation.components.CallHistoryList
import com.example.callog.presentation.components.CallogAppBarWithSearch
import com.example.callog.presentation.components.pullrefresh.ElasticPullRefreshLayout
import com.example.callog.presentation.theme.AllSetSpacing
import com.example.callog.presentation.theme.CallogTheme
import com.example.callog.presentation.viewmodel.CallViewModel

@Composable
fun CallLogsScreen(
    viewModel: CallViewModel,
    onCallClick: (Long) -> Unit,
    onBackClick: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val callLogs by viewModel.callLogs.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val activeFilter by viewModel.callTypeFilter.collectAsState()
    val activeSort by viewModel.sortBy.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()

    val playbackController = rememberRecordingPlaybackController()
    val playbackState by playbackController.state.collectAsState()

    CallLogsContent(
        callLogs = callLogs,
        searchQuery = searchQuery,
        activeFilter = activeFilter,
        activeSort = activeSort,
        isSyncing = isSyncing,
        onSearchQueryChange = { viewModel.setSearchQuery(it) },
        onFilterChange = { viewModel.setCallTypeFilter(it) },
        onSortChange = { viewModel.setSortBy(it) },
        onSyncClick = { viewModel.syncLogs() },
        onFavoriteToggle = { viewModel.toggleFavorite(it) },
        onCallClick = onCallClick,
        onDirectCallClick = { phone -> viewModel.initiateCall(context, phone) },
        playbackState = playbackState,
        onPlayPauseRecording = { call ->
            call.recordingPath?.let { path ->
                playbackController.playOrToggle(path, call.displayName)
            }
        },
        onToggleMiniPlayer = {
            playbackState.activePath?.let {
                playbackController.playOrToggle(it, playbackState.activeTitle)
            }
        },
        onSeekRecording = playbackController::seekTo,
        onCycleSpeed = playbackController::cyclePlaybackSpeed,
        onCloseMiniPlayer = playbackController::stop,
        onBackClick = onBackClick,
        onMenuClick = onMenuClick,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallLogsContent(
    callLogs: List<CallLogEntry>,
    searchQuery: String,
    activeFilter: String?,
    activeSort: String,
    isSyncing: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (String) -> Unit,
    onSortChange: (String) -> Unit,
    onSyncClick: () -> Unit,
    onFavoriteToggle: (Long) -> Unit,
    onCallClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onDirectCallClick: ((String) -> Unit)? = null,
    playbackState: RecordingPlaybackState = RecordingPlaybackState(),
    onPlayPauseRecording: ((CallLogEntry) -> Unit)? = null,
    onToggleMiniPlayer: () -> Unit = {},
    onSeekRecording: (Long) -> Unit = {},
    onCycleSpeed: () -> Unit = {},
    onCloseMiniPlayer: () -> Unit = {},
    onBackClick: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null
) {
    Column(modifier = modifier.fillMaxSize()) {
        ElasticPullRefreshLayout(
            isRefreshing = isSyncing,
            onRefresh = onSyncClick,
            modifier = Modifier.weight(1f),
            topBar = {
                CallogAppBarWithSearch(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = "Search name, number, notes, tags...",
                    navigationIcon = {
                        if (onBackClick != null) {
                            IconButton(
                                onClick = onBackClick,
                                modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                        } else if (onMenuClick != null) {
                            IconButton(
                                onClick = onMenuClick,
                                modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = "Open Navigation Menu"
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onSyncClick,
                            enabled = !isSyncing,
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Sync Logs",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                )
            }
        ) {
            CallHistoryList(
                callLogs = callLogs,
                activeFilter = activeFilter,
                activeSort = activeSort,
                isSyncing = isSyncing,
                onFilterSelect = onFilterChange,
                onSortSelect = onSortChange,
                onCallItemClick = onCallClick,
                onFavoriteToggle = onFavoriteToggle,
                onQuickCallClick = onDirectCallClick?.let { cb -> { entry -> cb(entry.number) } },
                playingRecordingPath = playbackState.activePath,
                isAudioPlaying = playbackState.isPlaying,
                onPlayPauseRecording = onPlayPauseRecording,
                onSyncLogs = onSyncClick,
                bottomContentPadding = PaddingValues(bottom = AllSetSpacing.lg)
            )
        }

        DockedRecordingMiniPlayer(
            state = playbackState,
            onTogglePlayPause = onToggleMiniPlayer,
            onSeekTo = onSeekRecording,
            onCycleSpeed = onCycleSpeed,
            onClose = onCloseMiniPlayer
        )
    }
}

@Preview(name = "Call Logs Screen - Light", showBackground = true, widthDp = 360)
@Preview(name = "Call Logs Screen - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun CallLogsScreenPreview() {
    CallogTheme {
        CallLogsContent(
            callLogs = listOf(
                CallLogEntry(
                    id = 1L,
                    name = "Alice Smith",
                    number = "+1 (555) 234-5678",
                    duration = 145,
                    timestamp = System.currentTimeMillis() - 1000 * 60 * 15,
                    callType = "INCOMING",
                    recordingPath = "/path/to/rec.m4a",
                    isFavorite = true,
                    notes = "Discussed Q3 sales contract",
                    tags = listOf("work"),
                    contactPhotoUri = null,
                    syncStatus = "SYNCED"
                )
            ),
            searchQuery = "",
            activeFilter = "ALL",
            activeSort = "NEWEST",
            isSyncing = false,
            onSearchQueryChange = {},
            onFilterChange = {},
            onSortChange = {},
            onSyncClick = {},
            onFavoriteToggle = {},
            onCallClick = {}
        )
    }
}
