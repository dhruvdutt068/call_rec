package com.example.callog.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.local.database.CallVaultDatabase
import com.example.callog.data.remote.FirestoreService
import com.example.callog.data.remote.SupabaseService
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.repository.AuthRepository
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val supabaseService: SupabaseService,
    private val firestoreService: FirestoreService,
    private val database: CallVaultDatabase
) : AuthRepository {

    private val TAG = "AuthRepositoryImpl"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _authState = MutableStateFlow<AuthSessionState>(AuthSessionState.Loading)
    override val authState: StateFlow<AuthSessionState> = _authState.asStateFlow()

    init {
        observeSupabaseSession()
    }

    private fun observeSupabaseSession() {
        scope.launch {
            try {
                val auth = supabaseService.getAuth()
                auth.sessionStatus.collect { status ->
                    when (status) {
                        is SessionStatus.Initializing -> {
                            _authState.value = AuthSessionState.Loading
                        }
                        is SessionStatus.Authenticated -> {
                            val authenticatedState = resolveAuthenticatedState(status.session)
                            _authState.value = authenticatedState
                            syncDevicePrefsFromProfile(authenticatedState)
                        }
                        is SessionStatus.NotAuthenticated -> {
                            _authState.value = AuthSessionState.Unauthenticated
                        }
                        else -> {
                            // RefreshFailure / transient network errors: keep existing authenticated
                            // session if tokens are still present locally, otherwise mark unauthenticated.
                            val existingSession = auth.currentSessionOrNull()
                            if (existingSession == null) {
                                _authState.value = AuthSessionState.Unauthenticated
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing Supabase session status: ${e.message}", e)
                _authState.value = AuthSessionState.Unauthenticated
            }
        }
    }

    private suspend fun resolveAuthenticatedState(session: UserSession): AuthSessionState.Authenticated {
        val user = session.user
        val userId = user?.id.orEmpty()
        val email = user?.email.orEmpty()
        val metaFullName = user?.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull.orEmpty()
        val metaPhone = user?.userMetadata?.get("phone")?.jsonPrimitive?.contentOrNull.orEmpty()

        val profile = if (userId.isNotBlank()) {
            supabaseService.fetchUserProfile(userId).getOrNull()
        } else {
            null
        }

        return AuthSessionState.Authenticated(
            userId = userId,
            email = profile?.email?.ifBlank { email } ?: email,
            fullName = profile?.fullName?.ifBlank { metaFullName } ?: metaFullName,
            phone = profile?.phone?.ifBlank { metaPhone } ?: metaPhone,
            roles = profile?.roles ?: emptyList(),
            isActive = profile?.isActive ?: true
        )
    }

    private fun syncDevicePrefsFromProfile(state: AuthSessionState.Authenticated) {
        try {
            if (state.fullName.isNotBlank() && firestoreService.getDeviceOwnerName().isBlank()) {
                firestoreService.saveDeviceOwnerName(state.fullName)
            }
            if (state.phone.isNotBlank() && firestoreService.getDevicePhoneNumber().isBlank()) {
                firestoreService.saveDevicePhoneNumber(state.phone)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to pre-fill device prefs from user profile: ${e.message}")
        }
    }

    override fun isAuthenticated(): Boolean {
        return _authState.value is AuthSessionState.Authenticated ||
            try {
                supabaseService.getAuth().currentSessionOrNull() != null
            } catch (_: Exception) {
                false
            }
    }

    override suspend fun ensureValidSession(): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val auth = supabaseService.getAuth()
            auth.awaitInitialization()
            val session = auth.currentSessionOrNull()
            if (session == null) {
                _authState.value = AuthSessionState.Unauthenticated
                false
            } else {
                // Attempt refresh if access token is missing or near expiry
                if (session.accessToken.isBlank()) {
                    try {
                        auth.refreshCurrentSession()
                    } catch (refreshEx: Exception) {
                        Log.w(TAG, "Failed refreshing Supabase session: ${refreshEx.message}")
                        return@withContext false
                    }
                }
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "ensureValidSession failed: ${e.message}", e)
            false
        }
    }

    override suspend fun signInWithEmail(
        email: String,
        password: String
    ): Result<AuthSessionState.Authenticated> = withContext(Dispatchers.IO) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Email and password are required."))
        }
        return@withContext try {
            val auth = supabaseService.getAuth()
            auth.signInWith(Email) {
                this.email = trimmedEmail
                this.password = password
            }
            val session = auth.currentSessionOrNull()
                ?: return@withContext Result.failure(IllegalStateException("Sign-in succeeded but no session was returned."))

            val userId = session.user?.id.orEmpty()
            val profileResult = if (userId.isNotBlank()) supabaseService.fetchUserProfile(userId) else Result.success(null)
            if (profileResult.isSuccess && profileResult.getOrNull() == null) {
                auth.signOut()
                _authState.value = AuthSessionState.Unauthenticated
                return@withContext Result.failure(
                    IllegalStateException("Your CRM account is pending admin activation. Please contact your AllSet administrator.")
                )
            }

            val authenticatedState = resolveAuthenticatedState(session)
            if (!authenticatedState.isActive) {
                auth.signOut()
                _authState.value = AuthSessionState.Unauthenticated
                return@withContext Result.failure(
                    IllegalStateException("Your CRM account is currently inactive. Contact an administrator.")
                )
            }

            // Fresh sign-in: clear any cached CRM tables from a prior session/account before activating this user
            clearCachedCrmData()
            _authState.value = authenticatedState
            // Fresh sign-in: sync local device prefs strictly from this user's profile (clearing stale values from any previous rep)
            firestoreService.saveDeviceOwnerName(authenticatedState.fullName)
            firestoreService.saveDevicePhoneNumber(authenticatedState.phone)
            DeveloperLogger.success("AUTH_SIGN_IN", "Signed in to Supabase as ${authenticatedState.email}")
            Result.success(authenticatedState)
        } catch (e: Exception) {
            Log.e(TAG, "Supabase sign-in failed: ${e.message}", e)
            DeveloperLogger.error("AUTH_SIGN_IN_FAILED", "Sign-in failed: ${e.message}", exception = e)
            Result.failure(e)
        }
    }

    override suspend fun signUpWithEmail(
        fullName: String,
        email: String,
        phone: String,
        password: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val trimmedName = fullName.trim()
        val trimmedEmail = email.trim()
        val trimmedPhone = phone.trim()

        if (trimmedName.isBlank() || trimmedEmail.isBlank() || password.length < 6) {
            return@withContext Result.failure(
                IllegalArgumentException("Name, valid email, and a password of at least 6 characters are required.")
            )
        }

        return@withContext try {
            val auth = supabaseService.getAuth()
            auth.signUpWith(Email) {
                this.email = trimmedEmail
                this.password = password
                this.data = buildJsonObject {
                    put("full_name", trimmedName)
                    if (trimmedPhone.isNotBlank()) {
                        put("phone", trimmedPhone)
                    }
                }
            }

            // Persist entered owner name / phone locally for seamless onboarding
            if (trimmedName.isNotBlank()) firestoreService.saveDeviceOwnerName(trimmedName)
            if (trimmedPhone.isNotBlank()) firestoreService.saveDevicePhoneNumber(trimmedPhone)

            val session = auth.currentSessionOrNull()
            if (session != null) {
                val authenticatedState = resolveAuthenticatedState(session)
                _authState.value = authenticatedState
                DeveloperLogger.success("AUTH_SIGN_UP", "Registered & signed in as ${authenticatedState.email}")
                Result.success(true)
            } else {
                DeveloperLogger.info("AUTH_SIGN_UP_PENDING_CONFIRMATION", "Registered $trimmedEmail; awaiting email verification")
                Result.success(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Supabase sign-up failed: ${e.message}", e)
            DeveloperLogger.error("AUTH_SIGN_UP_FAILED", "Registration failed: ${e.message}", exception = e)
            Result.failure(e)
        }
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please enter your work email address."))
        }
        return@withContext try {
            supabaseService.getAuth().resetPasswordForEmail(trimmedEmail)
            DeveloperLogger.info("AUTH_PASSWORD_RESET", "Password reset link requested for $trimmedEmail")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Password reset failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    override suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            supabaseService.getAuth().signOut()
            clearCachedCrmData()
            _authState.value = AuthSessionState.Unauthenticated
            DeveloperLogger.info("AUTH_SIGN_OUT", "Signed out of Supabase and cleared cached CRM tables")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Supabase sign-out failed: ${e.message}", e)
            clearCachedCrmData()
            _authState.value = AuthSessionState.Unauthenticated
            Result.failure(e)
        }
    }

    private suspend fun clearCachedCrmData() {
        try {
            // Clear local salesperson identity so the next rep signing in on this device completes onboarding cleanly
            firestoreService.saveDeviceOwnerName("")
            firestoreService.saveDevicePhoneNumber("")
            database.withTransaction {
                database.leadMasterDao().clearAll()
                database.leadMasterDao().deleteSyncCursor("LEADS_MASTER")
                database.leadTaskDao().clearAll()
                database.leadNoteDao().clearAll()
                database.leadConsultationDao().clearAll()
                database.leadRequirementDao().clearAll()
                database.leadStageDao().clearAll()
                database.leadStatusDao().clearAll()
                database.teamMemberDao().clearAll()
                database.nextActionDao().clearAll()
                database.leadSourceDao().clearAll()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing cached CRM tables on sign-out: ${e.message}")
        }
    }

    override suspend fun refreshUserProfile(): Result<AuthSessionState.Authenticated?> = withContext(Dispatchers.IO) {
        return@withContext try {
            val session = supabaseService.getAuth().currentSessionOrNull()
                ?: return@withContext Result.success(null)
            val state = resolveAuthenticatedState(session)
            _authState.value = state
            syncDevicePrefsFromProfile(state)
            Result.success(state)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateSalespersonProfile(
        fullName: String,
        phone: String
    ): Result<AuthSessionState.Authenticated?> = withContext(Dispatchers.IO) {
        val trimmedName = fullName.trim()
        val trimmedPhone = phone.trim()
        if (trimmedName.isBlank() || trimmedPhone.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Name and mobile number are required."))
        }

        // Always persist locally first so onboarding completes reliably even offline
        firestoreService.saveDeviceOwnerName(trimmedName)
        firestoreService.saveDevicePhoneNumber(trimmedPhone)

        return@withContext try {
            val auth = supabaseService.getAuth()
            val session = auth.currentSessionOrNull()
            val userId = session?.user?.id.orEmpty()

            if (userId.isNotBlank()) {
                // Best-effort sync to Supabase Auth user metadata (persists across devices out of the box)
                runCatching {
                    auth.updateUser {
                        data = buildJsonObject {
                            put("full_name", trimmedName)
                            put("phone", trimmedPhone)
                        }
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Auth metadata profile sync skipped: ${err.message}")
                }

                // Best-effort sync to public.user_profiles table
                supabaseService.updateUserProfile(userId, trimmedName, trimmedPhone).onFailure { err ->
                    Log.w(TAG, "public.user_profiles update skipped (check UPDATE policy): ${err.message}")
                }
            }

            val updated = when (val cur = _authState.value) {
                is AuthSessionState.Authenticated -> cur.copy(fullName = trimmedName, phone = trimmedPhone)
                else -> null
            }
            if (updated != null) {
                _authState.value = updated
            }
            DeveloperLogger.success("SALESPERSON_PROFILE_SAVED", "Saved salesperson profile: $trimmedName ($trimmedPhone)")
            Result.success(updated)
        } catch (e: Exception) {
            Log.w(TAG, "Remote salesperson profile sync failed, kept local prefs: ${e.message}")
            val updated = (_authState.value as? AuthSessionState.Authenticated)?.copy(
                fullName = trimmedName,
                phone = trimmedPhone
            )
            if (updated != null) _authState.value = updated
            Result.success(updated)
        }
    }
}
