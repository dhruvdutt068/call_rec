package com.example.callog.presentation.components

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.call.CallState
import com.example.callog.presentation.call.InCallActivity
import com.example.callog.presentation.theme.*
import java.util.Locale

/**
 * Inset-safe Persistent Ongoing Call Banner for AllSet UI System 2.0.
 * Properly applies [statusBarsPadding], tabular numerals for live duration,
 * WCAG AA/AAA semantic colors, and 48dp accessible touch targets.
 */
@Composable
fun OngoingCallBanner(
    session: CallSessionState?,
    otherSessions: List<CallSessionState> = emptyList(),
    onSwapCalls: (() -> Unit)? = null,
    onDisconnect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isVisible = session != null && !session.isTerminated
    val context = LocalContext.current
    val extended = AllSetTheme.colors

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it }),
        modifier = modifier
    ) {
        if (session == null) return@AnimatedVisibility

        val durationFormatted = remember(session.durationSeconds) {
            val minutes = session.durationSeconds / 60
            val seconds = session.durationSeconds % 60
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }

        val statusText = when (session.state) {
            CallState.ACTIVE -> "$durationFormatted • Tap to return"
            CallState.ON_HOLD -> "On Hold • Tap to return"
            CallState.CONNECTING -> "Connecting..."
            CallState.RINGING -> "Incoming Call..."
            else -> "$durationFormatted • Tap to return"
        }

        val infiniteTransition = rememberInfiniteTransition(label = "call_pulse")
        val pulseScale by infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 1.15f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_scale"
        )

        val displayName = session.callerDisplayName.ifBlank {
            session.phoneNumber.ifBlank { "Active Call" }
        }
        val heldSession = otherSessions.firstOrNull { it.callId != session.callId && !it.isTerminated }
        val activePair = if (session.isOnHold || heldSession != null) extended.leadWarm else extended.callIncoming

        val returnToCall: () -> Unit = {
            try {
                val inCallIntent = Intent(context, InCallActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    putExtra("call_id", session.callId)
                }
                context.startActivity(inCallIntent)
            } catch (e: Exception) {
                android.util.Log.e("OngoingCallBanner", "Failed to return to InCallActivity", e)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding()
                .padding(horizontal = AllSetSpacing.md, vertical = AllSetSpacing.xs)
        ) {
            Surface(
                onClick = returnToCall,
                modifier = Modifier.fillMaxWidth(),
                shape = CallogShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, activePair.border),
                shadowElevation = 4.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .scale(pulseScale)
                                    .background(activePair.container, CircleShape)
                            )
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(activePair.content, CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhoneInTalk,
                                    contentDescription = "Active Call",
                                    tint = if (session.isOnHold || heldSession != null) extended.onWarning else extended.onSuccess,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            val companyColor = MaterialTheme.colorScheme.primary
                            val companyStyle = MaterialTheme.typography.labelSmall
                            val callerHeadline = remember(displayName, session.companyName, companyColor, companyStyle) {
                                buildAnnotatedString {
                                    append(displayName)
                                    if (!session.companyName.isNullOrBlank()) {
                                        withStyle(
                                            SpanStyle(
                                                color = companyColor,
                                                fontSize = companyStyle.fontSize,
                                                fontWeight = FontWeight.Medium
                                            )
                                        ) {
                                            append(" · ${session.companyName}")
                                        }
                                    }
                                }
                            }
                            Text(
                                text = callerHeadline,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = statusText,
                                style = CallogTypography.denseData.tabular(),
                                color = activePair.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalIconButton(
                            onClick = returnToCall,
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInFull,
                                contentDescription = "Return to Call",
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        FilledIconButton(
                            onClick = { onDisconnect(session.callId) },
                            modifier = Modifier.size(AllSetSpacing.minTouchTarget),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = extended.danger,
                                contentColor = extended.onDanger
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.CallEnd,
                                contentDescription = "End Call",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (heldSession != null) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            thickness = 1.dp
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(extended.leadWarm.container.copy(alpha = 0.45f))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                AllSetStatusPill("HELD", extended.leadWarm)
                                Text(
                                    text = heldSession.callerDisplayName.ifBlank { heldSession.phoneNumber },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (onSwapCalls != null) {
                                TextButton(
                                    onClick = onSwapCalls,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SwapCalls,
                                        contentDescription = "Swap Calls",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Swap",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Ongoing Call Banner Light 360dp", showBackground = true, widthDp = 360)
@Preview(
    name = "Ongoing Call Banner Dark 360dp",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true,
    widthDp = 360
)
@Composable
private fun OngoingCallBannerPreview() {
    CallogTheme {
        OngoingCallBanner(
            session = CallSessionState(
                callId = "call_1",
                phoneNumber = "+91 98765 43210",
                callerDisplayName = "Sarah Connor",
                companyName = "Acme Global Technologies Pvt Ltd",
                state = CallState.ACTIVE,
                durationSeconds = 145
            ),
            otherSessions = listOf(
                CallSessionState(
                    callId = "call_2",
                    phoneNumber = "+91 91234 56789",
                    callerDisplayName = "John Matrix",
                    state = CallState.ON_HOLD,
                    durationSeconds = 42
                )
            ),
            onSwapCalls = {},
            onDisconnect = {}
        )
    }
}
