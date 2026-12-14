package com.example.callog.presentation.screens.meetings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.callog.domain.model.LeadConsultationWithLead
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

private fun formatConsultationIso(iso: String): String {
    if (iso.isBlank()) return "Unscheduled"
    return iso.take(16).replace("T", " ")
}

private fun buildConsultationIso(dateMillis: Long, hour: Int, minute: Int): String {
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
fun MeetingListScreen(
    onScheduleMeetingClick: () -> Unit,
    onMeetingClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    viewModel: CallViewModel = hiltViewModel()
) {
    val consultations by viewModel.allLeadConsultations.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.crmUpdateFeedback.collect { feedback ->
            snackbarHostState.showSnackbar(
                message = feedback.message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val listContent: @Composable (PaddingValues) -> Unit = { innerPadding ->
        if (consultations.isEmpty()) {
            ExpressiveEmptyState(
                title = "No Scheduled Consultations",
                description = "Schedule client consultations and site visits to keep your sales calendar synced.",
                icon = Icons.Default.Event,
                actionLabel = "Schedule Meeting",
                onActionClick = onScheduleMeetingClick,
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        } else {
            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = AllSetSpacing.bottomBarClearance)
            ) {
                items(consultations, key = { it.consultation.id }) { item ->
                    MeetingCard(
                        item = item,
                        onClick = { onMeetingClick(item.consultation.id.toString()) }
                    )
                }
            }
        }
    }

    if (isEmbedded) {
        listContent(PaddingValues(0.dp))
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                com.example.callog.presentation.components.AllSetTopBar(
                    title = "Meetings & Consultations",
                    onBackClick = onBackClick
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = onScheduleMeetingClick,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = CallogShapes.cardShape
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Schedule Meeting")
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            content = listContent
        )
    }
}

@Composable
private fun MeetingCard(
    item: LeadConsultationWithLead,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val meeting = item.consultation
    GlassyCard(
        modifier = modifier,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CallogShapes.badgeShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${meeting.mode.replaceFirstChar { it.uppercase() }} Consultation • ${meeting.status.uppercase()}",
                    style = CallogTypography.entityName,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${formatConsultationIso(meeting.scheduledAt)} (${meeting.durationMinutes}m)",
                    style = CallogTypography.denseData,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!item.leadName.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append("Lead: ${item.leadName}")
                            if (!item.consultantName.isNullOrBlank()) append(" • ${item.consultantName}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (meeting.outcome.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Outcome: ${meeting.outcome}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CallogSemanticColors.SyncSuccess,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleMeetingScreen(
    initialContactId: String?,
    viewModel: CallViewModel,
    onBackClick: () -> Unit,
    onMeetingScheduled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val leadSummaries by viewModel.leadMasterSummaries.collectAsState()
    val crmLookups by viewModel.crmLookups.collectAsState()
    val contacts by viewModel.contacts.collectAsState()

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

    val defaultCal = remember {
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 11)
            set(Calendar.MINUTE, 0)
        }
    }
    var selectedDateMillis by remember { mutableStateOf(defaultCal.timeInMillis) }
    var selectedHour by remember { mutableStateOf(11) }
    var selectedMinute by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf("30") }
    var mode by remember { mutableStateOf("office") }
    var location by remember { mutableStateOf("") }
    var selectedConsultantId by remember { mutableStateOf<String?>(null) }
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
                        text = "Schedule Consultation",
                        style = CallogTypography.sectionTitle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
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
            Text("Linked CRM Lead", style = CallogTypography.sectionTitle, color = MaterialTheme.colorScheme.onSurface)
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
                    text = "No CRM leads found yet. Create or sync a lead first.",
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
                    shape = CallogShapes.inputShape
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    visibleLeads.forEach { summary ->
                        FilterChip(
                            selected = selectedLeadId == summary.lead.id,
                            onClick = { selectedLeadId = summary.lead.id },
                            label = { Text(summary.lead.leadName?.ifBlank { null } ?: "Lead #${summary.lead.id}") }
                        )
                    }
                }
            }

            Text("Mode", style = CallogTypography.sectionTitle, color = MaterialTheme.colorScheme.onSurface)
            val modes = listOf("office", "video", "phone", "site")
            ExpressiveSegmentedButtonGroup(
                items = modes.map { ExpressiveSegmentedButtonItem(key = it, label = it.replaceFirstChar { c -> c.uppercase() }) },
                selectedKey = mode,
                onItemSelected = { mode = it }
            )

            Text("Date & Time", style = CallogTypography.sectionTitle, color = MaterialTheme.colorScheme.onSurface)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(displayDate)
                }
                OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.weight(0.7f)) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(displayTime)
                }
            }

            val parsedDuration = duration.toIntOrNull()
            val durationError = if (parsedDuration == null || parsedDuration !in 5..480) {
                "Duration must be between 5 and 480 minutes."
            } else null

            val scheduledMillis = remember(selectedDateMillis, selectedHour, selectedMinute) {
                Calendar.getInstance().apply {
                    timeInMillis = selectedDateMillis
                    set(Calendar.HOUR_OF_DAY, selectedHour)
                    set(Calendar.MINUTE, selectedMinute)
                    set(Calendar.SECOND, 0)
                }.timeInMillis
            }
            val isInPast = scheduledMillis < System.currentTimeMillis() - 60_000L
            if (isInPast) {
                Text(
                    text = "Warning: Selected time is in the past.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            OutlinedTextField(
                value = duration,
                onValueChange = { duration = it.filter { ch -> ch.isDigit() }.take(3) },
                label = { Text("Duration (5–480 minutes)") },
                isError = durationError != null,
                supportingText = durationError?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth(),
                shape = CallogShapes.inputShape,
                singleLine = true
            )

            OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("Location or Meeting Link") },
                placeholder = { Text("e.g., Office / Google Meet URL / Project Site") },
                modifier = Modifier.fillMaxWidth(),
                shape = CallogShapes.inputShape,
                singleLine = true
            )

            if (crmLookups.teamMembers.isNotEmpty()) {
                Text("Consultant", style = CallogTypography.sectionTitle, color = MaterialTheme.colorScheme.onSurface)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    crmLookups.teamMembers.forEach { member ->
                        FilterChip(
                            selected = selectedConsultantId == member.id,
                            onClick = { selectedConsultantId = if (selectedConsultantId == member.id) null else member.id },
                            label = { Text(member.name) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    val targetLeadId = selectedLeadId ?: return@Button
                    val scheduledIso = buildConsultationIso(selectedDateMillis, selectedHour, selectedMinute)
                    val durationMins = duration.toIntOrNull() ?: 30
                    val trimmedLocation = location.trim()
                    val leadLabel = leadSummaries.find { it.lead.id == targetLeadId }?.lead?.leadName?.ifBlank { null }
                        ?: "Lead #$targetLeadId"
                    val consultantLabel = crmLookups.teamMembers.find { it.id == selectedConsultantId }?.name
                    pendingConfirmation = PendingCrmUpdate(
                        title = "Confirm Schedule Consultation",
                        description = "Review consultation details before saving to CRM.",
                        changes = buildList {
                            add(CrmFieldChange("Linked Lead", newValue = leadLabel))
                            add(CrmFieldChange("Mode", newValue = mode.replaceFirstChar { it.uppercase() }))
                            add(CrmFieldChange("Date & Time", newValue = "$displayDate, $displayTime ($durationMins min)"))
                            if (trimmedLocation.isNotBlank()) add(CrmFieldChange("Location / Link", newValue = trimmedLocation))
                            if (!consultantLabel.isNullOrBlank()) add(CrmFieldChange("Consultant", newValue = consultantLabel))
                        },
                        confirmButtonLabel = "Confirm Schedule",
                        onConfirm = {
                            viewModel.scheduleCrmConsultation(
                                leadId = targetLeadId,
                                scheduledAtIso = scheduledIso,
                                durationMinutes = durationMins,
                                mode = mode,
                                location = trimmedLocation,
                                consultantId = selectedConsultantId,
                                onDone = onMeetingScheduled
                            )
                        }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                enabled = selectedLeadId != null && durationError == null,
                shape = CallogShapes.buttonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Schedule Consultation", style = CallogTypography.sectionTitle)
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
fun MeetingDetailsScreen(
    meetingId: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CallViewModel = hiltViewModel()
) {
    val numericId = meetingId.toLongOrNull()
    val loadState by remember(numericId) {
        viewModel.observeMeetingDetailsState(numericId)
    }.collectAsState(initial = CallViewModel.CrmItemLoadState.Loading)
    val item = (loadState as? CallViewModel.CrmItemLoadState.Loaded)?.item

    var statusChoice by remember(item?.consultation?.id) { mutableStateOf(item?.consultation?.status ?: "scheduled") }
    var outcomeInput by remember(item?.consultation?.id) { mutableStateOf(item?.consultation?.outcome ?: "") }
    var pendingConfirmation by remember { mutableStateOf<PendingCrmUpdate?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Consultation Details",
                        style = CallogTypography.sectionTitle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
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
                Text(
                    text = "Consultation not found",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val meeting = item.consultation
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
                            text = "${meeting.mode.replaceFirstChar { it.uppercase() }} Consultation",
                            style = CallogTypography.heroTitle,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${formatConsultationIso(meeting.scheduledAt)} (${meeting.durationMinutes} min)",
                            style = CallogTypography.denseData,
                            color = MaterialTheme.colorScheme.primary
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        if (meeting.location.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Location / Link", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(meeting.location, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }

                        if (!item.leadName.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Lead", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.leadName, style = CallogTypography.entityName, color = MaterialTheme.colorScheme.secondary)
                            }
                        }

                        if (!item.consultantName.isNullOrBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Consultant", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(item.consultantName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }

                Text("Status", style = CallogTypography.sectionTitle, color = MaterialTheme.colorScheme.onSurface)
                val statuses = listOf("scheduled", "completed", "cancelled", "no_show")
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    statuses.forEach { st ->
                        FilterChip(
                            selected = statusChoice == st,
                            onClick = { statusChoice = st },
                            label = { Text(st.replace("_", " ").replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }

                OutlinedTextField(
                    value = outcomeInput,
                    onValueChange = { outcomeInput = it },
                    label = { Text("Consultation Outcome / Feedback") },
                    placeholder = { Text("Record client feedback, shortlisted units, or next step...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                Spacer(modifier = Modifier.weight(1f))

                Button(
                    onClick = {
                        val trimmedOutcome = outcomeInput.trim()
                        val changes = buildList {
                            if (statusChoice != meeting.status) {
                                add(
                                    CrmFieldChange(
                                        label = "Status",
                                        oldValue = meeting.status.replace("_", " ").replaceFirstChar { it.uppercase() },
                                        newValue = statusChoice.replace("_", " ").replaceFirstChar { it.uppercase() }
                                    )
                                )
                            }
                            if (trimmedOutcome != meeting.outcome.trim()) {
                                add(
                                    CrmFieldChange(
                                        label = "Outcome / Feedback",
                                        oldValue = meeting.outcome.ifBlank { "None" },
                                        newValue = trimmedOutcome.ifBlank { "None" }
                                    )
                                )
                            }
                            if (isEmpty()) {
                                add(
                                    CrmFieldChange(
                                        label = "Status",
                                        newValue = statusChoice.replace("_", " ").replaceFirstChar { it.uppercase() }
                                    )
                                )
                            }
                        }
                        pendingConfirmation = PendingCrmUpdate(
                            title = "Confirm Consultation Update",
                            description = "Review consultation status and outcome before saving to CRM.",
                            changes = changes,
                            confirmButtonLabel = "Confirm Save",
                            onConfirm = {
                                viewModel.updateCrmConsultationOutcome(meeting.id, statusChoice, trimmedOutcome)
                                onBackClick()
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = CallogShapes.buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("Save Outcome", style = CallogTypography.sectionTitle)
                }
            }
        }
    }

    CrmUpdateConfirmationDialog(
        pending = pendingConfirmation,
        onDismiss = { pendingConfirmation = null }
    )
}
