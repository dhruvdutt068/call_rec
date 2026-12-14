package com.example.callog.presentation.screens.tasks

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.domain.model.LeadTaskWithLead
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.CrmUpdateConfirmationDialog
import com.example.callog.presentation.components.ExpressiveEmptyState
import com.example.callog.presentation.components.ExpressiveSegmentedButtonGroup
import com.example.callog.presentation.components.ExpressiveSegmentedButtonItem
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.components.PendingCrmUpdate
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.CallViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun taskTypeIcon(rawType: String): ImageVector = when (rawType.trim().lowercase()) {
    "call", "first_call", "callback" -> Icons.Default.Call
    "whatsapp", "wa" -> Icons.AutoMirrored.Filled.Chat
    "visit", "site_visit", "site-visit" -> Icons.Default.LocationOn
    "followup", "follow_up", "follow-up" -> Icons.Default.EventRepeat
    else -> Icons.Default.TaskAlt
}

@Composable
private fun taskTypeAccentColor(rawType: String): Color = when (rawType.trim().lowercase()) {
    "call", "first_call", "callback" -> MaterialTheme.colorScheme.primary
    "whatsapp", "wa" -> CallogSemanticColors.SyncSuccess
    "visit", "site_visit", "site-visit" -> CallogSemanticColors.LeadWarm
    "followup", "follow_up", "follow-up" -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.secondary
}

@Composable
private fun TaskTypeBadge(
    taskType: String,
    modifier: Modifier = Modifier
) {
    val accent = taskTypeAccentColor(taskType)
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = taskTypeIcon(taskType),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = LeadTaskEntity.formatTaskTypeLabel(taskType),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatTaskDateDisplay(iso: String): String {
    if (iso.isBlank()) return "No due date"
    return iso.take(16).replace("T", " ")
}

private fun buildIsoFromDateAndTime(dateMillis: Long, hour: Int, minute: Int): String {
    val cal = Calendar.getInstance(TimeZone.getDefault())
    cal.timeInMillis = dateMillis
    cal.set(Calendar.HOUR_OF_DAY, hour)
    cal.set(Calendar.MINUTE, minute)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(cal.time)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    onCreateTaskClick: () -> Unit,
    onTaskClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    viewModel: CallViewModel = hiltViewModel()
) {
    val tasks by viewModel.allLeadTasks.collectAsState()
    var selectedFilter by remember { mutableStateOf("All") }
    var selectedTaskType by remember { mutableStateOf<String?>(null) }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.crmUpdateFeedback.collect { feedback ->
            snackbarHostState.showSnackbar(
                message = feedback.message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val availableTaskTypes = remember(tasks) {
        tasks.map { it.task.taskType.trim().lowercase().ifBlank { "task" } }
            .distinct()
            .sorted()
    }

    LaunchedEffect(availableTaskTypes) {
        if (selectedTaskType != null && selectedTaskType !in availableTaskTypes) {
            selectedTaskType = null
        }
    }

    val filteredTasks = remember(tasks, selectedFilter, selectedTaskType) {
        tasks.filter { item ->
            val matchesStatus = when (selectedFilter) {
                "Pending" -> !item.task.isCompleted
                "Completed" -> item.task.isCompleted
                else -> true
            }
            val normalizedType = item.task.taskType.trim().lowercase().ifBlank { "task" }
            val matchesType = selectedTaskType == null || normalizedType == selectedTaskType
            matchesStatus && matchesType
        }
    }

    val pendingCount = remember(tasks) { tasks.count { !it.task.isCompleted } }
    val completedCount = remember(tasks) { tasks.count { it.task.isCompleted } }

    val contentBody: @Composable (PaddingValues) -> Unit = { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val filterItems = listOf(
                ExpressiveSegmentedButtonItem(key = "All", label = "All", count = tasks.size),
                ExpressiveSegmentedButtonItem(key = "Pending", label = "Pending", count = pendingCount),
                ExpressiveSegmentedButtonItem(key = "Completed", label = "Done", count = completedCount)
            )
            ExpressiveSegmentedButtonGroup(
                items = filterItems,
                selectedKey = selectedFilter,
                onItemSelected = { selectedFilter = it },
                modifier = Modifier.padding(top = 12.dp)
            )

            if (availableTaskTypes.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTaskType == null,
                        onClick = { selectedTaskType = null },
                        label = { Text("All Types") }
                    )
                    availableTaskTypes.forEach { rawType ->
                        FilterChip(
                            selected = selectedTaskType == rawType,
                            onClick = {
                                selectedTaskType = if (selectedTaskType == rawType) null else rawType
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = taskTypeIcon(rawType),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(LeadTaskEntity.formatTaskTypeLabel(rawType)) }
                        )
                    }
                }
            }

            if (filteredTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    ExpressiveEmptyState(
                        title = if (selectedFilter == "Completed") "No Completed Tasks" else "No CRM Tasks",
                        description = if (selectedFilter == "Completed") "Completed lead tasks will appear here." else "Create a follow-up task linked to any lead to stay on top of your pipeline.",
                        icon = Icons.Outlined.CheckCircle,
                        actionLabel = if (selectedFilter != "Completed") "Create Task" else null,
                        onActionClick = onCreateTaskClick
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = AllSetSpacing.bottomBarClearance)
                ) {
                    items(filteredTasks, key = { it.task.id }) { item ->
                        TaskCard(
                            item = item,
                            onToggleComplete = {
                                val nextCompleted = !item.task.isCompleted
                                val taskTypeLabel = item.task.displayTaskType()
                                val secondaryTitle = item.task.secondaryTitle()
                                pendingConfirmation = PendingCrmUpdate(
                                    title = "Confirm Task Update",
                                    description = "Review this CRM task update before saving.",
                                    changes = buildList {
                                        add(CrmFieldChange("Task Type", newValue = taskTypeLabel))
                                        if (!secondaryTitle.isNullOrBlank()) {
                                            add(CrmFieldChange("Details", newValue = secondaryTitle))
                                        }
                                        if (!item.leadName.isNullOrBlank()) {
                                            add(CrmFieldChange("Lead", newValue = item.leadName))
                                        }
                                        add(
                                            CrmFieldChange(
                                                label = "Status",
                                                oldValue = if (item.task.isCompleted) "Completed" else "Pending",
                                                newValue = if (nextCompleted) "Completed" else "Pending"
                                            )
                                        )
                                    },
                                    confirmButtonLabel = "Confirm Update",
                                    onConfirm = {
                                        viewModel.toggleCrmTask(
                                            taskId = item.task.id,
                                            completed = nextCompleted,
                                            outcome = item.task.outcome
                                        )
                                    }
                                )
                            },
                            onClick = { onTaskClick(item.task.id.toString()) }
                        )
                    }
                }
            }
        }
    }

    if (isEmbedded) {
        contentBody(PaddingValues(0.dp))
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                com.example.callog.presentation.components.AllSetTopBar(
                    title = "CRM Tasks",
                    onBackClick = onBackClick
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = onCreateTaskClick,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = CallogShapes.card
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Task")
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            content = contentBody
        )
    }

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )
}

@Composable
private fun TaskCard(
    item: LeadTaskWithLead,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val task = item.task
    val checkInteraction = remember { MutableInteractionSource() }
    val checkPressed by checkInteraction.collectIsPressedAsState()
    val checkScale by animateFloatAsState(
        targetValue = if (checkPressed) 0.85f else 1f,
        animationSpec = CallogMotion.bouncySpring(),
        label = "checkScale"
    )

    GlassyCard(
        modifier = modifier,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleComplete,
                interactionSource = checkInteraction,
                modifier = Modifier
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    .scale(checkScale)
            ) {
                Icon(
                    imageVector = if (task.isCompleted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    contentDescription = if (task.isCompleted) "Mark incomplete" else "Mark complete",
                    tint = if (task.isCompleted) CallogSemanticColors.SyncSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.displayTaskType(),
                    style = CallogTypography.entityName,
                    color = if (task.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val secondaryTitle = task.secondaryTitle()
                if (!secondaryTitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = secondaryTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = if (task.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TaskTypeBadge(taskType = task.taskType)
                    Text(
                        text = formatTaskDateDisplay(task.dueAt),
                        style = CallogTypography.denseData,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!item.leadName.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(item.leadName)
                            if (!item.assigneeName.isNullOrBlank()) append(" • ${item.assigneeName}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTaskScreen(
    initialContactId: String?,
    viewModel: CallViewModel,
    onBackClick: () -> Unit,
    onTaskCreated: () -> Unit,
    modifier: Modifier = Modifier
) {
    val leadSummaries by viewModel.leadMasterSummaries.collectAsState()
    val crmLookups by viewModel.crmLookups.collectAsState()
    val contacts by viewModel.contacts.collectAsState()
    val currentUserId by viewModel.currentUserId.collectAsState()

    var selectedLeadId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(initialContactId, leadSummaries) {
        if (selectedLeadId == null) {
            val resolved = initialContactId?.let { id ->
                viewModel.findLeadMasterByPhoneOrId(id)?.id
                    ?: contacts.find { it.contactId == id }?.phoneNumbers?.firstOrNull()?.let { p ->
                        viewModel.findLeadMasterByPhoneOrId(p)?.id
                    }
            }
            selectedLeadId = resolved ?: leadSummaries.firstOrNull()?.lead?.id
        }
    }

    var title by remember { mutableStateOf("") }
    var taskType by remember { mutableStateOf("call") }
    var selectedAssigneeId by remember { mutableStateOf<String?>(null) }
    var hasInitializedAssignee by remember { mutableStateOf(false) }
    LaunchedEffect(currentUserId) {
        if (!hasInitializedAssignee && !currentUserId.isNullOrBlank()) {
            selectedAssigneeId = currentUserId
            hasInitializedAssignee = true
        }
    }

    val defaultCal = remember {
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 0)
        }
    }
    var selectedDateMillis by remember { mutableStateOf(defaultCal.timeInMillis) }
    var selectedHour by remember { mutableStateOf(10) }
    var selectedMinute by remember { mutableStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }

    val displayDate = remember(selectedDateMillis) {
        SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(Date(selectedDateMillis))
    }
    val displayTime = remember(selectedHour, selectedMinute) {
        String.format(Locale.getDefault(), "%02d:%02d", selectedHour, selectedMinute)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "New Follow-up Task",
                        style = CallogTypography.sectionTitle,
                        fontWeight = FontWeight.Bold
                    )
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
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Linked CRM Lead",
                style = CallogTypography.sectionTitle,
                color = MaterialTheme.colorScheme.onSurface
            )
            var leadSearchQuery by remember { mutableStateOf("") }
            var searchedLeads by remember { mutableStateOf<List<com.example.callog.domain.model.LeadMasterSummary>>(emptyList()) }
            LaunchedEffect(leadSearchQuery) {
                searchedLeads = if (leadSearchQuery.isBlank()) emptyList() else viewModel.searchLeadsMaster(leadSearchQuery)
            }
            val visibleLeads = remember(leadSearchQuery, searchedLeads, leadSummaries, selectedLeadId) {
                val base = if (leadSearchQuery.isNotBlank()) searchedLeads else leadSummaries.take(25)
                val selectedItem = selectedLeadId?.let { id -> leadSummaries.find { it.lead.id == id } }
                if (selectedItem != null && base.none { it.lead.id == selectedItem.lead.id }) {
                    listOf(selectedItem) + base
                } else base
            }
            if (leadSummaries.isEmpty()) {
                Text(
                    text = "No leads available yet. Create or sync a lead in CRM Pipeline first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                OutlinedTextField(
                    value = leadSearchQuery,
                    onValueChange = { leadSearchQuery = it },
                    label = { Text("Search lead by name or phone") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CallogShapes.card
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visibleLeads.forEach { summary ->
                        FilterChip(
                            selected = selectedLeadId == summary.lead.id,
                            onClick = { selectedLeadId = summary.lead.id },
                            label = {
                                Text(summary.lead.leadName?.ifBlank { null } ?: "Lead #${summary.lead.id}")
                            }
                        )
                    }
                }
            }

            Text(
                text = "Task Type",
                style = CallogTypography.sectionTitle,
                color = MaterialTheme.colorScheme.onSurface
            )
            val taskTypes = listOf("call", "whatsapp", "visit", "followup")
            ExpressiveSegmentedButtonGroup(
                items = taskTypes.map {
                    ExpressiveSegmentedButtonItem(
                        key = it,
                        label = LeadTaskEntity.formatTaskTypeLabel(it)
                    )
                },
                selectedKey = taskType,
                onItemSelected = { taskType = it }
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Task Notes / Title (Optional)") },
                placeholder = { Text("e.g., Follow up on property shortlist") },
                modifier = Modifier.fillMaxWidth(),
                shape = CallogShapes.card,
                singleLine = true
            )

            Text(
                text = "Due Date & Time",
                style = CallogTypography.sectionTitle,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(displayDate)
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.weight(0.7f)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(displayTime)
                }
            }

            if (crmLookups.teamMembers.isNotEmpty()) {
                Text(
                    text = "Assignee",
                    style = CallogTypography.sectionTitle,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    crmLookups.teamMembers.forEach { member ->
                        FilterChip(
                            selected = selectedAssigneeId == member.id,
                            onClick = { selectedAssigneeId = if (selectedAssigneeId == member.id) null else member.id },
                            label = { Text(member.name) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    val targetLeadId = selectedLeadId ?: return@Button
                    val trimmedTitle = title.trim()
                    val resolvedAssignee = selectedAssigneeId ?: currentUserId
                    val dueIso = buildIsoFromDateAndTime(selectedDateMillis, selectedHour, selectedMinute)
                    val leadLabel = leadSummaries.find { it.lead.id == targetLeadId }?.lead?.leadName?.ifBlank { null }
                        ?: "Lead #$targetLeadId"
                    val assigneeLabel = crmLookups.teamMembers.find { it.id == resolvedAssignee }?.name
                    pendingConfirmation = PendingCrmUpdate(
                        title = "Confirm New Task",
                        description = "Review task details before saving to CRM.",
                        changes = buildList {
                            add(CrmFieldChange("Linked Lead", newValue = leadLabel))
                            add(CrmFieldChange("Task Type", newValue = LeadTaskEntity.formatTaskTypeLabel(taskType)))
                            if (trimmedTitle.isNotBlank()) {
                                add(CrmFieldChange("Notes", newValue = trimmedTitle))
                            }
                            add(CrmFieldChange("Due", newValue = "$displayDate, $displayTime"))
                            if (!assigneeLabel.isNullOrBlank()) {
                                add(CrmFieldChange("Assignee", newValue = assigneeLabel))
                            }
                        },
                        confirmButtonLabel = "Confirm Save",
                        onConfirm = {
                            viewModel.createCrmTask(
                                leadId = targetLeadId,
                                title = trimmedTitle,
                                taskType = taskType,
                                dueAtIso = dueIso,
                                assigneeId = resolvedAssignee,
                                onDone = onTaskCreated
                            )
                        }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                enabled = selectedLeadId != null,
                shape = CallogShapes.interactive
            ) {
                Text("Save Task", fontWeight = FontWeight.Bold)
            }
        }
    }

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { selectedDateMillis = it }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(initialHour = selectedHour, initialMinute = selectedMinute)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Select Time") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    selectedHour = timePickerState.hour
                    selectedMinute = timePickerState.minute
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailsScreen(
    taskId: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CallViewModel = hiltViewModel()
) {
    val numericId = taskId.toLongOrNull()
    val loadState by remember(numericId) {
        viewModel.observeTaskDetailsState(numericId)
    }.collectAsState(initial = CallViewModel.CrmItemLoadState.Loading)
    val item = (loadState as? CallViewModel.CrmItemLoadState.Loaded)?.item
    var outcomeInput by remember(item?.task?.id) { mutableStateOf(item?.task?.outcome ?: "") }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Task Details",
                        style = CallogTypography.sectionTitle,
                        fontWeight = FontWeight.Bold
                    )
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
        if (loadState is CallViewModel.CrmItemLoadState.Loading) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (item == null) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                ExpressiveEmptyState(
                    title = "Task Not Found",
                    description = "This task may have been removed or not synced yet.",
                    icon = Icons.Outlined.CheckCircle,
                    actionLabel = "Go Back",
                    onActionClick = onBackClick
                )
            }
        } else {
            val task = item.task
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                GlassyCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = task.displayTaskType(),
                            style = CallogTypography.heroTitle,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val secondaryTitle = task.secondaryTitle()
                        if (!secondaryTitle.isNullOrBlank()) {
                            Text(
                                text = secondaryTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Task Type", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TaskTypeBadge(taskType = task.taskType)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Due", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatTaskDateDisplay(task.dueAt), style = CallogTypography.denseData, color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (!item.leadName.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Lead", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.leadName, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        if (!item.assigneeName.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Assignee", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.assigneeName, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = outcomeInput,
                    onValueChange = { outcomeInput = it },
                    label = { Text("Outcome / Completion Notes") },
                    placeholder = { Text("Record call result or next step...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = {
                        val nextCompleted = !task.isCompleted
                        val trimmedOutcome = outcomeInput.trim()
                        pendingConfirmation = PendingCrmUpdate(
                            title = if (nextCompleted) "Confirm Complete Task" else "Confirm Reopen Task",
                            description = "Review task status and outcome before updating CRM.",
                            changes = buildList {
                                add(
                                    CrmFieldChange(
                                        label = "Status",
                                        oldValue = if (task.isCompleted) "Completed" else "Pending",
                                        newValue = if (nextCompleted) "Completed" else "Pending"
                                    )
                                )
                                if (trimmedOutcome != task.outcome.trim()) {
                                    add(
                                        CrmFieldChange(
                                            label = "Outcome",
                                            oldValue = task.outcome.ifBlank { "None" },
                                            newValue = trimmedOutcome.ifBlank { "None" }
                                        )
                                    )
                                }
                            },
                            confirmButtonLabel = "Confirm Update",
                            onConfirm = {
                                viewModel.toggleCrmTask(
                                    taskId = task.id,
                                    completed = nextCompleted,
                                    outcome = trimmedOutcome
                                )
                                onBackClick()
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = CallogShapes.interactive,
                    colors = if (task.isCompleted) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Text(
                        text = if (task.isCompleted) "Reopen Task" else "Complete Task & Save Outcome",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )
}
