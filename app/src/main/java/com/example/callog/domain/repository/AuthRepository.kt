package com.example.callog.domain.repository

import com.example.callog.domain.model.AuthSessionState
import kotlinx.coroutines.flow.StateFlow

/**
 * Contract for Supabase authentication and session management.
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
}
