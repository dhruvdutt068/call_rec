package com.example.callog.presentation.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.viewmodel.CallViewModel
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.os.Build
import android.os.Environment
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.callog.core.config.CrmNotificationSettings
import com.example.callog.core.diagnostics.DeveloperLogger
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: CallViewModel,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onNavigateToDeveloperDashboard: () -> Unit,
    onBackClick: (() -> Unit)? = null,
    onOpenDrawer: (() -> Unit)? = null,
    onNavigateToCustomContactRingtones: (() -> Unit)? = null,
    onNavigateToRecordingSettings: (() -> Unit)? = null,
    authViewModel: AuthViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val authState by authViewModel.authState.collectAsState()
    val authUiState by authViewModel.uiState.collectAsState()
    val crmSession by authViewModel.crmSession.collectAsState()
    val pendingOrgSwitch by authViewModel.pendingSwitchTarget.collectAsState()
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showCompanySwitcherSheet by remember { mutableStateOf(false) }

    var developerModeClicks by remember { mutableStateOf(0) }
    var showDeveloperPinDialog by remember { mutableStateOf(false) }
    var developerPinInput by remember { mutableStateOf("") }
    val isDeveloperModeActive by viewModel.isDeveloperModeActive.collectAsState()
    val autoLockTimeoutMinutes by viewModel.autoLockTimeoutMinutes.collectAsState()
    val postCallCrmEnabled by viewModel.postCallCrmEnabled.collectAsState()
    val crmNotificationSettings by viewModel.crmNotificationSettings.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    fun checkPostNotificationsGranted(): Boolean {
        val permOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
        return permOk && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    var notificationsGranted by remember { mutableStateOf(checkPostNotificationsGranted()) }
    var exactAlarmsAllowed by remember { mutableStateOf(viewModel.canScheduleExactAlarms()) }

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        notificationsGranted = checkPostNotificationsGranted()
        if (notificationsGranted) {
            viewModel.refreshCrmReminders()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updatedNotifications = checkPostNotificationsGranted()
                val updatedExact = viewModel.canScheduleExactAlarms()
                val exactChanged = updatedExact != exactAlarmsAllowed
                notificationsGranted = updatedNotifications
                exactAlarmsAllowed = updatedExact
                if (exactChanged) {
                    viewModel.refreshCrmReminders()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val physicalPath = try {
                val docId = DocumentsContract.getTreeDocumentId(uri)
                val split = docId.split(":")
                val type = split[0]
                if (split.size > 1) {
                    val relativePath = split[1]
                    if ("primary".equals(type, ignoreCase = true)) {
                        Environment.getExternalStorageDirectory().toString() + "/" + relativePath
                    } else {
                        var sdCardPath: String? = null
                        val externalDirs = context.getExternalFilesDirs(null)
                        for (dir in externalDirs) {
                            if (dir != null) {
                                val path = dir.absolutePath
                                val index = path.indexOf("/Android/data/")
                                if (index != -1) {
                                    val root = path.substring(0, index)
                                    if (!root.contains("emulated")) {
                                        val testFile = File(root, relativePath)
                                        if (testFile.exists() || testFile.isDirectory) {
                                            sdCardPath = testFile.absolutePath
                                            break
                                        }
                                    }
                                }
                            }
                        }
                        sdCardPath ?: uri.toString()
                    }
                } else {
                    uri.toString()
                }
            } catch (e: Exception) {
                Log.e("SettingsScreen", "Failed to resolve tree URI to physical path", e)
                uri.toString()
            }
            
            viewModel.saveCustomRecordingPath(physicalPath)
        }
    }
    
    var showWipeConfirmDialog by remember { mutableStateOf(false) }
    val isSyncing by viewModel.isSyncing.collectAsState()
    
    var showSimWizardDialog by remember { mutableStateOf(false) }
    val activeSims by viewModel.activeSims.collectAsState()
    val selectedSimId by viewModel.selectedSimId.collectAsState()
    val selectedSimSlot by viewModel.selectedSimSlot.collectAsState()
    val selectedSimCarrier by viewModel.selectedSimCarrier.collectAsState()
    val selectedSimDisplayName by viewModel.selectedSimDisplayName.collectAsState()
    val selectedSimPhoneNumber by viewModel.selectedSimPhoneNumber.collectAsState()

    Scaffold(
        topBar = {
            com.example.callog.presentation.components.AllSetTopBar(
                title = "Settings",
                subtitle = "Account, SIM, Recording & Sync",
                onBackClick = onBackClick,
                onMenuClick = if (onBackClick == null) onOpenDrawer else null
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 0. Authenticated Account Section
            val signedInUser = authState as? AuthSessionState.Authenticated
            if (signedInUser != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Account",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    GlassyCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = signedInUser.fullName.ifBlank { signedInUser.email },
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = signedInUser.email,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (signedInUser.roles.isNotEmpty()) {
                                        Text(
                                            text = "Roles: ${signedInUser.roles.joinToString(", ")}",
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                            // Active Organization & Multi-Org Company Switcher
                            val activeOrgDisplayName = signedInUser.activeTenantName?.takeIf { it.isNotBlank() }
                                ?: signedInUser.activeTenantSlug?.takeIf { it.isNotBlank() }
                                ?: signedInUser.activeTenantId?.take(8)?.let { "Company $it" }
                                ?: "Not Assigned"
                            val isSessionPaused = crmSession?.enabled == false

                            if (isSessionPaused) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Company access changed or paused. Reconnect to clear stale data and load your active company.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Button(
                                            onClick = { authViewModel.reconnectActiveOrganization() },
                                            enabled = !authUiState.isSwitchingOrganization,
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Reconnect & Refresh Company Data", fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Business,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Active Company",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = activeOrgDisplayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    val orgMeta = buildList {
                                        if (!signedInUser.activeTenantSlug.isNullOrBlank()) add(signedInUser.activeTenantSlug)
                                        if (signedInUser.organizations.size > 1) add("${signedInUser.organizations.size} companies available")
                                    }.joinToString(" • ")
                                    if (orgMeta.isNotBlank()) {
                                        Text(
                                            text = orgMeta,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (signedInUser.organizations.isEmpty()) {
                                            authViewModel.refreshOrganizations()
                                        }
                                        showCompanySwitcherSheet = true
                                    },
                                    enabled = !authUiState.isSwitchingOrganization,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Switch", fontWeight = FontWeight.SemiBold)
                                }
                            }

                            OutlinedButton(
                                onClick = { showSignOutDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                            ) {
                                Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sign Out", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 1. Theme Configuration
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Preferences",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Brightness4,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("Dark Theme Mode", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                            Text("Force Slate dark aesthetics", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Switch(
                        checked = darkTheme,
                        onCheckedChange = onDarkThemeChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    )
                }
            }
        }

        // 1.15. Post-Call CRM Wrap-Up Hub
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Post-Call CRM Wrap-Up",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(AllSetBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AssignmentTurnedIn,
                                    contentDescription = null,
                                    tint = AllSetLavender,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Show Post-Call CRM Hub", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Open contact CRM & activity wrap-up after every call",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = postCallCrmEnabled,
                            onCheckedChange = { viewModel.setPostCallCrmEnabled(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.primary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        )
                    }

                    if (postCallCrmEnabled) {
                        val canDrawOverlays = remember {
                            mutableStateOf(
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    Settings.canDrawOverlays(context)
                                } else true
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (canDrawOverlays.value) "Auto-Popup Ready (Native Dialer)" else "Enable Auto-Popup for Native Calls",
                                    color = if (canDrawOverlays.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (canDrawOverlays.value) {
                                        "Post-Call CRM opens automatically after system dialer calls"
                                    } else {
                                        "Without overlay permission, a heads-up notification opens Post-Call CRM"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (!canDrawOverlays.value && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        runCatching { context.startActivity(intent) }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Enable", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1.15. Notifications & Reminders (Meetings & Tasks)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Notifications & Reminders",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(start = 4.dp)
            )
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Meeting Reminders toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(AllSetBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Event,
                                    contentDescription = null,
                                    tint = AllSetLavender,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    "Meeting Reminders",
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Alert ${crmNotificationSettings.leadTimeMinutes}m before & at consultation start",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = crmNotificationSettings.meetingRemindersEnabled,
                            onCheckedChange = { viewModel.setMeetingRemindersEnabled(it) }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)

                    // Task Reminders toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(AllSetBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TaskAlt,
                                    contentDescription = null,
                                    tint = AllSetLavender,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    "Task Reminders",
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Alert ${crmNotificationSettings.leadTimeMinutes}m before & at task due time",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = crmNotificationSettings.taskRemindersEnabled,
                            onCheckedChange = { viewModel.setTaskRemindersEnabled(it) }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)

                    // New Assignment Alerts toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(AllSetBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    tint = AllSetLavender,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    "New Assignment Alerts",
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "Notify when new meetings or tasks sync from CRM",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = crmNotificationSettings.newAssignmentAlertsEnabled,
                            onCheckedChange = { viewModel.setNewAssignmentAlertsEnabled(it) }
                        )
                    }

                    if (crmNotificationSettings.anyReminderEnabled) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Pre-Alert Lead Time",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CrmNotificationSettings.ALLOWED_LEAD_TIME_MINUTES.forEach { minutes ->
                                    val label = if (minutes == 60) "1 hr" else "${minutes}m"
                                    FilterChip(
                                        selected = crmNotificationSettings.leadTimeMinutes == minutes,
                                        onClick = { viewModel.setReminderLeadTimeMinutes(minutes) },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }

                    // System Notification Permission status
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (notificationsGranted) "Notifications Enabled" else "Notifications Blocked",
                                color = if (notificationsGranted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (notificationsGranted) {
                                    "AllSet can display meeting and task alerts"
                                } else {
                                    "Allow notifications so reminders appear in the shade"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (!notificationsGranted) {
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                        runCatching { context.startActivity(intent) }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Enable", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // Android 12+ Exact Alarm Permission status
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (exactAlarmsAllowed) "Exact Alarm Timing Active" else "Approximate Reminder Timing",
                                    color = if (exactAlarmsAllowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (exactAlarmsAllowed) {
                                        "Reminders fire on the exact minute even in Doze mode"
                                    } else {
                                        "Allow Alarms & Reminders for exact-minute delivery"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (!exactAlarmsAllowed) {
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        runCatching { context.startActivity(intent) }
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Allow", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1.2. Call Experience (Ringtones & Recording)
        if (onNavigateToCustomContactRingtones != null ||
            onNavigateToRecordingSettings != null
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Call Experience",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                GlassyCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        var hasPrecedingItem = false

                        if (onNavigateToCustomContactRingtones != null) {
                            hasPrecedingItem = true

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigateToCustomContactRingtones() }
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.LibraryMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column {
                                        Text("Custom Contact Ringtones", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                                        Text("Assign individual ringtones & filter by lead status", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        if (onNavigateToRecordingSettings != null) {
                            if (hasPrecedingItem) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigateToRecordingSettings() }
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.GraphicEq,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column {
                                        Text("OEM Call Recording Bridge", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                                        Text("Hardware capability detection & auto-sync setup", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1.5. Business SIM Configuration
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Business SIM Filtering",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SimCard,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text("Filter Calls by SIM", color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold)
                                if (selectedSimId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                    val simLabel = if (selectedSimDisplayName.isNotEmpty()) selectedSimDisplayName else selectedSimCarrier
                                    Text("Selected: $simLabel (SIM ${selectedSimSlot + 1})\n$selectedSimPhoneNumber", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Text("Not configured - Syncing suspended", color = AllSetTheme.colors.danger, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        
                        Button(
                            onClick = { showSimWizardDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("Configure", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }

                }
            }
        }


        // 2b. Device Owner Configuration
        val deviceNumState by viewModel.devicePhoneNumber.collectAsState()
        val deviceOwnerNameState by viewModel.deviceOwnerName.collectAsState()

        var isConfigUnlocked by remember { mutableStateOf(false) }
        var showPasswordDialog by remember { mutableStateOf(false) }
        var passwordInput by remember { mutableStateOf("") }
        var passwordError by remember { mutableStateOf(false) }

        var deviceNumberInput by remember { mutableStateOf("") }
        var deviceOwnerNameInput by remember { mutableStateOf("") }

        LaunchedEffect(deviceNumState, deviceOwnerNameState) {
            deviceNumberInput = deviceNumState
            deviceOwnerNameInput = deviceOwnerNameState
        }

        if (showPasswordDialog) {
            AlertDialog(
                onDismissRequest = {
                    showPasswordDialog = false
                    passwordInput = ""
                    passwordError = false
                },
                title = {
                    Text(
                        text = "Admin Access Required",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Please enter the admin password to unlock device configurations.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = {
                                passwordInput = it
                                passwordError = false
                            },
                            label = {
                                Text(
                                    "Admin Password",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            isError = passwordError,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                focusedLabelColor = MaterialTheme.colorScheme.primary,
                                errorBorderColor = MaterialTheme.colorScheme.error,
                                cursorColor = MaterialTheme.colorScheme.primary
                            ),
                            singleLine = true
                        )
                        if (passwordError) {
                            Text(
                                text = "Incorrect Admin Password",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (passwordInput == "C@11L0gs") {
                                isConfigUnlocked = true
                                showPasswordDialog = false
                                passwordInput = ""
                                passwordError = false
                            } else {
                                passwordError = true
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text("Unlock", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showPasswordDialog = false
                            passwordInput = ""
                            passwordError = false
                        }
                    ) {
                        Text(
                            "Cancel",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                tonalElevation = 6.dp
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Device Configuration",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = "Specify the owner name and phone number of this device to identify and group synced logs in Firestore and local tracebacks. Admin access is required to edit.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )

                    OutlinedTextField(
                        value = deviceNumberInput,
                        onValueChange = { deviceNumberInput = it },
                        readOnly = !isConfigUnlocked,
                        label = { Text("Phone Number of this Device", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = {
                            Icon(
                                imageVector = if (isConfigUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = null,
                                tint = if (isConfigUnlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                            disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            cursorColor = MaterialTheme.colorScheme.primary
                        ),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = deviceOwnerNameInput,
                        onValueChange = { deviceOwnerNameInput = it },
                        readOnly = !isConfigUnlocked,
                        label = { Text("Owner Name of this Device", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                            disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            cursorColor = MaterialTheme.colorScheme.primary
                        ),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isConfigUnlocked) {
                            Button(
                                onClick = { showPasswordDialog = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onBackground
                                )
                            ) {
                                Text("Unlock Settings", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = {
                                    viewModel.saveDevicePhoneNumber(deviceNumberInput.trim())
                                    viewModel.saveDeviceOwnerName(deviceOwnerNameInput.trim())
                                    isConfigUnlocked = false
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onBackground
                                )
                            ) {
                                Text("Save Settings", fontWeight = FontWeight.Bold)
                            }

                            Button(
                                onClick = { isConfigUnlocked = false },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.outlineVariant,
                                    contentColor = MaterialTheme.colorScheme.onBackground
                                )
                            ) {
                                Text("Lock Settings", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        val customPathState by viewModel.customRecordingPath.collectAsState()

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Recording Storage Configuration",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = "In-call recordings are saved directly into a dedicated directory on your phone storage so you can easily access and manage audio files.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = if (customPathState.isNotEmpty()) "Custom Storage Directory:" else "Dedicated Storage Directory (Default):",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = if (customPathState.isNotEmpty()) customPathState else "Internal Storage / Recordings / Callog",
                                color = if (customPathState.isNotEmpty()) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (customPathState.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { viewModel.saveCustomRecordingPath("") },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                ) {
                                    Text("Reset", fontWeight = FontWeight.Bold)
                                }
                            }

                            Button(
                                onClick = { folderPickerLauncher.launch(null) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onBackground
                                )
                            ) {
                                Text(
                                    text = if (customPathState.isNotEmpty()) "Change" else "Customize",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }


        // 5. Developer Diagnostics
        if (isDeveloperModeActive) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Developer Diagnostics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )

                GlassyCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            text = "Access hidden telemetry, synchronization timelines, database logs and system metrics.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )

                        // Auto-Lock Inactivity Setting
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Auto-Lock Environment",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "${autoLockTimeoutMinutes} min idle",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = "Locks preferences & developer tools automatically when not in use.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(1, 3, 5, 10, 15).forEach { minutes ->
                                    val isSelected = autoLockTimeoutMinutes == minutes
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            viewModel.setAutoLockTimeoutMinutes(minutes)
                                            Toast.makeText(context, "Auto-lock set to $minutes min", Toast.LENGTH_SHORT).show()
                                        },
                                        label = { Text("${minutes}m") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = {
                                viewModel.recordDeveloperActivity()
                                onNavigateToDeveloperDashboard()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onBackground
                            )
                        ) {
                            Text("Open Developer Tools", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.setDeveloperModeActive(false)
                                Toast.makeText(context, "Preferences & Tools locked", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = AllSetTheme.colors.warning
                            ),
                            border = BorderStroke(1.dp, AllSetTheme.colors.warning.copy(alpha = 0.4f))
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lock Environment Now", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Version 1.0.0",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (!isDeveloperModeActive) {
                        developerModeClicks++
                        if (developerModeClicks >= 7) {
                            showDeveloperPinDialog = true
                            developerModeClicks = 0
                        }
                    }
                }
        )
    }
    }

    if (showDeveloperPinDialog) {
        AlertDialog(
            onDismissRequest = { showDeveloperPinDialog = false },
            title = { Text("Developer Access", color = MaterialTheme.colorScheme.onBackground) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter developer PIN to access diagnostic tools:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = developerPinInput,
                        onValueChange = { developerPinInput = it },
                        label = { Text("Developer PIN") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (developerPinInput == "9852") {
                            viewModel.setDeveloperModeActive(true)
                            showDeveloperPinDialog = false
                            developerPinInput = ""
                            Toast.makeText(context, "Developer tools unlocked!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Unlock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeveloperPinDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Sign Out", color = MaterialTheme.colorScheme.onBackground) },
            text = {
                Text(
                    "Sign out of your AllSet CRM account? Background Supabase sync will pause until you sign in again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        authViewModel.signOut()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Sign Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showSimWizardDialog) {
        com.example.callog.presentation.components.BusinessSimWizardDialog(
            activeSims = activeSims,
            onSelectSim = { sim ->
                viewModel.saveBusinessSim(sim)
                showSimWizardDialog = false
            },
            onSelectSyncAll = {
                viewModel.saveSyncAll()
                showSimWizardDialog = false
            },
            isSuspendedDueToChange = false,
            onDismiss = { showSimWizardDialog = false }
        )
    }

    val signedInUserForSheet = authState as? AuthSessionState.Authenticated
    if (showCompanySwitcherSheet && signedInUserForSheet != null) {
        com.example.callog.presentation.components.CompanySwitcherBottomSheet(
            organizations = signedInUserForSheet.organizations,
            activeTenantId = signedInUserForSheet.activeTenantId,
            isSwitching = authUiState.isSwitchingOrganization,
            errorMessage = authUiState.errorMessage,
            onSelectOrganization = { org ->
                authViewModel.requestOrganizationSwitch(org) {
                    showCompanySwitcherSheet = false
                }
            },
            onRefresh = { authViewModel.refreshOrganizations() },
            onDismiss = {
                authViewModel.clearMessages()
                showCompanySwitcherSheet = false
            }
        )
    }

    pendingOrgSwitch?.let { pending ->
        com.example.callog.presentation.components.UnsyncedChangesSwitchDialog(
            targetCompanyName = pending.target.name,
            pendingCount = pending.pendingCount,
            onConfirmSwitch = { authViewModel.confirmOrganizationSwitch() },
            onDismiss = { authViewModel.dismissOrganizationSwitch() }
        )
    }
}