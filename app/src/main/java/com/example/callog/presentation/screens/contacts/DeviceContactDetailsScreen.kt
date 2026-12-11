package com.example.callog.presentation.screens.contacts

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.callog.domain.coordinator.ContactRingtoneCoordinator
import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.model.DeviceContact
import com.example.callog.domain.model.Person
import com.example.callog.domain.repository.DeviceContactsRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.presentation.components.ContactAvatar
import com.example.callog.presentation.components.ExpressiveLoadingView
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceContactDetailsScreen(
    androidContactId: String,
    deviceContactsRepository: DeviceContactsRepository,
    personRepository: PersonRepository,
    contactRingtoneCoordinator: ContactRingtoneCoordinator? = null,
    onBackClick: () -> Unit,
    onNavigateToCloudProfile: (personId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var contact by remember { mutableStateOf<DeviceContact?>(null) }
    var linkedPerson by remember { mutableStateOf<Person?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var showCreateDialog by remember { mutableStateOf(false) }

    var ringtoneTitle by remember { mutableStateOf("System Default") }
    var currentRingtoneUri by remember { mutableStateOf<String?>(null) }
    var isRingtoneLoading by remember { mutableStateOf(false) }
    var pendingRingtoneAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val writeContactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingRingtoneAction?.invoke()
            pendingRingtoneAction = null
        } else {
            pendingRingtoneAction = null
            android.widget.Toast.makeText(
                context,
                "WRITE_CONTACTS permission is required to save custom ringtones.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun applyRingtoneSelection(uriString: String?) {
        if (contactRingtoneCoordinator == null) return
        coroutineScope.launch {
            isRingtoneLoading = true
            val phones = contact?.phoneNumbers?.map { it.number }.orEmpty()
            val res = if (uriString != null) {
                contactRingtoneCoordinator.assignRingtone(androidContactId, uriString, phones)
            } else {
                contactRingtoneCoordinator.resetToDefault(androidContactId, phones)
            }
            when (res) {
                is ContactOperationResult.Success -> {
                    currentRingtoneUri = res.ringtoneUri
                    ringtoneTitle = contactRingtoneCoordinator.getRingtoneInfo(androidContactId).second
                    android.widget.Toast.makeText(
                        context,
                        if (res.ringtoneUri != null) "Custom ringtone updated: $ringtoneTitle" else "Ringtone reset to default",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                is ContactOperationResult.PermissionRequired -> {
                    pendingRingtoneAction = { applyRingtoneSelection(uriString) }
                    writeContactsPermissionLauncher.launch(android.Manifest.permission.WRITE_CONTACTS)
                }
                is ContactOperationResult.Error -> {
                    android.widget.Toast.makeText(
                        context,
                        res.message,
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                else -> {
                    android.widget.Toast.makeText(
                        context,
                        "Could not update ringtone: ${res::class.simpleName}",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            isRingtoneLoading = false
        }
    }

    LaunchedEffect(androidContactId) {
        isLoading = true
        val found = deviceContactsRepository.getContactById(androidContactId)
        contact = found
        if (found != null) {
            val primaryNormalized = found.phoneNumbers.firstOrNull()?.normalizedNumber
            if (primaryNormalized != null) {
                linkedPerson = personRepository.findPersonByNormalizedPhone(primaryNormalized)
            }
        }
        if (contactRingtoneCoordinator != null) {
            val (uri, title) = contactRingtoneCoordinator.getRingtoneInfo(androidContactId)
            currentRingtoneUri = uri
            ringtoneTitle = title
        }
        isLoading = false
    }

    // System Ringtone Picker Launcher
    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            applyRingtoneSelection(pickedUri?.toString())
        }
    }

    // SAF Document Audio Picker Launcher
    val audioDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri ->
        if (pickedUri != null) {
            applyRingtoneSelection(pickedUri.toString())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = contact?.displayName ?: "Device Contact",
                        style = CallogTypography.sectionTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    titleContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        if (isLoading) {
            ExpressiveLoadingView(
                message = "Loading contact details...",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        } else if (contact == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Device contact not found",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val currentContact = contact!!
            val initials = remember(currentContact.displayName) {
                val parts = currentContact.displayName.trim().split("\\s+".toRegex())
                if (parts.size >= 2) {
                    "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
                } else {
                    currentContact.displayName.take(1).uppercase()
                }
            }

            LazyColumn(
                modifier = modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                // Header Profile Card
                item {
                    GlassyCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ContactAvatar(
                                name = currentContact.displayName,
                                initials = initials,
                                photoUri = currentContact.photoUri,
                                modifier = Modifier.size(72.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = currentContact.displayName,
                                style = CallogTypography.entityName,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                shape = CallogShapes.subtle,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PhoneAndroid,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Phone Address Book",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // CRM Linking Status Card
                item {
                    GlassyCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "CRM Status",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )

                                if (linkedPerson != null) {
                                    Surface(
                                        shape = CallogShapes.subtle,
                                        color = AllSetTeal.copy(alpha = 0.15f)
                                    ) {
                                        Text(
                                            text = "Linked",
                                            style = CallogTypography.statusLabel,
                                            color = AllSetTeal,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                } else {
                                    Surface(
                                        shape = CallogShapes.subtle,
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = "Not Linked",
                                            style = CallogTypography.statusLabel,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            if (linkedPerson != null) {
                                Text(
                                    text = "This device contact matches canonical CRM profile: ${linkedPerson!!.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Button(
                                    onClick = { onNavigateToCloudProfile(linkedPerson!!.id) },
                                    shape = CallogShapes.interactive,
                                    colors = ButtonDefaults.buttonColors(containerColor = AllSetBlue),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Cloud,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Open Cloud CRM Profile")
                                }
                            } else {
                                Text(
                                    text = "No canonical CRM identity matches this contact's phone numbers. Create a cloud contact to synchronize call records and notes to Supabase.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = { showCreateDialog = true },
                                    shape = CallogShapes.interactive,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PersonAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Create CRM Contact")
                                }
                            }
                        }
                    }
                }

                // Custom Ringtone Section
                item {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Custom Ringtone",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    GlassyCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Current: $ringtoneTitle",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isRingtoneLoading) {
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                            if (currentRingtoneUri != null) {
                                                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(currentRingtoneUri))
                                            }
                                        }
                                        ringtonePickerLauncher.launch(intent)
                                    },
                                    enabled = !isRingtoneLoading
                                ) {
                                    Text("Pick System")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        audioDocLauncher.launch(arrayOf("audio/*"))
                                    },
                                    enabled = !isRingtoneLoading
                                ) {
                                    Text("Pick Audio File")
                                }
                                if (currentRingtoneUri != null) {
                                    OutlinedButton(
                                        onClick = {
                                            applyRingtoneSelection(null)
                                        },
                                        enabled = !isRingtoneLoading
                                    ) {
                                        Text("Reset")
                                    }
                                }
                            }
                        }
                    }
                }

                // Phone Numbers Section
                if (currentContact.phoneNumbers.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Phone Numbers",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    items(currentContact.phoneNumbers) { phone ->
                        GlassyCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${phone.number}"))
                                context.startActivity(intent)
                            }
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = phone.number,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = phone.type,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Call button
                            IconButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${phone.number}"))
                                    context.startActivity(intent)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Phone,
                                    contentDescription = "Call",
                                    tint = AllSetTeal
                                )
                            }

                            // SMS button
                            IconButton(
                                onClick = {
                                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${phone.number}"))
                                    context.startActivity(intent)
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Chat,
                                    contentDescription = "Message",
                                    tint = AllSetBlue
                                )
                            }
                        }
                    }
                }

                // Emails Section
                if (currentContact.emails.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Email Addresses",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    items(currentContact.emails) { email ->
                        GlassyCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = email,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                                        context.startActivity(intent)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Email,
                                        contentDescription = "Email",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog && contact != null) {
        val firstPhone = contact!!.phoneNumbers.firstOrNull()?.number ?: ""
        var name by remember { mutableStateOf(contact!!.displayName) }
        var phone by remember { mutableStateOf(firstPhone) }
        var company by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var isSaving by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create CRM Contact", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Display Name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Phone Number") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = company,
                        onValueChange = { company = it },
                        label = { Text("Company (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isSaving = true
                        coroutineScope.launch {
                            val res = personRepository.promoteDeviceContactToCrm(contact!!)
                            isSaving = false
                            if (res.isSuccess) {
                                val person = res.getOrNull()
                                if (person != null && (company.isNotBlank() || notes.isNotBlank())) {
                                    val updatedPerson = person.copy(
                                        companyName = company.ifBlank { person.companyName },
                                        notes = notes.ifBlank { person.notes }
                                    )
                                    personRepository.insertOrUpdatePerson(updatedPerson)
                                    linkedPerson = updatedPerson
                                } else {
                                    linkedPerson = person
                                }
                                showCreateDialog = false
                            }
                        }
                    },
                    enabled = name.isNotBlank() && phone.isNotBlank() && !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = AllSetBlue)
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White)
                    } else {
                        Text("Save to Cloud")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
