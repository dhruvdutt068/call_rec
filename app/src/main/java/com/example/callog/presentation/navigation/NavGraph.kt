package com.example.callog.presentation.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.screens.dashboard.DashboardScreen
import com.example.callog.presentation.screens.details.CallDetailsScreen
import com.example.callog.presentation.screens.logs.CallLogsScreen
import com.example.callog.presentation.screens.permission.PermissionScreen
import com.example.callog.presentation.screens.recordings.RecordingManagerScreen
import com.example.callog.presentation.screens.settings.SettingsScreen
import com.example.callog.presentation.screens.splash.SplashScreen
import com.example.callog.presentation.screens.developer.DeveloperDashboardScreen
import com.example.callog.presentation.screens.developer.SyncLogsScreen
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.CallViewModel

import com.example.callog.presentation.navigation3.AuthNav3Container
import com.example.callog.presentation.navigation3.CrmNav3Container
import com.example.callog.presentation.screens.onboarding.OnboardingScreen

@Composable
fun NavGraph(
    navController: NavHostController,
    callViewModel: CallViewModel,
    analyticsViewModel: AnalyticsViewModel,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
    authViewModel: AuthViewModel = hiltViewModel()
) {
    val authState by authViewModel.authState.collectAsState()
    val isDevBypassActive by authViewModel.isDevBypassActive.collectAsState()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route

    // Global session guard: redirect to Screen.Auth if user signs out or session expires
    LaunchedEffect(authState, isDevBypassActive, currentRoute) {
        if (!isDevBypassActive &&
            authState is AuthSessionState.Unauthenticated &&
            currentRoute != null &&
            currentRoute != Screen.Splash.route &&
            currentRoute != Screen.Permission.route &&
            currentRoute != Screen.Auth.route
        ) {
            navController.navigate(Screen.Auth.route) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Splash.route
    ) {
        composable(Screen.Splash.route) {
            var splashPermissionResult by remember { mutableStateOf<Boolean?>(null) }

            LaunchedEffect(splashPermissionResult, authState) {
                val isPermissionGranted = splashPermissionResult ?: return@LaunchedEffect
                if (authState is AuthSessionState.Loading) return@LaunchedEffect

                if (!isPermissionGranted) {
                    navController.navigate(Screen.Permission.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                } else if (authState !is AuthSessionState.Authenticated) {
                    navController.navigate(Screen.Auth.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                } else {
                    callViewModel.refreshDeviceConfig()
                    callViewModel.loadSimConfigurations()
                    val hasPhone = callViewModel.devicePhoneNumber.value.isNotEmpty()
                    val hasOwner = callViewModel.deviceOwnerName.value.isNotEmpty()
                    if (hasPhone && hasOwner) {
                        navController.navigate(Screen.Main.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                    } else {
                        navController.navigate(Screen.Onboarding.route) {
                            popUpTo(Screen.Splash.route) { inclusive = true }
                        }
                    }
                }
            }

            SplashScreen(
                onNavigateNext = { isPermissionGranted ->
                    splashPermissionResult = isPermissionGranted
                }
            )
        }
        
        composable(Screen.Permission.route) {
            PermissionScreen(
                onPermissionsGranted = {
                    if (authState !is AuthSessionState.Authenticated) {
                        navController.navigate(Screen.Auth.route) {
                            popUpTo(Screen.Permission.route) { inclusive = true }
                        }
                    } else {
                        callViewModel.refreshDeviceConfig()
                        callViewModel.loadSimConfigurations()
                        callViewModel.syncLogs()
                        val hasPhone = callViewModel.devicePhoneNumber.value.isNotEmpty()
                        val hasOwner = callViewModel.deviceOwnerName.value.isNotEmpty()
                        if (hasPhone && hasOwner) {
                            navController.navigate(Screen.Main.route) {
                                popUpTo(Screen.Permission.route) { inclusive = true }
                            }
                        } else {
                            navController.navigate(Screen.Onboarding.route) {
                                popUpTo(Screen.Permission.route) { inclusive = true }
                            }
                        }
                    }
                }
            )
        }

        composable(Screen.Onboarding.route) {
            OnboardingScreen(
                viewModel = callViewModel,
                authViewModel = authViewModel,
                onSetupComplete = {
                    callViewModel.refreshDeviceConfig()
                    callViewModel.loadSimConfigurations()
                    navController.navigate(Screen.Main.route) {
                        popUpTo(Screen.Onboarding.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.Auth.route) {
            AuthNav3Container(
                authViewModel = authViewModel,
                onAuthSuccess = {
                    callViewModel.refreshDeviceConfig()
                    callViewModel.loadSimConfigurations()
                    val hasPhone = callViewModel.devicePhoneNumber.value.isNotEmpty()
                    val hasOwner = callViewModel.deviceOwnerName.value.isNotEmpty()
                    val targetRoute = if (hasPhone && hasOwner) Screen.Main.route else Screen.Onboarding.route
                    navController.navigate(targetRoute) {
                        popUpTo(Screen.Auth.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.Main.route) {
            val isSimChangeRequired by callViewModel.isSimChangeRequired.collectAsState()
            val activeSims by callViewModel.activeSims.collectAsState()
            val selectedSubId by callViewModel.selectedSimId.collectAsState()
            val isSuspendedDueToChange = activeSims.isNotEmpty() && selectedSubId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID

            Box {
                CrmNav3Container(
                    callViewModel = callViewModel,
                    analyticsViewModel = analyticsViewModel,
                    darkTheme = darkTheme,
                    onDarkThemeChange = onDarkThemeChange,
                    onCallClick = { callId ->
                        navController.navigate(Screen.CallDetails.createRoute(callId))
                    },
                    onNavigateToDeveloperDashboard = {
                        navController.navigate(Screen.DeveloperDashboard.route)
                    }
                )

                if (isSimChangeRequired) {
                    com.example.callog.presentation.components.BusinessSimWizardDialog(
                        activeSims = activeSims,
                        onSelectSim = { sim ->
                            callViewModel.saveBusinessSim(sim)
                        },
                        onSelectSyncAll = {
                            callViewModel.saveSyncAll()
                        },
                        isSuspendedDueToChange = isSuspendedDueToChange
                    )
                }
            }
        }

        composable(
            route = Screen.CallDetails.route,
            arguments = listOf(navArgument("callId") { type = NavType.LongType })
        ) { backStackEntry ->
            val callId = backStackEntry.arguments?.getLong("callId") ?: 0L
            CallDetailsScreen(
                callId = callId,
                viewModel = callViewModel,
                onBackClick = { navController.popBackStack() },
                onNavigateToContact = { contactId ->
                    callViewModel.setPendingNavigationKey(
                        com.example.callog.presentation.navigation3.Nav3Key.Contacts.ContactDetails(contactId = contactId)
                    )
                    navController.popBackStack(Screen.Main.route, inclusive = false)
                }
            )
        }

        composable(Screen.Settings.route) {
            Scaffold(
                topBar = {
                    OptInTopAppBar(
                        title = "Settings",
                        onBackClick = { navController.popBackStack() }
                    )
                },
                containerColor = MaterialTheme.colorScheme.background
            ) { innerPadding ->
                SettingsScreen(
                    viewModel = callViewModel,
                    darkTheme = darkTheme,
                    onDarkThemeChange = onDarkThemeChange,
                    onNavigateToDeveloperDashboard = {
                        navController.navigate(Screen.DeveloperDashboard.route)
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }

        composable(Screen.DeveloperDashboard.route) {
            DeveloperDashboardScreen(
                viewModel = callViewModel,
                onBackClick = {
                    callViewModel.setDeveloperModeActive(false)
                    navController.popBackStack()
                },
                onNavigateToLogs = { navController.navigate(Screen.DeveloperLogs.route) },
                onNavigateToRecordingDiagnostics = { navController.navigate(Screen.RecordingDiagnostics.route) }
            )
        }

        composable(Screen.DeveloperLogs.route) {
            SyncLogsScreen(
                viewModel = callViewModel,
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(Screen.RecordingDiagnostics.route) {
            com.example.callog.presentation.screens.developer.RecordingDiagnosticsScreen(
                viewModel = callViewModel,
                onBackClick = { navController.popBackStack() }
            )
        }

        composable(Screen.CallSimulator.route) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val entryPoint = remember(context) {
                dagger.hilt.android.EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    com.example.callog.di.TelecomEntryPoint::class.java
                )
            }
            val simulatorManager = remember(entryPoint) {
                entryPoint.callSimulatorManager()
            }
            com.example.callog.presentation.screens.developer.CallSimulatorScreen(
                callViewModel = callViewModel,
                simulatorManager = simulatorManager,
                onBackClick = { navController.popBackStack() }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    callViewModel: CallViewModel,
    analyticsViewModel: AnalyticsViewModel,
    onCallClick: (Long) -> Unit,
    onSettingsClick: () -> Unit
) {
    var selectedTab by remember { mutableStateOf<Screen.Tab>(Screen.Tab.Logs) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val titleText = when (selectedTab) {
                        Screen.Tab.Logs -> "Call Logs"
                        Screen.Tab.Contacts -> "Contacts"
                        Screen.Tab.Recordings -> "Recordings"
                        Screen.Tab.Settings -> "Settings"
                    }
                    Text(titleText, fontWeight = FontWeight.Bold)
                },
                actions = {
                    if (selectedTab == Screen.Tab.Recordings) {
                        IconButton(onClick = { callViewModel.rescanRecordings() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Rescan",
                                tint = Teal300
                            )
                        }
                    }
                    IconButton(onClick = onSettingsClick) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                val tabs = listOf(
                    Screen.Tab.Logs,
                    Screen.Tab.Contacts,
                    Screen.Tab.Recordings,
                    Screen.Tab.Settings
                )
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        )
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        val modifier = Modifier.padding(innerPadding)
        when (selectedTab) {
            Screen.Tab.Logs -> CallLogsScreen(
                viewModel = callViewModel,
                onCallClick = onCallClick,
                modifier = modifier
            )
            Screen.Tab.Contacts -> com.example.callog.presentation.screens.contacts.ContactsScreen(
                viewModel = callViewModel,
                modifier = modifier
            )
            Screen.Tab.Recordings -> RecordingManagerScreen(
                viewModel = callViewModel,
                modifier = modifier
            )
            Screen.Tab.Settings -> com.example.callog.presentation.screens.settings.SettingsScreen(
                viewModel = callViewModel,
                darkTheme = false,
                onDarkThemeChange = {},
                onNavigateToDeveloperDashboard = {},
                modifier = modifier
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptInTopAppBar(
    title: String,
    onBackClick: () -> Unit
) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.Bold) },
        navigationIcon = {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.Default.ArrowBack,
                    contentDescription = "Back"
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}
