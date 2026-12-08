package com.example.callog.auth

import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import com.example.callog.presentation.viewmodel.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeAuthRepository : AuthRepository {
        val state = MutableStateFlow<AuthSessionState>(AuthSessionState.Unauthenticated)
        override val authState: StateFlow<AuthSessionState> = state

        var nextSignInResult: Result<AuthSessionState.Authenticated> = Result.success(
            AuthSessionState.Authenticated(
                userId = "uid-123",
                email = "agent@allset.in",
                fullName = "Test Agent",
                phone = "+919999000001",
                roles = listOf("sales"),
                isActive = true
            )
        )
        var nextSignUpResult: Result<Boolean> = Result.success(false)
        var nextResetResult: Result<Unit> = Result.success(Unit)
        var signOutCalled = false

        override fun isAuthenticated(): Boolean = state.value is AuthSessionState.Authenticated
        override suspend fun ensureValidSession(): Boolean = isAuthenticated()

        override suspend fun signInWithEmail(email: String, password: String): Result<AuthSessionState.Authenticated> {
            nextSignInResult.onSuccess { state.value = it }
            return nextSignInResult
        }

        override suspend fun signUpWithEmail(
            fullName: String,
            email: String,
            phone: String,
            password: String
        ): Result<Boolean> {
            nextSignUpResult.onSuccess { immediate ->
                if (immediate) {
                    state.value = AuthSessionState.Authenticated(
                        userId = "uid-new",
                        email = email,
                        fullName = fullName,
                        phone = phone
                    )
                }
            }
            return nextSignUpResult
        }

        override suspend fun sendPasswordReset(email: String): Result<Unit> = nextResetResult

        override suspend fun signOut(): Result<Unit> {
            signOutCalled = true
            state.value = AuthSessionState.Unauthenticated
            return Result.success(Unit)
        }

        override suspend fun refreshUserProfile(): Result<AuthSessionState.Authenticated?> =
            Result.success(state.value as? AuthSessionState.Authenticated)

        override suspend fun updateSalespersonProfile(
            fullName: String,
            phone: String
        ): Result<AuthSessionState.Authenticated?> {
            val updated = (state.value as? AuthSessionState.Authenticated)?.copy(fullName = fullName, phone = phone)
            if (updated != null) state.value = updated
            return Result.success(updated)
        }
    }

    private class FakeSyncManager : SyncManager {
        var startSyncCalls = 0
        var cancelAllSyncCalls = 0
        override val isSyncing: kotlinx.coroutines.flow.Flow<Boolean> = MutableStateFlow(false)
        override val syncProgress: kotlinx.coroutines.flow.Flow<String?> = MutableStateFlow(null)
        override fun startSync() { startSyncCalls++ }
        override fun stopSync() {}
        override fun schedulePeriodicSync(intervalMinutes: Long) {}
        override fun cancelPeriodicSync() {}
        override fun cancelAllSync() { cancelAllSyncCalls++ }
        override suspend fun forceResetAndSync() {}
    }

    private lateinit var fakeRepo: FakeAuthRepository
    private lateinit var fakeSync: FakeSyncManager
    private lateinit var viewModel: AuthViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeAuthRepository()
        fakeSync = FakeSyncManager()
        viewModel = AuthViewModel(fakeRepo, fakeSync)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun signIn_withInvalidEmail_setsValidationError() {
        var succeeded = false
        viewModel.signIn("invalid-email", "secret123") { succeeded = true }
        assertFalse(succeeded)
        assertNotNull(viewModel.uiState.value.errorMessage)
        assertEquals(0, fakeSync.startSyncCalls)
    }

    @Test
    fun signIn_withValidCredentials_triggersSyncAndCallback() = runTest {
        var succeeded = false
        viewModel.signIn("agent@allset.in", "secret123") { succeeded = true }
        advanceUntilIdle()

        assertTrue(succeeded)
        assertNull(viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(1, fakeSync.startSyncCalls)
        assertTrue(viewModel.authState.value is AuthSessionState.Authenticated)
    }

    @Test
    fun signIn_withWrongPassword_mapsReadableError() = runTest {
        fakeRepo.nextSignInResult = Result.failure(Exception("Invalid login credentials"))
        var succeeded = false
        viewModel.signIn("agent@allset.in", "wrong") { succeeded = true }
        advanceUntilIdle()

        assertFalse(succeeded)
        assertEquals("Invalid email or password. Please try again.", viewModel.uiState.value.errorMessage)
        assertEquals(0, fakeSync.startSyncCalls)
    }

    @Test
    fun signUp_whenConfirmationRequired_showsInfoMessage() = runTest {
        fakeRepo.nextSignUpResult = Result.success(false)
        var immediate = false
        viewModel.signUp("New Agent", "new@allset.in", "+919876543210", "password123") { immediate = true }
        advanceUntilIdle()

        assertFalse(immediate)
        assertNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.infoMessage?.contains("new@allset.in") == true)
    }

    @Test
    fun signOut_cancelsAllSyncAndResetsAuthState() = runTest {
        viewModel.signIn("agent@allset.in", "secret123") {}
        advanceUntilIdle()
        assertTrue(viewModel.authState.value is AuthSessionState.Authenticated)

        var signedOut = false
        viewModel.signOut { signedOut = true }
        advanceUntilIdle()

        assertTrue(signedOut)
        assertTrue(fakeRepo.signOutCalled)
        assertEquals(1, fakeSync.cancelAllSyncCalls)
        assertEquals(AuthSessionState.Unauthenticated, viewModel.authState.value)
    }
}
