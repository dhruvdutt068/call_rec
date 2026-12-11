package com.example.callog.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.navigation3.AuthNav3Container
import com.example.callog.presentation.navigation3.CrmNav3Container
import com.example.callog.presentation.screens.details.CallDetailsScreen
import com.example.callog.presentation.screens.developer.DeveloperDashboardScreen
import com.example.callog.presentation.screens.developer.SyncLogsScreen
import com.example.callog.presentation.screens.onboarding.OnboardingScreen
import com.example.callog.presentation.screens.permission.PermissionScreen
import com.example.callog.presentation.screens.settings.SettingsScreen
import com.example.callog.presentation.screens.splash.SplashScreen
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.viewmodel.CallViewModel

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
                darkTheme = darkTheme,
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
            SettingsScreen(
                viewModel = callViewModel,
                darkTheme = darkTheme,
                onDarkThemeChange = onDarkThemeChange,
                onBackClick = { navController.popBackStack() },
                onNavigateToDeveloperDashboard = {
                    navController.navigate(Screen.DeveloperDashboard.route)
                }
            )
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
