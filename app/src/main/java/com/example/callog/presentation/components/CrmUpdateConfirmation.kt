package com.example.callog.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.Lead
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography

/**
 * Single field-level diff displayed inside [CrmUpdateConfirmationDialog].
 */
data class CrmFieldChange(
    val label: String,
    val oldValue: String? = null,
    val newValue: String
)

/**
 * Pending CRM mutation waiting for explicit user confirmation.
 */
data class PendingCrmUpdate(
    val title: String,
    val description: String = "Please review the changes below before updating CRM.",
    val changes: List<CrmFieldChange>,
    val confirmButtonLabel: String = "Confirm Update",
    val onConfirm: () -> Unit
)

/**
 * Post-update confirmation feedback emitted by ViewModels after Room/Supabase persistence.
 */
data class CrmUpdateFeedback(
    val message: String,
    val isError: Boolean = false
)

/**
 * Local unsaved draft state for inline Enterprise `leads_master` chip selectors.
 */
data class LeadMasterDraft(
    val stageId: Long?,
    val statusId: Long?,
    val nextActionId: Long?,
    val requirementCaptured: Boolean,
    val optionsShared: Boolean,
    val visitStatus: Boolean
) {
    companion object {
        fun fromLead(lead: LeadMasterEntity): LeadMasterDraft = LeadMasterDraft(
            stageId = lead.fkLeadStage,
            statusId = lead.fkLeadStatus,
            nextActionId = lead.fkNextAction,
            requirementCaptured = lead.requirementCaptured == true,
            optionsShared = lead.optionsShared == true,
            visitStatus = lead.visitStatus == true
        )
    }
}

/**
 * Local unsaved draft state for legacy local CRM card (Status & Priority).
 */
data class LocalLeadDraft(
    val status: LeadStatus,
    val priority: LeadPriority
) {
    companion object {
        fun fromLead(lead: Lead?): LocalLeadDraft = LocalLeadDraft(
            status = lead?.status ?: LeadStatus.NEW,
            priority = lead?.priority ?: LeadPriority.MEDIUM
        )
    }
}

fun buildLeadMasterDraftChanges(
    profile: LeadMasterProfile,
    draft: LeadMasterDraft,
    lookups: CrmLookups
): List<CrmFieldChange> {
    val lead = profile.lead
    val changes = mutableListOf<CrmFieldChange>()

    if (draft.stageId != lead.fkLeadStage) {
        val oldName = profile.stageName?.ifBlank { null }
            ?: lookups.stages.find { it.id == lead.fkLeadStage }?.name
            ?: "Unassigned"
        val newName = lookups.stages.find { it.id == draft.stageId }?.name ?: "Unassigned"
        changes.add(CrmFieldChange("Pipeline Stage", oldName, newName))
    }

    if (draft.statusId != lead.fkLeadStatus) {
        val oldName = profile.statusName?.ifBlank { null }
            ?: lookups.statuses.find { it.id == lead.fkLeadStatus }?.name
            ?: "Unassigned"
        val newName = lookups.statuses.find { it.id == draft.statusId }?.name ?: "Unassigned"
        changes.add(CrmFieldChange("CRM Status", oldName, newName))
    }

    val oldReq = lead.requirementCaptured == true
    if (draft.requirementCaptured != oldReq) {
        changes.add(
            CrmFieldChange(
                label = "Req Captured",
                oldValue = if (oldReq) "Yes" else "No",
                newValue = if (draft.requirementCaptured) "Yes" else "No"
            )
        )
    }

    val oldOpts = lead.optionsShared == true
    if (draft.optionsShared != oldOpts) {
        changes.add(
            CrmFieldChange(
                label = "Options Shared",
                oldValue = if (oldOpts) "Yes" else "No",
                newValue = if (draft.optionsShared) "Yes" else "No"
            )
        )
    }

    val oldVisit = lead.visitStatus == true
    if (draft.visitStatus != oldVisit) {
        changes.add(
            CrmFieldChange(
                label = "Site Visit Done",
                oldValue = if (oldVisit) "Yes" else "No",
                newValue = if (draft.visitStatus) "Yes" else "No"
            )
        )
    }

    if (draft.nextActionId != lead.fkNextAction) {
        val oldName = profile.nextActionName?.ifBlank { null }
            ?: lookups.nextActions.find { it.id == lead.fkNextAction }?.name
            ?: "None"
        val newName = lookups.nextActions.find { it.id == draft.nextActionId }?.name ?: "None"
        changes.add(CrmFieldChange("Next Action", oldName, newName))
    }

    return changes
}

fun buildLocalLeadDraftChanges(
    lead: Lead?,
    draft: LocalLeadDraft
): List<CrmFieldChange> {
    val currentStatus = lead?.status ?: LeadStatus.NEW
    val currentPriority = lead?.priority ?: LeadPriority.MEDIUM
    val changes = mutableListOf<CrmFieldChange>()

    if (draft.status != currentStatus) {
        changes.add(
            CrmFieldChange(
                label = "Local Status",
                oldValue = currentStatus.name.lowercase().replaceFirstChar { it.uppercase() },
                newValue = draft.status.name.lowercase().replaceFirstChar { it.uppercase() }
            )
        )
    }

    if (draft.priority != currentPriority) {
        changes.add(
            CrmFieldChange(
                label = "Priority",
                oldValue = currentPriority.name.lowercase().replaceFirstChar { it.uppercase() },
                newValue = draft.priority.name.lowercase().replaceFirstChar { it.uppercase() }
            )
        )
    }

    return changes
}

fun buildOwnerChanges(
    profile: LeadMasterProfile,
    presalesId: String?,
    salesId: String?,
    lookups: CrmLookups
): List<CrmFieldChange> {
    val lead = profile.lead
    val changes = mutableListOf<CrmFieldChange>()

    if (presalesId != lead.fkPresalesOwner) {
        val oldName = profile.presalesOwnerName?.ifBlank { null }
            ?: lookups.teamMembers.find { it.id == lead.fkPresalesOwner }?.name
            ?: "Unassigned"
        val newName = lookups.teamMembers.find { it.id == presalesId }?.name ?: "Unassigned"
        changes.add(CrmFieldChange("Presales Owner", oldName, newName))
    }

    if (salesId != lead.fkSalesOwner) {
        val oldName = profile.salesOwnerName?.ifBlank { null }
            ?: lookups.teamMembers.find { it.id == lead.fkSalesOwner }?.name
            ?: "Unassigned"
        val newName = lookups.teamMembers.find { it.id == salesId }?.name ?: "Unassigned"
        changes.add(CrmFieldChange("Sales Owner", oldName, newName))
    }

    return changes
}

fun buildRequirementChanges(
    existing: LeadRequirementEntity?,
    locality: String,
    bhk: String,
    minLakhs: Double?,
    maxLakhs: Double?,
    possession: String?,
    notes: String?
): List<CrmFieldChange> {
    val changes = mutableListOf<CrmFieldChange>()
    val cleanBhk = bhk.trim()
    val cleanLocality = locality.trim()
    val cleanPossession = possession?.trim().orEmpty()
    val cleanNotes = notes?.trim().orEmpty()

    val oldBhk = existing?.bhkText?.trim().orEmpty()
    if (cleanBhk != oldBhk) {
        changes.add(
            CrmFieldChange(
                label = "BHK",
                oldValue = oldBhk.ifBlank { "None" },
                newValue = cleanBhk.ifBlank { "None" }
            )
        )
    }

    val oldLocality = existing?.localityText?.trim().orEmpty()
    if (cleanLocality != oldLocality) {
        changes.add(
            CrmFieldChange(
                label = "Locality",
                oldValue = oldLocality.ifBlank { "None" },
                newValue = cleanLocality.ifBlank { "None" }
            )
        )
    }

    if (minLakhs != existing?.budgetMinLakhs || maxLakhs != existing?.budgetMaxLakhs) {
        val oldBudget = formatBudgetRange(existing?.budgetMinLakhs, existing?.budgetMaxLakhs)
        val newBudget = formatBudgetRange(minLakhs, maxLakhs)
        changes.add(CrmFieldChange("Budget", oldBudget, newBudget))
    }

    val oldPossession = existing?.possession?.trim().orEmpty()
    if (cleanPossession != oldPossession) {
        changes.add(
            CrmFieldChange(
                label = "Possession",
                oldValue = oldPossession.ifBlank { "None" },
                newValue = cleanPossession.ifBlank { "None" }
            )
        )
    }

    val oldNotes = existing?.notes?.trim().orEmpty()
    if (cleanNotes != oldNotes) {
        changes.add(
            CrmFieldChange(
                label = "Notes",
                oldValue = oldNotes.ifBlank { "None" },
                newValue = cleanNotes.ifBlank { "None" }
            )
        )
    }

    return changes
}

private fun formatBudgetRange(minLakhs: Double?, maxLakhs: Double?): String {
    if (minLakhs == null && maxLakhs == null) return "Not set"
    val minStr = minLakhs?.let { formatBudgetValue(it) } ?: "—"
    val maxStr = maxLakhs?.let { formatBudgetValue(it) } ?: "—"
    return "$minStr – $maxStr"
}

private fun formatBudgetValue(value: Double): String {
    return if (value >= 100.0) {
        val cr = value / 100.0
        val clean = if (cr % 1.0 == 0.0) cr.toInt().toString() else String.format("%.2f", cr).trimEnd('0').trimEnd('.')
        "₹${clean} Cr"
    } else {
        val clean = if (value % 1.0 == 0.0) value.toInt().toString() else String.format("%.1f", value).trimEnd('0').trimEnd('.')
        "₹${clean}L"
    }
}

/**
 * Reusable Material 3 Alert Box shown before committing any CRM Lead Management edit.
 */
@Composable
fun CrmUpdateConfirmationDialog(
    pending: PendingCrmUpdate?,
    onDismiss: () -> Unit
) {
    if (pending == null) return

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.EditNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = pending.title,
                style = CallogTypography.sectionTitle,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = pending.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (pending.changes.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pending.changes.forEachIndexed { index, change ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = change.label.uppercase(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!change.oldValue.isNullOrBlank()) {
                                        Text(
                                            text = "${change.oldValue}  →  ${change.newValue}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    } else {
                                        Text(
                                            text = change.newValue,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                if (index < pending.changes.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val action = pending.onConfirm
                    onDismiss()
                    action()
                },
                shape = CallogShapes.interactive
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(pending.confirmButtonLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = CallogShapes.interactive
            ) {
                Text("Cancel")
            }
        },
        shape = CallogShapes.dialog
    )
}

/**
 * Inline action bar shown on CRM cards when the user has unsaved draft chip edits.
 */
@Composable
fun UnsavedChangesActionBar(
    changeCount: Int,
    onDiscard: () -> Unit,
    onUpdateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (changeCount <= 0) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (changeCount == 1) "1 unsaved change" else "$changeCount unsaved changes",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap Update Lead to review & save",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onDiscard,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text("Discard", maxLines = 1, softWrap = false)
            }
            Button(
                onClick = onUpdateClick,
                shape = CallogShapes.interactive,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("Update Lead", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Warning dialog shown if the user attempts to leave a Lead screen with unsaved draft edits.
 */
@Composable
fun UnsavedChangesLeaveDialog(
    visible: Boolean,
    onStay: () -> Unit,
    onDiscardAndLeave: () -> Unit
) {
    if (!visible) return

    AlertDialog(
        onDismissRequest = onStay,
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = "Unsaved Lead Changes",
                style = CallogTypography.sectionTitle,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = "You have unsaved changes on this lead profile. Do you want to discard them and leave?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onDiscardAndLeave,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                shape = CallogShapes.interactive
            ) {
                Text("Discard & Leave", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onStay,
                shape = CallogShapes.interactive
            ) {
                Text("Stay")
            }
        },
        shape = CallogShapes.dialog
    )
}
