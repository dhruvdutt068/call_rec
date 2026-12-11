package com.example.callog.presentation.screens.crm

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.LeadOwnershipPolicy
import com.example.callog.domain.model.LeadOwnershipTab
import com.example.callog.presentation.components.*
import com.example.callog.presentation.screens.analytics.AnalyticsScreen
import com.example.callog.presentation.screens.dashboard.DashboardScreen
import com.example.callog.presentation.screens.meetings.MeetingListScreen
import com.example.callog.presentation.screens.tasks.TaskListScreen
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.CallViewModel

enum class CrmSubTab(
    val title: String,
    val icon: ImageVector
) {
    PIPELINE("Pipeline", Icons.Default.ViewKanban),
    OVERVIEW("Overview", Icons.Default.Dashboard),
    TASKS("Tasks", Icons.Default.CheckCircle),
    MEETINGS("Meetings", Icons.Default.Event),
    ANALYTICS("Analytics", Icons.Default.BarChart)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrmHubScreen(
    callViewModel: CallViewModel,
    analyticsViewModel: AnalyticsViewModel,
    onViewAllLogsClick: () -> Unit,
    onCallClick: (Long) -> Unit,
    onCreateTaskClick: () -> Unit,
    onTaskClick: (String) -> Unit,
    onScheduleMeetingClick: () -> Unit,
    onMeetingClick: (String) -> Unit,
    onContactClick: ((String) -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onSettingsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableStateOf(CrmSubTab.PIPELINE) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        callViewModel.crmUpdateFeedback.collect { feedback ->
            snackbarHostState.showSnackbar(
                message = feedback.message,
                duration = SnackbarDuration.Short
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Standardized inset-safe Top Bar
            AllSetTopBar(
                title = "AllSet CRM",
                subtitle = "Leads, Tasks & Pipeline",
                onMenuClick = onMenuClick,
                showBottomDivider = false,
                actions = {
                    IconButton(
                        onClick = onViewAllLogsClick,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = "Recent Calls",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (onSettingsClick != null) {
                        IconButton(
                            onClick = onSettingsClick,
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )

            // Crisp accessible SecondaryScrollableTabRow
            SecondaryScrollableTabRow(
                selectedTabIndex = selectedSubTab.ordinal,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = AllSetSpacing.md,
                divider = {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            ) {
                CrmSubTab.entries.forEach { tab ->
                    val isSelected = selectedSubTab == tab
                    Tab(
                        selected = isSelected,
                        onClick = { selectedSubTab = tab },
                        selectedContentColor = MaterialTheme.colorScheme.primary,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    )
                }
            }

            // Embedded sub-screen content (zero duplicate top bars or competing FABs)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (selectedSubTab) {
                    CrmSubTab.PIPELINE -> {
                        PipelineBoardScreen(
                            callViewModel = callViewModel,
                            onContactClick = onContactClick
                        )
                    }
                    CrmSubTab.OVERVIEW -> {
                        DashboardScreen(
                            callViewModel = callViewModel,
                            analyticsViewModel = analyticsViewModel,
                            onViewAllLogsClick = onViewAllLogsClick,
                            onCallClick = onCallClick
                        )
                    }
                    CrmSubTab.TASKS -> {
                        TaskListScreen(
                            onCreateTaskClick = onCreateTaskClick,
                            onTaskClick = onTaskClick,
                            isEmbedded = true,
                            viewModel = callViewModel
                        )
                    }
                    CrmSubTab.MEETINGS -> {
                        MeetingListScreen(
                            onScheduleMeetingClick = onScheduleMeetingClick,
                            onMeetingClick = onMeetingClick,
                            isEmbedded = true,
                            viewModel = callViewModel
                        )
                    }
                    CrmSubTab.ANALYTICS -> {
                        AnalyticsScreen(
                            viewModel = analyticsViewModel,
                            isEmbedded = true
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        )
    }
}

data class PipelineStage(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val color: Color
)

data class PipelineDeal(
    val id: String,
    val personId: String,
    val contactName: String,
    val company: String,
    val phoneNumber: String,
    val dealAmount: String,
    val stageId: String,
    val priority: String,
    val lastCallTime: String,
    val leadMasterId: Long? = null
)

@Composable
fun PipelineBoardScreen(
    callViewModel: CallViewModel,
    onContactClick: ((String) -> Unit)? = null,
    onCreateLeadClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val contacts by callViewModel.contacts.collectAsState()
    val crmLookups by callViewModel.crmLookups.collectAsState()
    val leadSummaries by callViewModel.leadMasterSummaries.collectAsState()
    val isCrmLoading by callViewModel.isCrmLoading.collectAsState()
    val authState by callViewModel.authState.collectAsState()
    val extended = AllSetTheme.colors

    val authenticatedUser = authState as? AuthSessionState.Authenticated
    val currentUserId = authenticatedUser?.userId.orEmpty()
    val hasFullAccess = remember(authenticatedUser?.roles) {
        authenticatedUser?.let { LeadOwnershipPolicy.hasFullLeadAccess(it.roles) } == true
    }
    val isPresalesOnly = remember(authenticatedUser?.roles) {
        authenticatedUser?.let { LeadOwnershipPolicy.isPresalesOnly(it.roles) } == true
    }

    var selectedOwnershipTab by remember(currentUserId) { mutableStateOf(LeadOwnershipTab.ALL) }
    var showCreateLeadDialog by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }

    LaunchedEffect(currentUserId) {
        if (currentUserId.isNotBlank()) {
            callViewModel.loadCrmPipeline()
        }
    }

    val stages = remember(crmLookups.stages, extended.isDark) {
        if (crmLookups.stages.isNotEmpty()) {
            val stageColors = listOf(
                extended.callOutgoing.content,
                extended.callIncoming.content,
                extended.leadWarm.content,
                extended.leadCustomer.content,
                extended.leadCold.content,
                extended.leadVip.content
            )
            val stageIcons = listOf(
                Icons.Default.FiberNew,
                Icons.Default.PhoneCallback,
                Icons.Default.Stars,
                Icons.Default.Description,
                Icons.Default.CheckCircle,
                Icons.Default.Assignment
            )
            crmLookups.stages.mapIndexed { idx, st ->
                PipelineStage(
                    id = st.id.toString(),
                    name = st.name,
                    icon = stageIcons[idx % stageIcons.size],
                    color = stageColors[idx % stageColors.size]
                )
            }
        } else {
            listOf(
                PipelineStage("1", "Initial Contact", Icons.Default.FiberNew, extended.callOutgoing.content)
            )
        }
    }

    var selectedStageId by remember { mutableStateOf("") }
    LaunchedEffect(stages) {
        if (selectedStageId.isEmpty() || stages.none { it.id == selectedStageId }) {
            selectedStageId = stages.firstOrNull()?.id ?: "1"
        }
    }

    val contactsByNormalizedPhone = remember(contacts) {
        buildMap<String, com.example.callog.data.provider.ContactDto>(contacts.size) {
            for (c in contacts) {
                for (p in c.phoneNumbers) {
                    val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(p)
                    if (norm.isNotBlank() && !containsKey(norm)) {
                        put(norm, c)
                    }
                }
            }
        }
    }

    val salesLeadsCount = remember(leadSummaries, currentUserId) {
        leadSummaries.count { LeadOwnershipPolicy.isSalesOwner(it.lead, currentUserId) }
    }
    val presalesLeadsCount = remember(leadSummaries, currentUserId) {
        leadSummaries.count { LeadOwnershipPolicy.isPresalesOwner(it.lead, currentUserId) }
    }
    val tabFilteredSummaries = remember(leadSummaries, selectedOwnershipTab, currentUserId) {
        LeadOwnershipPolicy.filterByOwnershipTab(leadSummaries, selectedOwnershipTab, currentUserId)
    }

    val deals = remember(tabFilteredSummaries, contactsByNormalizedPhone, stages) {
        tabFilteredSummaries.map { summary ->
            val lm = summary.lead
            val formattedPhone = lm.formattedPhone().ifBlank { "No phone" }
            val norm = lm.normalizedMobile
            val stageKey = lm.fkLeadStage?.toString() ?: (stages.firstOrNull()?.id ?: "1")
            val matchedContact = if (norm.isNotBlank()) contactsByNormalizedPhone[norm] else null

            val subtitleParts = listOfNotNull(
                summary.sourceName?.ifBlank { null },
                summary.salesOwnerName?.let { "Sales: $it" } ?: summary.presalesOwnerName?.let { "Presales: $it" }
            )
            val badgeText = summary.statusName?.uppercase()
                ?: if (lm.visitStatus == true) "VISITED" else if (lm.requirementCaptured == true) "QUALIFIED" else "NEW"

            PipelineDeal(
                id = "LM_${lm.id}",
                personId = matchedContact?.contactId ?: "LM_${lm.id}",
                contactName = lm.leadName?.ifBlank { null } ?: matchedContact?.name ?: "Lead #${lm.id}",
                company = subtitleParts.joinToString(" • ").ifBlank { "CRM Lead" },
                phoneNumber = formattedPhone,
                dealAmount = buildString {
                    append(if (lm.requirementCaptured == true) "Req ✓" else "Inquiry")
                    if (lm.optionsShared == true) append(" • Opts ✓")
                    if (lm.visitStatus == true) append(" • Visit ✓")
                },
                stageId = stageKey,
                priority = badgeText,
                lastCallTime = lm.lastCallContactedAt?.take(16)?.replace("T", " ")
                    ?: lm.lastWaContactedAt?.take(16)?.replace("T", " ")?.let { "WA: $it" }
                    ?: "Not contacted",
                leadMasterId = lm.id
            )
        }
    }

    val qualifiedCount = remember(tabFilteredSummaries) { tabFilteredSummaries.count { it.lead.requirementCaptured == true } }
    val visitedCount = remember(tabFilteredSummaries) { tabFilteredSummaries.count { it.lead.visitStatus == true } }

    val activeStageDeals = remember(deals, selectedStageId) {
        deals.filter { it.stageId == selectedStageId }
    }

    val heroTitle = when (selectedOwnershipTab) {
        LeadOwnershipTab.ALL -> if (hasFullAccess) "All CRM Leads" else "My Assigned Leads"
        LeadOwnershipTab.SALES -> "My Sales Leads"
        LeadOwnershipTab.PRESALES -> "My Pre-Sales Leads"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = AllSetSpacing.screenHorizontal, vertical = AllSetSpacing.md),
        verticalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
    ) {
        // Pipeline Summary Hero Card
        AllSetCard(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(AllSetSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = heroTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${tabFilteredSummaries.size} Leads",
                        style = CallogTypography.displayMetric,
                        color = extended.success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Qualified",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$qualifiedCount",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Visited",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "$visitedCount",
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { showCreateLeadDialog = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Create Lead")
                    }
                }
            }
        }

        if (isCrmLoading && leadSummaries.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Ownership Scope Tabs (All / Sales / Pre-Sales)
        ExpressiveSegmentedButtonGroup(
            options = listOf(
                SegmentedOption(
                    value = LeadOwnershipTab.ALL,
                    label = "All",
                    count = leadSummaries.size
                ),
                SegmentedOption(
                    value = LeadOwnershipTab.SALES,
                    label = if (hasFullAccess) "My Sales" else "Sales",
                    count = salesLeadsCount
                ),
                SegmentedOption(
                    value = LeadOwnershipTab.PRESALES,
                    label = if (hasFullAccess) "My Pre-Sales" else "Pre-Sales",
                    count = presalesLeadsCount
                )
            ),
            selectedValue = selectedOwnershipTab,
            onValueSelected = { selectedOwnershipTab = it }
        )

        // Stage Filter Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
        ) {
            stages.forEach { stage ->
                val isSelected = selectedStageId == stage.id
                val countInStage = deals.count { it.stageId == stage.id }

                Surface(
                    onClick = { selectedStageId = stage.id },
                    shape = CallogShapes.interactive,
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = stage.icon,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stage.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "$countInStage",
                                style = CallogTypography.statusLabel.tabular(),
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Stage Deals List
        if (activeStageDeals.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                AllSetEmptyState(
                    icon = Icons.Default.FilterList,
                    title = when {
                        tabFilteredSummaries.isEmpty() && selectedOwnershipTab == LeadOwnershipTab.SALES -> "No Sales Leads"
                        tabFilteredSummaries.isEmpty() && selectedOwnershipTab == LeadOwnershipTab.PRESALES -> "No Pre-Sales Leads"
                        tabFilteredSummaries.isEmpty() -> "No Assigned Leads Yet"
                        else -> "Stage Is Empty"
                    },
                    description = when {
                        tabFilteredSummaries.isEmpty() && selectedOwnershipTab == LeadOwnershipTab.SALES ->
                            "No leads are currently assigned to you as Sales Owner."
                        tabFilteredSummaries.isEmpty() && selectedOwnershipTab == LeadOwnershipTab.PRESALES ->
                            "No leads are currently assigned to you as Pre-Sales Owner."
                        tabFilteredSummaries.isEmpty() ->
                            "Create a new lead or sync cloud CRM data to populate your assigned pipeline."
                        else ->
                            "No leads are currently in this pipeline stage."
                    },
                    actionLabel = "Create Lead",
                    onActionClick = { showCreateLeadDialog = true }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(AllSetSpacing.listItemGap),
                contentPadding = PaddingValues(bottom = AllSetSpacing.bottomBarClearance)
            ) {
                items(activeStageDeals, key = { it.id }) { deal ->
                    PipelineDealCard(
                        deal = deal,
                        availableStages = stages,
                        onMoveStage = { newStageId ->
                            deal.leadMasterId?.let { lmId ->
                                newStageId.toLongOrNull()?.let { stageLong ->
                                    val oldStageName = stages.find { it.id == deal.stageId }?.name ?: "Current Stage"
                                    val newStageName = stages.find { it.id == newStageId }?.name ?: "New Stage"
                                    pendingConfirmation = PendingCrmUpdate(
                                        title = "Confirm Stage Update",
                                        description = "Review the pipeline stage change before updating CRM.",
                                        changes = listOf(
                                            CrmFieldChange("Lead", newValue = deal.contactName),
                                            CrmFieldChange("Pipeline Stage", oldValue = oldStageName, newValue = newStageName)
                                        ),
                                        confirmButtonLabel = "Confirm Move",
                                        onConfirm = { callViewModel.updateLeadStage(lmId, stageLong) }
                                    )
                                }
                            }
                        },
                        onClick = { onContactClick?.invoke(deal.personId) },
                        onCallClick = {
                            callViewModel.initiateCall(context, deal.phoneNumber)
                        }
                    )
                }
            }
        }
    }

    if (showCreateLeadDialog) {
        val defaultToPresales = selectedOwnershipTab == LeadOwnershipTab.PRESALES ||
            (selectedOwnershipTab == LeadOwnershipTab.ALL && isPresalesOnly)
        var leadName by remember { mutableStateOf("") }
        var leadPhone by remember { mutableStateOf("") }
        var leadSource by remember { mutableStateOf(crmLookups.leadSources.firstOrNull()?.name ?: "Android App") }
        var chosenStageId by remember { mutableStateOf(selectedStageId.toLongOrNull() ?: crmLookups.stages.firstOrNull()?.id) }
        var chosenStatusId by remember { mutableStateOf(crmLookups.statuses.firstOrNull()?.id) }
        var chosenOwnerId by remember {
            mutableStateOf<String?>(if (!defaultToPresales && currentUserId.isNotBlank()) currentUserId else null)
        }
        var chosenPresalesOwnerId by remember {
            mutableStateOf<String?>(if (defaultToPresales && currentUserId.isNotBlank()) currentUserId else null)
        }

        AlertDialog(
            onDismissRequest = { showCreateLeadDialog = false },
            title = { Text("New CRM Lead", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = leadName,
                        onValueChange = { leadName = it },
                        label = { Text("Lead Name") },
                        singleLine = true,
                        shape = CallogShapes.inputShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = leadPhone,
                        onValueChange = { leadPhone = it },
                        label = { Text("Mobile Number") },
                        placeholder = { Text("+91 9876543210") },
                        singleLine = true,
                        shape = CallogShapes.inputShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = leadSource,
                        onValueChange = { leadSource = it },
                        label = { Text("Lead Source") },
                        singleLine = true,
                        shape = CallogShapes.inputShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (crmLookups.statuses.isNotEmpty()) {
                        Text(
                            "Status",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            crmLookups.statuses.forEach { st ->
                                FilterChip(
                                    selected = chosenStatusId == st.id,
                                    onClick = { chosenStatusId = st.id },
                                    label = { Text(st.name) }
                                )
                            }
                        }
                    }
                    if (crmLookups.teamMembers.isNotEmpty()) {
                        Text(
                            "Sales Owner",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            crmLookups.teamMembers.forEach { member ->
                                FilterChip(
                                    selected = chosenOwnerId == member.id,
                                    onClick = { chosenOwnerId = if (chosenOwnerId == member.id) null else member.id },
                                    label = { Text(member.name) }
                                )
                            }
                        }
                        Text(
                            "Pre-Sales Owner",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            crmLookups.teamMembers.forEach { member ->
                                FilterChip(
                                    selected = chosenPresalesOwnerId == member.id,
                                    onClick = {
                                        chosenPresalesOwnerId = if (chosenPresalesOwnerId == member.id) null else member.id
                                    },
                                    label = { Text(member.name) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = leadName.isNotBlank() && leadPhone.filter { it.isDigit() }.length >= 7,
                    shape = CallogShapes.buttonShape,
                    onClick = {
                        val stageName = crmLookups.stages.find { it.id == chosenStageId }?.name
                        val statusName = crmLookups.statuses.find { it.id == chosenStatusId }?.name
                        val ownerName = crmLookups.teamMembers.find { it.id == chosenOwnerId }?.name
                        val presalesOwnerName = crmLookups.teamMembers.find { it.id == chosenPresalesOwnerId }?.name
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm New CRM Lead",
                            description = "Review the details below before creating this lead in CRM.",
                            changes = buildList {
                                add(CrmFieldChange("Lead Name", newValue = leadName.trim()))
                                add(CrmFieldChange("Mobile Number", newValue = leadPhone.trim()))
                                if (leadSource.isNotBlank()) add(CrmFieldChange("Lead Source", newValue = leadSource.trim()))
                                if (!stageName.isNullOrBlank()) add(CrmFieldChange("Pipeline Stage", newValue = stageName))
                                if (!statusName.isNullOrBlank()) add(CrmFieldChange("CRM Status", newValue = statusName))
                                if (!ownerName.isNullOrBlank()) add(CrmFieldChange("Sales Owner", newValue = ownerName))
                                if (!presalesOwnerName.isNullOrBlank()) add(CrmFieldChange("Pre-Sales Owner", newValue = presalesOwnerName))
                            },
                            confirmButtonLabel = "Confirm Create",
                            onConfirm = {
                                callViewModel.createLeadMaster(
                                    name = leadName,
                                    phone = leadPhone,
                                    stageId = chosenStageId,
                                    statusId = chosenStatusId,
                                    sourceName = leadSource,
                                    salesOwnerId = chosenOwnerId,
                                    presalesOwnerId = chosenPresalesOwnerId
                                )
                                showCreateLeadDialog = false
                            }
                        )
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateLeadDialog = false }) { Text("Cancel") }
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
fun PipelineDealCard(
    deal: PipelineDeal,
    availableStages: List<PipelineStage> = emptyList(),
    onMoveStage: ((String) -> Unit)? = null,
    onClick: () -> Unit = {},
    onCallClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showStageMenu by remember { mutableStateOf(false) }
    val colors = AllSetTheme.colors
    val priorityPair = colors.leadStatusPair(deal.priority)

    AllSetCard(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(AllSetSpacing.md)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deal.contactName,
                        style = CallogTypography.entityName,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = deal.company,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (deal.leadMasterId != null && availableStages.isNotEmpty() && onMoveStage != null) {
                        Box {
                            TextButton(
                                onClick = { showStageMenu = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Move ▾",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            DropdownMenu(
                                expanded = showStageMenu,
                                onDismissRequest = { showStageMenu = false }
                            ) {
                                availableStages.forEach { targetStage ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = targetStage.name,
                                                fontWeight = if (targetStage.id == deal.stageId) FontWeight.Bold else FontWeight.Normal,
                                                color = if (targetStage.id == deal.stageId) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        },
                                        onClick = {
                                            showStageMenu = false
                                            if (targetStage.id != deal.stageId) {
                                                onMoveStage(targetStage.id)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    AllSetStatusPill(
                        label = deal.priority,
                        colors = priorityPair
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircleOutline,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = deal.dealAmount,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = deal.lastCallTime,
                        style = CallogTypography.denseData,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )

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
                            contentDescription = "Call ${deal.contactName}",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
