package com.example.callog

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.example.callog.core.telecom.TelecomRoleHelper
import com.example.callog.core.utils.ConnectionState
import com.example.callog.core.utils.ConnectivityService
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import com.example.callog.presentation.navigation.NavGraph
import com.example.callog.presentation.theme.*
import dagger.hilt.android.AndroidEntryPoint
import androidx.activity.viewModels
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.callog.presentation.components.OngoingCallBanner
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var syncManager: SyncManager

    @Inject
    lateinit var connectivityService: ConnectivityService

    @Inject
    lateinit var authRepository: AuthRepository

    private val callViewModel: com.example.callog.presentation.viewmodel.CallViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Handle deep links from InCallActivity or external intents
        callViewModel.handleDeepLink(intent?.data)

        // Schedule periodic background sync to run every 15 minutes in the background
        syncManager.schedulePeriodicSync(15)

        // Trigger an immediate sync on app launch only if authenticated
        lifecycleScope.launch {
            if (authRepository.ensureValidSession()) {
                syncManager.startSync()
            }
        }

        // Automatically trigger sync when connectivity is restored (only if authenticated)
        lifecycleScope.launch {
            var previousState: ConnectionState? = null
            connectivityService.connectionStateFlow.collect { state ->
                if (previousState == ConnectionState.OFFLINE && state != ConnectionState.OFFLINE) {
                    if (authRepository.isAuthenticated()) {
                        android.util.Log.i("MainActivity", "Network connection restored. Running sync.")
                        syncManager.startSync()
                    }
                }
                previousState = state
            }
        }

        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember { context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }
            val systemDark = isSystemInDarkTheme()
            var darkTheme by remember {
                mutableStateOf(
                    if (prefs.contains("dark_theme")) prefs.getBoolean("dark_theme", systemDark) else systemDark
                )
            }

            // Permission requester for full telephony & call management
            val permissionsToRequest = remember {
                val perms = mutableListOf(
                    Manifest.permission.CALL_PHONE,
                    Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.READ_CALL_LOG,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.RECORD_AUDIO
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                    perms.add(Manifest.permission.READ_MEDIA_AUDIO)
                } else {
                    perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    perms.add(Manifest.permission.ANSWER_PHONE_CALLS)
                    perms.add(Manifest.permission.MANAGE_OWN_CALLS)
                }
                perms.toTypedArray()
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { /* Permissions granted/denied callback */ }

            LaunchedEffect(Unit) {
                permissionLauncher.launch(permissionsToRequest)
            }

            val activeCall by callViewModel.activeCallSession.collectAsStateWithLifecycle()
            val allCalls by callViewModel.callSessions.collectAsStateWithLifecycle()

            CallogTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    val analyticsViewModel = hiltViewModel<com.example.callog.presentation.viewmodel.AnalyticsViewModel>()

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Ongoing / Active Call Banner for 1-tap return to InCallActivity with multi-call swap
                        OngoingCallBanner(
                            session = activeCall,
                            otherSessions = allCalls,
                            onSwapCalls = { callViewModel.swapCalls() },
                            onDisconnect = { callViewModel.disconnectActiveCall(it) }
                        )

                        // Main Navigation Container
                        Box(modifier = Modifier.weight(1f)) {
                            NavGraph(
                                navController = navController,
                                callViewModel = callViewModel,
                                analyticsViewModel = analyticsViewModel,
                                darkTheme = darkTheme,
                                onDarkThemeChange = {
                                    darkTheme = it
                                    prefs.edit().putBoolean("dark_theme", it).apply()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        callViewModel.handleDeepLink(intent.data)
    }
}