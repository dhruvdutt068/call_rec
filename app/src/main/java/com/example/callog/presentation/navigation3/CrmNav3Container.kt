package com.example.callog.presentation.navigation3

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.callog.di.TelecomEntryPoint
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.components.AllSetQuickActionsSheet
import com.example.callog.presentation.components.CallogBottomNavigation
import com.example.callog.presentation.components.CompanySwitcherBottomSheet
import com.example.callog.presentation.components.DrawerCompanySwitcherCard
import com.example.callog.presentation.components.UnsyncedChangesSwitchDialog
import com.example.callog.presentation.screens.analytics.AnalyticsScreen
import com.example.callog.presentation.screens.contacts.ContactDetailsScreen
import com.example.callog.presentation.screens.contacts.ContactsScreen
import com.example.callog.presentation.screens.crm.CrmHubScreen
import com.example.callog.presentation.screens.developer.SyncLogsScreen
import com.example.callog.presentation.screens.dialer.DialerScreen
import com.example.callog.presentation.screens.logs.CallLogsScreen
import com.example.callog.presentation.screens.meetings.MeetingDetailsScreen
import com.example.callog.presentation.screens.meetings.MeetingListScreen
import com.example.callog.presentation.screens.meetings.ScheduleMeetingScreen
import com.example.callog.presentation.screens.recordings.RecordingManagerScreen
import com.example.callog.presentation.screens.settings.CustomContactRingtonesScreen
import com.example.callog.presentation.screens.settings.SettingsScreen
import com.example.callog.presentation.screens.tasks.CreateTaskScreen
import com.example.callog.presentation.screens.tasks.TaskDetailsScreen
import com.example.callog.presentation.screens.tasks.TaskListScreen
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.viewmodel.CallViewModel
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/**
 * Primary and legacy navigation tab identifiers.
 * Keeps existing enum entries intact for Nav3 persistence tests while elevating
 * [CRM], [DIALER] ("Calls"), [CONTACTS], and [RECORDINGS] ("Vault") as the 4 primary tabs.
 */
enum class CrmBottomTab(
    val title: String,
    val icon: ImageVector
) {
    CRM("CRM", Icons.Default.Workspaces),
    CONTACTS("Contacts", Icons.Default.Contacts),
    DIALER("Calls", Icons.Default.Call),
    CALL_LOGS("Call Logs", Icons.Default.History),
    RECORDINGS("Vault", Icons.Default.GraphicEq),
    SETTINGS("Settings", Icons.Default.Settings)
}

/**
 * AllSet UI System 2.0 App Shell.
 * - True 4-tab multi-backstack navigation (CRM, Calls, Contacts, Vault) with aligned landing tab.
 * - Proper root BackHandler that exits the app cleanly at the CRM root.
 * - Shell-level Modal Quick-Actions BottomSheet (never inside Scaffold.bottomBar).
 * - Single context-aware FAB per root tab (zero competing FABs).
 * - Standardized Navigation Drawer with Settings, Theme switch, Analytics, Sync, and PIN-gated Dev Tools.
 */
@Composable
fun CrmNav3Container(
    callViewModel: CallViewModel,
    analyticsViewModel: AnalyticsViewModel,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    onCallClick: (Long) -> Unit,
    onNavigateToDeveloperDashboard: () -> Unit,
    authViewModel: AuthViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val authState by authViewModel.authState.collectAsState()
    val authUiState by authViewModel.uiState.collectAsState()
    val crmSession by authViewModel.crmSession.collectAsState()
    val pendingOrgSwitch by authViewModel.pendingSwitchTarget.collectAsState()
    var showCompanySwitcherSheet by remember { mutableStateOf(false) }

    val telecomEntryPoint = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, TelecomEntryPoint::class.java)
    }
    val oemDetector = remember(telecomEntryPoint) {
        telecomEntryPoint.oemCapabilityDetector()
    }
    val recordingScanner = remember(telecomEntryPoint) {
        telecomEntryPoint.recordingScanner()
    }

    val isSyncing by callViewModel.isSyncing.collectAsState()
    val isDeveloperModeActive by callViewModel.isDeveloperModeActive.collectAsState()
    val autoLockTimeoutMinutes by callViewModel.autoLockTimeoutMinutes.collectAsState()

    var showQuickActionsSheet by remember { mutableStateOf(false) }
    var pendingOpenAddContact by remember { mutableStateOf(false) }
    var pendingOpenDialpad by remember { mutableStateOf(false) }

    var showDeveloperPinDialog by remember { mutableStateOf(false) }
    var pendingDestination by remember { mutableStateOf<Nav3Key?>(null) }
    var isOpeningDeveloperDashboard by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    val tabRoots = remember {
        mapOf<CrmBottomTab, Nav3Key>(
            CrmBottomTab.CRM to Nav3Key.CrmTab.Dashboard,
            CrmBottomTab.DIALER to Nav3Key.CrmTab.Dialer,
            CrmBottomTab.CONTACTS to Nav3Key.Contacts.ContactList,
            CrmBottomTab.RECORDINGS to Nav3Key.CrmTab.Recordings,
            CrmBottomTab.CALL_LOGS to Nav3Key.CrmTab.CallLogs,
            CrmBottomTab.SETTINGS to Nav3Key.CrmTab.Settings
        )
    }

    val multiStack = rememberNav3MultiBackStack(
        initialTab = CrmBottomTab.CRM,
        tabRoots = tabRoots
    )

    // Deep link auto-routing from InCallActivity or external Intents
    val pendingNavKey by callViewModel.pendingNavigationKey.collectAsState()
    LaunchedEffect(pendingNavKey) {
        pendingNavKey?.let { key ->
            when (key) {
                is Nav3Key.Task, is Nav3Key.Meeting -> {
                    multiStack.selectTab(CrmBottomTab.CRM)
                }
                is Nav3Key.Contacts.ContactDetails, is Nav3Key.Contacts.DeviceContactDetails -> {
                    multiStack.selectTab(CrmBottomTab.CONTACTS)
                }
                is Nav3Key.CrmTab.Dialer, is Nav3Key.CrmTab.CallLogs, is Nav3Key.CrmTab.Calls -> {
                    multiStack.selectTab(CrmBottomTab.DIALER)
                }
                is Nav3Key.CrmTab.Recordings -> {
                    multiStack.selectTab(CrmBottomTab.RECORDINGS)
                }
                else -> {}
            }
            if (multiStack.currentKey != key) {
                multiStack.navigate(key)
            }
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

    // Properly scoped BackHandler: exits cleanly when at CRM root with empty backstack & closed drawer
    val shouldInterceptBack = drawerState.isOpen ||
        showQuickActionsSheet ||
        multiStack.currentStack.canPop ||
        multiStack.selectedTab != CrmBottomTab.CRM

    BackHandler(enabled = shouldInterceptBack) {
        when {
            showQuickActionsSheet -> showQuickActionsSheet = false
            drawerState.isOpen -> closeDrawer()
            multiStack.pop() -> Unit
            multiStack.selectedTab != CrmBottomTab.CRM -> multiStack.selectTab(CrmBottomTab.CRM)
        }
    }

    val currentKey = multiStack.currentKey
    val isTopLevelTabScreen = currentKey == Nav3Key.CrmTab.Dashboard ||
        currentKey == Nav3Key.CrmTab.Dialer ||
        currentKey == Nav3Key.Contacts.ContactList ||
        currentKey == Nav3Key.CrmTab.Recordings

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            val deviceOwnerName by callViewModel.deviceOwnerName.collectAsState()
            val devicePhoneNumber by callViewModel.devicePhoneNumber.collectAsState()

            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(304.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = AllSetSpacing.lg, vertical = AllSetSpacing.md),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
                    ) {
                        // Brand & Profile Header
                        Surface(
                            shape = CallogShapes.card,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(AllSetSpacing.lg),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PhoneInTalk,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "AllSet CRM",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = deviceOwnerName.ifBlank { "Sales Workspace" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (devicePhoneNumber.isNotBlank()) {
                                        Text(
                                            text = devicePhoneNumber,
                                            style = CallogTypography.denseData,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(AllSetSpacing.xs))

                        val signedInUser = authState as? AuthSessionState.Authenticated
                        if (signedInUser != null) {
                            DrawerCompanySwitcherCard(
                                activeTenantName = signedInUser.activeTenantName,
                                activeTenantSlug = signedInUser.activeTenantSlug,
                                activeTenantId = signedInUser.activeTenantId,
                                organizationCount = signedInUser.organizations.size,
                                isSessionPaused = crmSession?.enabled == false,
                                isSwitching = authUiState.isSwitchingOrganization,
                                onClick = {
                                    if (signedInUser.organizations.isEmpty()) {
                                        authViewModel.refreshOrganizations()
                                    }
                                    showCompanySwitcherSheet = true
                                }
                            )
                            Spacer(modifier = Modifier.height(AllSetSpacing.xs))
                        }

                        Text(
                            text = "WORKSPACE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )

                        DrawerNavItem(
                            icon = Icons.Default.Analytics,
                            label = "Analytics & Reports",
                            selected = currentKey == Nav3Key.CrmTab.Analytics,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.Analytics)
                                closeDrawer()
                            }
                        )
                        DrawerNavItem(
                            icon = Icons.Default.TaskAlt,
                            label = "Tasks & Follow-ups",
                            selected = currentKey == Nav3Key.Task.TaskList,
                            onClick = {
                                multiStack.navigate(Nav3Key.Task.TaskList)
                                closeDrawer()
                            }
                        )
                        DrawerNavItem(
                            icon = Icons.Default.Event,
                            label = "Meetings & Schedule",
                            selected = currentKey == Nav3Key.Meeting.MeetingList,
                            onClick = {
                                multiStack.navigate(Nav3Key.Meeting.MeetingList)
                                closeDrawer()
                            }
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = AllSetSpacing.xs),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )

                        Text(
                            text = "PREFERENCES & ACCOUNT",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )

                        DrawerNavItem(
                            icon = Icons.Default.Settings,
                            label = "Settings & SIM Setup",
                            selected = currentKey == Nav3Key.CrmTab.Settings,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.Settings)
                                closeDrawer()
                            }
                        )
                        DrawerNavItem(
                            icon = Icons.Default.LibraryMusic,
                            label = "Custom Contact Ringtones",
                            selected = currentKey == Nav3Key.CrmTab.CustomContactRingtones,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.CustomContactRingtones)
                                closeDrawer()
                            }
                        )
                        DrawerNavItem(
                            icon = Icons.Default.Mic,
                            label = "Recording Setup",
                            selected = currentKey == Nav3Key.CrmTab.RecordingSettings,
                            onClick = {
                                multiStack.navigate(Nav3Key.CrmTab.RecordingSettings)
                                closeDrawer()
                            }
                        )
                        DrawerNavItem(
                            icon = Icons.Default.DeveloperMode,
                            label = "Developer Diagnostics",
                            selected = false,
                            onClick = { navigateOrPromptPin(null, true) }
                        )

                        // Quick Theme Toggle Row
                        Surface(
                            shape = CallogShapes.interactive,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = AllSetSpacing.xs)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (darkTheme) Icons.Default.DarkMode else Icons.Default.LightMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = if (darkTheme) "Dark Mode" else "Light Mode",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Switch(
                                    checked = darkTheme,
                                    onCheckedChange = onDarkThemeChange
                                )
                            }
                        }
                    }

                    // Drawer Footer
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = AllSetSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AllSetSpacing.sm)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        FilledTonalButton(
                            onClick = {
                                callViewModel.syncLogs()
                                closeDrawer()
                            },
                            enabled = !isSyncing,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = CallogShapes.buttonShape
                        ) {
                            if (isSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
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
                            text = "AllSet CRM • v2.0",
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
                if (isTopLevelTabScreen) {
                    CallogBottomNavigation(
                        selectedTab = multiStack.selectedTab,
                        onTabSelected = { tab ->
                            multiStack.selectTab(tab, popToRootIfSelected = true)
                        }
                    )
                }
            },
            floatingActionButton = {
                // Single context-aware FAB on CRM root tab.
                // Calls & Contacts own their own contextual FAB (Dialpad / Add Contact) so zero competing FABs ever appear.
                if (currentKey == Nav3Key.CrmTab.Dashboard) {
                    ExtendedFloatingActionButton(
                        onClick = { showQuickActionsSheet = true },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("Quick Add") },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = CallogShapes.card
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            val tabModifier = modifier
                .fillMaxSize()
                .padding(innerPadding)

            Nav3Display(
                backStack = multiStack.currentStack,
                modifier = tabModifier,
                enableBackHandler = false
            ) { key ->
                when (key) {
                    // --- 1. CRM Tab (Landing Tab) ---
                    is Nav3Key.CrmTab.Dashboard -> {
                        CrmHubScreen(
                            callViewModel = callViewModel,
                            analyticsViewModel = analyticsViewModel,
                            onViewAllLogsClick = {
                                multiStack.selectTab(CrmBottomTab.DIALER, popToRootIfSelected = true)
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
                            onMenuClick = openDrawer,
                            onSettingsClick = {
                                multiStack.navigate(Nav3Key.CrmTab.Settings)
                            }
                        )
                    }

                    // --- 2. Calls Tab (Unified Recents + Dialpad) ---
                    is Nav3Key.CrmTab.Dialer -> {
                        DialerScreen(
                            onCallClick = onCallClick,
                            onNavigateToContact = { contactId ->
                                multiStack.selectTab(CrmBottomTab.CONTACTS)
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = contactId))
                            },
                            onMenuClick = openDrawer,
                            openDialpadRequested = pendingOpenDialpad,
                            onConsumeDialpadRequest = { pendingOpenDialpad = false }
                        )
                    }

                    is Nav3Key.CrmTab.CallLogs, is Nav3Key.CrmTab.Calls -> {
                        CallLogsScreen(
                            viewModel = callViewModel,
                            onCallClick = onCallClick,
                            onBackClick = if (multiStack.currentStack.canPop) {
                                { multiStack.pop() }
                            } else null,
                            onMenuClick = openDrawer
                        )
                    }

                    // --- 3. Contacts Tab ---
                    is Nav3Key.Contacts.ContactList -> {
                        ContactsScreen(
                            viewModel = callViewModel,
                            onContactClick = { canonicalId ->
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = canonicalId))
                            },
                            onDeviceContactClick = { androidContactId ->
                                multiStack.navigate(Nav3Key.Contacts.DeviceContactDetails(androidContactId = androidContactId))
                            },
                            onMenuClick = openDrawer,
                            openAddContactRequested = pendingOpenAddContact,
                            onConsumeAddContactRequest = { pendingOpenAddContact = false }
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
                            EntryPointAccessors.fromApplication(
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

                    // --- 4. Vault Tab (Recordings + Analytics Access) ---
                    is Nav3Key.CrmTab.Recordings -> {
                        RecordingManagerScreen(
                            viewModel = callViewModel,
                            onCallClick = onCallClick,
                            onMenuClick = openDrawer,
                            onOpenAnalytics = {
                                multiStack.navigate(Nav3Key.CrmTab.Analytics)
                            }
                        )
                    }

                    // --- Analytics ---
                    is Nav3Key.CrmTab.Analytics -> {
                        AnalyticsScreen(
                            viewModel = analyticsViewModel,
                            onBackClick = { multiStack.pop() },
                            onMenuClick = openDrawer
                        )
                    }

                    // --- Settings & Sub-Screens ---
                    is Nav3Key.CrmTab.Settings -> {
                        SettingsScreen(
                            viewModel = callViewModel,
                            darkTheme = darkTheme,
                            onDarkThemeChange = onDarkThemeChange,
                            onNavigateToDeveloperDashboard = onNavigateToDeveloperDashboard,
                            onBackClick = if (multiStack.currentStack.canPop) {
                                { multiStack.pop() }
                            } else null,
                            onOpenDrawer = openDrawer,
                            onNavigateToCustomContactRingtones = {
                                multiStack.navigate(Nav3Key.CrmTab.CustomContactRingtones)
                            },
                            onNavigateToRecordingSettings = {
                                multiStack.navigate(Nav3Key.CrmTab.RecordingSettings)
                            }
                        )
                    }

                    is Nav3Key.CrmTab.RingtoneSettings,
                    is Nav3Key.CrmTab.CustomContactRingtones -> {
                        CustomContactRingtonesScreen(
                            onBackClick = { multiStack.pop() },
                            onContactProfileClick = { targetId ->
                                multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = targetId))
                            },
                            onDeviceContactClick = { androidContactId ->
                                multiStack.navigate(Nav3Key.Contacts.DeviceContactDetails(androidContactId = androidContactId))
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    is Nav3Key.CrmTab.RecordingSettings -> {
                        com.example.callog.presentation.screens.settings.RecordingSettingsScreen(
                            oemDetector = oemDetector,
                            recordingScanner = recordingScanner,
                            onBackClick = { multiStack.pop() }
                        )
                    }

                    // --- Tasks ---
                    is Nav3Key.Task.TaskList -> {
                        TaskListScreen(
                            onCreateTaskClick = { multiStack.navigate(Nav3Key.Task.CreateTask()) },
                            onTaskClick = { taskId -> multiStack.navigate(Nav3Key.Task.TaskDetails(taskId = taskId)) },
                            onBackClick = if (multiStack.currentStack.canPop) {
                                { multiStack.pop() }
                            } else null,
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

                    // --- Meetings ---
                    is Nav3Key.Meeting.MeetingList -> {
                        MeetingListScreen(
                            onScheduleMeetingClick = { multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting()) },
                            onMeetingClick = { meetingId -> multiStack.navigate(Nav3Key.Meeting.MeetingDetails(meetingId = meetingId)) },
                            onBackClick = if (multiStack.currentStack.canPop) {
                                { multiStack.pop() }
                            } else null,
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

                    // --- Developer Logs ---
                    is Nav3Key.CrmTab.DeveloperLogs -> {
                        SyncLogsScreen(
                            viewModel = callViewModel,
                            onBackClick = { multiStack.pop() }
                        )
                    }

                    else -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Unknown Destination: $key",
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }
            }
        }
    }

    // Shell-level Modal Quick Actions Sheet (NEVER inside Scaffold.bottomBar)
    if (showQuickActionsSheet) {
        AllSetQuickActionsSheet(
            onDismiss = { showQuickActionsSheet = false },
            onAddContact = {
                multiStack.selectTab(CrmBottomTab.CONTACTS)
                tabRoots[CrmBottomTab.CONTACTS]?.let { multiStack.currentStack.resetToRoot(it) }
                pendingOpenAddContact = true
            },
            onCreateTask = {
                multiStack.navigate(Nav3Key.Task.CreateTask())
            },
            onScheduleMeeting = {
                multiStack.navigate(Nav3Key.Meeting.ScheduleMeeting())
            },
            onOpenDialpad = {
                multiStack.selectTab(CrmBottomTab.DIALER)
                tabRoots[CrmBottomTab.DIALER]?.let { multiStack.currentStack.resetToRoot(it) }
                pendingOpenDialpad = true
            }
        )
    }

    // Accessible Light/Dark Developer PIN Dialog (fixes invisible text in Light Mode)
    if (showDeveloperPinDialog) {
        val colors = AllSetTheme.colors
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
                        tint = colors.warning,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Developer Authentication",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the developer PIN to access diagnostics and sync logs:",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            { Text("Incorrect developer PIN", color = MaterialTheme.colorScheme.error) }
                        } else null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword
                        ),
                        shape = CallogShapes.inputShape,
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
                                "Developer tools unlocked (auto-locks after ${autoLockTimeoutMinutes}m idle)",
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
                    shape = CallogShapes.buttonShape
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
                    Text("Cancel")
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = CallogShapes.dialog
        )
    }

    val activeAuthUser = authState as? AuthSessionState.Authenticated
    if (showCompanySwitcherSheet && activeAuthUser != null) {
        CompanySwitcherBottomSheet(
            organizations = activeAuthUser.organizations,
            activeTenantId = activeAuthUser.activeTenantId,
            isSwitching = authUiState.isSwitchingOrganization,
            errorMessage = authUiState.errorMessage,
            onSelectOrganization = { org ->
                authViewModel.requestOrganizationSwitch(org) {
                    showCompanySwitcherSheet = false
                    closeDrawer()
                    multiStack.selectTab(CrmBottomTab.CRM)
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
        UnsyncedChangesSwitchDialog(
            targetCompanyName = pending.target.name,
            pendingCount = pending.pendingCount,
            onConfirmSwitch = {
                authViewModel.confirmOrganizationSwitch()
            },
            onDismiss = { authViewModel.dismissOrganizationSwitch() }
        )
    }
}

@Composable
private fun DrawerNavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        icon = { Icon(icon, contentDescription = null) },
        label = {
            Text(
                text = label,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        selected = selected,
        onClick = onClick,
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurface
        ),
        shape = CallogShapes.interactive
    )
}
