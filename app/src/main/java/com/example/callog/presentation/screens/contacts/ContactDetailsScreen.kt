package com.example.callog.presentation.screens.contacts

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.components.ExpressiveEmptyState
import com.example.callog.presentation.components.ExpressiveLoadingView
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.components.LeadStatusPill
import com.example.callog.presentation.components.PriorityPill
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.CallViewModel
import com.example.callog.presentation.viewmodel.ContactDetailUiState
import com.example.callog.presentation.viewmodel.ContactDetailsViewModel
import java.text.SimpleDateFormat
import java.util.*

/**
 * Professional Contact & Enterprise CRM Lead 360° Profile Screen.
 * Zero text overlaps, clean single-source-of-truth CRM layout, and safe bottom nav clearance.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContactDetailsScreen(
    contactId: String,
    viewModel: CallViewModel,
    onBackClick: () -> Unit,
    onScheduleMeetingClick: (String) -> Unit = {},
    onCreateTaskClick: (String) -> Unit = {},
    detailsViewModel: ContactDetailsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by detailsViewModel.uiState.collectAsState()
    val crmLookups by detailsViewModel.crmLookups.collectAsState()

    var showEditNotesDialog by remember { mutableStateOf(false) }
    var notesInput by remember { mutableStateOf("") }

    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackInput by remember { mutableStateOf("") }
    var feedbackRatingInput by remember { mutableStateOf(5) }

    var showFollowUpDialog by remember { mutableStateOf(false) }

    LaunchedEffect(contactId) {
        detailsViewModel.loadContact(contactId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val state = uiState as? ContactDetailUiState.Success
                    Column {
                        Text(
                            text = state?.contact?.name ?: "Contact Profile",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = state?.leadMasterProfile?.let { lp ->
                            listOfNotNull(
                                lp.stageName?.ifBlank { null },
                                lp.statusName?.ifBlank { null },
                                lp.sourceName?.ifBlank { null }
                            ).joinToString(" • ")
                        }
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        when (val state = uiState) {
            is ContactDetailUiState.Loading -> {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(bottom = 100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ExpressiveLoadingView(message = "Loading contact profile...")
                }
            }

            is ContactDetailUiState.Error -> {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 100.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ExpressiveEmptyState(
                        title = "Unable to load contact",
                        description = state.message,
                        icon = Icons.Outlined.Person,
                        actionLabel = "Retry",
                        onActionClick = { detailsViewModel.loadContact(contactId) }
                    )
                }
            }

            is ContactDetailUiState.Success -> {
                val contact = state.contact
                val person = state.person
                val lead = state.lead
                val masterProfile = state.leadMasterProfile
                val contactCallLogs = state.interactionHistory
                val primaryPhone = contact.phoneNumbers.firstOrNull().orEmpty()

                val initials = remember(contact.name) {
                    val parts = contact.name.trim().split("\\s+".toRegex()).filter { it.isNotBlank() }
                    when {
                        parts.size >= 2 -> "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
                        parts.size == 1 -> parts[0].take(2).uppercase()
                        else -> "?"
                    }
                }

                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 36.dp)
                ) {
                    // 1. Executive Profile Hero Card
                    item {
                        GlassyCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                ContactAvatar(
                                    name = contact.name,
                                    initials = initials,
                                    photoUri = contact.photoUri,
                                    modifier = Modifier.size(76.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (primaryPhone.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = primaryPhone,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (!person?.companyName.isNullOrBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = person?.companyName ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Clean Status / Stage Badges (FlowRow prevents any horizontal crowding)
                                val badges = buildList {
                                    masterProfile?.stageName?.takeIf { it.isNotBlank() }?.let {
                                        add(it to MaterialTheme.colorScheme.primary)
                                    }
                                    masterProfile?.statusName?.takeIf { it.isNotBlank() }?.let {
                                        add(it to CallogSemanticColors.SyncSuccess)
                                    }
                                    masterProfile?.sourceName?.takeIf { it.isNotBlank() }?.let {
                                        add(it to CallogSemanticColors.LeadWarm)
                                    }
                                }
                                if (badges.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        badges.forEach { (text, color) ->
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
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(18.dp))

                                // 4 Equal-Width Action Tiles (zero clipping or crowding)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ProfileQuickActionTile(
                                        icon = Icons.Default.Phone,
                                        label = "Call",
                                        accentColor = CallogSemanticColors.Incoming,
                                        enabled = primaryPhone.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (primaryPhone.isNotBlank()) {
                                                viewModel.initiateCall(context, primaryPhone)
                                            }
                                        }
                                    )
                                    ProfileQuickActionTile(
                                        icon = Icons.Default.Forum,
                                        label = "WhatsApp",
                                        accentColor = Color(0xFF25D366),
                                        enabled = primaryPhone.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (primaryPhone.isNotBlank()) {
                                                detailsViewModel.recordWhatsAppContact(primaryPhone)
                                                val digits = primaryPhone.filter { it.isDigit() }
                                                val waDigits = if (digits.length == 10) "91$digits" else digits
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$waDigits"))
                                                runCatching { context.startActivity(intent) }
                                            }
                                        }
                                    )
                                    ProfileQuickActionTile(
                                        icon = Icons.AutoMirrored.Filled.Message,
                                        label = "SMS",
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        enabled = primaryPhone.isNotBlank(),
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (primaryPhone.isNotBlank()) {
                                                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$primaryPhone"))
                                                runCatching { context.startActivity(intent) }
                                            }
                                        }
                                    )
                                    ProfileQuickActionTile(
                                        icon = Icons.Default.CalendarToday,
                                        label = "Meeting",
                                        accentColor = CallogSemanticColors.LeadVip,
                                        enabled = true,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            val target = masterProfile?.lead?.id?.let { "LM_$it" } ?: contactId
                                            onScheduleMeetingClick(target)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 2. Enterprise `leads_master` 360° CRM Section
                    item {
                        LeadMasterProfileSection(
                            profile = masterProfile,
                            lookups = crmLookups,
                            onConvertToLead = { detailsViewModel.convertContactToCrmLead() },
                            onStageSelected = { detailsViewModel.updateMasterStage(it) },
                            onStatusSelected = { detailsViewModel.updateMasterStatus(it) },
                            onOwnersUpdated = { pre, sales -> detailsViewModel.updateMasterOwners(pre, sales) },
                            onNextActionSelected = { detailsViewModel.updateMasterNextAction(it, null) },
                            onMilestonesUpdated = { req, opts, visitAt, visitStatus ->
                                detailsViewModel.updateMasterMilestones(req, opts, visitAt, visitStatus)
                            },
                            onSaveRequirement = { loc, bhk, minL, maxL, pos, reqNotes ->
                                detailsViewModel.saveMasterRequirement(loc, bhk, minL, maxL, pos, reqNotes)
                            },
                            onAddNote = { detailsViewModel.addMasterNote(it) },
                            onToggleTask = { id, done -> detailsViewModel.toggleMasterTask(id, done) },
                            onOpenCreateTask = {
                                val target = masterProfile?.lead?.id?.let { "LM_$it" } ?: contactId
                                onCreateTaskClick(target)
                            },
                            onOpenScheduleMeeting = {
                                val target = masterProfile?.lead?.id?.let { "LM_$it" } ?: contactId
                                onScheduleMeetingClick(target)
                            }
                        )
                    }

                    // 3. Legacy Local CRM Card — ONLY shown when contact is NOT yet in leads_master
                    //    (avoids duplicate status/notes cards and replaces the cramped 6-way segmented control with clean scrollable chips)
                    if (masterProfile == null && person != null) {
                        item {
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
                                        Text(
                                            text = "Quick Local Status",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        LeadStatusPill(status = lead?.status ?: LeadStatus.NEW)
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LeadStatus.entries.forEach { status ->
                                            val selected = (lead?.status ?: LeadStatus.NEW) == status
                                            FilterChip(
                                                selected = selected,
                                                onClick = { detailsViewModel.updateLeadStatus(status) },
                                                label = {
                                                    Text(
                                                        text = status.name.lowercase().replaceFirstChar { it.uppercase() },
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            )
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Priority",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        PriorityPill(priority = lead?.priority?.name ?: "Medium")
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        LeadPriority.entries.forEach { priority ->
                                            val selected = (lead?.priority ?: LeadPriority.MEDIUM) == priority
                                            FilterChip(
                                                selected = selected,
                                                onClick = { detailsViewModel.updateLeadPriority(priority) },
                                                label = {
                                                    Text(
                                                        text = priority.name.lowercase().replaceFirstChar { it.uppercase() },
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                            )
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "NEXT FOLLOW-UP",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            val followUpText = lead?.nextFollowUpAt?.let {
                                                SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(Date(it))
                                            } ?: "Not scheduled"
                                            Text(
                                                text = followUpText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (lead?.nextFollowUpAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        FilledTonalButton(
                                            onClick = { showFollowUpDialog = true },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            shape = CallogShapes.interactive
                                        ) {
                                            Icon(Icons.Default.EditCalendar, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Set Date", maxLines = 1, softWrap = false)
                                        }
                                    }

                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "LOCAL NOTES",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = lead?.notes?.ifBlank { null } ?: "No notes added yet.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (lead?.notes.isNullOrBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                notesInput = lead?.notes ?: ""
                                                showEditNotesDialog = true
                                            }
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Notes", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Contact Information Card
                    if (contact.phoneNumbers.isNotEmpty() || contact.emails.isNotEmpty()) {
                        item {
                            GlassyCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "Contact Information",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    contact.phoneNumbers.forEach { phone ->
                                        InfoRow(
                                            icon = Icons.Default.Phone,
                                            label = "Phone Number",
                                            value = phone,
                                            tint = CallogSemanticColors.Incoming
                                        )
                                    }
                                    contact.emails.forEach { email ->
                                        InfoRow(
                                            icon = Icons.Default.Email,
                                            label = "Email Address",
                                            value = email,
                                            tint = CallogSemanticColors.LeadWarm
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Client Feedback Card (only when a person record exists)
                    if (person != null) {
                        item {
                            GlassyCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Client Feedback",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        TextButton(
                                            onClick = {
                                                feedbackInput = lead?.feedback ?: ""
                                                feedbackRatingInput = lead?.feedbackRating ?: 5
                                                showFeedbackDialog = true
                                            }
                                        ) {
                                            Text(if (lead?.feedback.isNullOrBlank() && lead?.feedbackRating == null) "Rate" else "Edit")
                                        }
                                    }
                                    if (lead?.feedback.isNullOrBlank() && lead?.feedbackRating == null) {
                                        Text(
                                            text = "No client feedback recorded yet.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        if (lead?.feedbackRating != null) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                repeat(5) { index ->
                                                    val isFilled = index < (lead.feedbackRating ?: 0)
                                                    Icon(
                                                        imageVector = if (isFilled) Icons.Default.Star else Icons.Default.StarBorder,
                                                        contentDescription = null,
                                                        tint = if (isFilled) CallogSemanticColors.LeadWarm else MaterialTheme.colorScheme.outlineVariant,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "${lead.feedbackRating}/5",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = CallogSemanticColors.LeadWarm,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                        if (!lead?.feedback.isNullOrBlank()) {
                                            Text(
                                                text = "\"${lead?.feedback}\"",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 6. Cross-Device Aliases
                    if (state.aliases.isNotEmpty()) {
                        item {
                            GlassyCard {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Saved Names Across Devices (${state.aliases.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    state.aliases.forEach { alias ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = alias.aliasName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = alias.deviceId.take(10),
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

                    // 7. Call History Section
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Call History (${contactCallLogs.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (contactCallLogs.isEmpty()) {
                        item {
                            GlassyCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Phone,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "No calls logged with this contact yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(contactCallLogs, key = { it.id }) { callLog ->
                            val callColor = when (callLog.callType.uppercase()) {
                                "INCOMING" -> CallogSemanticColors.Incoming
                                "OUTGOING" -> MaterialTheme.colorScheme.primary
                                "MISSED", "REJECTED" -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            GlassyCard {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = callColor.copy(alpha = 0.14f),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Phone,
                                                contentDescription = null,
                                                tint = callColor,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = callLog.callType.lowercase().replaceFirstChar { it.uppercase() },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatDuration(callLog.duration.toLong()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(callLog.timestamp)),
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

    // --- Dialogs ---

    if (showEditNotesDialog) {
        AlertDialog(
            onDismissRequest = { showEditNotesDialog = false },
            title = { Text("Edit Local Notes", style = CallogTypography.sectionTitle) },
            text = {
                OutlinedTextField(
                    value = notesInput,
                    onValueChange = { notesInput = it },
                    label = { Text("Deal / Client Notes") },
                    shape = CallogShapes.card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        detailsViewModel.updateLeadNotes(notesInput)
                        showEditNotesDialog = false
                    },
                    shape = CallogShapes.interactive
                ) { Text("Save Notes") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEditNotesDialog = false },
                    shape = CallogShapes.interactive
                ) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showFeedbackDialog) {
        AlertDialog(
            onDismissRequest = { showFeedbackDialog = false },
            title = { Text("Client Feedback & Rating", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Rating (1-5 stars):", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        (1..5).forEach { star ->
                            IconButton(
                                onClick = { feedbackRatingInput = star },
                                modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp)
                            ) {
                                Icon(
                                    imageVector = if (star <= feedbackRatingInput) Icons.Default.Star else Icons.Default.StarBorder,
                                    contentDescription = "$star stars",
                                    tint = if (star <= feedbackRatingInput) CallogSemanticColors.LeadWarm else MaterialTheme.colorScheme.outlineVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = feedbackInput,
                        onValueChange = { feedbackInput = it },
                        label = { Text("Feedback Details") },
                        shape = CallogShapes.card,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        detailsViewModel.updateLeadFeedback(feedbackInput, feedbackRatingInput)
                        showFeedbackDialog = false
                    },
                    shape = CallogShapes.interactive
                ) { Text("Submit", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showFeedbackDialog = false },
                    shape = CallogShapes.interactive
                ) { Text("Cancel") }
            },
            shape = CallogShapes.dialog
        )
    }

    if (showFollowUpDialog) {
        AlertDialog(
            onDismissRequest = { showFollowUpDialog = false },
            title = { Text("Schedule Follow-Up", style = CallogTypography.sectionTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick follow-up presets:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(
                        onClick = {
                            detailsViewModel.updateLeadFollowUp(System.currentTimeMillis() + 24 * 60 * 60 * 1000L)
                            showFollowUpDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CallogShapes.interactive
                    ) { Text("Tomorrow (+24 hours)") }
                    FilledTonalButton(
                        onClick = {
                            detailsViewModel.updateLeadFollowUp(System.currentTimeMillis() + 3 * 24 * 60 * 60 * 1000L)
                            showFollowUpDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CallogShapes.interactive
                    ) { Text("In 3 Days") }
                    FilledTonalButton(
                        onClick = {
                            detailsViewModel.updateLeadFollowUp(System.currentTimeMillis() + 7 * 24 * 60 * 60 * 1000L)
                            showFollowUpDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CallogShapes.interactive
                    ) { Text("Next Week (+7 days)") }
                    OutlinedButton(
                        onClick = {
                            detailsViewModel.updateLeadFollowUp(null)
                            showFollowUpDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = CallogShapes.interactive,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("Clear Follow-Up") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showFollowUpDialog = false }) { Text("Close") }
            },
            shape = CallogShapes.dialog
        )
    }
}

@Composable
private fun ProfileQuickActionTile(
    icon: ImageVector,
    label: String,
    accentColor: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = CallogMotion.snappySpring(),
        label = "quickActionScale"
    )
    val effectiveAccent = if (enabled) accentColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier.scale(scale),
        shape = RoundedCornerShape(14.dp),
        color = effectiveAccent.copy(alpha = if (enabled) 0.12f else 0.06f),
        border = BorderStroke(1.dp, effectiveAccent.copy(alpha = if (enabled) 0.25f else 0.1f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 11.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = effectiveAccent,
                modifier = Modifier.size(20.dp)
            )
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

@Composable
private fun InfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.14f),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatDuration(seconds: Long): String {
    if (seconds <= 0) return "0s"
    val mins = seconds / 60
    val rem = seconds % 60
    return if (mins > 0) "${mins}m ${rem}s" else "${rem}s"
}

@Preview(name = "Contact Details - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "Contact Details - Light", showBackground = true)
@Composable
private fun ContactDetailsPreview() {
    CallogTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ContactAvatar(
                            name = "Jagdish Patel",
                            initials = "JP",
                            photoUri = null,
                            modifier = Modifier.size(76.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Jagdish Patel",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "+919898140162",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
