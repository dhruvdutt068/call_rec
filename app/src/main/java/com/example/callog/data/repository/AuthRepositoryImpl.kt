package com.example.callog.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.core.notification.CrmReminderScheduler
import com.example.callog.data.local.database.CallVaultDatabase
import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.data.provider.ManualRingtoneOverrideStore
import com.example.callog.data.remote.FirestoreService
import com.example.callog.data.remote.SupabaseService
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.OrganizationMembership
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.repository.RingtoneRepository
import com.example.callog.domain.service.SyncManager
import dagger.Lazy
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val database: CallVaultDatabase,
    private val syncManager: Lazy<SyncManager>,
    private val ringtoneRepository: Lazy<RingtoneRepository>,
    private val manualRingtoneOverrideStore: Lazy<ManualRingtoneOverrideStore>,
    private val crmReminderScheduler: Lazy<CrmReminderScheduler>
) : AuthRepository {

    private val TAG = "AuthRepositoryImpl"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val switchMutex = Mutex()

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
                            database.crmSessionDao().setEnabled(false)
                            runCatching {
                                crmReminderScheduler.get().cancelAllScheduledReminders(resetSessionBaseline = false)
                            }
                        }
                        else -> {
                            val existingSession = auth.currentSessionOrNull()
                            if (existingSession == null) {
                                _authState.value = AuthSessionState.Unauthenticated
                                database.crmSessionDao().setEnabled(false)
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
        // Block any previous account's cached data before resolving the new profile.
        database.crmSessionDao().lockOtherAccounts(userId)
        val email = user?.email.orEmpty()
        val metaFullName = user?.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull.orEmpty()
        val metaPhone = user?.userMetadata?.get("phone")?.jsonPrimitive?.contentOrNull.orEmpty()

        val profile = if (userId.isNotBlank()) {
            supabaseService.fetchUserProfile(userId).getOrNull()
        } else {
            null
        }

        if (profile?.isActive == false) database.crmSessionDao().setEnabled(false)

        val organizations = if (userId.isNotBlank() && profile?.isActive != false) {
            supabaseService.listMyOrganizations().getOrNull().orEmpty()
        } else {
            emptyList()
        }

        val activeOrg = organizations.firstOrNull { it.isActive } ?: organizations.firstOrNull()
        val boundSession = database.crmSessionDao().current()?.takeIf { it.userId == userId }
        val resolvedTenantId = activeOrg?.tenantId
            ?: boundSession?.tenantId
            ?: profile?.defaultTenantId
        val resolvedRoles = activeOrg?.roles?.takeIf { it.isNotEmpty() }
            ?: profile?.roles
            ?: emptyList()

        // If the device has no bound crm_session yet and we resolved an active tenant, bind it now
        if (boundSession == null && !resolvedTenantId.isNullOrBlank() && profile?.isActive != false && userId.isNotBlank()) {
            runCatching {
                database.crmSessionDao().bind(CrmSessionEntity(userId, resolvedTenantId, enabled = true))
            }
        }

        return AuthSessionState.Authenticated(
            userId = userId,
            email = profile?.email?.ifBlank { email } ?: email,
            fullName = profile?.fullName?.ifBlank { metaFullName } ?: metaFullName,
            phone = profile?.phone?.ifBlank { metaPhone } ?: metaPhone,
            roles = resolvedRoles,
            isActive = profile?.isActive ?: true,
            activeTenantId = resolvedTenantId,
            activeTenantName = activeOrg?.name,
            activeTenantSlug = activeOrg?.slug,
            organizations = organizations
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

    private suspend fun verifyActiveTenantForSession(userId: String): Result<Pair<String, List<OrganizationMembership>>> {
        val orgsResult = supabaseService.listMyOrganizations()
        if (orgsResult.isSuccess) {
            val orgs = orgsResult.getOrDefault(emptyList())
            val active = orgs.firstOrNull { it.isActive } ?: orgs.firstOrNull()
            if (active == null) {
                return Result.failure(
                    IllegalStateException("Your account is not assigned to an active company yet. Please contact your administrator.")
                )
            }
            return Result.success(active.tenantId to orgs)
        }
        // Fallback during rollout if list_my_organizations() is not yet deployed
        val resolved = runCatching { supabaseService.resolveTenant() }.getOrNull()
            ?: return Result.failure(
                IllegalStateException("Your account is not assigned to an active company yet. Please contact your administrator.")
            )
        if (resolved.userId != userId) {
            return Result.failure(IllegalStateException("Account changed during sign-in."))
        }
        return Result.success(resolved.tenantId to emptyList())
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

            val tenantVerification = verifyActiveTenantForSession(userId)
            if (tenantVerification.isFailure) {
                auth.signOut()
                _authState.value = AuthSessionState.Unauthenticated
                return@withContext Result.failure(
                    tenantVerification.exceptionOrNull()
                        ?: IllegalStateException("Your account is not assigned to an active company yet.")
                )
            }
            val (activeTenantId, orgs) = tenantVerification.getOrThrow()

            val authenticatedState = resolveAuthenticatedState(session).let { base ->
                val activeOrg = orgs.firstOrNull { it.tenantId == activeTenantId } ?: orgs.firstOrNull()
                base.copy(
                    activeTenantId = activeTenantId,
                    activeTenantName = activeOrg?.name ?: base.activeTenantName,
                    activeTenantSlug = activeOrg?.slug ?: base.activeTenantSlug,
                    roles = activeOrg?.roles?.takeIf { it.isNotEmpty() } ?: base.roles,
                    organizations = if (orgs.isNotEmpty()) orgs else base.organizations
                )
            }
            if (!authenticatedState.isActive) {
                auth.signOut()
                _authState.value = AuthSessionState.Unauthenticated
                return@withContext Result.failure(
                    IllegalStateException("Your CRM account is currently inactive. Contact an administrator.")
                )
            }

            // Cancel any in-flight sync workers BEFORE wiping Room so old tenant pages cannot commit into new session
            runCatching { syncManager.get().cancelAllSync() }

            val previousUserId = firestoreService.getLastSignedInUserId()
            val isAccountSwitch = previousUserId.isNotBlank() && previousUserId != authenticatedState.userId
            clearCachedCrmData(
                recordCallCutoff = isAccountSwitch,
                bindSession = CrmSessionEntity(authenticatedState.userId, activeTenantId, enabled = true)
            )
            _authState.value = authenticatedState
            firestoreService.saveLastSignedInUserId(authenticatedState.userId)
            firestoreService.saveDeviceOwnerName(authenticatedState.fullName)
            firestoreService.saveDevicePhoneNumber(authenticatedState.phone)
            DeveloperLogger.success(
                "AUTH_SIGN_IN",
                "Signed in to Supabase as ${authenticatedState.email} (org=${authenticatedState.activeTenantName ?: activeTenantId})"
            )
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

            val session = auth.currentSessionOrNull()
            if (session != null) {
                val userId = session.user?.id.orEmpty()
                runCatching { syncManager.get().cancelAllSync() }
                val tenantVerification = verifyActiveTenantForSession(userId)
                if (tenantVerification.isFailure) {
                    auth.signOut()
                    clearCachedCrmData(recordCallCutoff = true, bindSession = null)
                    _authState.value = AuthSessionState.Unauthenticated
                    return@withContext Result.failure(
                        IllegalStateException("Account created, but no active company is assigned yet. Please contact your administrator.")
                    )
                }
                val (activeTenantId, orgs) = tenantVerification.getOrThrow()
                val authenticatedState = resolveAuthenticatedState(session).let { base ->
                    val activeOrg = orgs.firstOrNull { it.tenantId == activeTenantId } ?: orgs.firstOrNull()
                    base.copy(
                        activeTenantId = activeTenantId,
                        activeTenantName = activeOrg?.name ?: base.activeTenantName,
                        activeTenantSlug = activeOrg?.slug ?: base.activeTenantSlug,
                        roles = activeOrg?.roles?.takeIf { it.isNotEmpty() } ?: base.roles,
                        organizations = if (orgs.isNotEmpty()) orgs else base.organizations
                    )
                }
                clearCachedCrmData(
                    recordCallCutoff = true,
                    bindSession = CrmSessionEntity(authenticatedState.userId, activeTenantId, enabled = true)
                )
                firestoreService.saveLastSignedInUserId(authenticatedState.userId)
                if (trimmedName.isNotBlank()) firestoreService.saveDeviceOwnerName(trimmedName)
                if (trimmedPhone.isNotBlank()) firestoreService.saveDevicePhoneNumber(trimmedPhone)
                _authState.value = authenticatedState
                DeveloperLogger.success("AUTH_SIGN_UP", "Registered & signed in as ${authenticatedState.email}")
                Result.success(true)
            } else {
                if (trimmedName.isNotBlank()) firestoreService.saveDeviceOwnerName(trimmedName)
                if (trimmedPhone.isNotBlank()) firestoreService.saveDevicePhoneNumber(trimmedPhone)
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
        runCatching { syncManager.get().cancelAllSync() }
        return@withContext try {
            supabaseService.getAuth().signOut()
            clearCachedCrmData(recordCallCutoff = true, bindSession = null)
            _authState.value = AuthSessionState.Unauthenticated
            DeveloperLogger.info("AUTH_SIGN_OUT", "Signed out of Supabase and cleared all cached tenant tables")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Supabase sign-out failed: ${e.message}", e)
            clearCachedCrmData(recordCallCutoff = true, bindSession = null)
            _authState.value = AuthSessionState.Unauthenticated
            Result.failure(e)
        }
    }

    override suspend fun refreshOrganizations(): Result<List<OrganizationMembership>> = withContext(Dispatchers.IO) {
        val current = _authState.value as? AuthSessionState.Authenticated
            ?: return@withContext Result.failure(IllegalStateException("Sign in before loading organizations."))
        val res = supabaseService.listMyOrganizations()
        res.onSuccess { orgs ->
            val activeOrg = orgs.firstOrNull { it.isActive } ?: orgs.firstOrNull()
            _authState.value = current.copy(
                activeTenantId = activeOrg?.tenantId ?: current.activeTenantId,
                activeTenantName = activeOrg?.name ?: current.activeTenantName,
                activeTenantSlug = activeOrg?.slug ?: current.activeTenantSlug,
                roles = activeOrg?.roles?.takeIf { it.isNotEmpty() } ?: current.roles,
                organizations = orgs
            )
        }
        res
    }

    override suspend fun getPendingUnsyncedCount(): Int = withContext(Dispatchers.IO) {
        runCatching {
            database.leadMasterDao().getPendingLeadsMaster().size +
                database.leadTaskDao().getPendingSyncTasks().size +
                database.leadNoteDao().getPendingSyncNotes().size +
                database.leadConsultationDao().getPendingSyncConsultations().size +
                database.leadRequirementDao().getPendingSyncRequirements().size +
                database.salesCallDao().getPendingSalesCalls().size
        }.getOrDefault(0)
    }

    override suspend fun switchOrganization(targetTenantId: String): Result<AuthSessionState.Authenticated> = withContext(Dispatchers.IO) {
        switchMutex.withLock {
            val current = _authState.value as? AuthSessionState.Authenticated
                ?: return@withContext Result.failure(IllegalStateException("Sign in before switching organizations."))
            val userId = current.userId.trim()
            if (userId.isBlank() || targetTenantId.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Invalid user or organization ID."))
            }

            val existingSession = database.crmSessionDao().current()
            if (existingSession != null && existingSession.enabled && existingSession.userId == userId && existingSession.tenantId == targetTenantId && current.activeTenantId == targetTenantId) {
                return@withContext Result.success(current)
            }

            // 1. Stop any in-flight background sync workers before changing server tenant context
            runCatching { syncManager.get().cancelAllSync() }

            // 2. Authoritative server-side active tenant switch (validates active membership)
            val switchRes = supabaseService.setActiveTenant(targetTenantId)
            if (switchRes.isFailure) {
                return@withContext Result.failure(
                    switchRes.exceptionOrNull() ?: IllegalStateException("Unable to switch company.")
                )
            }
            val switchedOrg = switchRes.getOrThrow()

            // 3. Refresh full membership list (with updated is_active flags & per-tenant roles)
            val refreshedOrgs = supabaseService.listMyOrganizations().getOrNull()
                ?: current.organizations.map { org ->
                    if (org.tenantId == targetTenantId) switchedOrg.copy(isActive = true)
                    else org.copy(isActive = false)
                }

            // 4. Atomically wipe prior company's local cache and bind the new company in Room
            clearCachedCrmData(
                recordCallCutoff = true,
                bindSession = CrmSessionEntity(userId = userId, tenantId = targetTenantId, enabled = true),
                clearSalespersonIdentity = false
            )

            // 5. Publish updated auth state with new company metadata & per-tenant roles
            val updatedState = current.copy(
                roles = switchedOrg.roles.takeIf { it.isNotEmpty() } ?: current.roles,
                activeTenantId = switchedOrg.tenantId,
                activeTenantName = switchedOrg.name,
                activeTenantSlug = switchedOrg.slug,
                organizations = refreshedOrgs
            )
            _authState.value = updatedState

            DeveloperLogger.success(
                "TENANT_SWITCHED",
                "Switched active organization to ${switchedOrg.name} (${switchedOrg.tenantId}); local cache reset & sync scheduled."
            )

            // 6. Immediately hydrate the newly selected company
            runCatching { syncManager.get().startSync() }

            Result.success(updatedState)
        }
    }

    override fun observeCrmSession(): Flow<CrmSessionEntity?> = database.crmSessionDao().observeCurrent()

    internal suspend fun clearCachedCrmData(
        recordCallCutoff: Boolean = false,
        bindSession: CrmSessionEntity? = null,
        clearSalespersonIdentity: Boolean = true
    ) {
        try {
            if (clearSalespersonIdentity) {
                firestoreService.saveDeviceOwnerName("")
                firestoreService.saveDevicePhoneNumber("")
            }
            if (recordCallCutoff) {
                firestoreService.saveSalesCallsCutoffMillis(System.currentTimeMillis())
            }
            database.withTransaction {
                database.crmSessionDao().clear()
                database.leadMasterDao().clearAll()
                database.leadTaskDao().clearAll()
                database.leadNoteDao().clearAll()
                database.leadConsultationDao().clearAll()
                database.leadRequirementDao().clearAll()
                database.leadStageDao().clearAll()
                database.leadStatusDao().clearAll()
                database.teamMemberDao().clearAll()
                database.nextActionDao().clearAll()
                database.leadSourceDao().clearAll()
                database.salesCallDao().clearAll()
                database.personDao().clearAllContactIdentityData()
                database.personDao().clearAllSyncCursors()
                database.conversationDao().clearAll()
                database.reminderDao().clearAll()
                database.syncLogDao().clearLogs()
                database.tracebackDao().clearAll()
                database.recordingLogDao().clearAllLogs()
                database.callDao().clearAllPersonIds()
                if (bindSession != null) {
                    database.crmSessionDao().bind(bindSession)
                }
            }
            runCatching { ringtoneRepository.get().clearPersonSpecificRingtones() }
            runCatching { manualRingtoneOverrideStore.get().clearAll() }
            runCatching { crmReminderScheduler.get().cancelAllScheduledReminders(resetSessionBaseline = true) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing cached tenant tables: ${e.message}")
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

        firestoreService.saveDeviceOwnerName(trimmedName)
        firestoreService.saveDevicePhoneNumber(trimmedPhone)

        return@withContext try {
            val auth = supabaseService.getAuth()
            val session = auth.currentSessionOrNull()
            val userId = session?.user?.id.orEmpty()

            if (userId.isNotBlank()) {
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
