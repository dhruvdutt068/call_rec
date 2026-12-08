package com.example.callog.presentation.screens.crm

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.presentation.components.GlassyCard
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
    PIPELINE("Pipeline", Icons.Default.FilterList),
    OVERVIEW("Overview", Icons.Default.Dashboard),
    TASKS("Tasks", Icons.Default.CheckCircle),
    MEETINGS("Meetings", Icons.Default.Event),
    ANALYTICS("Analytics", Icons.Default.BarChart)
}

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
    modifier: Modifier = Modifier
) {
    var selectedSubTab by remember { mutableStateOf(CrmSubTab.PIPELINE) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Slate950)
    ) {
        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Slate900)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (onMenuClick != null) {
                    IconButton(onClick = onMenuClick) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Menu",
                            tint = Slate300
                        )
                    }
                }
                Text(
                    text = "CRM Workspace",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Slate50
                )
            }

            IconButton(onClick = onViewAllLogsClick) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = "Call Logs",
                    tint = Teal300
                )
            }
        }

        // Top Scrollable TabRow for CRM sub-features
        Surface(
            color = Slate900,
            modifier = Modifier.fillMaxWidth()
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedSubTab.ordinal,
                containerColor = Slate900,
                contentColor = Slate50,
                edgePadding = 12.dp,
                indicator = { tabPositions ->
                    if (selectedSubTab.ordinal < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            Modifier.tabIndicatorOffset(tabPositions[selectedSubTab.ordinal]),
                            color = AllSetBlue
                        )
                    }
                }
            ) {
                CrmSubTab.values().forEach { tab ->
                    val isSelected = selectedSubTab == tab
                    Tab(
                        selected = isSelected,
                        onClick = { selectedSubTab = tab },
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (isSelected) AllSetLavender else Slate400
                                )
                                Text(
                                    text = tab.title,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) Slate50 else Slate400
                                )
                            }
                        }
                    )
                }
            }
        }

        // Sub-screen content
        Box(modifier = Modifier.fillMaxSize()) {
            when (selectedSubTab) {
                CrmSubTab.PIPELINE -> {
                    PipelineBoardScreen(
                        callViewModel = callViewModel,
                        onContactClick = onContactClick,
                        onCreateLeadClick = {
                            // Can switch to tasks or trigger lead creation
                        }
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
                        viewModel = callViewModel
                    )
                }
                CrmSubTab.MEETINGS -> {
                    MeetingListScreen(
                        onScheduleMeetingClick = onScheduleMeetingClick,
                        onMeetingClick = onMeetingClick,
                        viewModel = callViewModel
                    )
                }
                CrmSubTab.ANALYTICS -> {
                    AnalyticsScreen(
                        viewModel = analyticsViewModel
                    )
                }
            }
        }
    }
}

data class PipelineStage(
    val id: String,
    val name: String,
    val icon: ImageVector,
    val color: androidx.compose.ui.graphics.Color
)

data class PipelineDeal(
    val id: String,
    val personId: String,
    val contactName: String,
    val company: String,
    val phoneNumber: String,
    val dealAmount: String,
    val stageId: String,
    val priority: String, // HIGH, MEDIUM, LOW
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

    var showCreateLeadDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        callViewModel.loadCrmPipeline()
    }

    val stages = remember(crmLookups.stages) {
        if (crmLookups.stages.isNotEmpty()) {
            val stageColors = listOf(
                Color(0xFF4A4FD8), Color(0xFF45C79A), Color(0xFFF4B544),
                Color(0xFFB8BCFF), Color(0xFF10B981), Color(0xFF8B5CF6), Color(0xFFEC4899)
            )
            val stageIcons = listOf(
                Icons.Default.FiberNew, Icons.Default.PhoneCallback, Icons.Default.Stars,
                Icons.Default.Description, Icons.Default.CheckCircle, Icons.Default.Assignment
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
                PipelineStage("1", "Initial Contact", Icons.Default.FiberNew, Color(0xFF4A4FD8))
            )
        }
    }

    var selectedStageId by remember { mutableStateOf("") }
    LaunchedEffect(stages) {
        if (selectedStageId.isEmpty() || stages.none { it.id == selectedStageId }) {
            selectedStageId = stages.firstOrNull()?.id ?: "1"
        }
    }

    // Pre-index contacts once in O(M) so lead matching is O(1) per lead (avoids O(N*M) main-thread ANR)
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

    // Offline-first dynamic pipeline deals directly from Room leads_master
    val deals = remember(leadSummaries, contactsByNormalizedPhone, stages) {
        leadSummaries.map { summary ->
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

    val qualifiedCount = remember(leadSummaries) { leadSummaries.count { it.lead.requirementCaptured == true } }
    val visitedCount = remember(leadSummaries) { leadSummaries.count { it.lead.visitStatus == true } }

    val activeStageDeals = remember(deals, selectedStageId) {
        deals.filter { it.stageId == selectedStageId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Real Pipeline Summary Card (from leads_master)
        GlassyCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "CRM Leads Master",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate400
                    )
                    Text(
                        text = "${leadSummaries.size} Leads",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Green500
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Qualified", style = MaterialTheme.typography.labelSmall, color = Slate400)
                        Text("$qualifiedCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Slate50)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Visited", style = MaterialTheme.typography.labelSmall, color = Slate400)
                        Text("$visitedCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AllSetLavender)
                    }
                    FilledTonalIconButton(
                        onClick = { showCreateLeadDialog = true }
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Create Lead")
                    }
                }
            }
        }

        if (isCrmLoading && leadSummaries.isEmpty()) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Horizontal Stages Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stages.forEach { stage ->
                val isSelected = selectedStageId == stage.id
                val countInStage = deals.count { it.stageId == stage.id }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) stage.color.copy(alpha = 0.2f) else Slate900,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        if (isSelected) stage.color else Slate800
                    ),
                    modifier = Modifier.clickable { selectedStageId = stage.id }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = stage.icon,
                            contentDescription = null,
                            tint = if (isSelected) stage.color else Slate400,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stage.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) Slate50 else Slate300
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) stage.color else Slate800,
                            modifier = Modifier.padding(start = 2.dp)
                        ) {
                            Text(
                                text = "$countInStage",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) Color.Black else Slate300,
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
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (leadSummaries.isEmpty()) "No leads synced yet. Tap + to create one or sync." else "No leads in this stage yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Slate400
                    )
                    OutlinedButton(onClick = { showCreateLeadDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Create Lead")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(activeStageDeals, key = { it.id }) { deal ->
                    PipelineDealCard(
                        deal = deal,
                        availableStages = stages,
                        onMoveStage = { newStageId ->
                            deal.leadMasterId?.let { lmId ->
                                newStageId.toLongOrNull()?.let { stageLong ->
                                    callViewModel.updateLeadStage(lmId, stageLong)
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
        var leadName by remember { mutableStateOf("") }
        var leadPhone by remember { mutableStateOf("") }
        var leadSource by remember { mutableStateOf(crmLookups.leadSources.firstOrNull()?.name ?: "Android App") }
        var chosenStageId by remember { mutableStateOf(selectedStageId.toLongOrNull() ?: crmLookups.stages.firstOrNull()?.id) }
        var chosenStatusId by remember { mutableStateOf(crmLookups.statuses.firstOrNull()?.id) }
        var chosenOwnerId by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showCreateLeadDialog = false },
            title = { Text("New CRM Lead") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = leadName,
                        onValueChange = { leadName = it },
                        label = { Text("Lead Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = leadPhone,
                        onValueChange = { leadPhone = it },
                        label = { Text("Mobile Number") },
                        placeholder = { Text("+91 9876543210") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = leadSource,
                        onValueChange = { leadSource = it },
                        label = { Text("Lead Source") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (crmLookups.statuses.isNotEmpty()) {
                        Text("Status", style = MaterialTheme.typography.labelSmall, color = Slate400)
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
                        Text("Sales Owner", style = MaterialTheme.typography.labelSmall, color = Slate400)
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
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = leadName.isNotBlank() && leadPhone.filter { it.isDigit() }.length >= 7,
                    onClick = {
                        callViewModel.createLeadMaster(
                            name = leadName,
                            phone = leadPhone,
                            stageId = chosenStageId,
                            statusId = chosenStatusId,
                            sourceName = leadSource,
                            salesOwnerId = chosenOwnerId
                        )
                        showCreateLeadDialog = false
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateLeadDialog = false }) { Text("Cancel") }
            }
        )
    }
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

    GlassyCard(
        modifier = modifier,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deal.contactName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Slate50,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = deal.company,
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate400
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (deal.leadMasterId != null && availableStages.isNotEmpty() && onMoveStage != null) {
                        Box {
                            TextButton(
                                onClick = { showStageMenu = true },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Stage ▾",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AllSetLavender
                                )
                            }
                            DropdownMenu(
                                expanded = showStageMenu,
                                onDismissRequest = { showStageMenu = false },
                                modifier = Modifier.background(Slate900)
                            ) {
                                availableStages.forEach { targetStage ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = targetStage.name,
                                                color = if (targetStage.id == deal.stageId) AllSetLavender else Slate100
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

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when (deal.priority) {
                            "HIGH" -> Red500.copy(alpha = 0.2f)
                            "MEDIUM" -> Amber500.copy(alpha = 0.2f)
                            else -> Slate700
                        }
                    ) {
                        Text(
                            text = deal.priority,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = when (deal.priority) {
                                "HIGH" -> Red500
                                "MEDIUM" -> Amber500
                                else -> Slate300
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = Slate800)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.MonetizationOn,
                        contentDescription = null,
                        tint = Green500,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = deal.dealAmount,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Green500
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = deal.lastCallTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate400
                    )

                    IconButton(
                        onClick = onCallClick,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(AllSetBlue.copy(alpha = 0.2f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Phone,
                            contentDescription = "Call",
                            tint = AllSetBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
