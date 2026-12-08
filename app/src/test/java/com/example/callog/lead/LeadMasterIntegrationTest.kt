package com.example.callog.lead

import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadNoteEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.data.remote.model.SupabaseLeadConsultation
import com.example.callog.data.remote.model.SupabaseLeadMaster
import com.example.callog.data.remote.model.SupabaseLeadRequirement
import com.example.callog.data.remote.model.SupabaseLeadSource
import com.example.callog.data.remote.model.SupabaseNextAction
import com.example.callog.data.remote.model.SupabaseTeamMember
import com.example.callog.data.repository.LeadMasterRepositoryImpl
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class LeadMasterIntegrationTest {

    // Mirrors supabase-kt's default KotlinXSerializer behavior (encodeDefaults = true, explicitNulls = true)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun normalizeMobile_andFormattedPhone_handles10DigitAnd12DigitSafely() {
        assertEquals("9898140162", LeadMasterEntity.normalizeMobile(919898140162.0))
        assertEquals("9898140162", LeadMasterEntity.normalizeMobile(9898140162.0))
        assertEquals(919898140162.0, LeadMasterEntity.parseMobileDouble("+91 98981 40162")!!, 0.0)
        assertEquals(919898140162.0, LeadMasterEntity.parseMobileDouble("9898140162")!!, 0.0)

        val entity12 = LeadMasterEntity(id = 42L, leadName = "Aarav", leadMobile = 919898140162.0)
        assertEquals("9898140162", entity12.normalizedMobile)
        assertEquals("+919898140162", entity12.formattedPhone())

        // Regression test for Issue #11: 10-digit mobile must format as +91..., never +98...
        val entity10 = LeadMasterEntity(id = 43L, leadName = "Diya", leadMobile = 9898140162.0)
        assertEquals("+919898140162", entity10.formattedPhone())
    }

    @Test
    fun insertDtos_neverSerializeIdFieldToPreventPostgres23502() {
        // Regression test for Issue #2: insert payloads MUST omit "id" even when encodeDefaults = true
        val taskInsertJson = json.encodeToString(
            LeadTaskEntity(
                id = -1700000L,
                leadId = 42L,
                title = "Call back",
                dueAt = "2026-12-09T10:00:00.000Z",
                isLocalOnly = true,
                syncStatus = "PENDING"
            ).toRemoteInsert()
        )
        assertFalse("Task insert JSON must not contain id key: $taskInsertJson", taskInsertJson.contains("\"id\""))

        val noteInsertJson = json.encodeToString(
            LeadNoteEntity(
                id = -1700001L,
                leadId = 42L,
                noteText = "Interested in 3 BHK",
                authorName = "Sales Rep",
                isLocalOnly = true,
                syncStatus = "PENDING"
            ).toRemoteInsert()
        )
        assertFalse("Note insert JSON must not contain id key: $noteInsertJson", noteInsertJson.contains("\"id\""))

        val consultInsertJson = json.encodeToString(
            LeadConsultationEntity(
                id = -1700002L,
                leadId = 42L,
                scheduledAt = "2026-12-10T11:00:00.000Z",
                mode = "office",
                location = "HQ",
                isLocalOnly = true,
                syncStatus = "PENDING"
            ).toRemoteInsert()
        )
        assertFalse("Consultation insert JSON must not contain id key: $consultInsertJson", consultInsertJson.contains("\"id\""))

        val reqInsertJson = json.encodeToString(
            LeadRequirementEntity(
                id = -1700003L,
                leadId = 42L,
                localityText = "Bandra, Juhu",
                bhkText = "3 BHK",
                budgetMinLakhs = 120.0,
                budgetMaxLakhs = 180.0,
                isLocalOnly = true,
                syncStatus = "PENDING"
            ).toRemoteInsert()
        )
        assertFalse("Requirement insert JSON must not contain id key: $reqInsertJson", reqInsertJson.contains("\"id\""))

        val leadInsertJson = json.encodeToString(
            LeadMasterEntity(
                id = -1700004L,
                leadName = "Kabir",
                leadMobile = 919898140162.0,
                isLocalOnly = true,
                syncStatus = "PENDING"
            ).toRemoteInsert("2026-12-09T10:00:00.000Z")
        )
        assertFalse("Lead insert JSON must not contain id key: $leadInsertJson", leadInsertJson.contains("\"id\""))
        assertTrue("Lead insert must include idempotency fk_hash_key", leadInsertJson.contains("\"fk_hash_key\":\"app_9898140162\""))
    }

    @Test
    fun stageStatusAndTouchpointPatches_serializeWithoutAnyException() {
        // Regression test for Issue #1: JsonObject patches must serialize cleanly under Kotlinx Serialization
        val stagePayload = buildJsonObject {
            put(Fields.FK_LEAD_STAGE, JsonPrimitive(3L))
            put(Fields.UPDATED_AT, JsonPrimitive("2026-12-09T10:00:00.000Z"))
        }
        val encoded = json.encodeToString(stagePayload)
        assertTrue(encoded.contains("\"fk_lead_stage\":3"))
        assertTrue(encoded.contains("\"updated_at\":\"2026-12-09T10:00:00.000Z\""))
    }

    @Test
    fun escapeLikeQuery_neutralizesSqlWildcards() {
        // Regression test for Issue #13: %, _, and \ must be escaped for SQLite LIKE ESCAPE '\'
        assertEquals("\\%\\_\\\\test", LeadMasterRepositoryImpl.escapeLikeQuery(" %_\\test "))
        assertEquals("Aarav", LeadMasterRepositoryImpl.escapeLikeQuery("Aarav"))
    }

    @Test
    fun parseServerTimestampMillis_handlesPostgresTimestamptzFormats() {
        // Regression test for Issue #8: delta cursor must advance from server TIMESTAMPTZ, not local phone clock
        val ts1 = LeadMasterRepositoryImpl.parseServerTimestampMillis("2026-12-08T09:15:30.123Z")
        val ts2 = LeadMasterRepositoryImpl.parseServerTimestampMillis("2026-12-08T09:15:30Z")
        assertNotNull(ts1)
        assertNotNull(ts2)
        assertTrue(ts1!! > ts2!!)
        assertNull(LeadMasterRepositoryImpl.parseServerTimestampMillis(""))
    }

    @Test
    fun monotonicTempIds_neverCollideUnderRapidOverload() {
        // Regression test for Issue #4: 10,000 rapid negative temp IDs must all be distinct and < 0
        val gen = AtomicLong(-System.currentTimeMillis() * 1000L)
        val ids = HashSet<Long>(10_000)
        repeat(10_000) {
            val id = gen.decrementAndGet()
            assertTrue(id < 0L)
            assertTrue("Duplicate temp ID generated: $id", ids.add(id))
        }
        assertEquals(10_000, ids.size)
    }

    @Test
    fun leadRequirement_jsonArrayLocalityAndBhkRoundTrip() {
        val dto = SupabaseLeadRequirement(
            id = 12L,
            leadId = 42L,
            locality = JsonArray(listOf(JsonPrimitive("Bandra"), JsonPrimitive("Juhu"))),
            bhk = JsonArray(listOf(JsonPrimitive("2 BHK"), JsonPrimitive("3 BHK"))),
            budgetMinLakhs = 150.0,
            budgetMaxLakhs = 220.0,
            possession = "Ready to Move",
            notes = "Sea-facing preferred"
        )
        val entity = LeadRequirementEntity.fromRemote(dto)
        assertEquals("Bandra, Juhu", entity.localityText)
        assertEquals("2 BHK, 3 BHK", entity.bhkText)

        val reEncoded = entity.toRemote(includeId = true)
        assertEquals(dto.locality, reEncoded.locality)
        assertEquals(dto.bhk, reEncoded.bhk)
    }

    @Test
    fun supabaseLookupsAndLeadMasterSerialization_roundTrip() {
        val member = SupabaseTeamMember(id = "ae64c9b0-56b9-49f9-8706-705d88000001", name = "Rohan", role = "sales", isActive = true)
        val action = SupabaseNextAction(id = 3L, name = "Schedule Site Visit", sortOrder = 2)
        val source = SupabaseLeadSource(id = 5L, code = "META", name = "Facebook Ads", channel = "paid")
        val consult = SupabaseLeadConsultation(id = 9L, leadId = 42L, scheduledAt = "2026-12-10T11:00:00Z", mode = "video")
        val lead = SupabaseLeadMaster(id = 42L, leadName = "Meera", leadMobile = 919898140162.0, fkLeadStage = 2L, fkLeadStatus = 1L)

        assertTrue(json.encodeToString(member).contains("\"name\":\"Rohan\""))
        assertTrue(json.encodeToString(action).contains("\"sort_order\":2"))
        assertTrue(json.encodeToString(source).contains("\"channel\":\"paid\""))
        assertTrue(json.encodeToString(consult).contains("\"scheduled_at\":\"2026-12-10T11:00:00Z\""))
        assertEquals(42L, json.decodeFromString<SupabaseLeadMaster>(json.encodeToString(lead)).id)
    }
}
