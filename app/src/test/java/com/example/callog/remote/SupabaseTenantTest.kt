package com.example.callog.remote

import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadNoteEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.data.local.entity.SalesCallEntity
import com.example.callog.data.remote.SupabaseTenant
import com.example.callog.data.remote.model.PersonResolutionResponse
import com.example.callog.data.remote.model.SupabaseContactAlias
import com.example.callog.data.remote.model.SupabaseDeltaResponse
import com.example.callog.data.remote.model.SupabaseDevice
import com.example.callog.data.remote.model.SupabaseLeadConsultation
import com.example.callog.data.remote.model.SupabaseLeadConsultationInsert
import com.example.callog.data.remote.model.SupabaseLeadMaster
import com.example.callog.data.remote.model.SupabaseLeadMasterInsert
import com.example.callog.data.remote.model.SupabaseLeadNote
import com.example.callog.data.remote.model.SupabaseLeadNoteInsert
import com.example.callog.data.remote.model.SupabaseLeadRequirement
import com.example.callog.data.remote.model.SupabaseLeadRequirementInsert
import com.example.callog.data.remote.model.SupabaseLeadSource
import com.example.callog.data.remote.model.SupabaseLeadStage
import com.example.callog.data.remote.model.SupabaseLeadStatus
import com.example.callog.data.remote.model.SupabaseLeadTask
import com.example.callog.data.remote.model.SupabaseLeadTaskInsert
import com.example.callog.data.remote.model.SupabaseNextAction
import com.example.callog.data.remote.model.SupabasePerson
import com.example.callog.data.remote.model.SupabasePhoneNumber
import com.example.callog.data.remote.model.SupabaseSalesCall
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class SupabaseTenantTest {
    private val a = "00000000-0000-4000-8000-000000000001"
    private val b = "00000000-0000-4000-8000-000000000002"
    private val tenant = SupabaseTenant("alice", a)

    @Test fun rejectsMissingOrMalformedIdentity() {
        assertThrows(IllegalArgumentException::class.java) { SupabaseTenant("", a) }
        for (value in listOf("", "null", "1-1-1-1-1", "not-a-uuid")) {
            assertThrows(IllegalArgumentException::class.java) { SupabaseTenant("alice", value) }
        }
    }

    @Test fun rejectsLogoutAndAccountChangeDuringSync() {
        tenant.checkAccount("alice")
        assertThrows(IllegalStateException::class.java) { tenant.checkAccount(null) }
        assertThrows(IllegalStateException::class.java) { tenant.checkAccount("bob") }
    }

    @Test fun cacheRequiresBothAccountAndCompanyToMatchBeforeReopening() {
        val cache = CrmSessionEntity("alice", a, enabled = false)
        assertTrue(cache.matches(tenant))
        assertFalse(cache.matches(SupabaseTenant("alice", b)))
        assertFalse(cache.matches(SupabaseTenant("bob", a)))
    }

    @Test fun rejectsLegacyDraftAndWrongCompanyOnRetry() {
        for (id in listOf(null, b)) {
            val draft = LeadMasterEntity(id = -1, tenantId = id, isLocalOnly = true)
            assertThrows(IllegalStateException::class.java) { tenant.checkInsert(draft.toRemoteInsert("now")) }
        }
    }

    @Test fun validatesServerRowsBeforeCaching() {
        val row = SupabaseLeadMaster(id = 5, tenantId = a)
        tenant.checkLead(row)
        assertThrows(IllegalStateException::class.java) { tenant.checkLead(row.copy(tenantId = b)) }
        assertThrows(IllegalStateException::class.java) { tenant.checkLead(row.copy(tenantId = null)) }
    }

    @Test fun leadRoundTripRetainsCompanyAndConflictKey() {
        val row = Json.decodeFromString<SupabaseLeadMaster>(
            """{"id":11,"tenant_id":"$a","fk_hash_key":"app_123"}"""
        )
        val entity = LeadMasterEntity.fromRemote(row)
        assertEquals(a, entity.toRemote().tenantId)
        val insert = entity.toRemoteInsert("now")
        tenant.checkInsert(insert)
        val payload = Json.parseToJsonElement(Json.encodeToString<SupabaseLeadMasterInsert>(insert)).jsonObject
        assertEquals(a, payload.getValue("tenant_id").jsonPrimitive.content)
        assertEquals("app_123", payload.getValue("fk_hash_key").jsonPrimitive.content)
        assertEquals("tenant_id,fk_hash_key", SupabaseTenant.LEAD_CONFLICT)
    }

    @Test fun checkRowAndCheckWriteRejectMissingOrMismatchedCompany() {
        tenant.checkRow(a, "lead_tasks")
        tenant.checkWrite(a, "lead_tasks")
        assertThrows(IllegalStateException::class.java) { tenant.checkRow(null, "lead_tasks") }
        assertThrows(IllegalStateException::class.java) { tenant.checkRow(b, "lead_tasks") }
        assertThrows(IllegalStateException::class.java) { tenant.checkWrite(null, "lead_notes") }
        assertThrows(IllegalStateException::class.java) { tenant.checkWrite(b, "lead_notes") }
    }

    @Test fun childInsertPayloadsIncludeTenantIdAndOmitId() {
        val notePayload = Json.parseToJsonElement(
            Json.encodeToString<SupabaseLeadNoteInsert>(
                LeadNoteEntity(id = -1, leadId = 10, noteText = "Called", authorName = "Alice")
                    .toRemoteInsert(a)
            )
        ).jsonObject
        assertEquals(a, notePayload.getValue("tenant_id").jsonPrimitive.content)
        assertFalse("id" in notePayload)

        val taskPayload = Json.parseToJsonElement(
            Json.encodeToString<SupabaseLeadTaskInsert>(
                LeadTaskEntity(id = -2, leadId = 10, dueAt = "2026-12-15T10:00:00Z")
                    .toRemoteInsert(a)
            )
        ).jsonObject
        assertEquals(a, taskPayload.getValue("tenant_id").jsonPrimitive.content)
        assertFalse("id" in taskPayload)

        val consultationPayload = Json.parseToJsonElement(
            Json.encodeToString<SupabaseLeadConsultationInsert>(
                LeadConsultationEntity(id = -3, leadId = 10, scheduledAt = "2026-12-16T10:00:00Z")
                    .toRemoteInsert(a)
            )
        ).jsonObject
        assertEquals(a, consultationPayload.getValue("tenant_id").jsonPrimitive.content)
        assertFalse("id" in consultationPayload)

        val requirementPayload = Json.parseToJsonElement(
            Json.encodeToString<SupabaseLeadRequirementInsert>(
                LeadRequirementEntity(id = -4, leadId = 10, localityText = "Bandra", bhkText = "3 BHK")
                    .toRemoteInsert(a)
            )
        ).jsonObject
        assertEquals(a, requirementPayload.getValue("tenant_id").jsonPrimitive.content)
        assertFalse("id" in requirementPayload)
    }

    @Test fun lookupChildAndSalesCallDtosRetainTenantId() {
        val json = Json { ignoreUnknownKeys = true }
        val stage = json.decodeFromString<SupabaseLeadStage>("""{"id":1,"name":"New","tenant_id":"$a"}""")
        val status = json.decodeFromString<SupabaseLeadStatus>("""{"id":2,"name":"Hot","tenant_id":"$a"}""")
        val nextAction = json.decodeFromString<SupabaseNextAction>("""{"id":3,"name":"Call","tenant_id":"$a"}""")
        val source = json.decodeFromString<SupabaseLeadSource>("""{"id":4,"name":"Web","tenant_id":"$a"}""")
        val note = json.decodeFromString<SupabaseLeadNote>("""{"id":5,"lead_id":10,"note_text":"Hi","author_name":"A","tenant_id":"$a"}""")
        val task = json.decodeFromString<SupabaseLeadTask>("""{"id":6,"lead_id":10,"due_at":"2026-12-15T10:00:00Z","tenant_id":"$a"}""")
        val consult = json.decodeFromString<SupabaseLeadConsultation>("""{"id":7,"lead_id":10,"scheduled_at":"2026-12-16T10:00:00Z","tenant_id":"$a"}""")
        val req = json.decodeFromString<SupabaseLeadRequirement>("""{"id":8,"lead_id":10,"tenant_id":"$a"}""")

        for ((label, tid) in listOf(
            "lead_stages" to stage.tenantId,
            "lead_statuses" to status.tenantId,
            "next_actions" to nextAction.tenantId,
            "lead_sources" to source.tenantId,
            "lead_notes" to note.tenantId,
            "lead_tasks" to task.tenantId,
            "lead_consultations" to consult.tenantId,
            "lead_requirements" to req.tenantId
        )) {
            tenant.checkRow(tid, label)
        }

        val callPayload = Json.parseToJsonElement(
            Json.encodeToString(
                SupabaseSalesCall(
                    salespersonPhone = "919999999999",
                    salespersonName = "Alice",
                    buyerPhone = "+919888888888",
                    buyerName = "Bob",
                    callType = "OUTGOING",
                    callId = 99L,
                    duration = 45,
                    createdAt = "2026-12-14T10:00:00.000Z",
                    tenantId = a
                )
            )
        ).jsonObject
        assertEquals(a, callPayload.getValue("tenant_id").jsonPrimitive.content)
    }

    @Test fun identityModelsAndConflictKeysRetainTenantId() {
        assertEquals("tenant_id,normalized_number", SupabaseTenant.PHONE_CONFLICT)
        assertEquals("tenant_id,device_id,normalized_number", SupabaseTenant.ALIAS_CONFLICT)
        assertEquals("tenant_id,device_identifier", SupabaseTenant.DEVICE_CONFLICT)

        val json = Json { ignoreUnknownKeys = true }
        val person = json.decodeFromString<SupabasePerson>(
            """{"id":"P1","display_name":"Raj","created_at":"2026-12-14T10:00:00Z","updated_at":"2026-12-14T10:00:00Z","tenant_id":"$a"}"""
        )
        val phone = json.decodeFromString<SupabasePhoneNumber>(
            """{"id":"PH1","person_id":"P1","phone_number":"+919876543210","normalized_number":"9876543210","phone_type":"PRIMARY","is_primary":true,"created_at":"2026-12-14T10:00:00Z","tenant_id":"$a"}"""
        )
        val alias = json.decodeFromString<SupabaseContactAlias>(
            """{"id":"AL1","person_id":"P1","device_id":"D1","android_contact_id":"1","alias_name":"Raj","phone_number":"+919876543210","normalized_number":"9876543210","created_at":"2026-12-14T10:00:00Z","tenant_id":"$a"}"""
        )
        val device = json.decodeFromString<SupabaseDevice>(
            """{"id":"D1","device_name":"Pixel","device_phone":"919999999999","device_identifier":"Pixel","created_at":"2026-12-14T10:00:00Z","updated_at":"2026-12-14T10:00:00Z","tenant_id":"$a"}"""
        )
        val rpcRes = json.decodeFromString<PersonResolutionResponse>(
            """{"tenant_id":"$a","person_id":"P1","phone_number_id":"PH1","alias_id":"AL1"}"""
        )
        val delta = json.decodeFromString<SupabaseDeltaResponse>(
            """{"tenant_id":"$a","contacts":[{"id":"P1","tenant_id":"$a","display_name":"Raj","created_at":"2026-12-14T10:00:00Z","updated_at":"2026-12-14T10:00:00Z","phone_numbers":[],"aliases":[]}],"server_timestamp":"2026-12-14T10:00:00Z","has_more":false}"""
        )

        tenant.checkRow(person.tenantId, "people")
        tenant.checkRow(phone.tenantId, "phone_numbers")
        tenant.checkRow(alias.tenantId, "contact_aliases")
        tenant.checkRow(device.tenantId, "devices")
        tenant.checkRow(rpcRes.tenantId, "resolve_and_attach_contact")
        tenant.checkRow(delta.tenantId, "get_contacts_delta")
        tenant.checkRow(delta.contacts.first().tenantId, "people")
    }

    @Test fun salesCallConflictKeyAndWriteChecksEnforceTenantIsolation() {
        assertEquals("tenant_id,salesperson_phone,call_id", SupabaseTenant.SALES_CALL_CONFLICT)

        val valid = SalesCallEntity(
            salespersonPhone = "919999999999",
            salespersonName = "Alice",
            buyerPhone = "+919888888888",
            buyerName = "Bob",
            callType = "OUTGOING",
            callId = 104L,
            duration = 60,
            tenantId = a,
            isRemoteOnly = false
        )
        tenant.checkWrite(valid.tenantId, "sales_calls")

        val unassigned = valid.copy(tenantId = null)
        val wrongCompany = valid.copy(tenantId = b)
        assertThrows(IllegalStateException::class.java) { tenant.checkWrite(unassigned.tenantId, "sales_calls") }
        assertThrows(IllegalStateException::class.java) { tenant.checkWrite(wrongCompany.tenantId, "sales_calls") }

        // Composite key (salespersonPhone, callId) keeps teammate call with same callId distinct
        val teammateSameCallId = valid.copy(
            salespersonPhone = "919777777777",
            salespersonName = "Charlie",
            isRemoteOnly = true,
            syncStatus = "SYNCED"
        )
        assertFalse(
            "${valid.salespersonPhone}_${valid.callId}" ==
                "${teammateSameCallId.salespersonPhone}_${teammateSameCallId.callId}"
        )
        assertTrue(teammateSameCallId.isRemoteOnly)
        assertFalse(valid.isRemoteOnly)
    }
}
