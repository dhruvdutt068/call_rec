package com.example.callog.presentation.screens.recordings

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.core.extensions.toDateString
import com.example.callog.core.extensions.toDurationString
import com.example.callog.data.local.entity.MatchStatus
import com.example.callog.data.local.entity.RecordingEntity
import com.example.callog.data.local.entity.UploadStatus
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.presentation.audio.DockedRecordingMiniPlayer
import com.example.callog.presentation.audio.RecordingPlaybackState
import com.example.callog.presentation.audio.formatPlaybackTime
import com.example.callog.presentation.audio.rememberRecordingPlaybackController
import com.example.callog.presentation.components.*
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.CallViewModel
import java.io.File

data class MatchedRecordingItem(
    val recording: RecordingEntity,
    val call: CallLogEntry?
)

private enum class VaultFilter(val label: String) {
    ALL("All"),
    MATCHED("Matched"),
    UNMATCHED("Unmatched"),
    UPLOADED("Uploaded")
}

@Composable
fun RecordingManagerScreen(
    viewModel: CallViewModel,
    modifier: Modifier = Modifier,
    onCallClick: ((Long) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onOpenAnalytics: (() -> Unit)? = null
) {
    val recordings by viewModel.recordingsFlow.collectAsState()
    val callLogs by viewModel.callLogs.collectAsState()
    val playbackController = rememberRecordingPlaybackController()
    val playbackState by playbackController.state.collectAsState()

    RecordingManagerContent(
        recordings = recordings,
        callLogs = callLogs,
        playbackState = playbackState,
        onPlayPause = { rec, title -> playbackController.playOrToggle(rec.filePath, title) },
        onToggleMiniPlayer = {
            playbackState.activePath?.let { playbackController.playOrToggle(it, playbackState.activeTitle) }
        },
        onSeekTo = playbackController::seekTo,
        onCycleSpeed = playbackController::cyclePlaybackSpeed,
        onCloseMiniPlayer = playbackController::stop,
        onRescan = { viewModel.rescanRecordings() },
        onReUpload = { recordingId -> viewModel.uploadRecordingDirect(recordingId) {} },
        onManualMatch = { recordingId, callId -> viewModel.manualMatchRecording(recordingId, callId) },
        onCallClick = onCallClick,
        onMenuClick = onMenuClick,
        onOpenAnalytics = onOpenAnalytics,
        modifier = modifier
    )
}

@Composable
fun RecordingManagerContent(
    recordings: List<RecordingEntity>,
    callLogs: List<CallLogEntry>,
    onRescan: () -> Unit,
    onReUpload: (Long) -> Unit,
    onManualMatch: (Long, Long) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    playbackState: RecordingPlaybackState = RecordingPlaybackState(),
    onPlayPause: (RecordingEntity, String) -> Unit = { _, _ -> },
    onToggleMiniPlayer: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onCycleSpeed: () -> Unit = {},
    onCloseMiniPlayer: () -> Unit = {},
    onCallClick: ((Long) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onOpenAnalytics: (() -> Unit)? = null
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(VaultFilter.ALL) }
    var expandedNumbers by rememberSaveable { mutableStateOf(setOf<String>()) }
    var selectedRecordingForDetail by remember { mutableStateOf<RecordingEntity?>(null) }

    val resolvedRecordings = remember(recordings, callLogs) {
        recordings.map { rec ->
            val call = callLogs.firstOrNull { it.id == rec.matchedCallId }
            MatchedRecordingItem(rec, call)
        }
    }

    val filteredRecordings = remember(resolvedRecordings, searchQuery, activeFilter) {
        val q = searchQuery.trim().lowercase()
        resolvedRecordings.filter { item ->
            val isMatched = item.recording.matchStatus == MatchStatus.MATCHED && item.call != null
            val matchesFilter = when (activeFilter) {
                VaultFilter.ALL -> true
                VaultFilter.MATCHED -> isMatched
                VaultFilter.UNMATCHED -> !isMatched
                VaultFilter.UPLOADED -> item.recording.uploadStatus == UploadStatus.UPLOADED
            }
            val matchesQuery = q.isEmpty() ||
                item.recording.fileName.lowercase().contains(q) ||
                (item.call?.name?.lowercase()?.contains(q) == true) ||
                (item.call?.number?.lowercase()?.contains(q) == true) ||
                (item.recording.phoneExtracted?.lowercase()?.contains(q) == true) ||
                (item.recording.contactExtracted?.lowercase()?.contains(q) == true)
            matchesFilter && matchesQuery
        }
    }

    val groupedRecordings = remember(filteredRecordings) {
        filteredRecordings.groupBy { item ->
            item.call?.number ?: item.recording.phoneExtracted ?: item.recording.contactExtracted ?: "Unknown"
        }
    }

    val sortedGroupedKeys = remember(groupedRecordings) {
        groupedRecordings.keys.sortedByDescending { key ->
            val group = groupedRecordings[key] ?: emptyList()
            group.maxOfOrNull { it.call?.timestamp ?: it.recording.lastModified } ?: 0L
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AllSetTopBar(
            title = "Recordings Vault",
            subtitle = "${recordings.size} recording${if (recordings.size == 1) "" else "s"} indexed",
            onMenuClick = onMenuClick,
            actions = {
                if (onOpenAnalytics != null) {
                    IconButton(
                        onClick = onOpenAnalytics,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BarChart,
                            contentDescription = "Call Analytics",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onRescan,
                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Rescan Recordings",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AllSetSpacing.screenHorizontal, vertical = AllSetSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
        ) {
            AllSetSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "Search contact, number, filename..."
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(VaultFilter.entries) { filter ->
                    val isSelected = activeFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = { activeFilter = filter },
                        label = {
                            Text(
                                text = filter.label,
                                style = CallogTypography.statusLabel,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        shape = CallogShapes.pill,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = AllSetSpacing.screenHorizontal)
        ) {
            if (sortedGroupedKeys.isEmpty()) {
                AllSetEmptyState(
                    icon = Icons.Default.GraphicEq,
                    title = if (recordings.isEmpty()) "No Recordings Found" else "No Matching Recordings",
                    description = if (recordings.isEmpty()) {
                        "Ensure call recordings are saved in your configured folder, then tap Rescan to match them with calls."
                    } else {
                        "Try clearing your search query or switching the filter above."
                    },
                    actionLabel = if (recordings.isEmpty()) "Rescan Device Storage" else "Clear Filters",
                    onActionClick = {
                        if (recordings.isEmpty()) {
                            onRescan()
                        } else {
                            searchQuery = ""
                            activeFilter = VaultFilter.ALL
                        }
                    },
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(AllSetSpacing.listItemGap),
                    contentPadding = PaddingValues(top = 4.dp, bottom = AllSetSpacing.xl),
                    modifier = Modifier.fillMaxSize()
                ) {
                    sortedGroupedKeys.forEach { number ->
                        val groupList = groupedRecordings[number] ?: emptyList()
                        val isExpanded = expandedNumbers.contains(number)

                        item(key = "header_$number") {
                            val representative = groupList.first()
                            val displayName = representative.call?.name
                                ?: representative.recording.contactExtracted
                                ?: if (number != "Unknown") number else "Unknown / Unmatched"

                            val displayNumber = representative.call?.number
                                ?: representative.recording.phoneExtracted
                                ?: "Unknown"

                            val initials = representative.call?.initials ?: if (displayName != "Unknown / Unmatched" && displayName.isNotEmpty()) {
                                displayName.split(" ")
                                    .filter { it.isNotEmpty() }
                                    .map { it.first() }
                                    .joinToString("")
                                    .take(2)
                                    .uppercase()
                            } else {
                                "#"
                            }

                            GroupHeaderCard(
                                displayName = displayName,
                                number = displayNumber,
                                count = groupList.size,
                                initials = initials,
                                photoUri = representative.call?.contactPhotoUri,
                                isExpanded = isExpanded,
                                onToggleExpand = {
                                    expandedNumbers = if (isExpanded) {
                                        expandedNumbers - number
                                    } else {
                                        expandedNumbers + number
                                    }
                                }
                            )
                        }

                        if (isExpanded) {
                            items(groupList, key = { "rec_${it.recording.id}" }) { item ->
                                val isPlaying = playbackState.isPlaying &&
                                    playbackState.activePath == item.recording.filePath
                                val trackTitle = item.call?.displayName
                                    ?: item.recording.contactExtracted
                                    ?: item.recording.fileName
                                RecordingChildItem(
                                    recording = item.recording,
                                    matchedCall = item.call,
                                    onCardClick = { selectedRecordingForDetail = item.recording },
                                    isPlaying = isPlaying,
                                    onPlayPauseClick = { onPlayPause(item.recording, trackTitle) },
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        DockedRecordingMiniPlayer(
            state = playbackState,
            onTogglePlayPause = onToggleMiniPlayer,
            onSeekTo = onSeekTo,
            onCycleSpeed = onCycleSpeed,
            onClose = onCloseMiniPlayer
        )
    }

    selectedRecordingForDetail?.let { rec ->
        val call = callLogs.firstOrNull { it.id == rec.matchedCallId }
        val trackTitle = call?.displayName ?: rec.contactExtracted ?: rec.fileName
        RecordingDetailDialog(
            recording = rec,
            matchedCall = call,
            availableCalls = callLogs,
            playbackState = playbackState,
            onPlayPause = { onPlayPause(rec, trackTitle) },
            onSeekTo = onSeekTo,
            onDismiss = { selectedRecordingForDetail = null },
            onReUploadClick = { onReUpload(rec.id) },
            onManualMatch = { callId ->
                onManualMatch(rec.id, callId)
                selectedRecordingForDetail = null
            }
        )
    }
}

@Composable
fun GroupHeaderCard(
    displayName: String,
    number: String,
    count: Int,
    initials: String,
    photoUri: String?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    AllSetCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onToggleExpand,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            ContactAvatar(
                name = displayName,
                initials = initials,
                photoUri = photoUri,
                modifier = Modifier.size(44.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = CallogTypography.entityName,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (displayName != number && number != "Unknown") {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = number,
                        style = CallogTypography.denseData,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                AllSetStatusPill(
                    label = "$count recording${if (count > 1) "s" else ""}",
                    colors = AllSetTheme.colors.callOutgoing
                )
            }

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(AllSetSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun RecordingChildItem(
    recording: RecordingEntity,
    matchedCall: CallLogEntry?,
    onCardClick: () -> Unit,
    isPlaying: Boolean = false,
    onPlayPauseClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fileExists = remember(recording.filePath) { File(recording.filePath).exists() }
    val isMatched = recording.matchStatus == MatchStatus.MATCHED && matchedCall != null
    val colors = AllSetTheme.colors

    val micPair = when {
        !fileExists -> colors.recordingActive
        isPlaying -> colors.syncInProgress
        isMatched -> colors.recordingSaved
        else -> colors.recordingUnmatched
    }

    AllSetCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onCardClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CallogShapes.interactive)
                    .background(micPair.container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = if (isPlaying) "Playing Recording" else null,
                    tint = micPair.content,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = recording.lastModified.toDateString(),
                    style = CallogTypography.entityName,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = (recording.duration / 1000L).toInt().toDurationString(),
                    style = CallogTypography.denseData,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AllSetStatusPill(
                        label = if (isMatched) "Matched" else "Unmatched",
                        colors = if (isMatched) colors.recordingSaved else colors.recordingUnmatched
                    )

                    if (isMatched) {
                        val (uploadText, uploadPair) = when (recording.uploadStatus) {
                            UploadStatus.UPLOADED -> "Uploaded" to colors.syncSuccess
                            UploadStatus.UPLOADING -> "Uploading" to colors.syncInProgress
                            UploadStatus.PENDING -> "Pending" to colors.syncPending
                            UploadStatus.FAILED -> "Failed" to colors.syncFailed
                        }
                        AllSetStatusPill(label = uploadText, colors = uploadPair)
                    }

                    if (!fileExists) {
                        AllSetStatusPill(label = "Missing", colors = colors.syncFailed)
                    }
                }
            }

            if (fileExists && onPlayPauseClick != null) {
                IconButton(
                    onClick = onPlayPauseClick,
                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                        contentDescription = if (isPlaying) "Pause Recording" else "Play Recording",
                        tint = if (isPlaying) colors.warning else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    AllSetStatusPill(
        label = text,
        colors = SemanticPair(container = containerColor, content = contentColor)
    )
}

@Composable
fun RecordingDetailDialog(
    recording: RecordingEntity,
    matchedCall: CallLogEntry?,
    availableCalls: List<CallLogEntry> = emptyList(),
    playbackState: RecordingPlaybackState = RecordingPlaybackState(),
    onPlayPause: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onDismiss: () -> Unit,
    onReUploadClick: () -> Unit,
    onManualMatch: ((Long) -> Unit)? = null
) {
    var showCallPicker by remember { mutableStateOf(false) }

    val fileExists = remember(recording.filePath) { File(recording.filePath).exists() }
    val isMatched = recording.matchStatus == MatchStatus.MATCHED && matchedCall != null
    val isActiveTrack = playbackState.activePath == recording.filePath
    val isPlaying = isActiveTrack && playbackState.isPlaying
    val colors = AllSetTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Recording Details",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (fileExists) {
                    Surface(
                        shape = CallogShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                IconButton(
                                    onClick = onPlayPause,
                                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isActiveTrack) {
                                            "${formatPlaybackTime(playbackState.positionMs)} / ${formatPlaybackTime(playbackState.durationMs)}"
                                        } else {
                                            "Tap Play to listen"
                                        },
                                        style = CallogTypography.denseData.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (isActiveTrack && playbackState.durationMs > 0L) {
                                        Slider(
                                            value = playbackState.positionMs.toFloat()
                                                .coerceIn(0f, playbackState.durationMs.toFloat()),
                                            onValueChange = { onSeekTo(it.toLong()) },
                                            valueRange = 0f..playbackState.durationMs.toFloat(),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = CallogShapes.card,
                        color = colors.syncFailed.container,
                        border = BorderStroke(1.dp, colors.syncFailed.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = colors.syncFailed.content
                            )
                            Text(
                                text = "Audio file not found on device storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.syncFailed.content,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SimpleDetailRow("Filename", recording.fileName)
                    SimpleDetailRow("Path", recording.filePath)
                    if (isMatched) {
                        SimpleDetailRow("Contact", matchedCall?.name ?: "Unknown")
                        SimpleDetailRow("Matched Phone", matchedCall?.number ?: "Unknown")
                    } else {
                        recording.phoneExtracted?.let { SimpleDetailRow("Extracted Phone", it) }
                        recording.contactExtracted?.let { SimpleDetailRow("Extracted Contact", it) }
                    }
                    SimpleDetailRow("Date", recording.lastModified.toDateString())
                    SimpleDetailRow("Duration", (recording.duration / 1000L).toInt().toDurationString())
                    SimpleDetailRow(
                        "Status",
                        when {
                            !fileExists -> "File Missing"
                            isMatched -> "Matched & Linked"
                            else -> "Unmatched"
                        }
                    )
                    if (isMatched && fileExists) {
                        SimpleDetailRow(
                            "Sync State",
                            when (recording.uploadStatus) {
                                UploadStatus.UPLOADED -> "Uploaded"
                                UploadStatus.UPLOADING -> "Uploading"
                                UploadStatus.PENDING -> "Pending Upload"
                                UploadStatus.FAILED -> "Failed"
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isMatched && fileExists) {
                    Button(
                        onClick = onReUploadClick,
                        shape = CallogShapes.buttonShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Re-upload")
                    }
                } else if (!isMatched && fileExists) {
                    Button(
                        onClick = { showCallPicker = true },
                        shape = CallogShapes.buttonShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Match Call")
                    }
                }
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CallogShapes.buttonShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Close")
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = CallogShapes.modalShape
    )

    if (showCallPicker) {
        CallPickerDialog(
            recording = recording,
            calls = availableCalls,
            onDismiss = { showCallPicker = false },
            onCallSelected = { call ->
                showCallPicker = false
                onManualMatch?.invoke(call.id)
            }
        )
    }
}

@Composable
fun CallPickerDialog(
    recording: RecordingEntity,
    calls: List<CallLogEntry>,
    onDismiss: () -> Unit,
    onCallSelected: (CallLogEntry) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val normRecPhone = remember(recording.phoneExtracted) {
        recording.phoneExtracted?.replace(Regex("[^0-9]"), "") ?: ""
    }

    val sortedCalls = remember(calls, searchQuery, normRecPhone) {
        val filtered = if (searchQuery.isBlank()) {
            calls
        } else {
            val q = searchQuery.trim().lowercase()
            calls.filter {
                (it.name?.lowercase()?.contains(q) == true) || it.number.contains(q)
            }
        }
        filtered.sortedWith(
            compareByDescending<CallLogEntry> { call ->
                val callDigits = call.number.replace(Regex("[^0-9]"), "")
                normRecPhone.isNotEmpty() && callDigits.isNotEmpty() && (
                    callDigits == normRecPhone ||
                        (callDigits.length >= 7 && normRecPhone.endsWith(callDigits.takeLast(7))) ||
                        (normRecPhone.length >= 7 && callDigits.endsWith(normRecPhone.takeLast(7)))
                    )
            }.thenBy { call ->
                val recTime = if (recording.timestampExtracted != null && recording.timestampExtracted > 0L) {
                    recording.timestampExtracted
                } else {
                    recording.lastModified
                }
                kotlin.math.abs(call.timestamp - recTime)
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Select Call to Link",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AllSetSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search by name or number..."
                )

                if (sortedCalls.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "No call logs found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sortedCalls, key = { it.id }) { call ->
                            val callDigits = call.number.replace(Regex("[^0-9]"), "")
                            val isPhoneMatch = normRecPhone.isNotEmpty() && callDigits.isNotEmpty() && (
                                callDigits == normRecPhone ||
                                    (callDigits.length >= 7 && normRecPhone.endsWith(callDigits.takeLast(7))) ||
                                    (normRecPhone.length >= 7 && callDigits.endsWith(normRecPhone.takeLast(7)))
                                )

                            Surface(
                                onClick = { onCallSelected(call) },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isPhoneMatch) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = call.name ?: call.number,
                                                style = CallogTypography.entityName,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (isPhoneMatch) {
                                                AllSetStatusPill("Match", AllSetTheme.colors.syncSuccess)
                                            }
                                        }
                                        if (!call.name.isNullOrBlank()) {
                                            Text(
                                                text = call.number,
                                                style = CallogTypography.denseData,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "${call.timestamp.toDateString()} • ${call.duration.toDurationString()} • ${call.callType}",
                                            style = CallogTypography.denseData,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.Link,
                                        contentDescription = "Link Call",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = CallogShapes.modalShape
    )
}

@Composable
fun SimpleDetailRow(label: String, value: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Text(
            text = label,
            style = CallogTypography.statusLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = CallogTypography.denseData,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Preview(name = "Recording Vault Light", showBackground = true, widthDp = 360)
@Preview(name = "Recording Vault Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun RecordingManagerPreview() {
    CallogTheme {
        RecordingManagerContent(
            recordings = listOf(
                RecordingEntity(
                    id = 1L,
                    fileName = "Call_Recording_Jane_Doe_2026.m4a",
                    filePath = "/storage/emulated/0/Recordings/Call_Jane_Doe.m4a",
                    fileSize = 1024000L,
                    duration = 145000L,
                    lastModified = System.currentTimeMillis() - 1000 * 60 * 30,
                    phoneExtracted = "+1 (555) 345-6789",
                    contactExtracted = "Jane Doe",
                    timestampExtracted = System.currentTimeMillis() - 1000 * 60 * 30,
                    matchStatus = MatchStatus.MATCHED,
                    matchedCallId = 101L,
                    uploadStatus = UploadStatus.UPLOADED
                )
            ),
            callLogs = listOf(
                CallLogEntry(
                    id = 101L,
                    name = "Jane Doe",
                    number = "+1 (555) 345-6789",
                    duration = 145,
                    timestamp = System.currentTimeMillis() - 1000 * 60 * 30,
                    callType = "INCOMING",
                    recordingPath = "/storage/emulated/0/Recordings/Call_Jane_Doe.m4a",
                    isFavorite = true,
                    notes = null,
                    tags = listOf("work"),
                    contactPhotoUri = null
                )
            ),
            onRescan = {},
            onReUpload = {}
        )
    }
}
