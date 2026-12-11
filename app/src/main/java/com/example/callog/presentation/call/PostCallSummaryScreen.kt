package com.example.callog.presentation.call

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.domain.call.CallDirection
import com.example.callog.domain.call.CallRecordingState
import com.example.callog.domain.call.CallSessionState
import com.example.callog.presentation.components.AllSetCard
import com.example.callog.presentation.components.AllSetStatusPill
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.theme.*
import java.util.Locale

enum class CallOutcome(val label: String) {
    CONNECTED("Connected"),
    CALLBACK_REQUIRED("Callback Required"),
    FOLLOW_UP("Follow-up Required"),
    BUSY("Busy"),
    NO_ANSWER("No Answer"),
    LOST("Not Interested")
}

@Composable
fun getOutcomeColor(outcome: CallOutcome): Color {
    val extended = AllSetTheme.colors
    return when (outcome) {
        CallOutcome.CONNECTED -> extended.callIncoming.content
        CallOutcome.CALLBACK_REQUIRED -> extended.leadWarm.content
        CallOutcome.FOLLOW_UP -> extended.callOutgoing.content
        CallOutcome.BUSY -> extended.syncPending.content
        CallOutcome.NO_ANSWER -> extended.callMissed.content
        CallOutcome.LOST -> extended.callMissed.content
    }
}

private fun formatDuration(seconds: Int): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCallSummaryScreen(
    session: CallSessionState,
    initialNotes: String = "",
    onSaveWrapUp: (outcome: CallOutcome, notes: String, isFavorite: Boolean, scheduleFollowUpDays: Int?) -> Unit,
    onOpenPersonDetails: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val extended = AllSetTheme.colors
    var selectedOutcome by remember {
        mutableStateOf(
            if (session.durationSeconds > 0) CallOutcome.CONNECTED else CallOutcome.NO_ANSWER
        )
    }
    var notesText by remember { mutableStateOf(initialNotes) }
    var isFavorite by remember { mutableStateOf(false) }
    var scheduleFollowUpDays by remember { mutableStateOf<Int?>(null) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AllSetSpacing.lg, vertical = AllSetSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AllSetSpacing.lg)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Call Summary",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Log disposition & CRM follow-up",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalIconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Caller & Metrics Card
            AllSetCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ContactAvatar(
                            name = session.callerDisplayName,
                            initials = session.initials,
                            photoUri = session.avatarUrl,
                            modifier = Modifier.size(50.dp)
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.callerDisplayName.ifBlank { session.phoneNumber },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!session.companyName.isNullOrBlank()) {
                                Text(
                                    text = session.companyName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = session.phoneNumber,
                                style = CallogTypography.denseData.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = { isFavorite = !isFavorite },
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Star else Icons.Outlined.StarOutline,
                                contentDescription = "Favorite",
                                tint = if (isFavorite) extended.warning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dirPair = if (session.direction == CallDirection.INCOMING) {
                            extended.callIncoming
                        } else {
                            extended.callOutgoing
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (session.direction == CallDirection.INCOMING) {
                                    Icons.AutoMirrored.Filled.CallReceived
                                } else {
                                    Icons.AutoMirrored.Filled.CallMade
                                },
                                contentDescription = null,
                                tint = dirPair.content,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (session.direction == CallDirection.INCOMING) "Incoming" else "Outgoing",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (session.durationSeconds > 0) formatDuration(session.durationSeconds) else "Missed",
                                style = CallogTypography.denseData.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (session.durationSeconds > 0) extended.success else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        session.simInfo?.let { sim ->
                            AllSetStatusPill("SIM ${sim.slotIndex + 1}", extended.callOutgoing)
                        }
                    }
                }
            }

            // Call Outcome Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Call Outcome",
                    style = CallogTypography.sectionTitle,
                    color = MaterialTheme.colorScheme.onBackground
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CallOutcome.entries.forEach { outcome ->
                        val isSelected = selectedOutcome == outcome
                        val color = getOutcomeColor(outcome)
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedOutcome = outcome },
                            label = {
                                Text(
                                    text = outcome.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            shape = CallogShapes.pill,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = color.copy(alpha = 0.16f),
                                selectedLabelColor = color,
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }

            // Interaction Notes Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Interaction Notes",
                    style = CallogTypography.sectionTitle,
                    color = MaterialTheme.colorScheme.onBackground
                )

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    placeholder = { Text("Add discussion points, objections, next steps...") },
                    minLines = 3,
                    maxLines = 5,
                    shape = CallogShapes.inputShape,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Interested", "Budget Issue", "Callback Later").forEach { tag ->
                        val isSelected = notesText.contains("[$tag]")
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                notesText = if (isSelected) {
                                    notesText.replace("[$tag]", "").replace("  ", " ").trim()
                                } else {
                                    if (notesText.isBlank()) "[$tag] " else "$notesText\n[$tag] "
                                }
                            },
                            label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                            shape = CallogShapes.pill
                        )
                    }
                }
            }

            RecordingStatusCard(session = session)

            // Follow-Up Scheduling
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Schedule Follow-up Task",
                    style = CallogTypography.sectionTitle,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1 to "Tomorrow", 3 to "In 3 Days", 7 to "In 1 Week").forEach { (days, label) ->
                        val isSelected = scheduleFollowUpDays == days
                        OutlinedButton(
                            onClick = { scheduleFollowUpDays = if (isSelected) null else days },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp),
                            shape = CallogShapes.interactive,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Actions
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onSaveWrapUp(selectedOutcome, notesText.trim(), isFavorite, scheduleFollowUpDays)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = CallogShapes.buttonShape
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save & Done", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }

                session.personId?.let { personId ->
                    OutlinedButton(
                        onClick = { onOpenPersonDetails(personId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = CallogShapes.buttonShape
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open CRM Profile")
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Skip & Dismiss", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun RecordingStatusCard(
    session: CallSessionState,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    AllSetCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Call Recording Bridge",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                val (badgeText, badgePair) = if (session.recordingState is CallRecordingState.Saved) {
                    val src = session.recordingState.audioSourceName?.substringBefore(" (") ?: "Attached"
                    "2-Way ($src)" to extended.recordingSaved
                } else if (session.durationSeconds > 0) {
                    "Discovery Active" to extended.callOutgoing
                } else {
                    "No Audio" to extended.syncPending
                }
                AllSetStatusPill(label = badgeText, colors = badgePair)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Multi-Factor Correlation",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "±15s window, ±4s duration & phone matching",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = extended.success,
                    modifier = Modifier.size(18.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Cloud Upload (WorkManager)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Queued with SHA-256 integrity verification",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Preview(name = "Post Call Light", showBackground = true, widthDp = 360)
@Preview(name = "Post Call Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun PostCallSummaryScreenPreview() {
    CallogTheme {
        PostCallSummaryScreen(
            session = CallSessionState(
                callId = "call_wrapup_01",
                phoneNumber = "+91 98765 43210",
                callerDisplayName = "Sarah Connor",
                companyName = "Cyberdyne Systems",
                direction = CallDirection.INCOMING,
                durationSeconds = 184,
                initials = "SC",
                personId = "person_456"
            ),
            onSaveWrapUp = { _, _, _, _ -> },
            onOpenPersonDetails = {},
            onDismiss = {}
        )
    }
}
