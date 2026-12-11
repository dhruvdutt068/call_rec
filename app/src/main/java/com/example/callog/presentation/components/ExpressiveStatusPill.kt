package com.example.callog.presentation.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.presentation.theme.*

@Composable
fun ExpressiveStatusPill(
    label: String,
    accentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CallogShapes.pill,
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = label,
                style = CallogTypography.statusLabel,
                color = accentColor
            )
        }
    }
}

@Composable
fun LeadStatusPill(
    status: com.example.callog.domain.model.LeadStatus,
    modifier: Modifier = Modifier
) {
    LeadStatusPill(status = status.name, modifier = modifier)
}

@Composable
fun LeadStatusPill(
    status: String,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    val icon = when (status.uppercase()) {
        "HOT" -> Icons.Default.Whatshot
        "WARM" -> Icons.Default.WbSunny
        "COLD" -> Icons.Default.AcUnit
        "FOLLOW_UP", "FOLLOWUP" -> Icons.Default.Schedule
        "CUSTOMER" -> Icons.Default.BusinessCenter
        "VIP" -> Icons.Default.Star
        "WON" -> Icons.Default.CheckCircle
        else -> Icons.Default.Info
    }
    AllSetStatusPill(
        label = status.uppercase(),
        colors = extended.leadStatusPair(status),
        icon = icon,
        modifier = modifier
    )
}

@Composable
fun SyncStatusPill(
    syncStatus: String = "",
    status: String = syncStatus,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    val effectiveStatus = if (syncStatus.isNotEmpty()) syncStatus else status
    val (label, icon) = when (effectiveStatus.uppercase()) {
        "SYNCED", "SUCCESS" -> "Synced" to Icons.Default.CloudDone
        "UPLOADING", "SYNCING" -> "Syncing..." to Icons.Default.CloudUpload
        "FAILED", "ERROR" -> "Failed" to Icons.Default.CloudOff
        else -> "Pending" to Icons.Default.CloudQueue
    }
    AllSetStatusPill(
        label = label,
        colors = extended.syncStatusPair(effectiveStatus),
        icon = icon,
        modifier = modifier
    )
}

@Composable
fun PriorityPill(
    priority: com.example.callog.domain.model.LeadPriority,
    modifier: Modifier = Modifier
) {
    PriorityPill(priority = priority.name, modifier = modifier)
}

@Composable
fun PriorityPill(
    priority: String,
    modifier: Modifier = Modifier
) {
    val extended = AllSetTheme.colors
    val (pair, icon) = when (priority.uppercase()) {
        "HIGH", "URGENT" -> extended.leadHot to Icons.Default.PriorityHigh
        "MEDIUM" -> extended.leadWarm to Icons.Default.Remove
        "LOW" -> extended.leadFollowUp to Icons.Default.ArrowDownward
        else -> extended.syncPending to Icons.Default.Flag
    }
    AllSetStatusPill(
        label = priority.uppercase(),
        colors = pair,
        icon = icon,
        modifier = modifier
    )
}

@Preview(name = "Status Pills - Light", showBackground = true)
@Preview(name = "Status Pills - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun ExpressiveStatusPillsPreview() {
    CallogTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(
                modifier = Modifier.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LeadStatusPill(status = "HOT")
                LeadStatusPill(status = "WARM")
                SyncStatusPill(syncStatus = "SYNCED")
                PriorityPill(priority = "High")
            }
        }
    }
}
