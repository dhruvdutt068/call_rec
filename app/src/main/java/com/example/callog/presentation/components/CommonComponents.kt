package com.example.callog.presentation.components

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.callog.core.extensions.toDateTimeString
import com.example.callog.core.extensions.toDurationString
import com.example.callog.core.extensions.toRelativeTimeSpan
import com.example.callog.data.local.dao.ReminderWithCall
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.presentation.theme.*

/**
 * Elevated tonal card delegating to [AllSetCard] so Material 3 ripples render cleanly
 * on top of the surface fill across all existing call sites.
 */
@Composable
fun GlassyCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    borderWidth: Float = 1f,
    content: @Composable ColumnScope.() -> Unit
) {
    AllSetCard(
        modifier = modifier,
        onClick = onClick,
        borderWidth = borderWidth.dp,
        content = content
    )
}

/**
 * Contact Avatar with high-contrast Indigo container fallback and photo loading.
 */
@Composable
fun ContactAvatar(
    name: String?,
    initials: String,
    photoUri: String?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CallogShapes.avatar)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (!photoUri.isNullOrEmpty()) {
            AsyncImage(
                model = photoUri,
                contentDescription = name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                text = initials.ifBlank { "?" },
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * Call Direction Icon using adaptive Light/Dark [AllSetTheme.colors].
 */
@Composable
fun CallTypeIcon(
    callType: String,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    val pair = extended.callTypePair(callType)
    val icon = when (callType.uppercase()) {
        "INCOMING", "ANSWERED" -> Icons.AutoMirrored.Filled.CallReceived
        "OUTGOING" -> Icons.AutoMirrored.Filled.CallMade
        "MISSED" -> Icons.AutoMirrored.Filled.CallMissed
        "REJECTED", "BLOCKED" -> Icons.Default.Block
        else -> Icons.Default.Call
    }

    Icon(
        imageVector = icon,
        contentDescription = "Call Type: $callType",
        tint = pair.content,
        modifier = modifier.size(16.dp)
    )
}

/**
 * Search Bar Input delegating to [AllSetSearchBar] for crisp zero-clipping typography.
 */
@Composable
fun SearchBarField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    AllSetSearchBar(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = placeholder,
        modifier = modifier
    )
}

/**
 * Equal-height KPI Stat Card featuring tabular numerals (`tnum`) and single-line truncation safety.
 */
@Composable
fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    iconColor: Color,
    modifier: Modifier = Modifier
) {
    val pair = SemanticPair(
        container = iconColor.copy(alpha = 0.14f),
        content = iconColor
    )
    AllSetKpiCard(
        label = title,
        value = value,
        icon = icon,
        accentPair = pair,
        modifier = modifier
    )
}

/**
 * Accessible CRM Tag Chip with 48dp minimum interactive touch target when removable.
 */
@Composable
fun TagChip(
    tag: String = "",
    text: String = tag,
    modifier: Modifier = Modifier,
    isRemovable: Boolean = false,
    onRemove: (() -> Unit)? = null
) {
    val displayTag = if (tag.isNotEmpty()) tag else text
    val colors = AllSetTheme.colors
    val pair = when (displayTag.lowercase()) {
        "work" -> colors.callOutgoing
        "family", "personal" -> colors.leadWarm
        "spam" -> colors.leadHot
        "friend" -> colors.leadFollowUp
        else -> SemanticPair(
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (isRemovable && onRemove != null) {
        InputChip(
            selected = false,
            onClick = onRemove,
            label = {
                Text(
                    text = displayTag,
                    style = CallogTypography.statusLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remove $displayTag tag",
                    modifier = Modifier.size(16.dp)
                )
            },
            colors = InputChipDefaults.inputChipColors(
                containerColor = pair.container,
                labelColor = pair.content,
                trailingIconColor = pair.content
            ),
            border = BorderStroke(0.75.dp, pair.border),
            modifier = modifier
        )
    } else {
        AllSetStatusPill(
            label = displayTag,
            colors = pair,
            modifier = modifier
        )
    }
}

/**
 * Precision 2-line Call Row engineered for 360dp compact screens:
 * Avatar + Caller Name + subtle Sync/Recording indicators + Time/Duration (`tnum`)
 * + 1 primary 48dp Quick-Call button (and optional compact Play pill).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CallCard(
    call: CallLogEntry,
    onClick: () -> Unit,
    onFavoriteToggle: () -> Unit,
    onCallClick: (() -> Unit)? = null,
    isPlaying: Boolean = false,
    onPlayPauseClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val timeString = call.timestamp.toRelativeTimeSpan()
    val durationString = call.duration.toDurationString()
    val colors = AllSetTheme.colors
    val syncPair = colors.syncStatusPair(call.unifiedSyncStatus)

    val starScale by animateFloatAsState(
        targetValue = if (call.isFavorite) 1.15f else 1.0f,
        animationSpec = CallogMotion.bouncySpring(),
        label = "starScale"
    )

    AllSetCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            ContactAvatar(
                name = call.name,
                initials = call.initials,
                photoUri = call.contactPhotoUri,
                modifier = Modifier.size(44.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = call.displayName,
                        style = CallogTypography.entityName,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (call.isFavorite) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Favorite",
                            tint = colors.warning,
                            modifier = Modifier
                                .size(14.dp)
                                .scale(starScale)
                        )
                    }
                    val syncIcon = when (call.unifiedSyncStatus.uppercase()) {
                        "SYNCED", "SUCCESS" -> Icons.Default.CloudDone
                        "UPLOADING" -> Icons.Default.CloudUpload
                        "FAILED" -> Icons.Default.CloudOff
                        else -> Icons.Default.CloudQueue
                    }
                    Icon(
                        imageVector = syncIcon,
                        contentDescription = "Sync: ${call.unifiedSyncStatus}",
                        tint = syncPair.content,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Spacer(modifier = Modifier.height(3.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CallTypeIcon(call.callType)

                    val statusText = when {
                        call.duration > 0 -> durationString
                        call.callType.equals("MISSED", ignoreCase = true) -> "Missed"
                        else -> "No answer"
                    }
                    Text(
                        text = "$statusText • $timeString",
                        style = CallogTypography.denseData,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (call.tags.isNotEmpty() || (call.recordingPath != null && onPlayPauseClick != null)) {
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (call.recordingPath != null && onPlayPauseClick != null) {
                            val playPair = if (isPlaying) colors.syncInProgress else colors.recordingSaved
                            Surface(
                                onClick = onPlayPauseClick,
                                shape = CallogShapes.pill,
                                color = playPair.container,
                                border = BorderStroke(0.75.dp, playPair.border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause Recording" else "Play Recording",
                                        tint = playPair.content,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (isPlaying) "Playing" else "Audio",
                                        style = CallogTypography.statusLabel,
                                        color = playPair.content
                                    )
                                }
                            }
                        } else if (call.recordingPath != null) {
                            AllSetStatusPill(
                                label = "Rec",
                                colors = colors.recordingSaved,
                                icon = Icons.Default.Mic
                            )
                        }
                        call.tags.take(2).forEach { tag ->
                            TagChip(tag = tag)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            if (onCallClick != null) {
                FilledTonalIconButton(
                    onClick = onCallClick,
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = colors.callIncoming.container,
                        contentColor = colors.callIncoming.content
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = "Quick Call ${call.displayName}",
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(
                    onClick = onFavoriteToggle,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (call.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (call.isFavorite) "Remove Favorite" else "Add Favorite",
                        tint = if (call.isFavorite) colors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.scale(starScale)
                    )
                }
            }
        }
    }
}

/**
 * Reminder Card with 48dp accessible action buttons.
 */
@Composable
fun ReminderItemCard(
    reminder: ReminderWithCall,
    onCompleteClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateTimeString = reminder.reminder.reminderTime.toDateTimeString()
    val colors = AllSetTheme.colors

    AllSetCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CallogShapes.avatar)
                    .background(colors.leadWarm.container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = colors.leadWarm.content,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Callback: ${reminder.call.name ?: reminder.call.number}",
                    style = CallogTypography.entityName,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Scheduled: $dateTimeString",
                    style = CallogTypography.denseData,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!reminder.reminder.notes.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = reminder.reminder.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onCompleteClick,
                modifier = Modifier.size(AllSetSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Mark Complete",
                    tint = colors.success
                )
            }

            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(AllSetSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = "Delete Reminder",
                    tint = colors.danger
                )
            }
        }
    }
}

/**
 * Backward-compatible EmptyStateView delegating to [AllSetEmptyState].
 */
@Composable
fun EmptyStateView(
    title: String,
    description: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    AllSetEmptyState(
        icon = icon,
        title = title,
        description = description,
        modifier = modifier
    )
}

// ==========================================
// PREVIEWS
// ==========================================

@Preview(name = "CallCard Light 360dp", showBackground = true, widthDp = 360)
@Preview(name = "CallCard Dark 360dp", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Preview(name = "CallCard 130% Font", fontScale = 1.3f, showBackground = true, widthDp = 360)
@Composable
fun CallCardPreview() {
    CallogTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.padding(16.dp)) {
                CallCard(
                    call = CallLogEntry(
                        id = 1L,
                        name = "Alexandra Montgomery-Smith",
                        number = "+1 (555) 234-5678",
                        duration = 145,
                        timestamp = System.currentTimeMillis() - 1000 * 60 * 15,
                        callType = "INCOMING",
                        recordingPath = "/path/to/recording.m4a",
                        isFavorite = true,
                        notes = "Discussed Q3 sales contract",
                        tags = listOf("work", "client"),
                        contactPhotoUri = null,
                        syncStatus = "SYNCED"
                    ),
                    onClick = {},
                    onFavoriteToggle = {},
                    onCallClick = {},
                    onPlayPauseClick = {}
                )
            }
        }
    }
}
