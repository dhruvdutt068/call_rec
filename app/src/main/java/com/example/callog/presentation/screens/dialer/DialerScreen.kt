package com.example.callog.presentation.screens.dialer

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.callog.core.telecom.T9MatchResult
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.audio.DockedRecordingMiniPlayer
import com.example.callog.presentation.audio.rememberRecordingPlaybackController
import com.example.callog.presentation.components.*
import com.example.callog.presentation.components.pullrefresh.ElasticPullRefreshLayout
import com.example.callog.presentation.theme.*
import com.example.callog.sim.SimInfo

/**
 * AllSet UI System 2.0 Unified Calls & Dialer Screen.
 * - Uses shared [CallHistoryList] and shared Media3 [RecordingPlaybackController].
 * - Single contextual Dialpad FAB in Recents mode; hides FAB in Dialpad mode so
 *   Dual-SIM call buttons never collide with a floating button.
 * - Inset-safe [AllSetTopBar] in Dialpad mode with tabular numerals for typed phone numbers.
 */
@Composable
fun DialerScreen(
    onCallClick: ((Long) -> Unit)? = null,
    onNavigateToContact: ((String) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    openDialpadRequested: Boolean = false,
    onConsumeDialpadRequest: () -> Unit = {},
    viewModel: DialerViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val callLogsListState = rememberLazyListState()
    val playbackController = rememberRecordingPlaybackController()
    val playbackState by playbackController.state.collectAsState()

    LaunchedEffect(openDialpadRequested) {
        if (openDialpadRequested) {
            viewModel.onAction(DialerUiAction.OpenDialpad)
            onConsumeDialpadRequest()
        }
    }

    BackHandler(enabled = uiState.mode == DialerMode.Dialpad) {
        viewModel.onAction(DialerUiAction.CloseDialpad)
    }

    LaunchedEffect(Unit) {
        viewModel.onAction(DialerUiAction.RefreshSims)
        viewModel.onAction(DialerUiAction.CheckClipboard)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (uiState.mode == DialerMode.CallLogs) {
                DockedRecordingMiniPlayer(
                    state = playbackState,
                    onTogglePlayPause = {
                        playbackState.activePath?.let {
                            playbackController.playOrToggle(it, playbackState.activeTitle)
                        }
                    },
                    onSeekTo = playbackController::seekTo,
                    onCycleSpeed = playbackController::cyclePlaybackSpeed,
                    onClose = playbackController::stop
                )
            }
        },
        floatingActionButton = {
            if (uiState.mode == DialerMode.CallLogs) {
                FloatingActionButton(
                    onClick = { viewModel.onAction(DialerUiAction.OpenDialpad) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = CallogShapes.card
                ) {
                    Icon(
                        imageVector = Icons.Default.Dialpad,
                        contentDescription = "Open Dialpad",
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    ) { innerPadding ->
        AnimatedContent(
            targetState = uiState.mode,
            transitionSpec = {
                if (targetState == DialerMode.Dialpad) {
                    (slideInVertically(animationSpec = tween(240)) { it / 5 } + fadeIn(animationSpec = tween(220)))
                        .togetherWith(fadeOut(animationSpec = tween(160)))
                } else {
                    fadeIn(animationSpec = tween(220))
                        .togetherWith(slideOutVertically(animationSpec = tween(200)) { it / 5 } + fadeOut(animationSpec = tween(160)))
                }
            },
            label = "DialerModeTransition",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) { mode ->
            when (mode) {
                DialerMode.CallLogs -> {
                    CallLogsModeView(
                        uiState = uiState,
                        listState = callLogsListState,
                        onAction = viewModel::onAction,
                        onCallClick = onCallClick,
                        onMenuClick = onMenuClick,
                        playingRecordingPath = playbackState.activePath,
                        isAudioPlaying = playbackState.isPlaying,
                        onPlayPauseRecording = { entry ->
                            entry.recordingPath?.let { path ->
                                playbackController.playOrToggle(path, entry.displayName)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                DialerMode.Dialpad -> {
                    DialpadModeView(
                        uiState = uiState,
                        onAction = viewModel::onAction,
                        onNavigateToContact = onNavigateToContact
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CallLogsModeView(
    uiState: DialerUiState,
    listState: LazyListState,
    onAction: (DialerUiAction) -> Unit,
    onCallClick: ((Long) -> Unit)?,
    onMenuClick: (() -> Unit)?,
    playingRecordingPath: String? = null,
    isAudioPlaying: Boolean = false,
    onPlayPauseRecording: ((CallLogEntry) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    ElasticPullRefreshLayout(
        isRefreshing = uiState.isSyncing,
        onRefresh = { onAction(DialerUiAction.SyncLogs) },
        modifier = modifier.fillMaxSize(),
        topBar = {
            CallogAppBarWithSearch(
                query = uiState.searchQuery,
                onQueryChange = { onAction(DialerUiAction.SetSearchQuery(it)) },
                placeholder = "Search calls, names, numbers...",
                navigationIcon = {
                    if (onMenuClick != null) {
                        IconButton(
                            onClick = onMenuClick,
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Open Navigation Menu",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onAction(DialerUiAction.SyncLogs) },
                        enabled = !uiState.isSyncing,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        if (uiState.isSyncing) {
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
            callLogs = uiState.callLogs,
            activeFilter = uiState.activeFilter,
            activeSort = uiState.activeSort,
            isSyncing = uiState.isSyncing,
            onFilterSelect = { onAction(DialerUiAction.SetFilter(it)) },
            onSortSelect = { onAction(DialerUiAction.SetSort(it)) },
            onCallItemClick = { id -> onCallClick?.invoke(id) },
            onFavoriteToggle = { id -> onAction(DialerUiAction.ToggleFavorite(id)) },
            onQuickCallClick = { entry -> onAction(DialerUiAction.DirectCall(entry.number)) },
            playingRecordingPath = playingRecordingPath,
            isAudioPlaying = isAudioPlaying,
            onPlayPauseRecording = onPlayPauseRecording,
            onSyncLogs = { onAction(DialerUiAction.SyncLogs) },
            listState = listState
        )
    }
}

@Composable
private fun DialpadModeView(
    uiState: DialerUiState,
    onAction: (DialerUiAction) -> Unit,
    onNavigateToContact: ((String) -> Unit)?
) {
    val colors = AllSetTheme.colors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AllSetTopBar(
            title = "Dialpad",
            onBackClick = { onAction(DialerUiAction.CloseDialpad) },
            actions = {
                AllSetStatusPill(
                    label = if (uiState.isDefaultDialer) "Default Phone" else "System Dialer",
                    colors = if (uiState.isDefaultDialer) colors.syncSuccess else colors.leadWarm,
                    icon = if (uiState.isDefaultDialer) Icons.Default.CheckCircle else Icons.Default.PhoneCallback,
                    modifier = Modifier.padding(end = AllSetSpacing.sm)
                )
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = AllSetSpacing.lg, vertical = AllSetSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // T9 Results & Clipboard Suggestion
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
            ) {
                AnimatedVisibility(
                    visible = !uiState.clipboardSuggestion.isNullOrBlank() && uiState.inputNumber.isBlank(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        onClick = { onAction(DialerUiAction.PasteClipboard) },
                        shape = CallogShapes.interactive,
                        color = colors.callOutgoing.container,
                        border = BorderStroke(1.dp, colors.callOutgoing.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste",
                                tint = colors.callOutgoing.content,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Paste: ${uiState.clipboardSuggestion.orEmpty()}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = colors.callOutgoing.content,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = uiState.t9Results.isNotEmpty(),
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 148.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(uiState.t9Results, key = { it.phoneNumber + (it.personId ?: "") }) { match ->
                            T9ContactItem(
                                match = match,
                                onItemClick = { onAction(DialerUiAction.SetInputNumber(match.phoneNumber)) },
                                onCallClick = { sim -> onAction(DialerUiAction.PlaceCall(match.phoneNumber, sim)) },
                                activeSims = uiState.activeSims
                            )
                        }
                    }
                }
            }

            // Tabular Phone Number Display
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = uiState.inputNumber.ifEmpty { "Enter phone number" },
                    style = if (uiState.inputNumber.length > 14) {
                        MaterialTheme.typography.titleLarge.tabular()
                    } else {
                        CallogTypography.phoneNumber
                    },
                    color = if (uiState.inputNumber.isNotEmpty()) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )

                if (uiState.inputNumber.isNotEmpty()) {
                    IconButton(
                        onClick = { onAction(DialerUiAction.Backspace) },
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                            contentDescription = "Backspace",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Tactile Keypad Grid
            DialpadGrid(
                onDigitClick = { digit -> onAction(DialerUiAction.InputDigit(digit)) },
                onDigitLongClick = { digit ->
                    if (digit == '0') {
                        onAction(DialerUiAction.LongPressZero)
                    } else if (digit in '1'..'9') {
                        onAction(DialerUiAction.SpeedDial(digit.digitToInt()))
                    }
                }
            )

            Spacer(modifier = Modifier.height(6.dp))

            DualSimCallButtons(
                inputNumber = uiState.inputNumber,
                activeSims = uiState.activeSims,
                onCallClick = { sim -> onAction(DialerUiAction.PlaceCall(uiState.inputNumber, sim)) }
            )
        }
    }
}

@Composable
private fun T9ContactItem(
    match: T9MatchResult,
    onItemClick: () -> Unit,
    onCallClick: (SimInfo?) -> Unit,
    activeSims: List<SimInfo>
) {
    val colors = AllSetTheme.colors
    AllSetCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onItemClick,
        shape = CallogShapes.interactive,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            ContactAvatar(
                name = match.displayName,
                initials = match.displayName.take(2).uppercase(),
                photoUri = null,
                modifier = Modifier.size(36.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val annotatedName = buildAnnotatedString {
                        val name = match.displayName
                        val range = match.matchedNameRange
                        if (range != null && range.first in name.indices && range.last < name.length) {
                            append(name.substring(0, range.first))
                            withStyle(SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                                append(name.substring(range.first, range.last + 1))
                            }
                            append(name.substring(range.last + 1))
                        } else {
                            append(name)
                        }
                    }

                    Text(
                        text = annotatedName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (match.crmStatus != LeadStatus.UNKNOWN) {
                        AllSetStatusPill(
                            label = match.crmStatus.name,
                            colors = colors.leadStatusPair(match.crmStatus.name)
                        )
                    }
                }

                val subText = buildString {
                    match.companyName?.takeIf { it.isNotBlank() }?.let { append("$it • ") }
                    append(match.phoneNumber)
                }
                Text(
                    text = subText,
                    style = CallogTypography.denseData,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FilledTonalIconButton(
                onClick = { onCallClick(activeSims.firstOrNull()) },
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = colors.callIncoming.container,
                    contentColor = colors.callIncoming.content
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Call,
                    contentDescription = "Call ${match.displayName}",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DialpadGrid(
    onDigitClick: (Char) -> Unit,
    onDigitLongClick: (Char) -> Unit
) {
    val keypadLayout = listOf(
        listOf('1' to "", '2' to "ABC", '3' to "DEF"),
        listOf('4' to "GHI", '5' to "JKL", '6' to "MNO"),
        listOf('7' to "PQRS", '8' to "TUV", '9' to "WXYZ"),
        listOf('*' to "", '0' to "+", '#' to "")
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        keypadLayout.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { (digit, letters) ->
                    DialpadButton(
                        digit = digit,
                        letters = letters,
                        onClick = { onDigitClick(digit) },
                        onLongClick = { onDigitLongClick(digit) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadButton(
    digit: Char,
    letters: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .semantics { role = Role.Button }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.headlineSmall.tabular(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (letters.isNotEmpty()) {
                Text(
                    text = letters,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
private fun DualSimCallButtons(
    inputNumber: String,
    activeSims: List<SimInfo>,
    onCallClick: (SimInfo?) -> Unit
) {
    val isEnabled = inputNumber.isNotBlank()
    val colors = AllSetTheme.colors

    if (activeSims.size >= 2) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val sim1 = activeSims[0]
            val sim2 = activeSims[1]

            Button(
                onClick = { onCallClick(sim1) },
                enabled = isEnabled,
                shape = CallogShapes.card,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.success,
                    contentColor = colors.onSuccess
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Call SIM 1",
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "SIM 1",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = sim1.carrierName.take(10),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Button(
                onClick = { onCallClick(sim2) },
                enabled = isEnabled,
                shape = CallogShapes.card,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Call SIM 2",
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "SIM 2",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = sim2.carrierName.take(10),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        val singleSim = activeSims.firstOrNull()
        val carrierLabel = singleSim?.let { " (${it.carrierName})" } ?: ""

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Button(
                onClick = { onCallClick(singleSim) },
                enabled = isEnabled,
                shape = CallogShapes.container,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.success,
                    contentColor = colors.onSuccess
                ),
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .height(54.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Call",
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Call$carrierLabel",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Preview(name = "Dialer Recents Light", showBackground = true, widthDp = 360)
@Preview(name = "Dialer Recents Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun DialerScreenCallLogsPreview() {
    CallogTheme {
        CallLogsModeView(
            uiState = DialerUiState(
                callLogs = listOf(
                    CallLogEntry(
                        id = 1L,
                        name = "Rahul Sharma",
                        number = "+91 98765 43210",
                        duration = 222,
                        timestamp = System.currentTimeMillis() - 1000 * 60 * 5,
                        callType = "INCOMING",
                        recordingPath = null,
                        isFavorite = true,
                        notes = "Lead follow up",
                        tags = listOf("hot"),
                        contactPhotoUri = null,
                        syncStatus = "SYNCED"
                    )
                )
            ),
            listState = rememberLazyListState(),
            onAction = {},
            onCallClick = {},
            onMenuClick = {}
        )
    }
}

@Preview(name = "Dialer Keypad Light", showBackground = true, widthDp = 360)
@Preview(name = "Dialer Keypad Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun DialerScreenKeypadPreview() {
    CallogTheme {
        DialpadModeView(
            uiState = DialerUiState(
                mode = DialerMode.Dialpad,
                inputNumber = "987654",
                activeSims = listOf(
                    SimInfo(1, 0, "Jio 5G", "SIM 1", "+91 98765 43210", true),
                    SimInfo(2, 1, "Airtel", "SIM 2", "+91 98765 11111", false)
                ),
                isDefaultDialer = true
            ),
            onAction = {},
            onNavigateToContact = {}
        )
    }
}
