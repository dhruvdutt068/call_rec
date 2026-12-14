package com.example.callog.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.BuildConfig
import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.OrganizationMembership
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class PendingOrgSwitch(
    val target: OrganizationMembership,
    val pendingCount: Int
)

@Immutable
data class AuthUiState(
    val isLoading: Boolean = false,
    val isSwitchingOrganization: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val syncManager: SyncManager
) : ViewModel() {

    val authState: StateFlow<AuthSessionState> = authRepository.authState

    val crmSession: StateFlow<CrmSessionEntity?> = authRepository.observeCrmSession()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), null)

    private val _pendingSwitchTarget = MutableStateFlow<PendingOrgSwitch?>(null)
    val pendingSwitchTarget: StateFlow<PendingOrgSwitch?> = _pendingSwitchTarget.asStateFlow()

    private var pendingSwitchCallback: (() -> Unit)? = null

    private val _isDevBypassActive = MutableStateFlow(false)
    val isDevBypassActive: StateFlow<Boolean> = _isDevBypassActive.asStateFlow()

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun isDevSkipAvailable(): Boolean = BuildConfig.DEBUG && BuildConfig.FLAVOR == "dev"

    fun skipLoginForDev(onSkipped: () -> Unit) {
        if (!isDevSkipAvailable()) return
        _isDevBypassActive.value = true
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
        onSkipped()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    fun signIn(email: String, password: String, onSuccess: () -> Unit) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            _uiState.update { it.copy(errorMessage = "Enter a valid work email address.", infoMessage = null) }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter your password.", infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.signInWithEmail(cleanEmail, password)
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null, infoMessage = null) }
                    syncManager.startSync()
                    onSuccess()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = mapReadableAuthError(err)
                        )
                    }
                }
            )
        }
    }

    fun signUp(
        fullName: String,
        email: String,
        phone: String,
        password: String,
        onSignedInImmediately: () -> Unit
    ) {
        val cleanName = fullName.trim()
        val cleanEmail = email.trim()
        if (cleanName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter your full name.", infoMessage = null) }
            return
        }
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            _uiState.update { it.copy(errorMessage = "Enter a valid work email address.", infoMessage = null) }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "Password must be at least 6 characters.", infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.signUpWithEmail(cleanName, cleanEmail, phone.trim(), password)
            result.fold(
                onSuccess = { signedInImmediately ->
                    if (signedInImmediately) {
                        _uiState.update { it.copy(isLoading = false, errorMessage = null, infoMessage = null) }
                        syncManager.startSync()
                        onSignedInImmediately()
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = null,
                                infoMessage = "Account created! Check $cleanEmail to confirm your address, then sign in."
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = mapReadableAuthError(err)
                        )
                    }
                }
            )
        }
    }

    fun sendPasswordReset(email: String, onSent: () -> Unit = {}) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            _uiState.update { it.copy(errorMessage = "Enter a valid work email address.", infoMessage = null) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.sendPasswordReset(cleanEmail)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = null,
                            infoMessage = "Password reset link sent to $cleanEmail."
                        )
                    }
                    onSent()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = mapReadableAuthError(err)
                        )
                    }
                }
            )
        }
    }

    fun signOut(onSignedOut: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            _isDevBypassActive.value = false
            syncManager.cancelAllSync()
            authRepository.signOut()
            _uiState.update { it.copy(isLoading = false) }
            onSignedOut()
        }
    }

    fun saveSalespersonProfile(
        fullName: String,
        phone: String,
        onSaved: () -> Unit
    ) {
        val cleanName = fullName.trim()
        val digits = phone.filter { it.isDigit() }
        if (cleanName.length < 2) {
            _uiState.update { it.copy(errorMessage = "Enter your full name.", infoMessage = null) }
            return
        }
        if (digits.length < 10) {
            _uiState.update { it.copy(errorMessage = "Enter a valid 10-digit mobile number.", infoMessage = null) }
            return
        }
        val formattedPhone = if (digits.length == 10) "+91$digits" else "+$digits"

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, infoMessage = null) }
            val result = authRepository.updateSalespersonProfile(cleanName, formattedPhone)
            result.fold(
                onSuccess = {
                    _uiState.update { it.copy(isLoading = false, errorMessage = null, infoMessage = null) }
                    syncManager.startSync()
                    onSaved()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = mapReadableAuthError(err)
                        )
                    }
                }
            )
        }
    }

    fun refreshOrganizations() {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null) }
            val result = authRepository.refreshOrganizations()
            result.onFailure { err ->
                _uiState.update { it.copy(errorMessage = mapReadableAuthError(err)) }
            }
        }
    }

    fun requestOrganizationSwitch(
        target: OrganizationMembership,
        onSwitched: () -> Unit = {}
    ) {
        val current = authState.value as? AuthSessionState.Authenticated ?: return
        val sessionEnabled = crmSession.value?.enabled ?: true
        if (current.activeTenantId == target.tenantId && sessionEnabled) {
            onSwitched()
            return
        }
        viewModelScope.launch {
            val pendingCount = authRepository.getPendingUnsyncedCount()
            if (pendingCount > 0) {
                pendingSwitchCallback = onSwitched
                _pendingSwitchTarget.value = PendingOrgSwitch(target = target, pendingCount = pendingCount)
            } else {
                executeOrganizationSwitch(target.tenantId, onSwitched)
            }
        }
    }

    fun confirmOrganizationSwitch() {
        val pending = _pendingSwitchTarget.value ?: return
        val callback = pendingSwitchCallback ?: {}
        _pendingSwitchTarget.value = null
        pendingSwitchCallback = null
        viewModelScope.launch {
            executeOrganizationSwitch(pending.target.tenantId, callback)
        }
    }

    fun dismissOrganizationSwitch() {
        _pendingSwitchTarget.value = null
        pendingSwitchCallback = null
    }

    fun reconnectActiveOrganization(onReconnected: () -> Unit = {}) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSwitchingOrganization = true, errorMessage = null, infoMessage = null) }
            val orgs = authRepository.refreshOrganizations().getOrNull().orEmpty()
            val targetId = orgs.firstOrNull { it.isActive }?.tenantId
                ?: orgs.firstOrNull()?.tenantId
                ?: (authState.value as? AuthSessionState.Authenticated)?.activeTenantId
            if (targetId.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        isSwitchingOrganization = false,
                        errorMessage = "No active company found for your account. Contact your administrator."
                    )
                }
                return@launch
            }
            executeOrganizationSwitch(targetId, onReconnected)
        }
    }

    private suspend fun executeOrganizationSwitch(
        targetTenantId: String,
        onSwitched: () -> Unit
    ) {
        _uiState.update { it.copy(isSwitchingOrganization = true, errorMessage = null, infoMessage = null) }
        val result = authRepository.switchOrganization(targetTenantId)
        result.fold(
            onSuccess = { switched ->
                _uiState.update {
                    it.copy(
                        isSwitchingOrganization = false,
                        errorMessage = null,
                        infoMessage = "Switched to ${switched.activeTenantName ?: "new company"}."
                    )
                }
                onSwitched()
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isSwitchingOrganization = false,
                        errorMessage = mapReadableAuthError(err)
                    )
                }
            }
        )
    }

    private fun mapReadableAuthError(err: Throwable): String {
        val raw = err.message.orEmpty()
        return when {
            raw.contains("Invalid login credentials", ignoreCase = true) ->
                "Invalid email or password. Please try again."
            raw.contains("Email not confirmed", ignoreCase = true) ->
                "Please confirm your email address before signing in."
            raw.contains("User already registered", ignoreCase = true) ->
                "An account with this email already exists. Try signing in instead."
            raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("Failed to connect", ignoreCase = true) ->
                "Unable to reach authentication server. Check your internet connection."
            raw.isNotBlank() -> raw.substringBefore("\n")
            else -> "Authentication failed. Please try again."
        }
    }
}
