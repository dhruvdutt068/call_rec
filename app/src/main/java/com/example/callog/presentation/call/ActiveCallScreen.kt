package com.example.callog.presentation.call

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.callog.domain.call.CallAction
import com.example.callog.domain.call.CallRecordingState
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.call.CallState
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ActiveCallScreen(
    session: CallSessionState,
    otherSessions: List<CallSessionState> = emptyList(),
    onAction: (CallAction) -> Unit,
    onOpenPersonDetails: (String) -> Unit,
    onMinimize: (() -> Unit)? = null,
    onEnterPip: (() -> Unit)? = null,
    liveNotes: String = "",
    onLiveNotesChange: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showKeypadSheet by remember { mutableStateOf(false) }
    var showAudioRouteSheet by remember { mutableStateOf(false) }
    var showLiveNotesSheet by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var hasRecordAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasRecordAudioPermission = isGranted
        if (isGranted) {
            onAction(CallAction.ToggleRecording(session.callId))
        }
    }

    val onRecordClick: () -> Unit = {
        if (!hasRecordAudioPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            onAction(CallAction.ToggleRecording(session.callId))
        }
    }

    val formattedDuration = remember(session.durationSeconds) {
        val minutes = session.durationSeconds / 60
        val seconds = session.durationSeconds % 60
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    val stateLabel = when (session.state) {
        CallState.ACTIVE -> formattedDuration
        CallState.ON_HOLD -> "On Hold"
        CallState.CONNECTING -> "Connecting..."
        CallState.DISCONNECTING, CallState.DISCONNECTED -> "Call Ended"
        else -> formattedDuration
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Action Bar (Minimize, PiP, Live Notes) — 48dp minimum touch targets, compact-screen & font-scale safe
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(end = if (onMinimize != null || onEnterPip != null) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onMinimize != null) {
                        Surface(
                            onClick = onMinimize,
                            shape = CallogShapes.pill,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.defaultMinSize(
                                minWidth = AllSetSpacing.minTouchTarget,
                                minHeight = AllSetSpacing.minTouchTarget
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Minimize to App",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "CRM App",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (onEnterPip != null) {
                        Surface(
                            onClick = onEnterPip,
                            shape = CallogShapes.pill,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.defaultMinSize(
                                minWidth = AllSetSpacing.minTouchTarget,
                                minHeight = AllSetSpacing.minTouchTarget
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureInPicture,
                                    contentDescription = "Picture in Picture",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "PiP",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                val notesPair = AllSetTheme.colors.leadWarm
                Surface(
                    onClick = { showLiveNotesSheet = true },
                    shape = CallogShapes.pill,
                    color = if (liveNotes.isNotBlank()) notesPair.container else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.defaultMinSize(
                        minWidth = AllSetSpacing.minTouchTarget,
                        minHeight = AllSetSpacing.minTouchTarget
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = "Live Call Notes",
                            tint = if (liveNotes.isNotBlank()) notesPair.content else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (liveNotes.isNotBlank()) "Notes •" else "Notes",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (liveNotes.isNotBlank()) notesPair.content else MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

        // Scrollable Caller Info & CRM Context (never overlaps top pills or bottom controls)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp)
        ) {
            // State / Duration display
            Text(
                text = stateLabel,
                style = CallogTypography.timer,
                fontWeight = FontWeight.Bold,
                color = if (session.isOnHold) AllSetTheme.colors.warning else MaterialTheme.colorScheme.primary,
                letterSpacing = 1.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Caller Avatar
            ContactAvatar(
                name = session.callerDisplayName,
                initials = session.initials,
                photoUri = session.avatarUrl,
                modifier = Modifier.size(88.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            val displayName = session.callerDisplayName.ifBlank {
                session.phoneNumber.ifBlank { "Active Call" }
            }

            // Caller Name
            Text(
                text = displayName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Company Name
            if (!session.companyName.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = session.companyName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            // Phone Number (if different from displayName)
            if (session.phoneNumber.isNotBlank() && session.phoneNumber != displayName) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = session.phoneNumber,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Badges Row (compact-screen safe FlowRow)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (session.crmStatus != LeadStatus.UNKNOWN) {
                    CrmStatusChip(status = session.crmStatus)
                }
                if (session.priority == LeadPriority.URGENT || session.priority == LeadPriority.HIGH) {
                    CrmPriorityChip(priority = session.priority)
                }
                session.simInfo?.let { sim ->
                    SimBadge(sim = sim)
                }
            }

            // CRM Context Summary (if available)
            if (session.recentInteractionSummary != null || session.pendingFollowUp != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = CallogShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "CRM Context",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (session.recentInteractionSummary != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = session.recentInteractionSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (session.pendingFollowUp != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.EventNote,
                                    contentDescription = null,
                                    tint = AllSetTheme.colors.leadWarm.content,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = session.pendingFollowUp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AllSetTheme.colors.leadWarm.content,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // "View CRM Profile" button if canonical person exists
            if (session.personId != null) {
                Spacer(modifier = Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = { onOpenPersonDetails(session.personId) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "View CRM Profile",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Call Control Grid at Bottom (inset-safe above system navigation bar)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Multi-Call Active / Held Line Card
            if (otherSessions.isNotEmpty()) {
                MultiCallLineCard(
                    activeSession = session,
                    heldSessions = otherSessions,
                    onSwapCalls = { onAction(CallAction.SwapCalls) },
                    onMergeCalls = { c1, c2 -> onAction(CallAction.MergeCalls(c1, c2)) },
                    onEndHeldCall = { callId -> onAction(CallAction.Disconnect(callId)) }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Live Recording Status Badge (Always visible on top of controls)
            AnimatedVisibility(
                visible = session.recordingState !is CallRecordingState.Idle,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                RecordingStatusBadge(
                    recordingState = session.recordingState,
                    onClick = onRecordClick,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Primary In-Call Controls Row 1 (Speaker, Record, Keypad)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Audio Route / Speaker Button
                CallControlButton(
                    icon = if (session.isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeDown,
                    label = if (session.isSpeakerOn) "Speaker" else "Audio",
                    isActive = session.isSpeakerOn,
                    onClick = { showAudioRouteSheet = true }
                )

                // Record Call Button
                RecordControlButton(
                    recordingState = session.recordingState,
                    onClick = onRecordClick
                )

                // Keypad Button
                CallControlButton(
                    icon = Icons.Default.Dialpad,
                    label = "Keypad",
                    isActive = showKeypadSheet,
                    onClick = { showKeypadSheet = true }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Secondary In-Call Controls Row 2 (Mute, Hold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mute Button
                CallControlButton(
                    icon = if (session.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    label = if (session.isMuted) "Unmute" else "Mute",
                    isActive = session.isMuted,
                    onClick = { onAction(CallAction.ToggleMute(session.callId)) }
                )

                // Hold Button: ONLY shown if Telecom capability supports hold
                if (session.capabilities.canHold) {
                    CallControlButton(
                        icon = if (session.isOnHold) Icons.Default.PlayArrow else Icons.Default.Pause,
                        label = if (session.isOnHold) "Unhold" else "Hold",
                        isActive = session.isOnHold,
                        onClick = { onAction(CallAction.ToggleHold(session.callId)) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // End Call Button (Large Danger Circle)
            val dangerBg = AllSetTheme.colors.danger
            val dangerFg = AllSetTheme.colors.onDanger
            FilledIconButton(
                onClick = { onAction(CallAction.Disconnect(session.callId)) },
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = dangerBg,
                    contentColor = dangerFg
                )
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "End Call",
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        }

        // DTMF Keypad Bottom Sheet
        if (showKeypadSheet) {
            ModalBottomSheet(
                onDismissRequest = { showKeypadSheet = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            ) {
                DtmfKeypadView(
                    onDigitClick = { digit ->
                        onAction(CallAction.SendDtmf(session.callId, digit))
                    },
                    onClose = { showKeypadSheet = false }
                )
            }
        }

        // Audio Route Selector Bottom Sheet
        if (showAudioRouteSheet) {
            AudioRouteBottomSheet(
                currentRoute = if (session.isSpeakerOn) com.example.callog.domain.call.AudioRoute.SPEAKER else com.example.callog.domain.call.AudioRoute.EARPIECE,
                supportedRoutes = listOf(
                    com.example.callog.domain.call.AudioRoute.EARPIECE,
                    com.example.callog.domain.call.AudioRoute.SPEAKER,
                    com.example.callog.domain.call.AudioRoute.BLUETOOTH,
                    com.example.callog.domain.call.AudioRoute.WIRED_HEADSET
                ),
                onSelectRoute = { selectedRoute ->
                    onAction(CallAction.SetAudioRoute(selectedRoute))
                },
                onDismiss = { showAudioRouteSheet = false }
            )
        }

        // Live Scratchpad Notes Bottom Sheet
        if (showLiveNotesSheet) {
            LiveNotesBottomSheet(
                notes = liveNotes,
                onNotesChange = onLiveNotesChange,
                onDismiss = { showLiveNotesSheet = false }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LiveNotesBottomSheet(
    notes: String,
    onNotesChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EditNote,
                        contentDescription = null,
                        tint = AllSetTheme.colors.leadWarm.content
                    )
                    Text(
                        text = "In-Call Scratchpad",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "Done",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Notes written here will be automatically carried forward to this call's summary and CRM contact record.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val quickTags = listOf("Interested", "Budget Issue", "Callback Later")
                quickTags.forEach { tag ->
                    val isTagged = notes.contains("[$tag]")
                    FilterChip(
                        selected = isTagged,
                        onClick = {
                            val updated = if (isTagged) {
                                notes.replace("[$tag]", "").replace("  ", " ").trim()
                            } else {
                                if (notes.isBlank()) "[$tag] " else "$notes\n[$tag] "
                            }
                            onNotesChange(updated)
                        },
                        label = { Text(tag, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = notes,
                onValueChange = onNotesChange,
                placeholder = { Text("Jot down discussion points, pricing quotes, client questions...") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                )
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

/**
 * Ultra-compact Call Screen for Android Picture-in-Picture (PiP) mode.
 */
@Composable
fun PipCallScreen(
    session: CallSessionState,
    onAction: (CallAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val formattedDuration = remember(session.durationSeconds) {
        val minutes = session.durationSeconds / 60
        val seconds = session.durationSeconds % 60
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }

    val displayName = session.callerDisplayName.ifBlank {
        session.phoneNumber.ifBlank { "In Call" }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Header Info
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (session.isOnHold) "On Hold" else formattedDuration,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (session.isOnHold) AllSetTheme.colors.warning else MaterialTheme.colorScheme.primary
                    )
                    if (session.recordingState is CallRecordingState.Recording) {
                        Text(
                            text = "• Rec",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AllSetTheme.colors.danger
                        )
                    }
                }
            }

            // Compact Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mute
                IconButton(
                    onClick = { onAction(CallAction.ToggleMute(session.callId)) },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (session.isMuted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = if (session.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                        contentDescription = "Mute",
                        tint = if (session.isMuted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Speaker
                IconButton(
                    onClick = { onAction(CallAction.ToggleSpeaker(session.callId)) },
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (session.isSpeakerOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(
                        imageVector = if (session.isSpeakerOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeDown,
                        contentDescription = "Speaker",
                        tint = if (session.isSpeakerOn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // End Call
                FilledIconButton(
                    onClick = { onAction(CallAction.Disconnect(session.callId)) },
                    modifier = Modifier.size(36.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = AllSetTheme.colors.danger,
                        contentColor = AllSetTheme.colors.onDanger
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.CallEnd,
                        contentDescription = "End Call",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun CallControlButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val bgColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
        val iconColor = if (isActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(bgColor)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun RecordControlButton(
    recordingState: CallRecordingState,
    onClick: () -> Unit
) {
    val isRecording = recordingState is CallRecordingState.Recording
    val isStarting = recordingState is CallRecordingState.Starting
    val isStopping = recordingState is CallRecordingState.Stopping
    val isSaved = recordingState is CallRecordingState.Saved

    val infiniteTransition = rememberInfiniteTransition(label = "recordButtonPulse")
    val recordingPulse by infiniteTransition.animateFloat(
        initialValue = 0.75f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recordingPulse"
    )

    val dangerColor = AllSetTheme.colors.danger
    val onDangerColor = AllSetTheme.colors.onDanger
    val (bgColor, iconColor, labelText, accessibilityDesc) = when (recordingState) {
        is CallRecordingState.Recording -> {
            val totalSeconds = (recordingState.elapsedMillis / 1000L).coerceAtLeast(0L)
            val mins = totalSeconds / 60
            val secs = totalSeconds % 60
            val formattedTime = String.format(Locale.US, "%02d:%02d", mins, secs)
            Quadruple(
                dangerColor,
                onDangerColor,
                formattedTime,
                "Stop call recording. Recording for $totalSeconds seconds"
            )
        }
        is CallRecordingState.Starting -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.primary,
                "Starting…",
                "Starting call recording"
            )
        }
        is CallRecordingState.Stopping -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "Saving…",
                "Saving call recording"
            )
        }
        is CallRecordingState.Saved -> {
            Quadruple(
                AllSetTheme.colors.recordingSaved.container,
                AllSetTheme.colors.recordingSaved.content,
                "Saved",
                "Call recording saved"
            )
        }
        is CallRecordingState.Error -> {
            Quadruple(
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
                "Retry",
                "Call recording error: ${recordingState.message}"
            )
        }
        is CallRecordingState.Unsupported -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                "Record",
                "Call recording unavailable: ${recordingState.reason}"
            )
        }
        CallRecordingState.Idle -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurface,
                "Record",
                "Start call recording"
            )
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(if (isRecording) bgColor.copy(alpha = recordingPulse) else bgColor)
                .border(1.dp, if (isRecording) dangerColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            when {
                isStarting || isStopping -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = iconColor
                    )
                }
                isRecording -> {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = accessibilityDesc,
                        tint = iconColor,
                        modifier = Modifier.size(28.dp)
                    )
                }
                isSaved -> {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = accessibilityDesc,
                        tint = iconColor,
                        modifier = Modifier.size(28.dp)
                    )
                }
                else -> {
                    Icon(
                        imageVector = Icons.Default.FiberManualRecord,
                        contentDescription = accessibilityDesc,
                        tint = if (recordingState is CallRecordingState.Idle) dangerColor else iconColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = if (isRecording) dangerColor else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (isRecording) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
fun RecordingStatusBadge(
    recordingState: CallRecordingState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recordingPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    val recPair = AllSetTheme.colors.recordingActive
    val (bgColor, contentColor, text, subtext) = when (recordingState) {
        is CallRecordingState.Recording -> {
            val totalSeconds = (recordingState.elapsedMillis / 1000L).coerceAtLeast(0L)
            val mins = totalSeconds / 60
            val secs = totalSeconds % 60
            val formattedTime = String.format(Locale.US, "%02d:%02d", mins, secs)
            Quadruple(
                recPair.container,
                recPair.content,
                "Recording Call",
                formattedTime
            )
        }
        is CallRecordingState.Starting -> {
            Quadruple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
                "Starting Recording…",
                null
            )
        }
        is CallRecordingState.Stopping -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "Saving Recording…",
                null
            )
        }
        is CallRecordingState.Saved -> {
            Quadruple(
                AllSetTheme.colors.recordingSaved.container,
                AllSetTheme.colors.recordingSaved.content,
                "Recording Saved",
                null
            )
        }
        is CallRecordingState.Error -> {
            Quadruple(
                MaterialTheme.colorScheme.errorContainer,
                MaterialTheme.colorScheme.onErrorContainer,
                "Recording Error",
                recordingState.message
            )
        }
        is CallRecordingState.Unsupported -> {
            Quadruple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "Recording Unavailable",
                recordingState.reason
            )
        }
        CallRecordingState.Idle -> {
            Quadruple(Color.Transparent, Color.Transparent, "", null)
        }
    }

    if (text.isNotBlank()) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(20.dp),
            color = bgColor,
            border = BorderStroke(1.dp, contentColor.copy(alpha = 0.3f)),
            modifier = modifier
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (recordingState is CallRecordingState.Recording) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(recPair.content.copy(alpha = pulseAlpha))
                    )
                } else if (recordingState is CallRecordingState.Starting || recordingState is CallRecordingState.Stopping) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                } else if (recordingState is CallRecordingState.Saved) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(14.dp)
                    )
                }

                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor
                )

                if (subtext != null) {
                    Text(
                        text = subtext,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor
                    )
                }
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun DtmfKeypadView(
    onDigitClick: (Char) -> Unit,
    onClose: () -> Unit
) {
    var typedDigits by remember { mutableStateOf("") }

    val digits = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('*', '0', '#')
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Keypad",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close Keypad")
            }
        }

        // Live Typed Digits Display
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = AllSetSpacing.minTouchTarget)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            if (typedDigits.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = typedDigits,
                        style = MaterialTheme.typography.headlineMedium.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 3.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = { typedDigits = "" },
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                Text(
                    text = "Touch digits to send DTMF tone",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        digits.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { digit ->
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                typedDigits += digit
                                onDigitClick(digit)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = digit.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Preview(name = "Active Call Light 360dp", showBackground = true, widthDp = 360)
@Preview(name = "Active Call Light 360dp 130% Font", showBackground = true, widthDp = 360, fontScale = 1.3f)
@Composable
fun ActiveCallScreenPreview() {
    CallogTheme(darkTheme = false) {
        ActiveCallScreen(
            session = CallSessionState(
                callId = "call_101",
                phoneNumber = "+91 98765 43210",
                callerDisplayName = "Sarah Connor",
                companyName = "Cyberdyne Systems",
                crmStatus = LeadStatus.HOT,
                priority = LeadPriority.URGENT,
                initials = "SC",
                state = CallState.ACTIVE,
                durationSeconds = 145,
                personId = "person_123",
                capabilities = com.example.callog.domain.call.CallCapabilities(canHold = true, canMute = true),
                simInfo = com.example.callog.sim.SimInfo(
                    subscriptionId = 1,
                    slotIndex = 0,
                    carrierName = "Jio 5G",
                    displayName = "Work SIM",
                    phoneNumber = "+919876543210"
                ),
                recentInteractionSummary = "Discussed Q4 enterprise pricing on Monday",
                pendingFollowUp = "Send revised SLA quote before 5 PM"
            ),
            otherSessions = emptyList(),
            onAction = {},
            onOpenPersonDetails = {},
            onMinimize = {},
            onEnterPip = {},
            liveNotes = "Interested in annual plan"
        )
    }
}

@Preview(
    name = "Active Call Dark 360dp",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    widthDp = 360
)
@Composable
fun ActiveCallScreenDarkPreview() {
    CallogTheme(darkTheme = true) {
        ActiveCallScreen(
            session = CallSessionState(
                callId = "call_102",
                phoneNumber = "+91 91234 56789",
                callerDisplayName = "John Matrix",
                companyName = "Commando Logistics",
                crmStatus = LeadStatus.WARM,
                priority = LeadPriority.HIGH,
                initials = "JM",
                state = CallState.ACTIVE,
                durationSeconds = 85,
                isMuted = true,
                isSpeakerOn = true,
                personId = "person_456",
                capabilities = com.example.callog.domain.call.CallCapabilities(canHold = true, canMute = true),
                simInfo = com.example.callog.sim.SimInfo(
                    subscriptionId = 2,
                    slotIndex = 1,
                    carrierName = "Airtel",
                    displayName = "Sales SIM",
                    phoneNumber = "+919123456789"
                ),
                recentInteractionSummary = "Requested fleet onboarding timeline",
                pendingFollowUp = "Schedule technical demo next week"
            ),
            otherSessions = emptyList(),
            onAction = {},
            onOpenPersonDetails = {},
            onMinimize = {},
            onEnterPip = {}
        )
    }
}

@Preview(name = "DTMF Keypad Preview", showBackground = true)
@Composable
fun DtmfKeypadPreview() {
    CallogTheme {
        Surface {
            DtmfKeypadView(
                onDigitClick = {},
                onClose = {}
            )
        }
    }
}

@Preview(name = "Call Control Button", showBackground = true)
@Composable
fun CallControlButtonPreview() {
    CallogTheme {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            CallControlButton(
                icon = Icons.Default.Mic,
                label = "Mute",
                isActive = false,
                onClick = {}
            )
            CallControlButton(
                icon = Icons.Default.MicOff,
                label = "Unmute",
                isActive = true,
                onClick = {}
            )
        }
    }
}
