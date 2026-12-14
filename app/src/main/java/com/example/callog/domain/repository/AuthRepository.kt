package com.example.callog.domain.repository

import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.OrganizationMembership
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * Contract for Supabase authentication, session management, and multi-organization switching.
 */
interface AuthRepository {
    val authState: StateFlow<AuthSessionState>

    fun isAuthenticated(): Boolean

    suspend fun ensureValidSession(): Boolean

    suspend fun signInWithEmail(email: String, password: String): Result<AuthSessionState.Authenticated>

    suspend fun signUpWithEmail(
        fullName: String,
        email: String,
        phone: String,
        password: String
    ): Result<Boolean> // returns true if session is immediately active, false if email confirmation is required

    suspend fun sendPasswordReset(email: String): Result<Unit>

    suspend fun signOut(): Result<Unit>

    suspend fun refreshUserProfile(): Result<AuthSessionState.Authenticated?>

    suspend fun updateSalespersonProfile(
        fullName: String,
        phone: String
    ): Result<AuthSessionState.Authenticated?>

    suspend fun refreshOrganizations(): Result<List<OrganizationMembership>> = Result.success(emptyList())

    suspend fun getPendingUnsyncedCount(): Int = 0

    suspend fun switchOrganization(targetTenantId: String): Result<AuthSessionState.Authenticated> =
        Result.failure(UnsupportedOperationException("Organization switching not supported."))

    fun observeCrmSession(): Flow<CrmSessionEntity?> = flowOf(null)
}
