package com.example.callog.presentation.screens.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.example.callog.domain.repository.RingtoneRepository
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.*

enum class RingtoneTarget(
    val title: String,
    val description: String,
    val icon: ImageVector
) {
    HOT("Hot Lead Ringtone", "Ringtone played for high-intent, ready-to-buy leads.", Icons.Default.LocalFireDepartment),
    WARM("Warm Lead Ringtone", "Ringtone played for engaged prospects & active discussions.", Icons.Default.Bolt),
    COLD("Cold Lead Ringtone", "Ringtone played for new prospects & cold outreach calls.", Icons.Default.AcUnit),
    CUSTOMER("Customer / VIP Ringtone", "Ringtone played for active customers & enterprise accounts.", Icons.Default.WorkspacePremium),
    DEFAULT("Default Phone Ringtone", "Fallback ringtone for uncategorized or system numbers.", Icons.Default.NotificationsActive)
}

private fun RingtoneTarget.semanticPair(colors: AllSetExtendedColors): SemanticPair = when (this) {
    RingtoneTarget.HOT -> colors.leadHot
    RingtoneTarget.WARM -> colors.leadWarm
    RingtoneTarget.COLD -> colors.leadCold
    RingtoneTarget.CUSTOMER -> colors.leadCustomer
    RingtoneTarget.DEFAULT -> colors.syncPending
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrmRingtoneSettingsScreen(
    ringtoneRepository: RingtoneRepository,
    onBackClick: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null,
    onNavigateToCustomContactRingtones: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Local mutable states for the active URIs
    var hotUri by remember { mutableStateOf(ringtoneRepository.hotLead()) }
    var warmUri by remember { mutableStateOf(ringtoneRepository.warmLead()) }
    var coldUri by remember { mutableStateOf(ringtoneRepository.coldLead()) }
    var customerUri by remember { mutableStateOf(ringtoneRepository.customer()) }

    var activePickerTarget by remember { mutableStateOf<RingtoneTarget?>(null) }
    var importingTarget by remember { mutableStateOf<RingtoneTarget?>(null) }
    var playingTarget by remember { mutableStateOf<RingtoneTarget?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopAudio() {
        try {
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            }
            vibrator?.cancel()
        } catch (_: Exception) {}
        mediaPlayer?.let {
            if (it.isPlaying) it.stop()
            it.release()
        }
        mediaPlayer = null
        playingTarget = null
    }

    DisposableEffect(Unit) {
        onDispose {
            stopAudio()
        }
    }

    fun playAudio(target: RingtoneTarget, uri: Uri?) {
        stopAudio()
        val targetUri = uri ?: ringtoneRepository.default()
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .build()
                )
                setDataSource(context, targetUri)
                setOnPreparedListener { mp ->
                    if (mediaPlayer === mp) {
                        mp.start()
                    } else {
                        mp.release()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stopAudio()
                    true
                }
                setOnCompletionListener {
                    stopAudio()
                }
                prepareAsync()
            }
            mediaPlayer = player
            playingTarget = target

            // Trigger authentic lead status vibration profile for test audition
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                }
                val pattern = when (target) {
                    RingtoneTarget.HOT -> longArrayOf(0, 250, 150, 250, 1000)
                    RingtoneTarget.WARM -> longArrayOf(0, 1000, 1000)
                    RingtoneTarget.COLD -> longArrayOf(0, 150, 2500)
                    else -> longArrayOf(0, 800, 800)
                }
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            } catch (_: Exception) {}
        } catch (e: Exception) {
            stopAudio()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = activePickerTarget
        activePickerTarget = null
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            val chosenUri: Uri? = result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (chosenUri != null) {
                scope.launch {
                    importingTarget = target
                    val importResult = when (target) {
                        RingtoneTarget.HOT -> ringtoneRepository.importRingtoneForLeadHot(chosenUri)
                        RingtoneTarget.WARM -> ringtoneRepository.importRingtoneForLeadWarm(chosenUri)
                        RingtoneTarget.COLD -> ringtoneRepository.importRingtoneForLeadCold(chosenUri)
                        RingtoneTarget.CUSTOMER -> ringtoneRepository.importRingtoneForCustomer(chosenUri)
                        else -> Result.failure(IllegalArgumentException("Unsupported target: $target"))
                    }
                    importingTarget = null
                    importResult.onSuccess { savedInternalUri ->
                        when (target) {
                            RingtoneTarget.HOT -> hotUri = savedInternalUri
                            RingtoneTarget.WARM -> warmUri = savedInternalUri
                            RingtoneTarget.COLD -> coldUri = savedInternalUri
                            RingtoneTarget.CUSTOMER -> customerUri = savedInternalUri
                            else -> {}
                        }
                        snackbarHostState.showSnackbar("${target.title} imported and saved")
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar("Failed to import ringtone: ${err.localizedMessage ?: "Unknown error"}")
                    }
                }
            } else {
                when (target) {
                    RingtoneTarget.HOT -> {
                        ringtoneRepository.setRingtoneForLeadHot(null)
                        hotUri = null
                    }
                    RingtoneTarget.WARM -> {
                        ringtoneRepository.setRingtoneForLeadWarm(null)
                        warmUri = null
                    }
                    RingtoneTarget.COLD -> {
                        ringtoneRepository.setRingtoneForLeadCold(null)
                        coldUri = null
                    }
                    RingtoneTarget.CUSTOMER -> {
                        ringtoneRepository.setRingtoneForCustomer(null)
                        customerUri = null
                    }
                    else -> {}
                }
            }
        }
    }

    fun launchRingtonePicker(target: RingtoneTarget, currentUri: Uri?) {
        activePickerTarget = target
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select ${target.title}")
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentUri ?: ringtoneRepository.default())
        }
        pickerLauncher.launch(intent)
    }

    fun getRingtoneTitle(uri: Uri?): String {
        return ringtoneRepository.getRingtoneTitle(uri)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "CRM Ringtone Policy",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    if (onBackClick != null) {
                        IconButton(onClick = onBackClick) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    } else if (onMenuClick != null) {
                        IconButton(onClick = onMenuClick) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Open Menu"
                            )
                        }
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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Info Banner
            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Smart Lead Ringtone Automation",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "AllSet plays distinct sounds so you instantly recognize Hot, Warm, and Customer calls before answering.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            Text(
                text = "Lead Categories",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 8.dp)
            )

            if (onNavigateToCustomContactRingtones != null) {
                GlassyCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LibraryMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Per-Contact Custom Ringtones",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Overrides CRM lead status rules for individual contacts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = onNavigateToCustomContactRingtones,
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Text("Manage", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // 1. Hot Leads Card
            RingtoneCategoryCard(
                target = RingtoneTarget.HOT,
                ringtoneTitle = getRingtoneTitle(hotUri),
                isPlaying = playingTarget == RingtoneTarget.HOT,
                isImporting = importingTarget == RingtoneTarget.HOT,
                onPlayToggle = {
                    if (playingTarget == RingtoneTarget.HOT) stopAudio()
                    else playAudio(RingtoneTarget.HOT, hotUri)
                },
                onChangeRingtone = { launchRingtonePicker(RingtoneTarget.HOT, hotUri) },
                onResetToDefault = {
                    ringtoneRepository.setRingtoneForLeadHot(null)
                    hotUri = null
                },
                isCustomSet = hotUri != null
            )

            // 2. Warm Leads Card
            RingtoneCategoryCard(
                target = RingtoneTarget.WARM,
                ringtoneTitle = getRingtoneTitle(warmUri),
                isPlaying = playingTarget == RingtoneTarget.WARM,
                isImporting = importingTarget == RingtoneTarget.WARM,
                onPlayToggle = {
                    if (playingTarget == RingtoneTarget.WARM) stopAudio()
                    else playAudio(RingtoneTarget.WARM, warmUri)
                },
                onChangeRingtone = { launchRingtonePicker(RingtoneTarget.WARM, warmUri) },
                onResetToDefault = {
                    ringtoneRepository.setRingtoneForLeadWarm(null)
                    warmUri = null
                },
                isCustomSet = warmUri != null
            )

            // 3. Cold Leads Card
            RingtoneCategoryCard(
                target = RingtoneTarget.COLD,
                ringtoneTitle = getRingtoneTitle(coldUri),
                isPlaying = playingTarget == RingtoneTarget.COLD,
                isImporting = importingTarget == RingtoneTarget.COLD,
                onPlayToggle = {
                    if (playingTarget == RingtoneTarget.COLD) stopAudio()
                    else playAudio(RingtoneTarget.COLD, coldUri)
                },
                onChangeRingtone = { launchRingtonePicker(RingtoneTarget.COLD, coldUri) },
                onResetToDefault = {
                    ringtoneRepository.setRingtoneForLeadCold(null)
                    coldUri = null
                },
                isCustomSet = coldUri != null
            )

            // 4. Customers Card
            RingtoneCategoryCard(
                target = RingtoneTarget.CUSTOMER,
                ringtoneTitle = getRingtoneTitle(customerUri),
                isPlaying = playingTarget == RingtoneTarget.CUSTOMER,
                isImporting = importingTarget == RingtoneTarget.CUSTOMER,
                onPlayToggle = {
                    if (playingTarget == RingtoneTarget.CUSTOMER) stopAudio()
                    else playAudio(RingtoneTarget.CUSTOMER, customerUri)
                },
                onChangeRingtone = { launchRingtonePicker(RingtoneTarget.CUSTOMER, customerUri) },
                onResetToDefault = {
                    ringtoneRepository.setRingtoneForCustomer(null)
                    customerUri = null
                },
                isCustomSet = customerUri != null
            )

            // 5. System Default Info
            GlassyCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "System Fallback Ringtone",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = getRingtoneTitle(ringtoneRepository.default()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            if (playingTarget == RingtoneTarget.DEFAULT) stopAudio()
                            else playAudio(RingtoneTarget.DEFAULT, ringtoneRepository.default())
                        },
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = if (playingTarget == RingtoneTarget.DEFAULT) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = "Test Audio",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RingtoneCategoryCard(
    target: RingtoneTarget,
    ringtoneTitle: String,
    isPlaying: Boolean,
    isImporting: Boolean = false,
    onPlayToggle: () -> Unit,
    onChangeRingtone: () -> Unit,
    onResetToDefault: () -> Unit,
    isCustomSet: Boolean
) {
    val semanticPair = target.semanticPair(AllSetTheme.colors)
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isPlaying) 1.1f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    GlassyCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(semanticPair.container)
                            .border(1.dp, semanticPair.border, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = target.icon,
                            contentDescription = null,
                            tint = semanticPair.content,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = target.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isCustomSet) {
                    IconButton(
                        onClick = onResetToDefault,
                        enabled = !isImporting,
                        modifier = Modifier.size(AllSetSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = "Reset ${target.title} to default",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Current Tone Row & Controls
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onPlayToggle,
                            enabled = !isImporting,
                            modifier = Modifier
                                .size(AllSetSpacing.minTouchTarget)
                                .scale(if (isPlaying) pulseScale else 1f)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.StopCircle else Icons.Default.PlayCircle,
                                contentDescription = if (isPlaying) "Stop" else "Play",
                                tint = if (isPlaying) AllSetTheme.colors.danger else semanticPair.content,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isImporting) "Importing audio..." else ringtoneTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isCustomSet) semanticPair.content else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isImporting) "Saving to private storage..." else if (isCustomSet) "Custom Rule Active" else "Inheriting Default",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCustomSet) semanticPair.content else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = onChangeRingtone,
                        enabled = !isImporting,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = semanticPair.container,
                            contentColor = semanticPair.content
                        )
                    ) {
                        if (isImporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = semanticPair.content
                            )
                        } else {
                            Text("Change", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}
