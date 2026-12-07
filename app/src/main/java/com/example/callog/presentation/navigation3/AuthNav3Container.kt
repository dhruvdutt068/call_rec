package com.example.callog.presentation.navigation3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.callog.presentation.screens.auth.ForgotPasswordScreen
import com.example.callog.presentation.screens.auth.LoginScreen
import com.example.callog.presentation.screens.auth.OtpVerificationScreen
import com.example.callog.presentation.screens.auth.RegisterScreen
import com.example.callog.presentation.viewmodel.AuthViewModel

/**
 * Authentication Navigation 3 Container.
 * Manages the backstack between Login, Register, ForgotPassword, and OtpVerification
 * backed by Supabase Auth via [AuthViewModel].
 */
@Composable
fun AuthNav3Container(
    onAuthSuccess: () -> Unit,
    authViewModel: AuthViewModel = hiltViewModel(),
    modifier: Modifier = Modifier
) {
    val backStack = rememberNav3BackStack<Nav3Key.Auth>(Nav3Key.Auth.Login)
    val uiState by authViewModel.uiState.collectAsState()

    Nav3Display(
        backStack = backStack,
        modifier = modifier
    ) { key ->
        when (key) {
            is Nav3Key.Auth.Login -> {
                LoginScreen(
                    onSignIn = { email, password ->
                        authViewModel.signIn(email, password, onSuccess = onAuthSuccess)
                    },
                    onRegisterClick = {
                        authViewModel.clearMessages()
                        backStack.navigate(Nav3Key.Auth.Register)
                    },
                    onForgotPasswordClick = {
                        authViewModel.clearMessages()
                        backStack.navigate(Nav3Key.Auth.ForgotPassword)
                    },
                    onOtpRequested = null,
                    onDevSkipLogin = if (authViewModel.isDevSkipAvailable()) {
                        { authViewModel.skipLoginForDev(onSkipped = onAuthSuccess) }
                    } else null,
                    isLoading = uiState.isLoading,
                    errorMessage = uiState.errorMessage,
                    infoMessage = uiState.infoMessage
                )
            }
            is Nav3Key.Auth.Register -> {
                RegisterScreen(
                    onRegister = { fullName, email, phone, password ->
                        authViewModel.signUp(
                            fullName = fullName,
                            email = email,
                            phone = phone,
                            password = password,
                            onSignedInImmediately = onAuthSuccess
                        )
                    },
                    onBackClick = {
                        authViewModel.clearMessages()
                        backStack.pop()
                    },
                    isLoading = uiState.isLoading,
                    errorMessage = uiState.errorMessage,
                    infoMessage = uiState.infoMessage
                )
            }
            is Nav3Key.Auth.ForgotPassword -> {
                ForgotPasswordScreen(
                    onSendReset = { email ->
                        authViewModel.sendPasswordReset(email)
                    },
                    onBackClick = {
                        authViewModel.clearMessages()
                        backStack.pop()
                    },
                    isLoading = uiState.isLoading,
                    errorMessage = uiState.errorMessage,
                    infoMessage = uiState.infoMessage
                )
            }
            is Nav3Key.Auth.OtpVerification -> {
                OtpVerificationScreen(
                    destinationAddress = key.destinationAddress,
                    onVerified = onAuthSuccess,
                    onBackClick = {
                        authViewModel.clearMessages()
                        backStack.pop()
                    }
                )
            }
            else -> {}
        }
    }
}
