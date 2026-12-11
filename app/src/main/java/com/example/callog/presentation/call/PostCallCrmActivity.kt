package com.example.callog.presentation.call

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.example.callog.MainActivity
import com.example.callog.data.telecom.CallNotificationManager
import com.example.callog.domain.call.PostCallContext
import com.example.callog.presentation.theme.CallogTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Dedicated Post-Call CRM Summary & Lead Activity Hub Activity.
 * Runs independently from InCallActivity so CallSessionManager's live-session teardown
 * never dismisses the rep's post-call CRM workspace.
 */
@AndroidEntryPoint
class PostCallCrmActivity : ComponentActivity() {

    @Inject
    lateinit var callNotificationManager: CallNotificationManager

    private val viewModel: PostCallCrmViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        callNotificationManager.cancelPostCallWrapUpNotification()
        val initialContext = PostCallContext.fromIntent(intent)
        if (initialContext == null) {
            finish()
            return
        }
        viewModel.loadPostCall(initialContext)

        setContent {
            val prefs = remember { getSharedPreferences("app_prefs", Context.MODE_PRIVATE) }
            val systemDark = isSystemInDarkTheme()
            val darkTheme = remember {
                if (prefs.contains("dark_theme")) prefs.getBoolean("dark_theme", systemDark) else systemDark
            }

            val uiState by viewModel.uiState.collectAsState()
            val lookups by viewModel.crmLookups.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(Unit) {
                viewModel.feedback.collect { fb ->
                    snackbarHostState.showSnackbar(
                        message = fb.message,
                        duration = SnackbarDuration.Short
                    )
                }
            }

            CallogTheme(darkTheme = darkTheme) {
                PostCallCrmScreen(
                    uiState = uiState,
                    lookups = lookups,
                    snackbarHostState = snackbarHostState,
                    onCallBack = { phone ->
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                        runCatching { startActivity(intent) }
                    },
                    onOpenWhatsApp = { phone ->
                        viewModel.recordWhatsAppTouchpoint(phone)
                        val digits = phone.filter { it.isDigit() }
                        val waDigits = if (digits.length == 10) "91$digits" else digits
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$waDigits"))
                        runCatching { startActivity(intent) }
                    },
                    onSendSms = { phone ->
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))
                        runCatching { startActivity(intent) }
                    },
                    onOpenFullCrm = { targetId ->
                        openFullCrmContact(targetId)
                    },
                    onConvertCallerToLead = { name, source ->
                        viewModel.convertCallerToCrmLead(name, source)
                    },
                    onCommitWrapUp = { request ->
                        viewModel.commitPostCallWrapUp(request)
                    },
                    onUpdateOwners = { pre, sales ->
                        viewModel.updateOwners(pre, sales)
                    },
                    onSaveRequirement = { loc, bhk, minL, maxL, pos, notes ->
                        viewModel.saveRequirement(loc, bhk, minL, maxL, pos, notes)
                    },
                    onScheduleConsultation = { iso, mins, mode, loc, consultant ->
                        viewModel.scheduleConsultation(iso, mins, mode, loc, consultant)
                    },
                    onToggleTask = { taskId, done ->
                        viewModel.toggleTask(taskId, done)
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        callNotificationManager.cancelPostCallWrapUpNotification()
        PostCallContext.fromIntent(intent)?.let { ctx ->
            viewModel.loadPostCall(ctx)
        }
    }

    private fun openFullCrmContact(targetId: String) {
        val uri = Uri.parse("allset://contact/${Uri.encode(targetId)}")
        val intent = Intent(Intent.ACTION_VIEW, uri, this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { startActivity(intent) }
        finish()
    }
}
