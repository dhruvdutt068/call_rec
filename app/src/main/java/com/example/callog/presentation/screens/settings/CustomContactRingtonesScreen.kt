package com.example.callog.presentation.screens.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.callog.presentation.components.AllSetEmptyState
import com.example.callog.presentation.components.AllSetStatusPill
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.AllSetSpacing
import com.example.callog.presentation.theme.AllSetTheme
import com.example.callog.presentation.theme.CallogShapes
import com.example.callog.presentation.theme.CallogTypography
import com.example.callog.presentation.theme.leadStatusPair
import com.example.callog.presentation.theme.tabular
import com.example.callog.presentation.viewmodel.CustomContactRingtonesViewModel
import com.example.callog.presentation.viewmodel.RingtoneContactItem
import com.example.callog.presentation.viewmodel.RingtoneLeadFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomContactRingtonesScreen(
    onBackClick: () -> Unit,
    onContactProfileClick: ((contactId: String) -> Unit)? = null,
    onDeviceContactClick: ((androidContactId: String) -> Unit)? = null,
    viewModel: CustomContactRingtonesViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeItem by remember { mutableStateOf<RingtoneContactItem?>(null) }
    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    var playingKey by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPreview() {
        runCatching {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        mediaPlayer = null
        playingKey = null
    }

    fun togglePreview(item: RingtoneContactItem) {
        if (playingKey == item.key) {
            stopPreview()
            return
        }
        val uriStr = item.ringtoneUri?.takeIf { it.isNotBlank() } ?: return
        stopPreview()
        runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build()
                )
                setDataSource(context, Uri.parse(uriStr))
                setOnPreparedListener { mp ->
                    if (mediaPlayer === mp) {
                        mp.start()
                    } else {
                        mp.release()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stopPreview()
                    true
                }
                setOnCompletionListener { stopPreview() }
                prepareAsync()
            }
            mediaPlayer = player
            playingKey = item.key
        }.onFailure {
            stopPreview()
            Toast.makeText(context, "Unable to preview ringtone.", Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPreview() }
    }

    LaunchedEffect(Unit) {
        viewModel.feedback.collect { event ->
            snackbarHostState.showSnackbar(
                message = event.message,
                duration = SnackbarDuration.Short
            )
        }
    }

    val writeContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingPermissionAction?.invoke()
        } else {
            Toast.makeText(
                context,
                "WRITE_CONTACTS permission is required to save custom contact ringtones.",
                Toast.LENGTH_SHORT
            ).show()
        }
        pendingPermissionAction = null
    }

    fun applyRingtone(item: RingtoneContactItem, uriString: String?) {
        stopPreview()
        if (uriString != null) {
            viewModel.assignRingtone(item, uriString) {
                pendingPermissionAction = { applyRingtone(item, uriString) }
                writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
            }
        } else {
            viewModel.resetRingtone(item) {
                pendingPermissionAction = { applyRingtone(item, null) }
                writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
            }
        }
    }

    val systemRingtonePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val item = activeItem ?: return@rememberLauncherForActivityResult
        if (activityResult.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = activityResult.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            applyRingtone(item, pickedUri?.toString())
        }
        activeItem = null
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val item = activeItem ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            applyRingtone(item, uri.toString())
        }
        activeItem = null
    }

    val subtitleText = remember(uiState) {
        val filterLabel = when (val filter = uiState.selectedFilter) {
            is RingtoneLeadFilter.All -> "All contacts"
            is RingtoneLeadFilter.HasCustomRingtone -> "Custom ringtones"
            is RingtoneLeadFilter.Status -> filter.statusName
            is RingtoneLeadFilter.Unlinked -> "Non-CRM"
        }
        "$filterLabel • ${uiState.items.size} shown • ${uiState.customRingtoneCount} custom"
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Custom Contact Ringtones",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.refresh() },
                        enabled = !uiState.isRefreshing
                    ) {
                        if (uiState.isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh contacts"
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Search Bar
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = { viewModel.onSearchQueryChanged(it) },
                placeholder = { Text("Search name, number, or lead status...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChanged("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = CallogShapes.inputShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            )

            // Lead Status Filter Bar
            LeadStatusFilterRow(
                selectedFilter = uiState.selectedFilter,
                allCount = uiState.allCount,
                customRingtoneCount = uiState.customRingtoneCount,
                unlinkedCount = uiState.unlinkedCount,
                statusOptions = uiState.statusOptions,
                onFilterSelected = { viewModel.onFilterSelected(it) }
            )

            if (uiState.isRefreshing && uiState.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (uiState.items.isEmpty()) {
                val hasActiveConstraint = uiState.selectedFilter != RingtoneLeadFilter.All || uiState.searchQuery.isNotBlank()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    AllSetEmptyState(
                        icon = Icons.Default.FilterList,
                        title = if (hasActiveConstraint) "No Matching Contacts" else "No Contacts Found",
                        description = when {
                            uiState.searchQuery.isNotBlank() ->
                                "No contacts match '${uiState.searchQuery}' in this filter."
                            uiState.selectedFilter is RingtoneLeadFilter.HasCustomRingtone ->
                                "No contacts have a custom ringtone assigned yet."
                            uiState.selectedFilter is RingtoneLeadFilter.Status ->
                                "No contacts currently have lead status '${(uiState.selectedFilter as RingtoneLeadFilter.Status).statusName}'."
                            uiState.selectedFilter is RingtoneLeadFilter.Unlinked ->
                                "All contacts are linked to a CRM lead status."
                            else -> "Sync your CRM leads or allow contacts permission to manage ringtones."
                        },
                        actionLabel = if (hasActiveConstraint) "Show All" else null,
                        onActionClick = if (hasActiveConstraint) {
                            {
                                viewModel.onFilterSelected(RingtoneLeadFilter.All)
                                viewModel.onSearchQueryChanged("")
                            }
                        } else null
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    items(uiState.items, key = { it.key }) { item ->
                        ContactRingtoneRow(
                            item = item,
                            isPlaying = playingKey == item.key,
                            onTogglePreview = { togglePreview(item) },
                            onOpenProfile = {
                                val profileId = item.profileNavigationId
                                when {
                                    profileId != null && onContactProfileClick != null ->
                                        onContactProfileClick(profileId)
                                    item.androidContactId != null && onDeviceContactClick != null ->
                                        onDeviceContactClick(item.androidContactId)
                                }
                            },
                            canOpenProfile = (item.profileNavigationId != null && onContactProfileClick != null) ||
                                (item.androidContactId != null && onDeviceContactClick != null),
                            onPickSystemRingtone = {
                                stopPreview()
                                activeItem = item
                                val existingUri = item.ringtoneUri?.let { Uri.parse(it) }
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                }
                                systemRingtonePicker.launch(intent)
                            },
                            onPickAudioFile = {
                                stopPreview()
                                activeItem = item
                                audioFilePicker.launch(arrayOf("audio/*"))
                            },
                            onResetDefault = {
                                applyRingtone(item, null)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LeadStatusFilterRow(
    selectedFilter: RingtoneLeadFilter,
    allCount: Int,
    customRingtoneCount: Int,
    unlinkedCount: Int,
    statusOptions: List<com.example.callog.presentation.viewmodel.StatusFilterOption>,
    onFilterSelected: (RingtoneLeadFilter) -> Unit
) {
    val extendedColors = AllSetTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusFilterPill(
            label = "All",
            count = allCount,
            selected = selectedFilter is RingtoneLeadFilter.All,
            onClick = { onFilterSelected(RingtoneLeadFilter.All) }
        )

        StatusFilterPill(
            label = "Custom",
            count = customRingtoneCount,
            selected = selectedFilter is RingtoneLeadFilter.HasCustomRingtone,
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
            },
            onClick = { onFilterSelected(RingtoneLeadFilter.HasCustomRingtone) }
        )

        statusOptions.forEach { option ->
            val isSelected = selectedFilter is RingtoneLeadFilter.Status &&
                ((option.statusId != null && selectedFilter.statusId == option.statusId) ||
                    selectedFilter.statusName.equals(option.statusName, ignoreCase = true))
            val pair = extendedColors.leadStatusPair(option.statusName)

            StatusFilterPill(
                label = option.statusName,
                count = option.count,
                selected = isSelected,
                selectedContainerColor = pair.container,
                selectedContentColor = pair.content,
                onClick = {
                    onFilterSelected(
                        RingtoneLeadFilter.Status(
                            statusId = option.statusId,
                            statusName = option.statusName
                        )
                    )
                }
            )
        }

        if (unlinkedCount > 0) {
            StatusFilterPill(
                label = "Non-CRM",
                count = unlinkedCount,
                selected = selectedFilter is RingtoneLeadFilter.Unlinked,
                onClick = { onFilterSelected(RingtoneLeadFilter.Unlinked) }
            )
        }
    }
}

@Composable
private fun StatusFilterPill(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
    selectedContainerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primaryContainer,
    selectedContentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onPrimaryContainer
) {
    val containerColor = if (selected) selectedContainerColor else MaterialTheme.colorScheme.surface
    val contentColor = if (selected) selectedContentColor else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) selectedContentColor.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant

    Surface(
        onClick = onClick,
        shape = CallogShapes.interactive,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            if (leadingIcon != null) {
                leadingIcon()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
            Surface(
                shape = CircleShape,
                color = if (selected) contentColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = "$count",
                    style = CallogTypography.statusLabel.tabular(),
                    color = if (selected) contentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun ContactRingtoneRow(
    item: RingtoneContactItem,
    isPlaying: Boolean,
    canOpenProfile: Boolean,
    onTogglePreview: () -> Unit,
    onOpenProfile: () -> Unit,
    onPickSystemRingtone: () -> Unit,
    onPickAudioFile: () -> Unit,
    onResetDefault: () -> Unit
) {
    val extendedColors = AllSetTheme.colors
    val canAssign = item.primaryPhone.isNotBlank() || item.androidContactId != null

    GlassyCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (canOpenProfile) Modifier.clickable { onOpenProfile() } else Modifier)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        if (item.primaryPhone.isNotBlank()) add(item.primaryPhone)
                        if (!item.leadStageName.isNullOrBlank()) add(item.leadStageName)
                        if (item.androidContactId == null && item.leadMasterId != null) add("CRM only")
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (!item.leadStatusName.isNullOrBlank()) {
                        AllSetStatusPill(
                            label = item.leadStatusName,
                            colors = extendedColors.leadStatusPair(item.leadStatusName)
                        )
                    }
                    if (item.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (canOpenProfile) {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = "Open contact profile",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = if (item.hasCustomRingtone) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = item.ringtoneTitle,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (item.hasCustomRingtone) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (item.hasCustomRingtone) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (item.hasCustomRingtone && !item.ringtoneUri.isNullOrBlank()) {
                    FilledTonalIconButton(
                        onClick = onTogglePreview,
                        enabled = !item.isBusy,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Stop preview" else "Preview ringtone",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onPickSystemRingtone,
                    enabled = canAssign && !item.isBusy,
                    shape = CallogShapes.interactive,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Ringtone", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onPickAudioFile,
                    enabled = canAssign && !item.isBusy,
                    shape = CallogShapes.interactive,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AudioFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Audio File", maxLines = 1, softWrap = false)
                }
                if (item.hasCustomRingtone) {
                    IconButton(
                        onClick = onResetDefault,
                        enabled = !item.isBusy
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = "Reset to system default"
                        )
                    }
                }
            }
        }
    }
}
