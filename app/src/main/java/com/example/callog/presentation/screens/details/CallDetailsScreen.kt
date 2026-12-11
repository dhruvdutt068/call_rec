package com.example.callog.presentation.screens.details

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.core.extensions.toDateTimeString
import com.example.callog.core.extensions.toDurationString
import com.example.callog.presentation.audio.formatPlaybackTime
import com.example.callog.presentation.audio.rememberRecordingPlaybackController
import com.example.callog.presentation.components.*
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.CallViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CallDetailsScreen(
    callId: Long,
    viewModel: CallViewModel,
    onBackClick: () -> Unit,
    onNavigateToContact: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val callEntryOpt by viewModel.getCallLogByIdFlow(callId).collectAsState(initial = null)
    var hasFinishedInitialLoad by remember(callId) { mutableStateOf(false) }

    LaunchedEffect(callId, callEntryOpt) {
        if (callEntryOpt != null) {
            hasFinishedInitialLoad = true
        } else {
            delay(500)
            hasFinishedInitialLoad = true
        }
    }

    val playbackController = rememberRecordingPlaybackController()
    val playbackState by playbackController.state.collectAsState()
    val extended = AllSetTheme.colors

    if (callEntryOpt == null) {
        Scaffold(
            topBar = {
                AllSetTopBar(
                    title = "Call Details",
                    onBackClick = onBackClick
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            modifier = modifier
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                if (!hasFinishedInitialLoad) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                } else {
                    AllSetEmptyState(
                        icon = Icons.Default.CallEnd,
                        title = "Call Record Not Found",
                        description = "This call record may have been deleted or is no longer available.",
                        actionLabel = "Go Back",
                        onActionClick = onBackClick
                    )
                }
            }
        }
        return
    }

    val call = callEntryOpt!!
    var notesText by remember(call.notes) { mutableStateOf(call.notes ?: "") }
    var isNotesSaved by remember { mutableStateOf(false) }

    val currentTags = remember(call.tags) { call.tags.toMutableStateList() }
    var customTagInput by remember { mutableStateOf("") }
    val presetTags = listOf("Work", "Family", "Personal", "Friend", "Spam", "FollowUp")

    var showReminderDialog by remember { mutableStateOf(false) }
    var reminderNote by remember { mutableStateOf("") }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var isUploadingManual by remember { mutableStateOf(false) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            isUploadingManual = true
            coroutineScope.launch(Dispatchers.IO) {
                try {
                    val cacheFile = File(
                        context.cacheDir,
                        "manual_rec_${call.id}_${System.currentTimeMillis()}.mp3"
                    )
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cacheFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    viewModel.associateAndUploadRecording(call.id, cacheFile.absolutePath) { _ ->
                        isUploadingManual = false
                    }
                } catch (e: Exception) {
                    android.util.Log.e("CallDetailsScreen", "Failed to copy picked audio file", e)
                    isUploadingManual = false
                }
            }
        }
    }

    Scaffold(
        topBar = {
            AllSetTopBar(
                title = "Call Details",
                onBackClick = onBackClick,
                actions = {
                    IconButton(
                        onClick = { viewModel.toggleFavorite(call.id) },
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = if (call.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (call.isFavorite) "Remove from favorites" else "Add to favorites",
                            tint = if (call.isFavorite) extended.warning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showOverflowMenu = true },
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Delete call log",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    showOverflowMenu = false
                                    showDeleteConfirmDialog = true
                                }
                            )
                        }
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AllSetSpacing.screenHorizontal, vertical = AllSetSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AllSetSpacing.lg)
        ) {
            // 1. Caller Identity Card
            AllSetCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ContactAvatar(
                        name = call.name,
                        initials = call.initials,
                        photoUri = call.contactPhotoUri,
                        modifier = Modifier.size(56.dp)
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = call.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = call.number,
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        val callPair = extended.callTypePair(call.callType)
                        val callTypeLabel = when (call.callType.uppercase()) {
                            "INCOMING" -> "Incoming call"
                            "OUTGOING" -> "Outgoing call"
                            "MISSED" -> "Missed call"
                            "REJECTED" -> "Rejected call"
                            "BLOCKED" -> "Blocked call"
                            else -> call.callType
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CallTypeIcon(call.callType, modifier = Modifier.size(16.dp))
                            Text(
                                text = callTypeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = callPair.content
                            )
                            if (call.duration > 0) {
                                Text(
                                    text = "• ${call.duration.toDurationString()}",
                                    style = CallogTypography.denseData,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Text(
                            text = call.timestamp.toDateTimeString().replace(" • ", " · "),
                            style = CallogTypography.denseData,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        AllSetStatusPill(
                            label = call.unifiedSyncStatus.uppercase(),
                            colors = extended.syncStatusPair(call.unifiedSyncStatus)
                        )
                    }
                }
            }

            // 2. Primary Action Row (Call, Message, CRM)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.initiateCall(context, call.number) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = CallogShapes.buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extended.success,
                        contentColor = extended.onSuccess
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Call", maxLines = 1, softWrap = false)
                }

                FilledTonalButton(
                    onClick = {
                        try {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${call.number}")).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            android.util.Log.e("CallDetailsScreen", "Failed to launch SMS", e)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = CallogShapes.buttonShape,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Message, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("SMS", maxLines = 1, softWrap = false)
                }

                FilledTonalButton(
                    onClick = {
                        val targetId = call.personId ?: call.number
                        if (onNavigateToContact != null) {
                            onNavigateToContact(targetId)
                        } else {
                            viewModel.setPendingNavigationKey(
                                com.example.callog.presentation.navigation3.Nav3Key.Contacts.ContactDetails(contactId = targetId)
                            )
                            onBackClick()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = CallogShapes.buttonShape,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("CRM", maxLines = 1, softWrap = false)
                }
            }

            // 3. Callback Reminder Card
            AllSetCard(
                modifier = Modifier.fillMaxWidth(),
                onClick = { showReminderDialog = true },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = CallogShapes.pill,
                        color = extended.leadWarm.container,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = extended.leadWarm.content,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Callback Reminder",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Schedule a reminder notification for this caller",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4. Call Recording Section (Shared Media3 ExoPlayer — zero main-thread I/O)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AllSetSectionHeader(title = "Call Recording")

                val recPath = call.recordingPath
                if (recPath != null) {
                    val isThisTrack = playbackState.activePath == recPath
                    val isPlaying = isThisTrack && playbackState.isPlaying
                    val isPreparing = isThisTrack && playbackState.isPreparing
                    val posMs = if (isThisTrack) playbackState.positionMs else 0L
                    val durMs = if (isThisTrack && playbackState.durationMs > 0L) {
                        playbackState.durationMs
                    } else {
                        (call.duration * 1000L).coerceAtLeast(1000L)
                    }

                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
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
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = recPath.substringAfterLast("/"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                val (uploadLabel, uploadPair) = when (call.recordingUploadStatus) {
                                    "SUCCESS" -> "Uploaded" to extended.syncSuccess
                                    "UPLOADING" -> "Uploading" to extended.syncInProgress
                                    "FAILED" -> "Failed" to extended.syncFailed
                                    else -> "Local" to extended.syncPending
                                }
                                AllSetStatusPill(label = uploadLabel, colors = uploadPair)
                            }

                            if (isThisTrack && playbackState.errorMessage != null) {
                                AllSetErrorState(
                                    title = "Playback Unavailable",
                                    description = playbackState.errorMessage ?: "Audio file could not be played."
                                )
                            }

                            Slider(
                                value = posMs.toFloat().coerceIn(0f, durMs.toFloat()),
                                onValueChange = { target ->
                                    if (isThisTrack && !isPreparing) {
                                        playbackController.seekTo(target.toLong())
                                    }
                                },
                                enabled = isThisTrack && !isPreparing && playbackState.errorMessage == null,
                                valueRange = 0f..durMs.toFloat(),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = formatPlaybackTime(posMs),
                                    style = CallogTypography.denseData.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formatPlaybackTime(durMs),
                                    style = CallogTypography.denseData.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                IconButton(
                                    onClick = { playbackController.skipBy(-10_000L) },
                                    enabled = isThisTrack,
                                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                                ) {
                                    Icon(Icons.Default.Replay10, contentDescription = "Rewind 10s")
                                }

                                FilledIconButton(
                                    onClick = { playbackController.playOrToggle(recPath, call.displayName) },
                                    modifier = Modifier.size(52.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    if (isPreparing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause recording" else "Play recording",
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { playbackController.skipBy(10_000L) },
                                    enabled = isThisTrack,
                                    modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                                ) {
                                    Icon(Icons.Default.Forward10, contentDescription = "Forward 10s")
                                }

                                TextButton(
                                    onClick = { playbackController.cyclePlaybackSpeed() },
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = "${playbackState.playbackSpeed}x",
                                        style = CallogTypography.statusLabel.tabular(),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                var isActionInProgress by remember { mutableStateOf(false) }
                                val status = call.recordingUploadStatus
                                when (status) {
                                    "SUCCESS" -> {
                                        OutlinedIconButton(
                                            onClick = {
                                                isActionInProgress = true
                                                viewModel.deleteRecording(call.id) { isActionInProgress = false }
                                            },
                                            enabled = !isActionInProgress,
                                            modifier = Modifier.size(48.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
                                        ) {
                                            if (isActionInProgress) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteSweep,
                                                    contentDescription = "Delete cloud recording",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                    }
                                    "UPLOADING" -> {
                                        FilledTonalIconButton(
                                            onClick = {},
                                            enabled = false,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    }
                                    else -> {
                                        FilledTonalIconButton(
                                            onClick = {
                                                isActionInProgress = true
                                                viewModel.uploadRecording(call.id) { _ -> isActionInProgress = false }
                                            },
                                            enabled = !isActionInProgress,
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            if (isActionInProgress) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = if (status == "FAILED") Icons.Default.Replay else Icons.Default.CloudUpload,
                                                    contentDescription = "Upload recording"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CallogShapes.pill,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.MicNone,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "No Recording Attached",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Attach an audio recording manually",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = { if (!isUploadingManual) audioPickerLauncher.launch("audio/*") },
                                enabled = !isUploadingManual,
                                shape = CallogShapes.buttonShape
                            ) {
                                if (isUploadingManual) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Attach")
                                }
                            }
                        }
                    }
                }
            }

            // 5. Call Notes Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Call Notes",
                        style = CallogTypography.sectionTitle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AnimatedVisibility(visible = isNotesSaved) {
                        AllSetStatusPill("Saved", extended.syncSuccess, icon = Icons.Default.Check)
                    }
                }

                OutlinedTextField(
                    value = notesText,
                    onValueChange = {
                        notesText = it
                        isNotesSaved = false
                    },
                    placeholder = { Text("Add notes about this conversation...") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CallogShapes.inputShape
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(
                        onClick = {
                            viewModel.updateNotes(call.id, notesText)
                            isNotesSaved = true
                        },
                        enabled = notesText != (call.notes ?: "") || !isNotesSaved,
                        shape = CallogShapes.buttonShape
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Note")
                    }
                }
            }

            // 6. Call Tags Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AllSetSectionHeader(title = "Call Tags")

                if (currentTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        currentTags.forEach { tag ->
                            TagChip(
                                text = tag,
                                isRemovable = true,
                                onRemove = {
                                    currentTags.remove(tag)
                                    viewModel.updateTags(call.id, currentTags.toList())
                                }
                            )
                        }
                    }
                }

                Text(
                    text = "Quick Categories",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    presetTags.forEach { tag ->
                        val isAdded = currentTags.contains(tag)
                        FilterChip(
                            selected = isAdded,
                            onClick = {
                                if (isAdded) currentTags.remove(tag) else currentTags.add(tag)
                                viewModel.updateTags(call.id, currentTags.toList())
                            },
                            label = { Text(tag, style = CallogTypography.statusLabel) },
                            shape = CallogShapes.pill
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = customTagInput,
                        onValueChange = { customTagInput = it },
                        placeholder = { Text("Add custom tag...") },
                        singleLine = true,
                        shape = CallogShapes.inputShape,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    FilledIconButton(
                        onClick = {
                            val newTag = customTagInput.trim()
                            if (newTag.isNotEmpty() && !currentTags.contains(newTag)) {
                                currentTags.add(newTag)
                                viewModel.updateTags(call.id, currentTags.toList())
                                customTagInput = ""
                            }
                        },
                        shape = CallogShapes.buttonShape,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Tag")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showReminderDialog) {
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("Schedule Callback Reminder", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Set a callback notification for ${call.displayName}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = reminderNote,
                        onValueChange = { reminderNote = it },
                        placeholder = { Text("e.g. Discuss contract pricing...") },
                        singleLine = true,
                        label = { Text("Reminder Notes") },
                        shape = CallogShapes.inputShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val presetTimes = listOf(
                        "In 1 min" to 1 * 60 * 1000L,
                        "In 10 min" to 10 * 60 * 1000L,
                        "In 1 hour" to 60 * 60 * 1000L,
                        "Tomorrow" to 24 * 60 * 60 * 1000L
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        presetTimes.forEach { (label, durationMillis) ->
                            FilledTonalButton(
                                onClick = {
                                    viewModel.scheduleReminder(
                                        call.id,
                                        System.currentTimeMillis() + durationMillis,
                                        reminderNote
                                    )
                                    showReminderDialog = false
                                    reminderNote = ""
                                },
                                shape = CallogShapes.pill
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showReminderDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("Delete Call Log", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Are you sure you want to delete this call record for ${call.displayName}?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        viewModel.deleteCall(call.id)
                        onBackClick()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }
}
