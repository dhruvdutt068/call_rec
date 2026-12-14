package com.example.callog.presentation.screens.developer

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.example.callog.core.constants.Constants
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.viewmodel.CallViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperDashboardScreen(
    viewModel: CallViewModel,
    onBackClick: () -> Unit,
    onNavigateToLogs: () -> Unit,
    onNavigateToRecordingDiagnostics: () -> Unit,
    authViewModel: AuthViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    BackHandler {
        onBackClick()
    }
    val context = LocalContext.current
    val authState by authViewModel.authState.collectAsState()
    val crmSession by authViewModel.crmSession.collectAsState()
    val syncLogs by viewModel.syncLogs.collectAsState()
    val allCalls by viewModel.callLogs.collectAsState()
    val allSalesCalls by viewModel.allSalesCalls.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()



    val pendingCallsCount = allCalls.count { it.syncStatus != "SYNCED" }
    val pendingSalesCallsCount = allSalesCalls.count { it.syncStatus == "PENDING" || it.syncStatus == "FAILED" }
    val pendingRecordingsCount = allCalls.count { it.recordingPath != null && it.recordingUploadStatus != "SUCCESS" }
    val syncProgress by viewModel.syncProgress.collectAsState()

    val lastSyncLog = syncLogs.firstOrNull { it.event == "SYNC_COMPLETED" || it.event == "SYNC_FAILED" || it.event == "SYNC_CANCELLED" }
    val lastSyncTime = lastSyncLog?.timestamp?.let {
        java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
    } ?: "No synchronization recorded"
    val lastSyncStatus = if (isSyncing) "RUNNING" else (lastSyncLog?.status ?: if (pendingCallsCount == 0 && pendingSalesCallsCount == 0) "SUCCESS" else "PENDING")

    var dbSize by remember { mutableStateOf("Calculating...") }

    LaunchedEffect(syncLogs.size, allCalls.size, allSalesCalls.size) {
        val dbFile = context.getDatabasePath(Constants.DATABASE_NAME)
        dbSize = if (dbFile.exists()) {
            val bytes = dbFile.length()
            if (bytes < 1024) "$bytes Bytes"
            else if (bytes < 1024 * 1024) String.format("%.2f KB", bytes / 1024.0)
            else String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        } else {
            "0 Bytes"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Developer Diagnostics", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Section 0: Multitenancy Isolation Diagnostics
            val authed = authState as? AuthSessionState.Authenticated
            DashboardSectionHeader(title = "Multitenancy Isolation")
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Active Company", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = authed?.activeTenantName?.ifBlank { null }
                                ?: authed?.activeTenantSlug?.ifBlank { null }
                                ?: crmSession?.tenantId?.take(8)
                                ?: "None",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Bound Tenant ID", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = crmSession?.tenantId?.take(18)?.let { "$it..." } ?: "Unbound",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("CRM Session Lock", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = when {
                                crmSession == null -> "UNBOUND"
                                crmSession?.enabled == true -> "ACTIVE (ENABLED)"
                                else -> "PAUSED (LOCKED)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (crmSession?.enabled == true) CallogSemanticColors.SyncSuccess else MaterialTheme.colorScheme.error
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Organizations / Tenant Calls", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "${authed?.organizations?.size ?: 0} orgs • ${allSalesCalls.size} sales_calls",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Section 1: Health & Sync Status Card
            DashboardSectionHeader(title = "Synchronization Health")
            if (isSyncing) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Active Synchronization",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = syncProgress ?: "Processing pipeline...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { viewModel.cancelActiveSync() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cancel Sync",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    TelemetryRow(
                        icon = Icons.Default.Schedule,
                        iconTint = MaterialTheme.colorScheme.primary,
                        label = "Last Sync Attempt",
                        value = lastSyncTime
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Sync Health Status",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = when (lastSyncStatus) {
                                "SUCCESS" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                "RUNNING" -> AllSetAmber.copy(alpha = 0.2f)
                                "FAILED" -> MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            }
                        ) {
                            Text(
                                text = lastSyncStatus,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                color = when (lastSyncStatus) {
                                    "SUCCESS" -> MaterialTheme.colorScheme.primary
                                    "RUNNING" -> AllSetAmber
                                    "FAILED" -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    if (lastSyncStatus == "FAILED" && !lastSyncLog?.message.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = lastSyncLog.message,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    TelemetryRow(
                        icon = Icons.Default.EventNote,
                        iconTint = MaterialTheme.colorScheme.primary,
                        label = "Local Diagnostic Logs",
                        value = "${syncLogs.size} logs stored"
                    )
                }
            }

            // Section 2: Database Stats Card
            DashboardSectionHeader(title = "Database Telemetry")
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    TelemetryRow(
                        icon = Icons.Default.CloudQueue,
                        iconTint = AllSetLavender,
                        label = "Pending Firestore Syncs",
                        value = "$pendingCallsCount calls",
                        valueColor = if (pendingCallsCount > 0) AllSetAmber else MaterialTheme.colorScheme.onBackground
                    )

                    TelemetryRow(
                        icon = Icons.Default.Storage,
                        iconTint = AllSetLavender,
                        label = "Pending Supabase Syncs",
                        value = "$pendingSalesCallsCount records",
                        valueColor = if (pendingSalesCallsCount > 0) AllSetAmber else MaterialTheme.colorScheme.onBackground
                    )

                    TelemetryRow(
                        icon = Icons.Default.Mic,
                        iconTint = AllSetLavender,
                        label = "Recordings Awaiting Upload",
                        value = "$pendingRecordingsCount files",
                        valueColor = if (pendingRecordingsCount > 0) AllSetAmber else MaterialTheme.colorScheme.onBackground
                    )

                    TelemetryRow(
                        icon = Icons.Default.SnippetFolder,
                        iconTint = AllSetLavender,
                        label = "Local SQLite DB Size",
                        value = dbSize
                    )
                }
            }

            // Section 3: System properties Card
            DashboardSectionHeader(title = "Hardware & Environment Spec")
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    TelemetryRow(
                        icon = Icons.Default.DeveloperMode,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "Hardware Model",
                        value = "${Build.MANUFACTURER} ${Build.MODEL}"
                    )

                    TelemetryRow(
                        icon = Icons.Default.Android,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "Android Release Version",
                        value = "OS ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
                    )

                    TelemetryRow(
                        icon = Icons.Default.Code,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "Application Version",
                        value = "1.0.0 (Release)"
                    )
                }
            }


            // Action Buttons Panel
            Button(
                onClick = onNavigateToLogs,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onBackground)
            ) {
                Icon(Icons.Default.History, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Sync Timeline Logs", fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = onNavigateToRecordingDiagnostics,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onBackground)
            ) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Recording Diagnostics", fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = { viewModel.syncLogs() },
                enabled = !isSyncing,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Syncing in Progress...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Default.Sync, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Trigger Manual Synchronization", fontWeight = FontWeight.Bold)
                }
            }

            if (isSyncing) {
                OutlinedButton(
                    onClick = { viewModel.cancelActiveSync() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Cancel Running Sync", fontWeight = FontWeight.Bold)
                }
            }

            Button(
                onClick = { viewModel.forceReSync() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            ) {
                Icon(Icons.Default.Sync, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Force Reset & Sync Databases", fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.forceLogsCleanup() },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Cleanup Logs", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = { viewModel.clearSyncLogs() },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear All Logs", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun DashboardSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(bottom = 2.dp)
    )
}

@Composable
fun TelemetryRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onBackground
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
