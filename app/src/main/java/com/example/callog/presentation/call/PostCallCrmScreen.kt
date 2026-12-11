package com.example.callog.presentation.call

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.domain.call.CallDirection
import com.example.callog.domain.call.PostCallContext
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.CrmUpdateConfirmationDialog
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.components.LeadMasterDraft
import com.example.callog.presentation.components.LocalLeadDraft
import com.example.callog.presentation.components.PendingCrmUpdate
import com.example.callog.presentation.components.UnsavedChangesLeaveDialog
import com.example.callog.presentation.components.buildLeadMasterDraftChanges
import com.example.callog.presentation.components.buildLocalLeadDraftChanges
import com.example.callog.presentation.components.buildOwnerChanges
import com.example.callog.presentation.components.buildRequirementChanges
import com.example.callog.presentation.theme.CallogSemanticColors
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Full Post-Call CRM Summary & Lead Activity Hub UI.
 * Shown immediately after any call ends so reps can review live contact CRM context,
 * log disposition/notes, update Pipeline Stage/Status/Milestones/Requirements/Owners,
 * create follow-up tasks or schedule consultations — all protected by pre-save confirmation alerts.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PostCallCrmScreen(
    uiState: PostCallCrmUiState,
    lookups: CrmLookups,
    snackbarHostState: SnackbarHostState,
    onCallBack: (String) -> Unit,
    onOpenWhatsApp: (String) -> Unit,
    onSendSms: (String) -> Unit,
    onOpenFullCrm: (String) -> Unit,
    onConvertCallerToLead: (name: String, sourceName: String) -> Unit,
    onCommitWrapUp: (PostCallWrapUpRequest) -> Unit,
    onUpdateOwners: (presalesId: String?, salesId: String?) -> Unit,
    onSaveRequirement: (locality: String, bhk: String, minLakhs: Double?, maxLakhs: Double?, possession: String?, notes: String?) -> Unit,
    onScheduleConsultation: (scheduledAtIso: String, durationMinutes: Int, mode: String, location: String, consultantId: String?) -> Unit,
    onToggleTask: (taskId: Long, completed: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val callCtx = uiState.callContext
    val profile = uiState.leadMasterProfile
    val lead = profile?.lead
    val displayName = uiState.resolvedDisplayName.ifBlank { callCtx?.callerName ?: "Recent Call" }
    val phoneNumber = callCtx?.phoneNumber.orEmpty()

    var selectedOutcome by remember(callCtx?.callId) {
        mutableStateOf(
            if ((callCtx?.durationSeconds ?: 0) > 0) CallOutcome.CONNECTED else CallOutcome.NO_ANSWER
        )
    }
    var notesText by remember(callCtx?.callId) { mutableStateOf(callCtx?.initialNotes.orEmpty()) }
    var followUpDays by remember(callCtx?.callId) { mutableStateOf<Int?>(null) }
    var followUpTaskTitle by remember(callCtx?.callId) { mutableStateOf("") }

    var convertNameInput by remember(callCtx?.callId, displayName) { mutableStateOf(displayName) }

    // Draft state for Enterprise `leads_master` chips
    var masterDraft by remember(
        lead?.id,
        lead?.fkLeadStage,
        lead?.fkLeadStatus,
        lead?.fkNextAction,
        lead?.requirementCaptured,
        lead?.optionsShared,
        lead?.visitStatus
    ) {
        mutableStateOf(lead?.let { LeadMasterDraft.fromLead(it) })
    }

    // Draft state for Legacy local lead when not yet in `leads_master`
    var localDraft by remember(uiState.legacyLead?.status, uiState.legacyLead?.priority) {
        mutableStateOf(LocalLeadDraft.fromLead(uiState.legacyLead))
    }

    var showOwnersDialog by remember { mutableStateOf(false) }
    var showRequirementDialog by remember { mutableStateOf(false) }
    var showScheduleMeetingDialog by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }
    var showLeaveWarning by remember { mutableStateOf(false) }

    val draftLeadChanges = remember(profile, masterDraft, uiState.legacyLead, localDraft, lookups) {
        if (profile != null && masterDraft != null) {
            buildLeadMasterDraftChanges(profile, masterDraft!!, lookups)
        } else if (profile == null && uiState.person != null) {
            buildLocalLeadDraftChanges(uiState.legacyLead, localDraft)
        } else {
            emptyList()
        }
    }

    val hasUnsavedEdits = !uiState.hasSavedWrapUp && (
        notesText.isNotBlank() ||
            followUpDays != null ||
            draftLeadChanges.isNotEmpty()
    )

    val attemptClose: () -> Unit = {
        if (hasUnsavedEdits) {
            showLeaveWarning = true
        } else {
            onClose()
        }
    }

    BackHandler(enabled = hasUnsavedEdits) {
        showLeaveWarning = true
    }

    val initials = remember(displayName) {
        val parts = displayName.trim().split("\\s+".toRegex()).filter { it.isNotBlank() }
        when {
            parts.size >= 2 -> "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "?"
        }
    }

    val fullCrmTargetId = remember(profile?.lead?.id, uiState.person?.id, phoneNumber) {
        profile?.lead?.id?.let { "LM_$it" }
            ?: uiState.person?.id
            ?: phoneNumber
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Post-Call CRM Summary",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (profile != null) "Lead #${profile.lead.id} • Live CRM Sync" else "Call Wrap-Up & Lead Activity",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = attemptClose) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 6.dp,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = attemptClose,
                        shape = CallogShapes.interactive,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(if (uiState.hasSavedWrapUp) "Done" else "Skip")
                    }

                    val pendingRequest = PostCallWrapUpRequest(
                        outcome = selectedOutcome,
                        notes = notesText,
                        followUpDays = followUpDays,
                        followUpTaskTitle = followUpTaskTitle,
                        leadMasterDraft = masterDraft,
                        localLeadDraft = if (profile == null) localDraft else null
                    )
                    val wrapUpChanges = buildPostCallWrapUpChanges(
                        request = pendingRequest,
                        profile = profile,
                        legacyLead = uiState.legacyLead,
                        lookups = lookups
                    )

                    Button(
                        enabled = !uiState.isSaving,
                        onClick = {
                            pendingConfirmation = PendingCrmUpdate(
                                title = "Confirm Post-Call CRM Update",
                                description = "Review your post-call summary and CRM updates before saving.",
                                changes = wrapUpChanges,
                                confirmButtonLabel = "Confirm & Save",
                                onConfirm = { onCommitWrapUp(pendingRequest) }
                            )
                        },
                        shape = CallogShapes.interactive,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        if (uiState.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Saving...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val countSuffix = if (wrapUpChanges.size > 1) " (${wrapUpChanges.size})" else ""
                            Text(
                                text = if (uiState.hasSavedWrapUp) "Save More Updates" else "Review & Save$countSuffix",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.hasSavedWrapUp) {
                Surface(
                    color = CallogSemanticColors.SyncSuccess.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CallogSemanticColors.SyncSuccess.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            tint = CallogSemanticColors.SyncSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Post-call updates saved to CRM. You can make more updates or tap Done.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 1. Caller & Call Metrics Hero Card + Quick Actions
            GlassyCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ContactAvatar(
                            name = displayName,
                            initials = initials,
                            photoUri = null,
                            modifier = Modifier.size(56.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (phoneNumber.isNotBlank()) {
                                Text(
                                    text = phoneNumber,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val dirLabel = when (callCtx?.direction) {
                                    CallDirection.INCOMING -> "Incoming"
                                    CallDirection.OUTGOING -> "Outgoing"
                                    else -> "Call"
                                }
                                val durSec = callCtx?.durationSeconds ?: 0
                                val durText = if (durSec > 0) formatCallDuration(durSec) else "No talk time"
                                PostCallMetaBadge(
                                    text = "$dirLabel • $durText",
                                    color = if (durSec > 0) CallogSemanticColors.SyncSuccess else MaterialTheme.colorScheme.error
                                )
                                callCtx?.simLabel?.let { sim ->
                                    PostCallMetaBadge(text = sim, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    // Live CRM Badges if linked to leads_master
                    if (profile != null) {
                        val badges = buildList {
                            profile.stageName?.takeIf { it.isNotBlank() }?.let { add(it to MaterialTheme.colorScheme.primary) }
                            profile.statusName?.takeIf { it.isNotBlank() }?.let { add(it to CallogSemanticColors.SyncSuccess) }
                            profile.sourceName?.takeIf { it.isNotBlank() }?.let { add(it to CallogSemanticColors.LeadWarm) }
                        }
                        if (badges.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                badges.forEach { (label, color) ->
                                    PostCallMetaBadge(text = label, color = color)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    // Quick Activity Tiles
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PostCallQuickTile(
                            icon = Icons.Default.Phone,
                            label = "Call Back",
                            accent = CallogSemanticColors.Incoming,
                            enabled = phoneNumber.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = { onCallBack(phoneNumber) }
                        )
                        PostCallQuickTile(
                            icon = Icons.Default.Forum,
                            label = "WhatsApp",
                            accent = Color(0xFF25D366),
                            enabled = phoneNumber.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenWhatsApp(phoneNumber) }
                        )
                        PostCallQuickTile(
                            icon = Icons.AutoMirrored.Filled.Message,
                            label = "SMS",
                            accent = MaterialTheme.colorScheme.primary,
                            enabled = phoneNumber.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = { onSendSms(phoneNumber) }
                        )
                        PostCallQuickTile(
                            icon = Icons.Default.OpenInNew,
                            label = "Full CRM",
                            accent = CallogSemanticColors.LeadVip,
                            enabled = fullCrmTargetId.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenFullCrm(fullCrmTargetId) }
                        )
                    }
                }
            }

            // 2. Convert Unknown Caller to Enterprise CRM Lead (when not yet in leads_master)
            if (!uiState.isLoading && profile == null && phoneNumber.isNotBlank()) {
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Not in Enterprise CRM Yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Convert this caller to a CRM Lead to update Pipeline Stage, Status, Buyer Requirements, Tasks & Meetings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = convertNameInput,
                            onValueChange = { convertNameInput = it },
                            label = { Text("Lead Name") },
                            singleLine = true,
                            shape = CallogShapes.interactive,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FilledTonalButton(
                            onClick = {
                                val targetName = convertNameInput.trim().ifBlank { phoneNumber }
                                pendingConfirmation = PendingCrmUpdate(
                                    title = "Confirm Convert to CRM Lead",
                                    description = "Confirm creating a new Enterprise CRM Lead for this caller.",
                                    changes = listOf(
                                        CrmFieldChange("Lead Name", newValue = targetName),
                                        CrmFieldChange("Phone", newValue = phoneNumber),
                                        CrmFieldChange("Source", newValue = "Post-Call App")
                                    ),
                                    confirmButtonLabel = "Confirm Convert",
                                    onConfirm = { onConvertCallerToLead(targetName, "Android App") }
                                )
                            },
                            shape = CallogShapes.interactive,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Convert to CRM Lead", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // 3. Call Outcome, Interaction Notes & Follow-Up Task Card
            GlassyCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Call Disposition & Notes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        CallOutcome.entries.forEach { outcome ->
                            val isSelected = selectedOutcome == outcome
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedOutcome = outcome },
                                label = { Text(outcome.label, maxLines = 1, softWrap = false) },
                                leadingIcon = if (isSelected) {
                                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                } else null
                            )
                        }
                    }

                    OutlinedTextField(
                        value = notesText,
                        onValueChange = { notesText = it },
                        label = { Text("Call Summary / CRM Note") },
                        placeholder = { Text("Discussion points, client objections, unit preferences...") },
                        minLines = 3,
                        shape = CallogShapes.card,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Interested", "Site Visit Requested", "Brochure Sent", "Budget Issue", "Callback Later").forEach { tag ->
                            val tagged = notesText.contains("[$tag]")
                            FilterChip(
                                selected = tagged,
                                onClick = {
                                    notesText = if (tagged) {
                                        notesText.replace("[$tag]", "").replace("  ", " ").trim()
                                    } else {
                                        if (notesText.isBlank()) "[$tag] " else "$notesText\n[$tag] "
                                    }
                                },
                                label = { Text(tag, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                    Text(
                        text = "QUICK FOLLOW-UP TASK",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(1 to "Tomorrow", 3 to "In 3 Days", 7 to "In 1 Week").forEach { (days, label) ->
                            val selected = followUpDays == days
                            FilterChip(
                                selected = selected,
                                onClick = { followUpDays = if (selected) null else days },
                                label = { Text(label, maxLines = 1, softWrap = false) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (followUpDays != null) {
                        OutlinedTextField(
                            value = followUpTaskTitle,
                            onValueChange = { followUpTaskTitle = it },
                            label = { Text("Task Title (optional)") },
                            placeholder = { Text("e.g. Share 3BHK floor plan & follow up") },
                            singleLine = true,
                            shape = CallogShapes.interactive,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 4. Enterprise Lead CRM Controls Card (when in leads_master)
            if (profile != null && lead != null && masterDraft != null) {
                val activeDraft = masterDraft!!
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Update CRM Lead #${lead.id}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (draftLeadChanges.isEmpty()) {
                                        "Tap chips to stage updates for confirmation"
                                    } else {
                                        "${draftLeadChanges.size} CRM field(s) staged for save"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (draftLeadChanges.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                                )
                            }
                            AssistChip(
                                onClick = { showOwnersDialog = true },
                                label = {
                                    Text(
                                        text = profile.salesOwnerName ?: profile.presalesOwnerName ?: "Assign Owner",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Badge, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            )
                        }

                        if (lookups.stages.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PostCallSectionLabel("PIPELINE STAGE")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    lookups.stages.forEach { st ->
                                        val selected = activeDraft.stageId == st.id
                                        FilterChip(
                                            selected = selected,
                                            onClick = { masterDraft = activeDraft.copy(stageId = st.id) },
                                            label = { Text(st.name, maxLines = 1, softWrap = false) },
                                            leadingIcon = if (selected) {
                                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                            } else null
                                        )
                                    }
                                }
                            }
                        }

                        if (lookups.statuses.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PostCallSectionLabel("CRM STATUS")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    lookups.statuses.forEach { status ->
                                        val selected = activeDraft.statusId == status.id
                                        FilterChip(
                                            selected = selected,
                                            onClick = { masterDraft = activeDraft.copy(statusId = status.id) },
                                            label = { Text(status.name, maxLines = 1, softWrap = false) },
                                            leadingIcon = if (selected) {
                                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                            } else null
                                        )
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PostCallSectionLabel("QUALIFICATION MILESTONES")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = activeDraft.requirementCaptured,
                                    onClick = { masterDraft = activeDraft.copy(requirementCaptured = !activeDraft.requirementCaptured) },
                                    label = { Text("Req Captured", maxLines = 1, softWrap = false) },
                                    leadingIcon = if (activeDraft.requirementCaptured) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                                FilterChip(
                                    selected = activeDraft.optionsShared,
                                    onClick = { masterDraft = activeDraft.copy(optionsShared = !activeDraft.optionsShared) },
                                    label = { Text("Options Shared", maxLines = 1, softWrap = false) },
                                    leadingIcon = if (activeDraft.optionsShared) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                                FilterChip(
                                    selected = activeDraft.visitStatus,
                                    onClick = { masterDraft = activeDraft.copy(visitStatus = !activeDraft.visitStatus) },
                                    label = { Text("Site Visit Done", maxLines = 1, softWrap = false) },
                                    leadingIcon = if (activeDraft.visitStatus) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                            }
                        }

                        if (lookups.nextActions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PostCallSectionLabel("NEXT ACTION")
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    lookups.nextActions.forEach { action ->
                                        val selected = activeDraft.nextActionId == action.id
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                masterDraft = activeDraft.copy(nextActionId = if (selected) null else action.id)
                                            },
                                            label = { Text(action.name, maxLines = 1, softWrap = false) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Buyer Requirements & Quick CRM Activities (Meetings + Recent Context)
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Buyer Requirements & Meetings",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showRequirementDialog = true }) {
                                Text(if (profile.requirement == null) "Add Req" else "Edit Req")
                            }
                        }

                        val req = profile.requirement
                        if (req == null) {
                            Text(
                                text = "No buyer requirements captured yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val summaryParts = listOfNotNull(
                                req.bhkText.takeIf { it.isNotBlank() },
                                req.localityText.takeIf { it.isNotBlank() },
                                if (req.budgetMinLakhs != null || req.budgetMaxLakhs != null) {
                                    "${req.budgetMinLakhs ?: "—"}L – ${req.budgetMaxLakhs ?: "—"}L"
                                } else null,
                                req.possession?.takeIf { it.isNotBlank() }
                            )
                            Text(
                                text = summaryParts.joinToString(" • ").ifBlank { "Requirements saved" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        FilledTonalButton(
                            onClick = { showScheduleMeetingDialog = true },
                            shape = CallogShapes.interactive,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Schedule Consultation / Site Visit", fontWeight = FontWeight.SemiBold)
                        }

                        // Pending tasks preview (with confirmation-gated completion)
                        val pendingTasks = profile.tasks.filter { !it.isCompleted }.take(3)
                        if (pendingTasks.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            PostCallSectionLabel("OPEN TASKS (${pendingTasks.size})")
                            pendingTasks.forEach { task ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = task.isCompleted,
                                        onCheckedChange = { checked ->
                                            val taskTypeLabel = task.displayTaskType()
                                            val secondaryTitle = task.secondaryTitle()
                                            pendingConfirmation = PendingCrmUpdate(
                                                title = "Confirm Task Update",
                                                description = "Confirm marking this CRM task completed.",
                                                changes = buildList {
                                                    add(CrmFieldChange("Task Type", newValue = taskTypeLabel))
                                                    if (!secondaryTitle.isNullOrBlank()) {
                                                        add(CrmFieldChange("Details", newValue = secondaryTitle))
                                                    }
                                                    add(CrmFieldChange("Status", oldValue = "Pending", newValue = if (checked) "Completed" else "Pending"))
                                                },
                                                confirmButtonLabel = "Confirm Update",
                                                onConfirm = { onToggleTask(task.id, checked) }
                                            )
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = task.displayTaskType(),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val secondaryTitle = task.secondaryTitle()
                                        if (!secondaryTitle.isNullOrBlank()) {
                                            Text(
                                                text = secondaryTitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Latest 2 CRM notes for instant recall
                        if (profile.notes.isNotEmpty()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            PostCallSectionLabel("RECENT CRM NOTES")
                            profile.notes.take(2).forEach { note ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = note.noteText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = note.authorName.ifBlank { "Sales Rep" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (profile == null && uiState.person != null) {
                // Legacy local status/priority selector when contact exists locally without leads_master
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Quick Local Lead Status",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LeadStatus.entries.forEach { st ->
                                FilterChip(
                                    selected = localDraft.status == st,
                                    onClick = { localDraft = localDraft.copy(status = st) },
                                    label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                        PostCallSectionLabel("PRIORITY")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LeadPriority.entries.forEach { pr ->
                                FilterChip(
                                    selected = localDraft.priority == pr,
                                    onClick = { localDraft = localDraft.copy(priority = pr) },
                                    label = { Text(pr.name.lowercase().replaceFirstChar { it.uppercase() }, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Secondary Dialogs (all gated by CrmUpdateConfirmationDialog) ──

    if (showOwnersDialog && profile != null && lead != null) {
        var presalesId by remember { mutableStateOf(lead.fkPresalesOwner) }
        var salesId by remember { mutableStateOf(lead.fkSalesOwner) }
        val ownerChanges = buildOwnerChanges(profile, presalesId, salesId, lookups)

        AlertDialog(
            onDismissRequest = { showOwnersDialog = false },
            title = { Text("Assign Lead Owners", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (lookups.teamMembers.isEmpty()) {
                        Text("No active team members synced yet.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        PostCallSectionLabel("PRESALES OWNER")
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.teamMembers.forEach { m ->
                                FilterChip(
                                    selected = presalesId == m.id,
                                    onClick = { presalesId = if (presalesId == m.id) null else m.id },
                                    label = { Text(m.name, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                        PostCallSectionLabel("SALES OWNER")
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.teamMembers.forEach { m ->
                                FilterChip(
                                    selected = salesId == m.id,
                                    onClick = { salesId = if (salesId == m.id) null else m.id },
                                    label = { Text(m.name, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = ownerChanges.isNotEmpty(),
                    onClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Lead Owners",
                            description = "Review lead ownership changes before updating CRM.",
                            changes = ownerChanges,
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = {
                                onUpdateOwners(presalesId, salesId)
                                showOwnersDialog = false
                            }
                        )
                    },
                    shape = CallogShapes.interactive
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showOwnersDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showRequirementDialog && profile != null) {
        val existing = profile.requirement
        var bhk by remember { mutableStateOf(existing?.bhkText ?: "") }
        var locality by remember { mutableStateOf(existing?.localityText ?: "") }
        var minBudget by remember { mutableStateOf(existing?.budgetMinLakhs?.toString() ?: "") }
        var maxBudget by remember { mutableStateOf(existing?.budgetMaxLakhs?.toString() ?: "") }
        var possession by remember { mutableStateOf(existing?.possession ?: "") }
        var reqNotes by remember { mutableStateOf(existing?.notes ?: "") }

        val parsedMin = minBudget.trim().toDoubleOrNull()
        val parsedMax = maxBudget.trim().toDoubleOrNull()
        val budgetError = when {
            minBudget.isNotBlank() && (parsedMin == null || parsedMin < 0.0) -> "Min budget must be non-negative."
            maxBudget.isNotBlank() && (parsedMax == null || parsedMax < 0.0) -> "Max budget must be non-negative."
            parsedMin != null && parsedMax != null && parsedMin > parsedMax -> "Min budget cannot exceed max budget."
            else -> null
        }
        val reqChanges = buildRequirementChanges(existing, locality, bhk, parsedMin, parsedMax, possession, reqNotes)

        AlertDialog(
            onDismissRequest = { showRequirementDialog = false },
            title = { Text("Buyer Requirements", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = bhk, onValueChange = { bhk = it }, label = { Text("BHK (e.g. 2 BHK, 3 BHK)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = locality, onValueChange = { locality = it }, label = { Text("Preferred Locality") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = minBudget, onValueChange = { minBudget = it }, label = { Text("Min (L)") }, isError = budgetError != null, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = maxBudget, onValueChange = { maxBudget = it }, label = { Text("Max (L)") }, isError = budgetError != null, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    if (budgetError != null) {
                        Text(budgetError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(value = possession, onValueChange = { possession = it }, label = { Text("Possession") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = reqNotes, onValueChange = { reqNotes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = budgetError == null && reqChanges.isNotEmpty(),
                    onClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Buyer Requirements",
                            description = "Review buyer requirement updates before saving to CRM.",
                            changes = reqChanges,
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = {
                                onSaveRequirement(locality, bhk, parsedMin, parsedMax, possession, reqNotes)
                                showRequirementDialog = false
                            }
                        )
                    },
                    shape = CallogShapes.interactive
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRequirementDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showScheduleMeetingDialog && profile != null) {
        var mode by remember { mutableStateOf("site_visit") }
        var daysAhead by remember { mutableStateOf(1) }
        var hour by remember { mutableStateOf(11) }
        var location by remember { mutableStateOf("") }
        var consultantId by remember { mutableStateOf(profile.lead.fkSalesOwner) }

        AlertDialog(
            onDismissRequest = { showScheduleMeetingDialog = false },
            title = { Text("Schedule Consultation", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PostCallSectionLabel("MODE")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("site_visit" to "Site Visit", "office" to "Office", "online" to "Online").forEach { (key, label) ->
                            FilterChip(
                                selected = mode == key,
                                onClick = { mode = key },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    PostCallSectionLabel("WHEN")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "Today", 1 to "Tomorrow", 2 to "In 2 Days", 7 to "Next Week").forEach { (d, label) ->
                            FilterChip(
                                selected = daysAhead == d,
                                onClick = { daysAhead = d },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    PostCallSectionLabel("TIME SLOT")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(10 to "10:00 AM", 11 to "11:00 AM", 14 to "2:00 PM", 17 to "5:00 PM").forEach { (h, label) ->
                            FilterChip(
                                selected = hour == h,
                                onClick = { hour = h },
                                label = { Text(label, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = location,
                        onValueChange = { location = it },
                        label = { Text("Location / Project / Link") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (lookups.teamMembers.isNotEmpty()) {
                        PostCallSectionLabel("CONSULTANT")
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.teamMembers.forEach { m ->
                                FilterChip(
                                    selected = consultantId == m.id,
                                    onClick = { consultantId = if (consultantId == m.id) null else m.id },
                                    label = { Text(m.name, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
                            add(Calendar.DAY_OF_YEAR, daysAhead)
                            set(Calendar.HOUR_OF_DAY, hour)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val isoSdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                            timeZone = TimeZone.getTimeZone("UTC")
                        }
                        val displaySdf = SimpleDateFormat("EEE, dd MMM • hh:mm a", Locale.getDefault())
                        val scheduledIso = isoSdf.format(cal.time)
                        val displayTime = displaySdf.format(cal.time)
                        val consultantName = lookups.teamMembers.find { it.id == consultantId }?.name

                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Schedule Consultation",
                            description = "Review meeting details before saving to CRM.",
                            changes = buildList {
                                add(CrmFieldChange("Mode", newValue = mode.replace("_", " ").replaceFirstChar { it.uppercase() }))
                                add(CrmFieldChange("Date & Time", newValue = displayTime))
                                if (location.isNotBlank()) add(CrmFieldChange("Location", newValue = location.trim()))
                                if (!consultantName.isNullOrBlank()) add(CrmFieldChange("Consultant", newValue = consultantName))
                            },
                            confirmButtonLabel = "Confirm Schedule",
                            onConfirm = {
                                onScheduleConsultation(scheduledIso, 30, mode, location.trim(), consultantId)
                                showScheduleMeetingDialog = false
                            }
                        )
                    },
                    shape = CallogShapes.interactive
                ) { Text("Schedule") }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleMeetingDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )

    UnsavedChangesLeaveDialog(
        visible = showLeaveWarning,
        onStay = { showLeaveWarning = false },
        onDiscardAndLeave = {
            showLeaveWarning = false
            onClose()
        }
    )
}

@Composable
private fun PostCallSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun PostCallMetaBadge(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = CallogShapes.pill,
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun PostCallQuickTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val effectiveAccent = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = effectiveAccent.copy(alpha = if (enabled) 0.12f else 0.06f),
        border = BorderStroke(1.dp, effectiveAccent.copy(alpha = if (enabled) 0.25f else 0.1f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = label, tint = effectiveAccent, modifier = Modifier.size(18.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatCallDuration(seconds: Int): String {
    if (seconds <= 0) return "0s"
    val mins = seconds / 60
    val rem = seconds % 60
    return if (mins > 0) "${mins}m ${rem}s" else "${rem}s"
}
