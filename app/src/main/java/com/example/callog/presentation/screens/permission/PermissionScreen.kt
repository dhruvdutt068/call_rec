package com.example.callog.presentation.screens.permission

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.callog.presentation.components.AllSetCard
import com.example.callog.presentation.components.AllSetStatusPill
import com.example.callog.presentation.theme.*

data class PermissionStatusSnapshot(
    val callLogGranted: Boolean = false,
    val contactsGranted: Boolean = false,
    val phoneStateGranted: Boolean = false,
    val storageGranted: Boolean = false
) {
    val allCoreGranted: Boolean
        get() = callLogGranted && contactsGranted && phoneStateGranted && storageGranted
}

@Composable
fun PermissionScreen(
    onPermissionsGranted: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasDeclined by remember { mutableStateOf(false) }

    val storagePermission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun readSnapshot(): PermissionStatusSnapshot {
        return PermissionStatusSnapshot(
            callLogGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_CALL_LOG
            ) == PackageManager.PERMISSION_GRANTED,
            contactsGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED,
            phoneStateGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.READ_PHONE_STATE
            ) == PackageManager.PERMISSION_GRANTED,
            storageGranted = ContextCompat.checkSelfPermission(
                context, storagePermission
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var snapshot by remember { mutableStateOf(readSnapshot()) }
    var hasNavigated by remember { mutableStateOf(false) }

    fun notifyGrantedOnce() {
        if (!hasNavigated) {
            hasNavigated = true
            onPermissionsGranted()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = readSnapshot()
                snapshot = updated
                if (updated.allCoreGranted) {
                    notifyGrantedOnce()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionsToRequest = remember(storagePermission) {
        buildList {
            add(Manifest.permission.READ_CALL_LOG)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.RECORD_AUDIO)
            add(storagePermission)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.ANSWER_PHONE_CALLS)
                add(Manifest.permission.MANAGE_OWN_CALLS)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val updated = readSnapshot()
        snapshot = updated
        if (updated.allCoreGranted) {
            notifyGrantedOnce()
        } else {
            hasDeclined = true
        }
    }

    PermissionContent(
        snapshot = snapshot,
        hasDeclined = hasDeclined,
        onGrantClick = { permissionLauncher.launch(permissionsToRequest) },
        onOpenSettingsClick = {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            context.startActivity(intent)
        },
        modifier = modifier
    )
}

@Composable
fun PermissionContent(
    snapshot: PermissionStatusSnapshot = PermissionStatusSnapshot(),
    hasDeclined: Boolean,
    onGrantClick: () -> Unit,
    onOpenSettingsClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AllSetSpacing.xl, vertical = AllSetSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CallogShapes.container)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(32.dp)
                )
            }

            Spacer(modifier = Modifier.height(AllSetSpacing.lg))

            Text(
                text = "Set Up AllSet Permissions",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(AllSetSpacing.sm))

            Text(
                text = "AllSet CRM needs these device permissions to sync business calls, match leads, and link call recordings automatically.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(AllSetSpacing.xl))

            Column(verticalArrangement = Arrangement.spacedBy(AllSetSpacing.md)) {
                PermissionItemCard(
                    title = "Call Logs & Dialing",
                    description = "Reads business call history and enables one-tap calling from CRM leads.",
                    icon = Icons.Default.History,
                    accentPair = extended.callOutgoing,
                    isGranted = snapshot.callLogGranted
                )
                PermissionItemCard(
                    title = "Contacts Matching",
                    description = "Correlates caller phone numbers with names, avatars, and lead profiles.",
                    icon = Icons.Default.ContactPhone,
                    accentPair = extended.leadWarm,
                    isGranted = snapshot.contactsGranted
                )
                PermissionItemCard(
                    title = "SIM & Phone Status",
                    description = "Detects active SIM cards and live call state to track work calls cleanly.",
                    icon = Icons.Default.SimCard,
                    accentPair = extended.callIncoming,
                    isGranted = snapshot.phoneStateGranted
                )
                PermissionItemCard(
                    title = "Call Recordings Vault",
                    description = "Locates device call recordings to pair audio with your CRM timeline.",
                    icon = Icons.Default.GraphicEq,
                    accentPair = extended.leadCustomer,
                    isGranted = snapshot.storageGranted
                )
            }

            if (hasDeclined && !snapshot.allCoreGranted) {
                Spacer(modifier = Modifier.height(AllSetSpacing.lg))
                AllSetCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = extended.syncFailed.container.copy(alpha = 0.5f),
                    borderColor = extended.syncFailed.border,
                    contentPadding = PaddingValues(AllSetSpacing.md)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = extended.syncFailed.content,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Some permissions are still pending. If Android stopped showing the prompt, open App Settings to enable them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(AllSetSpacing.xl))

            Button(
                onClick = onGrantClick,
                shape = CallogShapes.interactive,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = if (hasDeclined) "Request Remaining Permissions" else "Continue & Grant Access",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            if (hasDeclined && !snapshot.allCoreGranted) {
                Spacer(modifier = Modifier.height(AllSetSpacing.sm))
                OutlinedButton(
                    onClick = onOpenSettingsClick,
                    shape = CallogShapes.interactive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open App Settings")
                }
            }
        }
    }
}

@Composable
fun PermissionItemCard(
    title: String,
    description: String,
    icon: ImageVector,
    accentPair: SemanticPair,
    isGranted: Boolean = false
) {
    val extended = AllSetTheme.colors
    AllSetCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(AllSetSpacing.md)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CallogShapes.interactive)
                    .background(accentPair.container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentPair.content,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    AllSetStatusPill(
                        label = if (isGranted) "Granted" else "Needed",
                        colors = if (isGranted) extended.syncSuccess else extended.syncPending,
                        icon = if (isGranted) Icons.Default.Check else null
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Preview(name = "Permission Light", showBackground = true, widthDp = 360)
@Preview(name = "Permission Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun PermissionScreenPreview() {
    CallogTheme {
        PermissionContent(
            snapshot = PermissionStatusSnapshot(callLogGranted = true, contactsGranted = true),
            hasDeclined = true,
            onGrantClick = {}
        )
    }
}
