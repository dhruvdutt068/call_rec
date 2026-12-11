package com.example.callog.presentation.components

import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.presentation.navigation3.CrmBottomTab
import com.example.callog.presentation.theme.*

private data class PrimaryNavItem(
    val tab: CrmBottomTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val AllSetPrimaryTabs = listOf(
    PrimaryNavItem(
        tab = CrmBottomTab.CRM,
        label = "CRM",
        selectedIcon = Icons.Filled.Workspaces,
        unselectedIcon = Icons.Outlined.Workspaces
    ),
    PrimaryNavItem(
        tab = CrmBottomTab.DIALER,
        label = "Calls",
        selectedIcon = Icons.Filled.Call,
        unselectedIcon = Icons.Outlined.Call
    ),
    PrimaryNavItem(
        tab = CrmBottomTab.CONTACTS,
        label = "Contacts",
        selectedIcon = Icons.Filled.Contacts,
        unselectedIcon = Icons.Outlined.Contacts
    ),
    PrimaryNavItem(
        tab = CrmBottomTab.RECORDINGS,
        label = "Vault",
        selectedIcon = Icons.Filled.GraphicEq,
        unselectedIcon = Icons.Outlined.GraphicEq
    )
)

/**
 * AllSet UI System 2.0 Bottom Navigation Bar.
 * Clean 4-tab Material 3 [NavigationBar] — zero overlay scrims inside `bottomBar`,
 * guaranteed single-line labels on 360dp compact screens and 130%+ font scale.
 */
@Composable
fun CallogBottomNavigation(
    selectedTab: CrmBottomTab,
    onTabSelected: (CrmBottomTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
        )
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets
        ) {
            AllSetPrimaryTabs.forEach { item ->
                val isSelected = selectedTab == item.tab ||
                    (item.tab == CrmBottomTab.DIALER && selectedTab == CrmBottomTab.CALL_LOGS)
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onTabSelected(item.tab) },
                    icon = {
                        Icon(
                            imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                            contentDescription = item.label
                        )
                    },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    alwaysShowLabel = true,
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

/**
 * Shell-level Quick Actions ModalBottomSheet (lives OUTSIDE `Scaffold.bottomBar` so
 * opening it never collapses or alters the underlying screen's scaffold padding).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllSetQuickActionsSheet(
    onDismiss: () -> Unit,
    onAddContact: () -> Unit,
    onCreateTask: () -> Unit,
    onScheduleMeeting: () -> Unit,
    onOpenDialpad: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = AllSetTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = CallogShapes.dialog,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AllSetSpacing.lg)
                .padding(bottom = AllSetSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
        ) {
            Text(
                text = "Quick Actions",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Create CRM records or place a call in one tap",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
            ) {
                QuickActionTile(
                    title = "Add Contact",
                    subtitle = "Save CRM lead",
                    icon = Icons.Default.PersonAdd,
                    colors = colors.callOutgoing,
                    onClick = {
                        onDismiss()
                        onAddContact()
                    },
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    title = "New Task",
                    subtitle = "Follow-up item",
                    icon = Icons.Default.AddTask,
                    colors = colors.leadWarm,
                    onClick = {
                        onDismiss()
                        onCreateTask()
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
            ) {
                QuickActionTile(
                    title = "Schedule Meeting",
                    subtitle = "Book consultation",
                    icon = Icons.Default.Event,
                    colors = colors.leadCustomer,
                    onClick = {
                        onDismiss()
                        onScheduleMeeting()
                    },
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    title = "Open Dialpad",
                    subtitle = "Place a call",
                    icon = Icons.Default.Dialpad,
                    colors = colors.callIncoming,
                    onClick = {
                        onDismiss()
                        onOpenDialpad()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    colors: SemanticPair,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = CallogShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(AllSetSpacing.md),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CallogShapes.interactive)
                    .background(colors.container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.content,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Preview(name = "Bottom Nav Light 360dp", showBackground = true, widthDp = 360)
@Preview(name = "Bottom Nav Dark 360dp", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Preview(name = "Bottom Nav 130% Font", fontScale = 1.3f, showBackground = true, widthDp = 360)
@Composable
private fun CallogBottomNavigationPreview() {
    CallogTheme {
        CallogBottomNavigation(
            selectedTab = CrmBottomTab.CRM,
            onTabSelected = {}
        )
    }
}
