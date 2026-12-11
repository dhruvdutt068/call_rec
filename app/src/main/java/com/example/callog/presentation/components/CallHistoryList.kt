package com.example.callog.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.outlined.PhoneMissed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.presentation.theme.AllSetSpacing
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography

private val DefaultCallFilterOptions = listOf(
    "ALL" to "All",
    "INCOMING" to "Incoming",
    "OUTGOING" to "Outgoing",
    "MISSED" to "Missed",
    "REJECTED" to "Rejected",
    "RECORDED" to "Recorded"
)

private val DefaultCallSortOptions = listOf(
    "NEWEST" to "Newest First",
    "OLDEST" to "Oldest First",
    "LONGEST" to "Longest Duration",
    "SHORTEST" to "Shortest Duration"
)

/**
 * Shared Call History List with filter chips, sort dropdown, and accessible [CallCard] rows.
 * Consolidates previously duplicated UI between `DialerScreen` and `CallLogsScreen`.
 */
@Composable
fun CallHistoryList(
    callLogs: List<CallLogEntry>,
    activeFilter: String?,
    activeSort: String,
    isSyncing: Boolean,
    onFilterSelect: (String) -> Unit,
    onSortSelect: (String) -> Unit,
    onCallItemClick: (Long) -> Unit,
    onFavoriteToggle: (Long) -> Unit,
    onQuickCallClick: ((CallLogEntry) -> Unit)? = null,
    playingRecordingPath: String? = null,
    isAudioPlaying: Boolean = false,
    onPlayPauseRecording: ((CallLogEntry) -> Unit)? = null,
    onSyncLogs: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    bottomContentPadding: PaddingValues = PaddingValues(bottom = AllSetSpacing.bottomBarClearance)
) {
    var showSortMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = AllSetSpacing.screenHorizontal, vertical = AllSetSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
    ) {
        // Filter chips + Sort control row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(end = 4.dp)
            ) {
                items(DefaultCallFilterOptions) { (key, label) ->
                    val isSelected = (activeFilter ?: "ALL") == key
                    FilterChip(
                        selected = isSelected,
                        onClick = { onFilterSelect(key) },
                        label = {
                            Text(
                                text = label,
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
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                            enabled = true,
                            selected = isSelected
                        )
                    )
                }
            }

            Box {
                Surface(
                    onClick = { showSortMenu = true },
                    shape = CallogShapes.pill,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.heightIn(min = 34.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterList,
                            contentDescription = "Sort order",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = DefaultCallSortOptions
                                .firstOrNull { it.first == activeSort }
                                ?.second?.split(" ")?.first() ?: "Sort",
                            style = CallogTypography.statusLabel,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    shape = CallogShapes.card
                ) {
                    DefaultCallSortOptions.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = label,
                                    color = if (activeSort == key) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    fontWeight = if (activeSort == key) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                onSortSelect(key)
                                showSortMenu = false
                            }
                        )
                    }
                }
            }
        }

        if (callLogs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                AllSetEmptyState(
                    icon = Icons.Outlined.PhoneMissed,
                    title = "No Recent Calls",
                    description = "Your synced call history will appear here. Pull down to refresh or open the dialpad to place a call.",
                    actionLabel = if (!isSyncing) "Sync Calls" else null,
                    onActionClick = onSyncLogs
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(AllSetSpacing.listItemGap),
                contentPadding = bottomContentPadding
            ) {
                items(
                    items = callLogs,
                    key = { it.id }
                ) { call ->
                    val isThisPlaying = isAudioPlaying &&
                        !call.recordingPath.isNullOrBlank() &&
                        call.recordingPath == playingRecordingPath
                    CallCard(
                        call = call,
                        onClick = { onCallItemClick(call.id) },
                        onFavoriteToggle = { onFavoriteToggle(call.id) },
                        onCallClick = onQuickCallClick?.let { cb -> { cb(call) } },
                        isPlaying = isThisPlaying,
                        onPlayPauseClick = if (call.recordingPath != null && onPlayPauseRecording != null) {
                            { onPlayPauseRecording(call) }
                        } else null
                    )
                }
            }
        }
    }
}
