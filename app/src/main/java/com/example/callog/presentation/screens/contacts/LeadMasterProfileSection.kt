package com.example.callog.presentation.screens.contacts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.CrmUpdateConfirmationDialog
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.components.LeadMasterDraft
import com.example.callog.presentation.components.PendingCrmUpdate
import com.example.callog.presentation.components.UnsavedChangesActionBar
import com.example.callog.presentation.components.buildLeadMasterDraftChanges
import com.example.callog.presentation.components.buildOwnerChanges
import com.example.callog.presentation.components.buildRequirementChanges
import com.example.callog.presentation.theme.CallogSemanticColors
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LeadMasterProfileSection(
    profile: LeadMasterProfile?,
    lookups: CrmLookups,
    contactName: String = "",
    contactPhone: String = "",
    onConvertToLead: () -> Unit,
    onApplyLeadDraft: (LeadMasterDraft) -> Unit,
    onOwnersUpdated: (presalesId: String?, salesId: String?) -> Unit,
    onSaveRequirement: (locality: String, bhk: String, minLakhs: Double?, maxLakhs: Double?, possession: String?, notes: String?) -> Unit,
    onAddNote: (String) -> Unit,
    onToggleTask: (taskId: Long, completed: Boolean) -> Unit,
    onOpenCreateTask: () -> Unit,
    onOpenScheduleMeeting: () -> Unit,
    onUnsavedChangesChanged: (Boolean) -> Unit = {}
) {
    var showAddNoteDialog by remember { mutableStateOf(false) }
    var showRequirementDialog by remember { mutableStateOf(false) }
    var showOwnersDialog by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }

    if (profile == null) {
        LaunchedEffect(Unit) { onUnsavedChangesChanged(false) }
        GlassyCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PersonAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enterprise CRM Lead",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Link to Leads Master to track stage, visits & tasks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                FilledTonalButton(
                    onClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Convert to CRM Lead",
                            description = "Confirm converting this contact into an Enterprise CRM Lead.",
                            changes = buildList {
                                if (contactName.isNotBlank()) add(CrmFieldChange("Contact Name", newValue = contactName))
                                if (contactPhone.isNotBlank()) add(CrmFieldChange("Phone", newValue = contactPhone))
                                add(CrmFieldChange("CRM Record", oldValue = "Contact only", newValue = "Enterprise CRM Lead"))
                            },
                            confirmButtonLabel = "Confirm Convert",
                            onConfirm = onConvertToLead
                        )
                    },
                    shape = CallogShapes.interactive,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Convert", maxLines = 1, softWrap = false)
                }
            }
        }
        CrmUpdateConfirmationDialog(
            pending = pendingConfirmation,
            onDismiss = { pendingConfirmation = null }
        )
        return
    }

    val lead = profile.lead
    var draft by remember(
        lead.id,
        lead.fkLeadStage,
        lead.fkLeadStatus,
        lead.fkNextAction,
        lead.requirementCaptured,
        lead.optionsShared,
        lead.visitStatus
    ) {
        mutableStateOf(LeadMasterDraft.fromLead(lead))
    }

    val draftChanges = remember(profile, draft, lookups) {
        buildLeadMasterDraftChanges(profile, draft, lookups)
    }

    LaunchedEffect(draftChanges.isNotEmpty()) {
        onUnsavedChangesChanged(draftChanges.isNotEmpty())
    }
    DisposableEffect(Unit) {
        onDispose { onUnsavedChangesChanged(false) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Pipeline, Status, Ownership & Touchpoints Card
        GlassyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Row (strict weight + ellipsis so owner chip NEVER collides with source text)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "LEAD #${lead.id}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val sourceSummary = listOfNotNull(
                            profile.sourceName?.ifBlank { null },
                            lead.adId?.ifBlank { null }?.let { "Ad ${it.take(12)}" }
                        ).joinToString(" • ").ifBlank { "Direct CRM Lead" }
                        Text(
                            text = sourceSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    AssistChip(
                        onClick = { showOwnersDialog = true },
                        modifier = Modifier.widthIn(max = 160.dp),
                        label = {
                            Text(
                                text = profile.salesOwnerName ?: profile.presalesOwnerName ?: "Assign Owner",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Badge,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }

                // Dynamic Pipeline Stage Selector (updates local draft until confirmed)
                if (lookups.stages.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionOverline("PIPELINE STAGE")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.stages.forEach { stage ->
                                val selected = draft.stageId == stage.id
                                FilterChip(
                                    selected = selected,
                                    onClick = { draft = draft.copy(stageId = stage.id) },
                                    label = {
                                        Text(
                                            text = stage.name,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                            }
                        }
                    }
                }

                // Dynamic CRM Status Selector (updates local draft until confirmed)
                if (lookups.statuses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionOverline("CRM STATUS")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.statuses.forEach { status ->
                                val selected = draft.statusId == status.id
                                FilterChip(
                                    selected = selected,
                                    onClick = { draft = draft.copy(statusId = status.id) },
                                    label = {
                                        Text(
                                            text = status.name,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                // Qualification Milestones (updates local draft until confirmed)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionOverline("QUALIFICATION MILESTONES")
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = draft.requirementCaptured,
                            onClick = {
                                draft = draft.copy(requirementCaptured = !draft.requirementCaptured)
                            },
                            label = { Text("Req Captured", maxLines = 1, softWrap = false) },
                            leadingIcon = if (draft.requirementCaptured) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            } else null
                        )
                        FilterChip(
                            selected = draft.optionsShared,
                            onClick = {
                                draft = draft.copy(optionsShared = !draft.optionsShared)
                            },
                            label = { Text("Options Shared", maxLines = 1, softWrap = false) },
                            leadingIcon = if (draft.optionsShared) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            } else null
                        )
                        FilterChip(
                            selected = draft.visitStatus,
                            onClick = {
                                draft = draft.copy(visitStatus = !draft.visitStatus)
                            },
                            label = { Text("Site Visit Done", maxLines = 1, softWrap = false) },
                            leadingIcon = if (draft.visitStatus) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                            } else null
                        )
                    }
                }

                // Next Action Selector (updates local draft until confirmed)
                if (lookups.nextActions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionOverline("NEXT ACTION")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            lookups.nextActions.forEach { action ->
                                val selected = draft.nextActionId == action.id
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        draft = draft.copy(nextActionId = if (selected) null else action.id)
                                    },
                                    label = {
                                        Text(
                                            text = action.name,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Explicit Save/Update bar when draft differs from persisted lead
                UnsavedChangesActionBar(
                    changeCount = draftChanges.size,
                    onDiscard = { draft = LeadMasterDraft.fromLead(lead) },
                    onUpdateClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Lead Update",
                            description = "Review the changes below before updating Lead #${lead.id} in CRM.",
                            changes = draftChanges,
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = { onApplyLeadDraft(draft) }
                        )
                    }
                )

                // Touchpoints Summary (2 equal-width subtle stat tiles — NEVER overlap)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TouchpointStatTile(
                        icon = Icons.Default.Phone,
                        label = "Last Call",
                        value = formatShortTimestamp(lead.lastCallContactedAt) ?: "Not called",
                        accent = CallogSemanticColors.Incoming,
                        modifier = Modifier.weight(1f)
                    )
                    TouchpointStatTile(
                        icon = Icons.Default.Forum,
                        label = "Last WhatsApp",
                        value = formatShortTimestamp(lead.lastWaContactedAt) ?: "No message",
                        accent = Color(0xFF25D366),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 2. Buyer Requirements Card (`lead_requirements`)
        GlassyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CardSectionHeader(
                    icon = Icons.Default.HomeWork,
                    title = "Buyer Requirements",
                    actionLabel = if (profile.requirement == null) "Add" else "Edit",
                    onActionClick = { showRequirementDialog = true }
                )

                val req = profile.requirement
                if (req == null) {
                    EmptyCardHint("No buyer requirements captured yet.")
                } else {
                    val budgetText = if (req.budgetMinLakhs != null || req.budgetMaxLakhs != null) {
                        val minStr = req.budgetMinLakhs?.let { formatLakhs(it) } ?: "—"
                        val maxStr = req.budgetMaxLakhs?.let { formatLakhs(it) } ?: "—"
                        "$minStr – $maxStr"
                    } else null

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (req.bhkText.isNotBlank()) {
                            RequirementTag(label = "BHK", value = req.bhkText)
                        }
                        if (budgetText != null) {
                            RequirementTag(
                                label = "Budget",
                                value = budgetText,
                                highlightColor = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (!req.possession.isNullOrBlank()) {
                            RequirementTag(label = "Possession", value = req.possession)
                        }
                    }

                    if (req.localityText.isNotBlank()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            SectionOverline("PREFERRED LOCALITY")
                            Text(
                                text = req.localityText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (!req.notes.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = req.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Consultations / Meetings Card (`lead_consultations`)
        GlassyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CardSectionHeader(
                    icon = Icons.Default.Event,
                    title = "Meetings",
                    count = profile.consultations.size,
                    actionLabel = "Schedule",
                    onActionClick = onOpenScheduleMeeting
                )

                if (profile.consultations.isEmpty()) {
                    EmptyCardHint("No consultations scheduled for this lead.")
                } else {
                    profile.consultations.take(5).forEachIndexed { idx, c ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${c.mode.replaceFirstChar { it.uppercase() }} • ${formatShortTimestamp(c.scheduledAt) ?: c.scheduledAt.take(16)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    MiniStatusChip(
                                        text = c.status.uppercase(),
                                        color = when (c.status.lowercase()) {
                                            "completed" -> CallogSemanticColors.SyncSuccess
                                            "cancelled", "no_show" -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                if (c.location.isNotBlank()) {
                                    Text(
                                        text = c.location,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (c.outcome.isNotBlank()) {
                                    Text(
                                        text = "Outcome: ${c.outcome}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CallogSemanticColors.SyncSuccess,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (idx < minOf(profile.consultations.size, 5) - 1) {
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                    }
                }
            }
        }

        // 4. Lead Tasks Card (`lead_tasks`)
        GlassyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CardSectionHeader(
                    icon = Icons.Default.TaskAlt,
                    title = "Lead Tasks",
                    count = profile.tasks.size,
                    actionLabel = "Add Task",
                    onActionClick = onOpenCreateTask
                )

                if (profile.tasks.isEmpty()) {
                    EmptyCardHint("No follow-up tasks assigned to you for this lead.")
                } else {
                    profile.tasks.take(5).forEach { t ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = t.isCompleted,
                                    onCheckedChange = { checked ->
                                        val taskTypeLabel = t.displayTaskType()
                                        val secondaryTitle = t.secondaryTitle()
                                        pendingConfirmation = PendingCrmUpdate(
                                            title = "Update Task Status",
                                            description = "Confirm updating this CRM lead task.",
                                            changes = buildList {
                                                add(CrmFieldChange("Task Type", newValue = taskTypeLabel))
                                                if (!secondaryTitle.isNullOrBlank()) {
                                                    add(CrmFieldChange("Details", newValue = secondaryTitle))
                                                }
                                                add(
                                                    CrmFieldChange(
                                                        label = "Status",
                                                        oldValue = if (t.isCompleted) "Completed" else "Pending",
                                                        newValue = if (checked) "Completed" else "Pending"
                                                    )
                                                )
                                            },
                                            confirmButtonLabel = "Confirm Update",
                                            onConfirm = { onToggleTask(t.id, checked) }
                                        )
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = t.displayTaskType(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (t.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                        textDecoration = if (t.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val secondaryTitle = t.secondaryTitle()
                                    if (!secondaryTitle.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(1.dp))
                                        Text(
                                            text = secondaryTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textDecoration = if (t.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Due: ${formatShortTimestamp(t.dueAt) ?: t.dueAt.take(16)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                MiniStatusChip(
                                    text = t.status.uppercase(),
                                    color = if (t.isCompleted) CallogSemanticColors.SyncSuccess else CallogSemanticColors.LeadWarm
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. CRM Timeline Notes Card (`lead_notes`)
        GlassyCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CardSectionHeader(
                    icon = Icons.Default.Description,
                    title = "CRM Notes",
                    count = profile.notes.size,
                    actionLabel = "Add Note",
                    onActionClick = { showAddNoteDialog = true }
                )

                if (profile.notes.isEmpty()) {
                    EmptyCardHint("No CRM notes logged yet. Tap Add Note to record an update.")
                } else {
                    profile.notes.take(5).forEach { note ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.75f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = note.noteText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = note.authorName.ifBlank { "Sales Rep" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = formatShortTimestamp(note.createdAt) ?: "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Dialogs ──

    if (showAddNoteDialog) {
        var noteText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddNoteDialog = false },
            title = { Text("Add CRM Note", style = CallogTypography.sectionTitle) },
            text = {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Note") },
                    placeholder = { Text("Enter call or visit update...") },
                    minLines = 3,
                    shape = CallogShapes.card,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = noteText.isNotBlank(),
                    onClick = {
                        val trimmed = noteText.trim()
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Add CRM Note",
                            description = "Review this note before adding it to Lead #${lead.id}.",
                            changes = listOf(CrmFieldChange("CRM Note", newValue = trimmed)),
                            confirmButtonLabel = "Confirm Save",
                            onConfirm = {
                                onAddNote(trimmed)
                                showAddNoteDialog = false
                            }
                        )
                    },
                    shape = CallogShapes.interactive
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddNoteDialog = false }) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showRequirementDialog) {
        val existing = profile.requirement
        var bhk by remember { mutableStateOf(existing?.bhkText ?: "") }
        var locality by remember { mutableStateOf(existing?.localityText ?: "") }
        var minBudget by remember { mutableStateOf(existing?.budgetMinLakhs?.toString() ?: "") }
        var maxBudget by remember { mutableStateOf(existing?.budgetMaxLakhs?.toString() ?: "") }
        var possession by remember { mutableStateOf(existing?.possession ?: "") }
        var notes by remember { mutableStateOf(existing?.notes ?: "") }

        val parsedMin = minBudget.trim().toDoubleOrNull()
        val parsedMax = maxBudget.trim().toDoubleOrNull()
        val budgetError = when {
            minBudget.isNotBlank() && (parsedMin == null || parsedMin < 0.0) -> "Min budget must be a non-negative number."
            maxBudget.isNotBlank() && (parsedMax == null || parsedMax < 0.0) -> "Max budget must be a non-negative number."
            parsedMin != null && parsedMax != null && parsedMin > parsedMax -> "Min budget cannot exceed max budget."
            else -> null
        }

        AlertDialog(
            onDismissRequest = { showRequirementDialog = false },
            title = { Text("Buyer Requirements", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = bhk, onValueChange = { bhk = it }, label = { Text("BHK (e.g. 2 BHK, 3 BHK)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = locality, onValueChange = { locality = it }, label = { Text("Locality (comma-separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minBudget,
                            onValueChange = { minBudget = it },
                            label = { Text("Min (Lakhs)") },
                            isError = budgetError != null,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = maxBudget,
                            onValueChange = { maxBudget = it },
                            label = { Text("Max (Lakhs)") },
                            isError = budgetError != null,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (budgetError != null) {
                        Text(
                            text = budgetError,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    OutlinedTextField(value = possession, onValueChange = { possession = it }, label = { Text("Possession") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                val reqChanges = buildRequirementChanges(
                    existing = existing,
                    locality = locality,
                    bhk = bhk,
                    minLakhs = parsedMin,
                    maxLakhs = parsedMax,
                    possession = possession,
                    notes = notes
                )
                Button(
                    enabled = budgetError == null && reqChanges.isNotEmpty(),
                    onClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Buyer Requirements",
                            description = "Review the buyer requirement updates before saving to CRM.",
                            changes = reqChanges,
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = {
                                onSaveRequirement(
                                    locality,
                                    bhk,
                                    parsedMin,
                                    parsedMax,
                                    possession,
                                    notes
                                )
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

    if (showOwnersDialog) {
        var presalesId by remember { mutableStateOf(lead.fkPresalesOwner) }
        var salesId by remember { mutableStateOf(lead.fkSalesOwner) }
        AlertDialog(
            onDismissRequest = { showOwnersDialog = false },
            title = { Text("Assign Lead Owners", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (lookups.teamMembers.isEmpty()) {
                        Text(
                            text = "No active team members synced yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        SectionOverline("PRESALES OWNER")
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
                        SectionOverline("SALES OWNER")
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
                val ownerChanges = buildOwnerChanges(profile, presalesId, salesId, lookups)
                Button(
                    enabled = ownerChanges.isNotEmpty(),
                    onClick = {
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Lead Owners",
                            description = "Review the ownership assignment changes before updating CRM.",
                            changes = ownerChanges,
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = {
                                onOwnersUpdated(presalesId, salesId)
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

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )
}

@Composable
private fun SectionOverline(text: String) {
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
private fun CardSectionHeader(
    icon: ImageVector,
    title: String,
    count: Int? = null,
    actionLabel: String,
    onActionClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (count != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = CallogShapes.pill
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        TextButton(
            onClick = onActionClick,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun TouchpointStatTile(
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RequirementTag(
    label: String,
    value: String,
    highlightColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = highlightColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MiniStatusChip(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = CallogShapes.pill
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun EmptyCardHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun formatLakhs(value: Double): String {
    return if (value >= 100.0) {
        val cr = value / 100.0
        val clean = if (cr % 1.0 == 0.0) cr.toInt().toString() else String.format("%.2f", cr).trimEnd('0').trimEnd('.')
        "₹${clean} Cr"
    } else {
        val clean = if (value % 1.0 == 0.0) value.toInt().toString() else String.format("%.1f", value).trimEnd('0').trimEnd('.')
        "₹${clean}L"
    }
}

private fun formatShortTimestamp(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    val cleaned = iso.replace("T", " ").take(16)
    return if (cleaned.length >= 16) {
        // YYYY-MM-DD HH:MM -> DD/MM HH:MM
        val mm = cleaned.substring(5, 7)
        val dd = cleaned.substring(8, 10)
        val hhmm = cleaned.substring(11, 16)
        "$dd/$mm, $hhmm"
    } else {
        cleaned
    }
}
