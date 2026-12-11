package com.example.callog.presentation.call

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.call.CallState
import com.example.callog.presentation.components.AllSetStatusPill
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.theme.*

@Composable
fun MultiCallLineCard(
    activeSession: CallSessionState?,
    heldSessions: List<CallSessionState>,
    onSwapCalls: () -> Unit,
    onMergeCalls: (String, String) -> Unit,
    onEndHeldCall: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors

    AnimatedVisibility(
        visible = heldSessions.isNotEmpty(),
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            heldSessions.forEach { heldSession ->
                Surface(
                    shape = CallogShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ContactAvatar(
                            name = heldSession.callerDisplayName,
                            initials = heldSession.initials,
                            photoUri = heldSession.avatarUrl,
                            modifier = Modifier.size(38.dp)
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = heldSession.callerDisplayName.ifBlank { heldSession.phoneNumber },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                AllSetStatusPill(
                                    label = if (heldSession.state == CallState.ON_HOLD) "ON HOLD" else heldSession.state.name,
                                    colors = extended.leadWarm
                                )
                            }

                            val min = heldSession.durationSeconds / 60
                            val sec = heldSession.durationSeconds % 60
                            val durationText = "%02d:%02d".format(min, sec)

                            Text(
                                text = "${heldSession.phoneNumber} • $durationText",
                                style = CallogTypography.denseData.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalIconButton(
                                onClick = onSwapCalls,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SyncAlt,
                                    contentDescription = "Swap Calls",
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            if (activeSession != null) {
                                FilledTonalIconButton(
                                    onClick = { onMergeCalls(activeSession.callId, heldSession.callId) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CallMerge,
                                        contentDescription = "Merge Calls",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            FilledIconButton(
                                onClick = { onEndHeldCall(heldSession.callId) },
                                modifier = Modifier.size(40.dp),
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = extended.danger,
                                    contentColor = extended.onDanger
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CallEnd,
                                    contentDescription = "End Held Call",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Multi Call Line Card", showBackground = true)
@Composable
fun MultiCallLineCardPreview() {
    CallogTheme {
        MultiCallLineCard(
            activeSession = CallSessionState(
                callId = "call_1",
                phoneNumber = "+919876543210",
                callerDisplayName = "Alice Johnson",
                initials = "AJ"
            ),
            heldSessions = listOf(
                CallSessionState(
                    callId = "call_2",
                    phoneNumber = "+919123456780",
                    callerDisplayName = "Bob Smith",
                    state = CallState.ON_HOLD,
                    durationSeconds = 195,
                    initials = "BS"
                )
            ),
            onSwapCalls = {},
            onMergeCalls = { _, _ -> },
            onEndHeldCall = {}
        )
    }
}
