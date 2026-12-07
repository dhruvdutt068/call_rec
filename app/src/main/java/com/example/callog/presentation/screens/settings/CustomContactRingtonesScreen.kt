package com.example.callog.presentation.screens.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.domain.coordinator.ContactRingtoneCoordinator
import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.model.DeviceContact
import com.example.callog.domain.repository.DeviceContactsRepository
import com.example.callog.presentation.components.GlassyCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomContactRingtonesScreen(
    deviceContactsRepository: DeviceContactsRepository,
    contactRingtoneCoordinator: ContactRingtoneCoordinator,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val contacts by deviceContactsRepository.observeContacts().collectAsState(initial = emptyList())
    var searchQuery by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }

    val ringtoneTitles = remember { mutableStateMapOf<String, String>() }
    val ringtoneUris = remember { mutableStateMapOf<String, String?>() }
    val busyContacts = remember { mutableStateMapOf<String, Boolean>() }

    var activeContactId by remember { mutableStateOf<String?>(null) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val writeContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingAction?.invoke()
        } else {
            Toast.makeText(
                context,
                "WRITE_CONTACTS permission is required to save custom contact ringtones.",
                Toast.LENGTH_SHORT
            ).show()
        }
        pendingAction = null
    }

    fun applyRingtone(contactId: String, uriString: String?) {
        scope.launch {
            busyContacts[contactId] = true
            val result = if (uriString != null) {
                contactRingtoneCoordinator.assignRingtone(contactId, uriString)
            } else {
                contactRingtoneCoordinator.resetToDefault(contactId)
            }
            when (result) {
                is ContactOperationResult.Success -> {
                    val info = contactRingtoneCoordinator.getRingtoneInfo(contactId)
                    ringtoneUris[contactId] = info.first
                    ringtoneTitles[contactId] = info.second
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                }
                is ContactOperationResult.PermissionRequired -> {
                    pendingAction = { applyRingtone(contactId, uriString) }
                    writeContactsPermissionLauncher.launch(Manifest.permission.WRITE_CONTACTS)
                }
                is ContactOperationResult.Error -> {
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                }
                else -> {
                    Toast.makeText(
                        context,
                        "Could not update ringtone (${result::class.simpleName})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            busyContacts[contactId] = false
        }
    }

    val systemRingtonePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        val contactId = activeContactId ?: return@rememberLauncherForActivityResult
        if (activityResult.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: Uri? = activityResult.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            applyRingtone(contactId, pickedUri?.toString())
        }
        activeContactId = null
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val contactId = activeContactId ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            applyRingtone(contactId, uri.toString())
        }
        activeContactId = null
    }

    LaunchedEffect(Unit) {
        if (contacts.isEmpty()) {
            isRefreshing = true
            deviceContactsRepository.refreshContacts()
            isRefreshing = false
        }
    }

    val filteredContacts = remember(contacts, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            contacts
        } else {
            contacts.filter { contact ->
                contact.displayName.contains(q, ignoreCase = true) ||
                    contact.phoneNumbers.any { it.number.contains(q, ignoreCase = true) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Custom Contact Ringtones",
                        fontWeight = FontWeight.Bold
                    )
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
                        onClick = {
                            scope.launch {
                                isRefreshing = true
                                deviceContactsRepository.refreshContacts()
                                isRefreshing = false
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh contacts"
                        )
                    }
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search device contacts...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )

            if (isRefreshing && filteredContacts.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (filteredContacts.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No device contacts found.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredContacts, key = { it.androidContactId }) { contact ->
                        LaunchedEffect(contact.androidContactId) {
                            if (!ringtoneTitles.containsKey(contact.androidContactId)) {
                                val info = contactRingtoneCoordinator.getRingtoneInfo(contact.androidContactId)
                                ringtoneUris[contact.androidContactId] = info.first
                                ringtoneTitles[contact.androidContactId] = info.second
                            }
                        }

                        ContactRingtoneRow(
                            contact = contact,
                            ringtoneTitle = ringtoneTitles[contact.androidContactId] ?: "Loading...",
                            hasCustomRingtone = !ringtoneUris[contact.androidContactId].isNullOrBlank(),
                            isBusy = busyContacts[contact.androidContactId] == true,
                            onPickSystemRingtone = {
                                activeContactId = contact.androidContactId
                                val existingUri = ringtoneUris[contact.androidContactId]?.let { Uri.parse(it) }
                                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
                                }
                                systemRingtonePicker.launch(intent)
                            },
                            onPickAudioFile = {
                                activeContactId = contact.androidContactId
                                audioFilePicker.launch(arrayOf("audio/*"))
                            },
                            onResetDefault = {
                                applyRingtone(contact.androidContactId, null)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRingtoneRow(
    contact: DeviceContact,
    ringtoneTitle: String,
    hasCustomRingtone: Boolean,
    isBusy: Boolean,
    onPickSystemRingtone: () -> Unit,
    onPickAudioFile: () -> Unit,
    onResetDefault: () -> Unit
) {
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = contact.displayName.ifBlank { "Unnamed Contact" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val primaryNumber = contact.phoneNumbers.firstOrNull()?.number
                    if (!primaryNumber.isNullOrBlank()) {
                        Text(
                            text = primaryNumber,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = if (hasCustomRingtone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = ringtoneTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasCustomRingtone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onPickSystemRingtone,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Ringtone", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPickAudioFile,
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AudioFile,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Audio File", maxLines = 1)
                }
                if (hasCustomRingtone) {
                    IconButton(
                        onClick = onResetDefault,
                        enabled = !isBusy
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
