package com.example.callog.presentation.screens.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.presentation.components.GlassyCard
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AuthViewModel
import com.example.callog.presentation.viewmodel.CallViewModel

@Composable
fun OnboardingScreen(
    viewModel: CallViewModel,
    authViewModel: AuthViewModel,
    onSetupComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val authState by authViewModel.authState.collectAsState()
    val authUiState by authViewModel.uiState.collectAsState()
    val authenticated = authState as? AuthSessionState.Authenticated

    val initialName = remember(authenticated?.userId) {
        authenticated?.fullName?.ifBlank { null } ?: viewModel.deviceOwnerName.value
    }
    val initialPhone = remember(authenticated?.userId) {
        authenticated?.phone?.ifBlank { null } ?: viewModel.devicePhoneNumber.value
    }

    var ownerName by remember(initialName) { mutableStateOf(initialName) }
    var phoneNumber by remember(initialPhone) { mutableStateOf(initialPhone) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var phoneError by remember { mutableStateOf<String?>(null) }

    OnboardingContent(
        signedInEmail = authenticated?.email.orEmpty(),
        ownerName = ownerName,
        onOwnerNameChange = {
            ownerName = it
            nameError = null
        },
        nameError = nameError,
        phoneNumber = phoneNumber,
        onPhoneNumberChange = { input ->
            if (input.all { it.isDigit() || it == '+' || it == ' ' }) {
                phoneNumber = input
                phoneError = null
            }
        },
        phoneError = phoneError,
        isLoading = authUiState.isLoading,
        serverError = authUiState.errorMessage,
        onSaveClick = {
            val trimmedName = ownerName.trim()
            val digits = phoneNumber.filter { it.isDigit() }
            var valid = true
            if (trimmedName.length < 2) {
                nameError = "Enter your full name (at least 2 characters)."
                valid = false
            }
            if (digits.length < 10) {
                phoneError = "Enter a valid 10-digit mobile number."
                valid = false
            }
            if (!valid) return@OnboardingContent

            val formattedPhone = if (digits.length == 10) "+91$digits" else "+$digits"
            authViewModel.saveSalespersonProfile(
                fullName = trimmedName,
                phone = formattedPhone,
                onSaved = {
                    viewModel.saveDeviceOwnerName(trimmedName)
                    viewModel.saveDevicePhoneNumber(formattedPhone)
                    viewModel.refreshDeviceConfig()
                    onSetupComplete()
                }
            )
        },
        onSwitchAccountClick = {
            authViewModel.signOut()
        },
        modifier = modifier
    )
}

@Composable
fun OnboardingContent(
    signedInEmail: String = "",
    ownerName: String,
    onOwnerNameChange: (String) -> Unit,
    nameError: String? = null,
    phoneNumber: String,
    onPhoneNumberChange: (String) -> Unit,
    phoneError: String? = null,
    isLoading: Boolean = false,
    serverError: String? = null,
    onSaveClick: () -> Unit,
    onSwitchAccountClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val background = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        background,
                        secondary.copy(alpha = 0.05f),
                        primary.copy(alpha = 0.08f)
                    )
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
        ) {
            Surface(
                color = primary.copy(alpha = 0.14f),
                shape = CallogShapes.pill,
                border = BorderStroke(1.dp, primary.copy(alpha = 0.3f))
            ) {
                Text(
                    text = "STEP 2 OF 2 • SALESPERSON PROFILE",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = primary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Badge,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Complete Your Profile",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Add your name and work mobile number so your leads, CRM notes, and call recordings stay linked to your account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (signedInEmail.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CallogShapes.pill,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = signedInEmail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            GlassyCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    if (!serverError.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = serverError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // Salesperson Full Name
                    OutlinedTextField(
                        value = ownerName,
                        onValueChange = onOwnerNameChange,
                        label = { Text("Salesperson Full Name") },
                        placeholder = { Text("e.g. Rahul Sharma") },
                        leadingIcon = {
                            Icon(Icons.Default.Person, contentDescription = null, tint = primary)
                        },
                        isError = nameError != null,
                        supportingText = nameError?.let { { Text(it) } },
                        enabled = !isLoading,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Work Mobile Number
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = onPhoneNumberChange,
                        label = { Text("Work Mobile Number") },
                        placeholder = { Text("e.g. 9876543210 or +919876543210") },
                        leadingIcon = {
                            Icon(Icons.Default.Phone, contentDescription = null, tint = primary)
                        },
                        isError = phoneError != null,
                        supportingText = {
                            Text(phoneError ?: "10-digit Indian numbers are automatically saved with +91.")
                        },
                        enabled = !isLoading,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Used to label your CRM notes, assign leads, and sync your call recordings under your business number.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = onSaveClick,
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Saving Profile...", fontWeight = FontWeight.Bold)
                        } else {
                            Text(
                                text = "Save & Open Lead CRM",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (onSwitchAccountClick != null) {
                TextButton(onClick = onSwitchAccountClick, enabled = !isLoading) {
                    Text(
                        text = "Sign in with a different account",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun OnboardingScreenPreview() {
    CallogTheme(darkTheme = true) {
        OnboardingContent(
            signedInEmail = "rahul@allset.in",
            ownerName = "",
            onOwnerNameChange = {},
            phoneNumber = "",
            onPhoneNumberChange = {},
            onSaveClick = {},
            onSwitchAccountClick = {}
        )
    }
}
