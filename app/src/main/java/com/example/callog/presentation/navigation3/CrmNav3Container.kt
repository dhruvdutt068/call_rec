package com.example.callog.presentation.navigation3

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.callog.core.telecom.TelecomRoleHelper
import com.example.callog.di.TelecomEntryPoint
import com.example.callog.presentation.components.CallogBottomNavigation
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.screens.analytics.AnalyticsScreen
import com.example.callog.presentation.screens.contacts.ContactDetailsScreen
import com.example.callog.presentation.screens.contacts.ContactsScreen
import com.example.callog.presentation.screens.developer.CallSimulatorScreen
import com.example.callog.presentation.screens.developer.SyncLogsScreen
import com.example.callog.presentation.screens.dialer.DialerScreen
import com.example.callog.presentation.screens.logs.CallLogsScreen
import com.example.callog.presentation.screens.meetings.MeetingDetailsScreen
import com.example.callog.presentation.screens.meetings.MeetingListScreen
import com.example.callog.presentation.screens.meetings.ScheduleMeetingScreen
import com.example.callog.presentation.screens.recordings.RecordingManagerScreen
import com.example.callog.presentation.screens.settings.CrmRingtoneSettingsScreen
import com.example.callog.presentation.screens.settings.SettingsScreen
import com.example.callog.presentation.screens.tasks.CreateTaskScreen
import com.example.callog.presentation.screens.tasks.TaskDetailsScreen
import com.example.callog.presentation.screens.tasks.TaskListScreen
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.CallViewModel
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

enum class CrmBottomTab(
    val title: String,
    val icon: ImageVector
) {
    CONTACTS("Contacts", Icons.Default.People),
    DIALER("Dialer", Icons.Default.Dialpad),
    CALL_LOGS("Call Logs", Icons.Default.History),
    RECORDINGS("Recordings", Icons.Default.GraphicEq),
    SETTINGS("Settings", Icons.Default.Settings)
}

/**
 * Top-level Client Navigation container with multi-backstack state and slide-out Menu Drawer:
 * 1. Dialer (Default screen: unified Recent Call Logs & Dialpad workspace)
 * 2. Contacts (Global CRM & local phonebook)
 * 3. Recordings (Audio vault with inline player)
 * 4. Settings (Preferences & tools)
 * + Center Action FAB with Quick Actions menu (Add Contact, Create Task, Schedule Meeting, Log Call)
 */
@Composable
fun CrmNav3Container(
    callViewModel: CallViewModel,
    analyticsViewModel: AnalyticsViewModel,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onCallClick: (Long) -> Unit,
    onNavigateToDeveloperDashboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val telecomEntryPoint = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, TelecomEntryPoint::class.java)
    }
    val ringtoneRepository = remember(telecomEntryPoint) {
        telecomEntryPoint.ringtoneRepository()
    }
    val oemDetector = remember(telecomEntryPoint) {
        telecomEntryPoint.oemCapabilityDetector()
    }
    val recordingScanner = remember(telecomEntryPoint) {
        telecomEntryPoint.recordingScanner()
    }

    var isDefaultDialer by remember { mutableStateOf(TelecomRoleHelper.isDefaultDialer(context)) }
    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultDialer = TelecomRoleHelper.isDefaultDialer(context)
    }

    val activeSims by callViewModel.activeSims.collectAsState()
    val isSyncing by callViewModel.isSyncing.collectAsState()
    val isDeveloperModeActive by callViewModel.isDeveloperModeActive.collectAsState()
    val autoLockTimeoutMinutes by callViewModel.autoLockTimeoutMinutes.collectAsState()

    var showDeveloperPinDialog by remember { mutableStateOf(false) }
    var pendingDestination by remember { mutableStateOf<Nav3Key?>(null) }
    var isOpeningDeveloperDashboard by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    val tabRoots = remember {
        mapOf<CrmBottomTab, Nav3Key>(
            CrmBottomTab.CONTACTS to Nav3Key.Contacts.ContactList,
            CrmBottomTab.DIALER to Nav3Key.CrmTab.Dialer,
            CrmBottomTab.CALL_LOGS to Nav3Key.CrmTab.CallLogs,
            CrmBottomTab.RECORDINGS to Nav3Key.CrmTab.Recordings,
            CrmBottomTab.SETTINGS to Nav3Key.CrmTab.Settings
        )
    }

    val multiStack = rememberNav3MultiBackStack(
        initialTab = CrmBottomTab.DIALER,
        tabRoots = tabRoots
    )

    // Land directly on Lead CRM (CRM Workspace) when entering the main app
    var hasLandedOnLeadCrm by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!hasLandedOnLeadCrm && callViewModel.pendingNavigationKey.value == null) {
            hasLandedOnLeadCrm = true
            multiStack.navigate(Nav3Key.CrmTab.Dashboard)
        }
    }

    // Deep link auto-routing from InCallActivity or external Intents
    val pendingNavKey by callViewModel.pendingNavigationKey.collectAsState()
    LaunchedEffect(pendingNavKey) {
        pendingNavKey?.let { key ->
            when (key) {
                is Nav3Key.Contacts.ContactDetails, is Nav3Key.Contacts.DeviceContactDetails -> {
                    multiStack.selectTab(CrmBottomTab.CONTACTS)
                }

                is Nav3Key.Task.TaskList, is Nav3Key.Task.CreateTask, is Nav3Key.Task.TaskDetails -> {
                    // Task sub-routes
                }

                is Nav3Key.Meeting.MeetingList, is Nav3Key.Meeting.ScheduleMeeting, is Nav3Key.Meeting.MeetingDetails -> {
                    // Meeting sub-routes
                }

                else -> {}
            }
            multiStack.navigate(key)
            callViewModel.consumePendingNavigationKey()
        }
    }

    val openDrawer: () -> Unit = {
        if (isDeveloperModeActive) {
            callViewModel.recordDeveloperActivity()
        }
        coroutineScope.launch { drawerState.open() }
    }
    val closeDrawer: () -> Unit = {
        coroutineScope.launch { drawerState.close() }
    }

    val navigateOrPromptPin: (destination: Nav3Key?, isDev: Boolean) -> Unit = { dest, isDev ->
        if (isDeveloperModeActive) {
            callViewModel.recordDeveloperActivity()
            closeDrawer()
            if (isDev) {
                onNavigateToDeveloperDashboard()
            } else if (dest != null) {
                multiStack.navigate(dest)
            }
        } else {
            pendingDestination = dest
            isOpeningDeveloperDashboard = isDev
            pinInput = ""
            pinError = false
            showDeveloperPinDialog = true
        }
    }

    // BackHandler: If drawer is open, close it; otherwise pop active tab stack; fallback to DIALER.
    BackHandler(enabled = true) {
        if (drawerState.isOpen) {
            closeDrawer()
        } else if (!multiStack.pop()) {
            if (multiStack.selectedTab != CrmBottomTab.DIALER) {
                multiStack.selectTab(CrmBottomTab.DIALER)
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            val deviceOwnerName by callViewModel.deviceOwnerName.collectAsState()
            val devicePhoneNumber by callViewModel.devicePhoneNumber.collectAsState()

            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(300.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        // 1. Clean Executive Brand Header
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    brush = Brush.linearGradient(
                                        colors = listOf(AllSetBlue, Color(0xFF6366F1))
                                    ),
                                    shape = RoundedCornerShape(16.dp)
                                )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhoneInTalk,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "AllSet CRM",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = deviceOwnerName.ifBlank { "Sales Call Workspace" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.88f)
                                        )
                                    }
                                }

                                if (devicePhoneNumber.isNotBlank()) {
                                    Text(
                                        text = devicePhoneNumber,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.78f)
                                    )
                                }
                            }
                        }

                        // 2. Compact Default Phone App prompt (shown only when not set)
                        if (!isDefaultDialer) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Amber500.copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Amber500.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PhoneInTalk,
                                            contentDescription = null,
                                            tint = Amber500,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Set Default Phone App",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            val intent = TelecomRoleHelper.createRequestDialerRoleIntent(context)
                                            if (intent != null) {
                                                roleLauncher.launch(intent)
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            "Enable",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Amber500
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        // 3. Focused CRM Workspace Menu (non-redundant screens only)
                        Text(
                            text = "WORKSPACE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.BusinessCenter, contentDescription = null) },
                            label = { Text("Leads Master & CRM", fontWeight = FontWeight.SemiBold) },
                            selected = multiStack.currentKey == Nav3Key.CrmTab.Dashboard,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.Dashboard)
                                closeDrawer()
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Analytics, contentDescription = null) },
                            label = { Text("Analytics & Reports", fontWeight = FontWeight.Medium) },
                            selected = multiStack.currentKey == Nav3Key.CrmTab.Analytics,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.Analytics)
                                closeDrawer()
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.TaskAlt, contentDescription = null) },
                            label = { Text("Tasks & Follow-ups", fontWeight = FontWeight.Medium) },
                            selected = multiStack.currentKey == Nav3Key.Task.TaskList,
                            onClick = {
                                multiStack.navigate(Nav3Key.Task.TaskList)
                                closeDrawer()
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Event, contentDescription = null) },
                            label = { Text("Meetings & Schedule", fontWeight = FontWeight.Medium) },
                            selected = multiStack.currentKey == Nav3Key.Meeting.MeetingList,
                            onClick = {
                                multiStack.navigate(Nav3Key.Meeting.MeetingList)
                                closeDrawer()
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }

                    // 4. Clean Drawer Footer
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        FilledTonalButton(
                            onClick = {
                                callViewModel.syncLogs()
                                closeDrawer()
                            },
                            enabled = !isSyncing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Syncing...", fontWeight = FontWeight.SemiBold)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CloudSync,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Sync Cloud Data", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Text(
                            text = "AllSet CRM • v1.0.0",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                val hideBottomBar = multiStack.currentKey is Nav3Key.Contacts.ContactDetails ||
                    multiStack.currentKey is Nav3Key.Contacts.DeviceContactDetails
                if (!hideBottomBar) {
                    CallogBottomNavigation(
                        selectedTab = multiStack.selectedTab,
                        onTabSelected = { tab ->
                            multiStack.selectTab(tab, popToRootIfSelected = true)
                        },
                        onAddContact = {
                            multiStack.selectTab(CrmBottomTab.CONTACTS, popToRootIfSelected = true)
                        },
                        onCreateTask = {
                            multiStack.navigate(Nav3Key.Task.CreateTask())
                        },
                        onScheduleMeeting = {
                            multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting())
                        },
                        onLogCall = {
                            multiStack.selectTab(CrmBottomTab.DIALER, popToRootIfSelected = true)
                        },
                        onOpenLeadsMaster = {
                            multiStack.navigate(Nav3Key.CrmTab.Dashboard)
                        }
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            val tabModifier = modifier.padding(innerPadding)

            Nav3Display(
                backStack = multiStack.currentStack,
                modifier = tabModifier,
                enableBackHandler = false // Outer handler manages multi-tab fallback
            ) { key ->
                when (key) {
                    // --- 0. CRM Leads Master Hub (Pipeline, Tasks, Meetings, Overview) ---
                    is Nav3Key.CrmTab.Dashboard -> {
                        com.example.callog.presentation.screens.crm.CrmHubScreen(
                            callViewModel = callViewModel,
                            analyticsViewModel = analyticsViewModel,
                            onViewAllLogsClick = {
                                multiStack.selectTab(CrmBottomTab.DIALER, popToRootIfSelected = false)
                                multiStack.navigate(Nav3Key.CrmTab.CallLogs)
                            },
                            onCallClick = onCallClick,
                            onCreateTaskClick = {
                                multiStack.navigate(Nav3Key.Task.CreateTask())
                            },
                            onTaskClick = { taskId ->
                                multiStack.navigate(Nav3Key.Task.TaskDetails(taskId = taskId))
                            },
                            onScheduleMeetingClick = {
                                multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting())
                            },
                            onMeetingClick = { meetingId ->
                                multiStack.navigate(Nav3Key.Meeting.MeetingDetails(meetingId = meetingId))
                            },
                            onContactClick = { contactId ->
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = contactId))
                            },
                            onMenuClick = openDrawer
                        )
                    }

                    // --- 1. Dialer Screen ---
                    is Nav3Key.CrmTab.Dialer -> {
                        DialerScreen(
                            onCallClick = onCallClick,
                            onNavigateToContact = { contactId ->
                                multiStack.selectTab(CrmBottomTab.CONTACTS)
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = contactId))
                            },
                            onMenuClick = openDrawer
                        )
                    }

                    // --- 2. Call Logs Screen ---
                    is Nav3Key.CrmTab.CallLogs, is Nav3Key.CrmTab.Calls -> {
                        CallLogsScreen(
                            viewModel = callViewModel,
                            onCallClick = onCallClick,
                            onBackClick = null,
                            onMenuClick = openDrawer
                        )
                    }

                    // --- 3. Contacts Screen (Global Supabase & Local) ---
                    is Nav3Key.Contacts.ContactList -> {
                        ContactsScreen(
                            viewModel = callViewModel,
                            onContactClick = { canonicalId ->
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = canonicalId))
                            },
                            onDeviceContactClick = { androidContactId ->
                                multiStack.navigate(Nav3Key.Contacts.DeviceContactDetails(androidContactId = androidContactId))
                            },
                            onMenuClick = openDrawer
                        )
                    }

                    is Nav3Key.Contacts.ContactDetails -> {
                        ContactDetailsScreen(
                            contactId = key.contactId,
                            viewModel = callViewModel,
                            onBackClick = { multiStack.pop() },
                            onScheduleMeetingClick = { targetId ->
                                multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting(initialContactId = targetId))
                            },
                            onCreateTaskClick = { targetId ->
                                multiStack.navigate(Nav3Key.Task.CreateTask(initialContactId = targetId))
                            }
                        )
                    }

                    is Nav3Key.Contacts.DeviceContactDetails -> {
                        val entryPoint = remember(context) {
                            dagger.hilt.android.EntryPointAccessors.fromApplication(
                                context.applicationContext,
                                com.example.callog.di.ContactsDirectoryEntryPoint::class.java
                            )
                        }
                        com.example.callog.presentation.screens.contacts.DeviceContactDetailsScreen(
                            androidContactId = key.androidContactId,
                            deviceContactsRepository = entryPoint.deviceContactsRepository(),
                            personRepository = entryPoint.personRepository(),
                            contactRingtoneCoordinator = entryPoint.contactRingtoneCoordinator(),
                            onBackClick = { multiStack.pop() },
                            onNavigateToCloudProfile = { personId ->
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = personId))
                            }
                        )
                    }

                    // --- 4. Recording List Screen ---
                    is Nav3Key.CrmTab.Recordings -> {
                        RecordingManagerScreen(
                            viewModel = callViewModel,
                            onCallClick = onCallClick,
                            onMenuClick = openDrawer
                        )
                    }


                    // --- 6. Analytics Standalone Screen ---
                    is Nav3Key.CrmTab.Analytics -> {
                        AnalyticsScreen(
                            viewModel = analyticsViewModel,
                            onBackClick = { multiStack.pop() },
                            onMenuClick = openDrawer
                        )
                    }

                    // --- 7. CRM Ringtone Policy Settings Screen ---
                    is Nav3Key.CrmTab.RingtoneSettings -> {
                        CrmRingtoneSettingsScreen(
                            ringtoneRepository = ringtoneRepository,
                            onBackClick = { multiStack.pop() },
                            onMenuClick = openDrawer,
                            onNavigateToCustomContactRingtones = {
                                multiStack.navigate(Nav3Key.CrmTab.CustomContactRingtones)
                            }
                        )
                    }

                    // --- 7.2 Custom Contact Ringtones Screen ---
                    is Nav3Key.CrmTab.CustomContactRingtones -> {
                        val contactsEntryPoint = remember(context) {
                            EntryPointAccessors.fromApplication(
                                context.applicationContext,
                                com.example.callog.di.ContactsDirectoryEntryPoint::class.java
                            )
                        }
                        com.example.callog.presentation.screens.settings.CustomContactRingtonesScreen(
                            deviceContactsRepository = contactsEntryPoint.deviceContactsRepository(),
                            contactRingtoneCoordinator = contactsEntryPoint.contactRingtoneCoordinator(),
                            onBackClick = { multiStack.pop() },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // --- 7.5 OEM Recording Setup Screen ---
                    is Nav3Key.CrmTab.RecordingSettings -> {
                        com.example.callog.presentation.screens.settings.RecordingSettingsScreen(
                            oemDetector = oemDetector,
                            recordingScanner = recordingScanner,
                            onBackClick = { multiStack.pop() }
                        )
                    }

                    // --- 8. Settings Screen ---
                    is Nav3Key.CrmTab.Settings -> {
                        SettingsScreen(
                            viewModel = callViewModel,
                            darkTheme = darkTheme,
                            onDarkThemeChange = onDarkThemeChange,
                            onNavigateToDeveloperDashboard = onNavigateToDeveloperDashboard,
                            onNavigateToRingtoneSettings = {
                                multiStack.navigate(Nav3Key.CrmTab.RingtoneSettings)
                            },
                            onNavigateToCustomContactRingtones = {
                                multiStack.navigate(Nav3Key.CrmTab.CustomContactRingtones)
                            },
                            onNavigateToRecordingSettings = {
                                multiStack.navigate(Nav3Key.CrmTab.RecordingSettings)
                            }
                        )
                    }

                    // --- Task Sub-Flows ---
                    is Nav3Key.Task.TaskList -> {
                        TaskListScreen(
                            onCreateTaskClick = { multiStack.navigate(Nav3Key.Task.CreateTask()) },
                            onTaskClick = { taskId -> multiStack.navigate(Nav3Key.Task.TaskDetails(taskId = taskId)) },
                            viewModel = callViewModel
                        )
                    }

                    is Nav3Key.Task.CreateTask -> {
                        CreateTaskScreen(
                            initialContactId = key.initialContactId,
                            viewModel = callViewModel,
                            onBackClick = { multiStack.pop() },
                            onTaskCreated = { multiStack.pop() }
                        )
                    }

                    is Nav3Key.Task.TaskDetails -> {
                        TaskDetailsScreen(
                            taskId = key.taskId,
                            onBackClick = { multiStack.pop() },
                            viewModel = callViewModel
                        )
                    }

                    // --- Meeting Sub-Flows ---
                    is Nav3Key.Meeting.MeetingList -> {
                        MeetingListScreen(
                            onScheduleMeetingClick = { multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting()) },
                            onMeetingClick = { meetingId -> multiStack.navigate(Nav3Key.Meeting.MeetingDetails(meetingId = meetingId)) },
                            viewModel = callViewModel
                        )
                    }

                    is Nav3Key.Meeting.ScheduleMeeting -> {
                        ScheduleMeetingScreen(
                            initialContactId = key.initialContactId,
                            viewModel = callViewModel,
                            onBackClick = { multiStack.pop() },
                            onMeetingScheduled = { multiStack.pop() }
                        )
                    }

                    is Nav3Key.Meeting.MeetingDetails -> {
                        MeetingDetailsScreen(
                            meetingId = key.meetingId,
                            onBackClick = { multiStack.pop() },
                            viewModel = callViewModel
                        )
                    }

                    // --- Developer Logs Flow ---
                    is Nav3Key.CrmTab.DeveloperLogs -> {
                        SyncLogsScreen(
                            viewModel = callViewModel,
                            onBackClick = { multiStack.pop() }
                        )
                    }


                    else -> {
                        Box(modifier = Modifier.padding(innerPadding)) {
                            Text("Unknown Destination: $key")
                        }
                    }
                }
            }
        }
    }

    if (showDeveloperPinDialog) {
        AlertDialog(
            onDismissRequest = {
                showDeveloperPinDialog = false
                pendingDestination = null
                isOpeningDeveloperDashboard = false
                pinInput = ""
                pinError = false
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Amber500,
                        modifier = Modifier.size(22.dp)
                    )
                    Text("Developer Authentication", color = Slate50, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Preferences & Tools are locked in this environment. Enter developer PIN to access:",
                        color = Slate300,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            if (it.length <= 6) {
                                pinInput = it
                                pinError = false
                            }
                        },
                        label = { Text("Developer PIN") },
                        singleLine = true,
                        isError = pinError,
                        supportingText = if (pinError) {
                            { Text("Incorrect developer PIN", color = Red500) }
                        } else null,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Teal400,
                            unfocusedBorderColor = Slate600,
                            focusedTextColor = Slate50,
                            unfocusedTextColor = Slate100,
                            cursorColor = Teal400
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pinInput == "9852") {
                            callViewModel.setDeveloperModeActive(true)
                            showDeveloperPinDialog = false
                            android.widget.Toast.makeText(
                                context,
                                "Preferences & Tools unlocked! (Auto-locks after ${autoLockTimeoutMinutes}m idle)",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            closeDrawer()
                            if (isOpeningDeveloperDashboard) {
                                onNavigateToDeveloperDashboard()
                            } else if (pendingDestination != null) {
                                multiStack.navigate(pendingDestination!!)
                            }
                            pendingDestination = null
                            isOpeningDeveloperDashboard = false
                            pinInput = ""
                            pinError = false
                        } else {
                            pinError = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Teal500)
                ) {
                    Text("Unlock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDeveloperPinDialog = false
                    pendingDestination = null
                    isOpeningDeveloperDashboard = false
                    pinInput = ""
                    pinError = false
                }) {
                    Text("Cancel", color = Slate400)
                }
            },
            containerColor = Slate900,
            shape = RoundedCornerShape(16.dp)
        )
    }
}
