package com.example.callog.remote

import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.data.provider.ContactDto
import com.example.callog.data.provider.ManualRingtoneOverrideStore
import com.example.callog.data.remote.SupabaseTenant
import com.example.callog.data.remote.model.PersonResolutionResponse
import com.example.callog.data.remote.model.SupabaseTenantTeamMemberDto
import com.example.callog.data.repository.PersonRepositoryImpl
import com.example.callog.domain.model.SupabaseOrganizationMembershipDto
import com.example.callog.domain.usecase.ResolveAndAttachContactUseCase
import com.example.callog.identity.FakePersonDaoForCallTest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FullMultitenancyHardeningTest {

    private val tenantAId = "a1150000-0000-4000-8000-000000000001"
    private val tenantBId = "b2260000-0000-4000-8000-000000000002"
    private val tenantA = SupabaseTenant("user-a", tenantAId)

    @Test
    fun supabaseDefaults_declaresMultiOrgRpcNames() {
        assertEquals("list_my_organizations", SupabaseDefaults.RPC_LIST_MY_ORGANIZATIONS)
        assertEquals("set_active_tenant", SupabaseDefaults.RPC_SET_ACTIVE_TENANT)
        assertEquals("get_tenant_team_members", SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS)
    }

    @Test
    fun tenantTeamMemberDto_validatesTenantIdStrictly() {
        val valid = Json.decodeFromString<SupabaseTenantTeamMemberDto>(
            """{"id":"u1","tenant_id":"$tenantAId","full_name":"Alice","email":"a@allset.in","phone":"+91999","roles":["sales"],"is_active":true}"""
        )
        tenantA.checkRow(valid.tenantId, SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS)

        val leaked = valid.copy(tenantId = tenantBId)
        assertThrows(IllegalStateException::class.java) {
            tenantA.checkRow(leaked.tenantId, SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS)
        }
        val missing = valid.copy(tenantId = null)
        assertThrows(IllegalStateException::class.java) {
            tenantA.checkRow(missing.tenantId, SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS)
        }
    }

    @Test
    fun organizationMembershipDto_deserializesRolesAndActiveFlag() {
        val dto = Json.decodeFromString<SupabaseOrganizationMembershipDto>(
            """{"tenant_id":"$tenantAId","name":"AllSet","slug":"allset","status":"active","roles":["admin","sales"],"is_active":true}"""
        )
        val domain = dto.toDomain()
        assertEquals(tenantAId, domain.tenantId)
        assertEquals("AllSet", domain.name)
        assertEquals("allset", domain.slug)
        assertEquals(listOf("admin", "sales"), domain.roles)
        assertTrue(domain.isActive)
    }

    @Test
    fun personResolutionResponse_capturesServerResolvedDeviceIdAndTenantId() {
        val res = Json.decodeFromString<PersonResolutionResponse>(
            """{"tenant_id":"$tenantAId","device_id":"$tenantAId:Pixel 8","person_id":"P123","phone_number_id":"PH1","alias_id":"AL1"}"""
        )
        assertEquals("$tenantAId:Pixel 8", res.deviceId)
        assertEquals(tenantAId, res.tenantId)
        tenantA.checkRow(res.tenantId, SupabaseDefaults.RPC_RESOLVE_AND_ATTACH_CONTACT)
    }

    @Test
    fun tenantScopedDeviceId_preventsCrossTenantPrimaryKeyCollisionOnSameModel() {
        val devA = PersonRepositoryImpl.tenantScopedDeviceId(tenantAId, "Pixel 8")
        val devB = PersonRepositoryImpl.tenantScopedDeviceId(tenantBId, "Pixel 8")
        assertNotEquals("Two tenants on the same phone model must never share a devices.id PK", devA, devB)
        assertTrue(devA.endsWith("_Pixel 8"))
        assertTrue(devB.endsWith("_Pixel 8"))
    }

    @Test
    fun manualRingtoneOverrideStore_clearAllRemovesAllOverridesOnTenantSwitch() {
        val store = ManualRingtoneOverrideStore()
        store.markManualOverride("contact-1", listOf("+91 98765 43210"))
        assertTrue(store.isManuallyOverridden("contact-1", "+91 98765 43210"))

        store.clearAll()
        assertFalse(store.isManuallyOverridden("contact-1", "+91 98765 43210"))
        assertTrue(store.snapshotContactIds().isEmpty())
        assertTrue(store.snapshotNormalizedPhones().isEmpty())
    }

    @Test
    fun offlineContactResolution_stampsTenantIdOnAllEntities() = runBlocking {
        val fakeDao = FakePersonDaoForCallTest()
        val useCase = ResolveAndAttachContactUseCase(fakeDao)

        val person = useCase(
            contact = ContactDto(
                contactId = "c-10",
                name = "Rohan Mehta",
                phoneNumbers = listOf("+91 98222 11111"),
                emails = emptyList(),
                photoUri = null,
                isFavorite = false
            ),
            deviceId = "a1150000_Pixel 8",
            tenantId = tenantAId
        )

        assertEquals(tenantAId, person.tenantId)
        val storedPhones = fakeDao.getPhoneNumbersForPerson(person.id)
        val storedAliases = fakeDao.getAliasesForPerson(person.id)
        assertEquals(1, storedPhones.size)
        assertEquals(tenantAId, storedPhones.first().tenantId)
        assertEquals(1, storedAliases.size)
        assertEquals(tenantAId, storedAliases.first().tenantId)
    }
}
