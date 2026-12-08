package com.example.callog.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.BuildConfig
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val syncManager: SyncManager
) : ViewModel() {

    val authState: StateFlow<AuthSessionState> = authRepository.authState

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
