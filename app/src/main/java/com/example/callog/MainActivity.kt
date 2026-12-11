package com.example.callog

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.example.callog.core.utils.ConnectionState
import com.example.callog.core.utils.ConnectivityService
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import com.example.callog.presentation.components.OngoingCallBanner
import com.example.callog.presentation.navigation.NavGraph
import com.example.callog.presentation.theme.CallogTheme
import dagger.hilt.android.AndroidEntryPoint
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

        // Schedule periodic background sync every 15 minutes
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

            val activeCall by callViewModel.activeCallSession.collectAsStateWithLifecycle()
            val allCalls by callViewModel.callSessions.collectAsStateWithLifecycle()

            CallogTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val navController = rememberNavController()
                    val analyticsViewModel = hiltViewModel<com.example.callog.presentation.viewmodel.AnalyticsViewModel>()

                    val hasOngoingCallBanner = activeCall != null && !activeCall!!.isTerminated

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Inset-safe Ongoing Call Banner for 1-tap return to InCallActivity
                        OngoingCallBanner(
                            session = activeCall,
                            otherSessions = allCalls,
                            onSwapCalls = { callViewModel.swapCalls() },
                            onDisconnect = { callViewModel.disconnectActiveCall(it) }
                        )

                        // Main Navigation Container — consumes statusBars when banner already applied them
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (hasOngoingCallBanner) {
                                        Modifier.consumeWindowInsets(WindowInsets.statusBars)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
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
