package com.example.callog.presentation.screens.contacts

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.components.CustomRingtoneCard
import com.example.callog.presentation.components.ExpressiveEmptyState
import com.example.callog.presentation.components.ExpressiveLoadingView
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.components.UnsavedChangesLeaveDialog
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
    val ringtoneState by detailsViewModel.ringtoneState.collectAsState()

    var pendingRingtoneAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val writeContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingRingtoneAction?.invoke()
        } else {
            Toast.makeText(
                context,
                "WRITE_CONTACTS permission is required to save custom contact ringtones.",
                Toast.LENGTH_SHORT
            ).show()
        }
        pendingRingtoneAction = null
    }

    fun applyContactRingtone(uriString: String?) {
        if (uriString != null) {
            detailsViewModel.assignCustomRingtone(uriString) {
                pendingRingtoneAction = { applyContactRingtone(uriString) }
                writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
            }
        } else {
            detailsViewModel.resetCustomRingtone {
                pendingRingtoneAction = { applyContactRingtone(null) }
                writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
            }
        }
    }

    val systemRingtonePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            applyContactRingtone(pickedUri?.toString())
        }
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            applyContactRingtone(uri.toString())
        }
    }

    var hasUnsavedMasterDraft by remember { mutableStateOf(false) }
    var showUnsavedLeaveDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        detailsViewModel.updateFeedback.collect { feedback ->
            snackbarHostState.showSnackbar(
                message = feedback.message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val handleBackNavigation: () -> Unit = {
        if (hasUnsavedMasterDraft) {
            showUnsavedLeaveDialog = true
        } else {
            onBackClick()
        }
    }

    BackHandler(enabled = hasUnsavedMasterDraft) {
        showUnsavedLeaveDialog = true
    }

    LaunchedEffect(contactId) {
        detailsViewModel.loadContact(contactId)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                        onClick = handleBackNavigation,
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

                    // 1.5. Custom Contact Ringtone Card
                    item {
                        CustomRingtoneCard(
                            ringtoneTitle = ringtoneState.ringtoneTitle,
                            ringtoneUri = ringtoneState.ringtoneUri,
                            hasCustomRingtone = ringtoneState.hasCustomRingtone,
                            isLinkedToDeviceContact = ringtoneState.isLinkedToDeviceContact,
                            canAssign = primaryPhone.isNotBlank(),
                            isBusy = ringtoneState.isBusy,
                            onPickSystemRingtone = {
                                val existingUri = ringtoneState.ringtoneUri?.let { Uri.parse(it) }
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                }
                                systemRingtonePicker.launch(intent)
                            },
                            onPickAudioFile = {
                                audioFilePicker.launch(arrayOf("audio/*"))
                            },
                            onResetDefault = {
                                applyContactRingtone(null)
                            }
                        )
                    }

                    // 2. Enterprise `leads_master` 360° CRM Section
                    item {
                        LeadMasterProfileSection(
                            profile = masterProfile,
                            lookups = crmLookups,
                            contactName = contact.name,
                            contactPhone = primaryPhone,
                            onConvertToLead = { detailsViewModel.convertContactToCrmLead() },
                            onApplyLeadDraft = { detailsViewModel.applyMasterLeadDraft(it) },
                            onOwnersUpdated = { pre, sales -> detailsViewModel.updateMasterOwners(pre, sales) },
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
                            },
                            onUnsavedChangesChanged = { hasUnsavedMasterDraft = it }
                        )
                    }

                    // 3. Contact Information Card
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

                    // 4. Cross-Device Aliases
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

    UnsavedChangesLeaveDialog(
        visible = showUnsavedLeaveDialog,
        onStay = { showUnsavedLeaveDialog = false },
        onDiscardAndLeave = {
            showUnsavedLeaveDialog = false
            hasUnsavedMasterDraft = false
            onBackClick()
        }
    )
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
