package com.example.callog.presentation.call

import android.content.res.Configuration
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.callog.domain.call.CallAction
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.components.AllSetCard
import com.example.callog.presentation.components.AllSetStatusPill
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.theme.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IncomingCallScreen(
    session: CallSessionState,
    onAction: (CallAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    var showQuickMessageSheet by remember { mutableStateOf(false) }

    val infiniteTransition = rememberInfiniteTransition(label = "ring_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = AllSetSpacing.xl, vertical = AllSetSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Scrollable Caller & CRM Context area (compact-screen safe)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center
            ) {
                AllSetStatusPill(
                    label = "INCOMING CALL",
                    colors = extended.callIncoming,
                    icon = Icons.Default.PhoneInTalk
                )

                Spacer(modifier = Modifier.height(AllSetSpacing.xl))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(132.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                    )
                    ContactAvatar(
                        name = session.callerDisplayName,
                        initials = session.initials,
                        photoUri = session.avatarUrl,
                        modifier = Modifier.size(96.dp)
                    )
                }

                Spacer(modifier = Modifier.height(AllSetSpacing.lg))

                val displayName = session.callerDisplayName.ifBlank {
                    session.phoneNumber.ifBlank { "Incoming Call" }
                }

                Text(
                    text = displayName,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (!session.companyName.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = session.companyName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }

                if (session.phoneNumber.isNotBlank() && session.phoneNumber != displayName) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = session.phoneNumber,
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(AllSetSpacing.lg))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (session.crmStatus != LeadStatus.UNKNOWN) {
                        CrmStatusChip(status = session.crmStatus)
                    }
                    if (session.priority == LeadPriority.URGENT || session.priority == LeadPriority.HIGH) {
                        CrmPriorityChip(priority = session.priority)
                    }
                    session.simInfo?.let { sim ->
                        SimBadge(sim = sim)
                    }
                }

                if (session.recentInteractionSummary != null || session.pendingFollowUp != null) {
                    Spacer(modifier = Modifier.height(AllSetSpacing.xl))
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "CRM Context",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        if (session.recentInteractionSummary != null) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = session.recentInteractionSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        if (session.pendingFollowUp != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Event,
                                    contentDescription = null,
                                    tint = extended.leadWarm.content,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = session.pendingFollowUp,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extended.leadWarm.content,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(AllSetSpacing.lg))

            // High-Contrast Action Controls (Decline / Reply SMS / Answer)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = AllSetSpacing.md),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = { onAction(CallAction.Reject(session.callId)) },
                        modifier = Modifier.size(68.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = extended.danger,
                            contentColor = extended.onDanger
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "Decline Call",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Decline",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledTonalIconButton(
                        onClick = { showQuickMessageSheet = true },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Message,
                            contentDescription = "Reply SMS & Decline",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Reply SMS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = { onAction(CallAction.Answer(session.callId)) },
                        modifier = Modifier.size(68.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = extended.success,
                            contentColor = extended.onSuccess
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Answer Call",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Answer",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }

        if (showQuickMessageSheet) {
            ModalBottomSheet(
                onDismissRequest = { showQuickMessageSheet = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = CallogShapes.dialog
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = AllSetSpacing.xl, vertical = AllSetSpacing.lg),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Quick SMS Reply & Decline",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Select a message to decline the call and notify the caller:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val quickMessages = listOf(
                        "In a meeting. Will call you back soon.",
                        "Can't talk right now. What's up?",
                        "On my way. I'll call you in 10 minutes.",
                        "Please message me on WhatsApp."
                    )

                    quickMessages.forEach { msg ->
                        Surface(
                            onClick = {
                                showQuickMessageSheet = false
                                onAction(CallAction.RejectWithMessage(session.callId, msg))
                            },
                            shape = CallogShapes.interactive,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CrmStatusChip(status: LeadStatus) {
    val extended = AllSetTheme.colors
    val icon = when (status) {
        LeadStatus.HOT -> Icons.Default.LocalFireDepartment
        LeadStatus.WARM -> Icons.Default.Bolt
        LeadStatus.COLD -> Icons.Default.AcUnit
        else -> null
    }
    AllSetStatusPill(
        label = status.name,
        colors = extended.leadStatusPair(status.name),
        icon = icon
    )
}

@Composable
fun CrmPriorityChip(priority: LeadPriority) {
    val extended = AllSetTheme.colors
    val pair = when (priority) {
        LeadPriority.URGENT -> extended.leadHot
        LeadPriority.HIGH -> extended.leadVip
        else -> extended.callOutgoing
    }
    AllSetStatusPill(
        label = priority.name,
        colors = pair
    )
}

@Composable
fun SimBadge(sim: com.example.callog.sim.SimInfo) {
    Surface(
        shape = CallogShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SimCard,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "SIM ${sim.slotIndex + 1} (${sim.carrierName})",
                style = CallogTypography.statusLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.2.sp
            )
        }
    }
}

@Preview(name = "Incoming Call Light 360dp", showBackground = true, widthDp = 360)
@Preview(name = "Incoming Call Dark 360dp", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun IncomingCallScreenPreview() {
    CallogTheme {
        IncomingCallScreen(
            session = CallSessionState(
                callId = "call_001",
                phoneNumber = "+91 98765 43210",
                callerDisplayName = "Sarah Connor",
                companyName = "Cyberdyne Systems",
                crmStatus = LeadStatus.HOT,
                priority = LeadPriority.URGENT,
                initials = "SC",
                simInfo = com.example.callog.sim.SimInfo(
                    subscriptionId = 1,
                    slotIndex = 0,
                    carrierName = "Jio 5G",
                    displayName = "Work SIM",
                    phoneNumber = "+919876543210"
                ),
                recentInteractionSummary = "Discussed Q4 contract renewal on Monday",
                pendingFollowUp = "Follow up regarding SLA pricing"
            ),
            onAction = {}
        )
    }
}
