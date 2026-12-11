package com.example.callog.presentation.navigation3.allset

import androidx.compose.runtime.Immutable

/**
 * Authentication state model for state-driven conditional routing.
 * Keeps authentication status decoupled from individual screens.
 */
@Immutable
sealed interface AllSetAuthState {
    data object Unauthenticated : AllSetAuthState
    data class Authenticated(val userId: String, val userEmail: String? = null) : AllSetAuthState
}
