package com.example.callog.auth

import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.OrganizationMembership
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import com.example.callog.presentation.viewmodel.AuthViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
class MultiOrgSwitcherTest {

    private val testDispatcher = StandardTestDispatcher()

    private val orgA = OrganizationMembership(
        tenantId = "a1150000-0000-4000-8000-000000000001",
        name = "AllSet",
        slug = "allset",
        status = "active",
        roles = listOf("sales"),
        isActive = true
    )

    private val orgB = OrganizationMembership(
        tenantId = "b2260000-0000-4000-8000-000000000002",
        name = "Acme Realty",
        slug = "acme-realty",
        status = "active",
        roles = listOf("admin"),
        isActive = false
    )

    private inner class FakeMultiOrgAuthRepository : AuthRepository {
        val state = MutableStateFlow<AuthSessionState>(
            AuthSessionState.Authenticated(
                userId = "user-1",
                email = "rep@allset.in",
                fullName = "Rep One",
                phone = "+919999000001",
                roles = orgA.roles,
                isActive = true,
                activeTenantId = orgA.tenantId,
                activeTenantName = orgA.name,
                activeTenantSlug = orgA.slug,
                organizations = listOf(orgA, orgB)
            )
        )
        val sessionFlow = MutableStateFlow<CrmSessionEntity?>(
            CrmSessionEntity(userId = "user-1", tenantId = orgA.tenantId, enabled = true)
        )

        var pendingUnsynced = 0
        var switchCalls = mutableListOf<String>()
        var failNextSwitchWith: Throwable? = null
        var refreshOrgsCalls = 0

        override val authState: StateFlow<AuthSessionState> = state
        override fun isAuthenticated(): Boolean = state.value is AuthSessionState.Authenticated
        override suspend fun ensureValidSession(): Boolean = true
        override suspend fun signInWithEmail(email: String, password: String): Result<AuthSessionState.Authenticated> =
            Result.success(state.value as AuthSessionState.Authenticated)
        override suspend fun signUpWithEmail(fullName: String, email: String, phone: String, password: String): Result<Boolean> =
            Result.success(true)
        override suspend fun sendPasswordReset(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun signOut(): Result<Unit> {
            state.value = AuthSessionState.Unauthenticated
            sessionFlow.value = null
            return Result.success(Unit)
        }
        override suspend fun refreshUserProfile(): Result<AuthSessionState.Authenticated?> =
            Result.success(state.value as? AuthSessionState.Authenticated)
        override suspend fun updateSalespersonProfile(fullName: String, phone: String): Result<AuthSessionState.Authenticated?> =
            Result.success(state.value as? AuthSessionState.Authenticated)

        override suspend fun refreshOrganizations(): Result<List<OrganizationMembership>> {
            refreshOrgsCalls++
            val current = state.value as AuthSessionState.Authenticated
            return Result.success(current.organizations)
        }

        override suspend fun getPendingUnsyncedCount(): Int = pendingUnsynced

        override suspend fun switchOrganization(targetTenantId: String): Result<AuthSessionState.Authenticated> {
            switchCalls.add(targetTenantId)
            failNextSwitchWith?.let { err ->
                failNextSwitchWith = null
                return Result.failure(err)
            }
            val current = state.value as AuthSessionState.Authenticated
            val target = current.organizations.firstOrNull { it.tenantId == targetTenantId }
                ?: return Result.failure(IllegalStateException("Not a member of target company"))
            val updatedOrgs = current.organizations.map { it.copy(isActive = it.tenantId == targetTenantId) }
            val updated = current.copy(
                roles = target.roles,
                activeTenantId = target.tenantId,
                activeTenantName = target.name,
                activeTenantSlug = target.slug,
                organizations = updatedOrgs
            )
            state.value = updated
            sessionFlow.value = CrmSessionEntity(current.userId, target.tenantId, enabled = true)
            pendingUnsynced = 0
            return Result.success(updated)
        }

        override fun observeCrmSession(): Flow<CrmSessionEntity?> = sessionFlow
    }

    private class FakeSyncManager : SyncManager {
        override val isSyncing: Flow<Boolean> = MutableStateFlow(false)
        override val syncProgress: Flow<String?> = MutableStateFlow(null)
        override fun startSync() {}
        override fun stopSync() {}
        override fun schedulePeriodicSync(intervalMinutes: Long) {}
        override fun cancelPeriodicSync() {}
        override fun cancelAllSync() {}
        override suspend fun forceResetAndSync() {}
    }

    private lateinit var fakeRepo: FakeMultiOrgAuthRepository
    private lateinit var viewModel: AuthViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        fakeRepo = FakeMultiOrgAuthRepository()
        viewModel = AuthViewModel(fakeRepo, FakeSyncManager())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun switchOrganization_withZeroPendingEdits_switchesImmediatelyAndUpdatesRoles() = runTest {
        var callbackInvoked = false
        viewModel.requestOrganizationSwitch(orgB) { callbackInvoked = true }
        advanceUntilIdle()

        assertTrue(callbackInvoked)
        assertNull(viewModel.pendingSwitchTarget.value)
        assertEquals(listOf(orgB.tenantId), fakeRepo.switchCalls)
        val authed = viewModel.authState.value as AuthSessionState.Authenticated
        assertEquals(orgB.tenantId, authed.activeTenantId)
        assertEquals("Acme Realty", authed.activeTenantName)
        assertEquals(listOf("admin"), authed.roles)
        assertFalse(viewModel.uiState.value.isSwitchingOrganization)
    }

    @Test
    fun switchOrganization_withPendingUnsyncedEdits_promptsConfirmationFirst() = runTest {
        fakeRepo.pendingUnsynced = 3
        var callbackInvoked = false

        viewModel.requestOrganizationSwitch(orgB) { callbackInvoked = true }
        advanceUntilIdle()

        assertFalse("Must not switch before confirmation when unsynced edits exist", callbackInvoked)
        assertTrue(fakeRepo.switchCalls.isEmpty())
        val pending = viewModel.pendingSwitchTarget.value
        assertNotNull(pending)
        assertEquals(3, pending?.pendingCount)
        assertEquals(orgB.tenantId, pending?.target?.tenantId)

        // User confirms discard & switch
        viewModel.confirmOrganizationSwitch()
        advanceUntilIdle()

        assertTrue(callbackInvoked)
        assertNull(viewModel.pendingSwitchTarget.value)
        assertEquals(listOf(orgB.tenantId), fakeRepo.switchCalls)
        val authed = viewModel.authState.value as AuthSessionState.Authenticated
        assertEquals(orgB.tenantId, authed.activeTenantId)
    }

    @Test
    fun switchOrganization_dismissedConfirmation_keepsOriginalCompany() = runTest {
        fakeRepo.pendingUnsynced = 2
        viewModel.requestOrganizationSwitch(orgB)
        advanceUntilIdle()
        assertNotNull(viewModel.pendingSwitchTarget.value)

        viewModel.dismissOrganizationSwitch()
        advanceUntilIdle()

        assertNull(viewModel.pendingSwitchTarget.value)
        assertTrue(fakeRepo.switchCalls.isEmpty())
        val authed = viewModel.authState.value as AuthSessionState.Authenticated
        assertEquals(orgA.tenantId, authed.activeTenantId)
    }

    @Test
    fun switchOrganization_serverRejection_exposesReadableErrorAndPreservesSession() = runTest {
        fakeRepo.failNextSwitchWith = IllegalStateException("Unauthorized: not an active member of organization")
        var callbackInvoked = false

        viewModel.requestOrganizationSwitch(orgB) { callbackInvoked = true }
        advanceUntilIdle()

        assertFalse(callbackInvoked)
        assertFalse(viewModel.uiState.value.isSwitchingOrganization)
        assertTrue(viewModel.uiState.value.errorMessage?.contains("Unauthorized") == true)
        val authed = viewModel.authState.value as AuthSessionState.Authenticated
        assertEquals(orgA.tenantId, authed.activeTenantId)
    }

    @Test
    fun reconnectActiveOrganization_refreshesAndRebindsPausedSession() = runTest {
        fakeRepo.sessionFlow.value = CrmSessionEntity(userId = "user-1", tenantId = orgA.tenantId, enabled = false)
        var reconnected = false

        viewModel.reconnectActiveOrganization { reconnected = true }
        advanceUntilIdle()

        assertTrue(reconnected)
        assertEquals(1, fakeRepo.refreshOrgsCalls)
        assertEquals(listOf(orgA.tenantId), fakeRepo.switchCalls)
        assertEquals(true, fakeRepo.sessionFlow.value?.enabled)
    }
}
