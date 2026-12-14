package com.example.callog.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.callog.data.remote.model.SupabaseLeadConsultation
import com.example.callog.data.remote.model.SupabaseLeadRequirement
import com.example.callog.data.remote.model.SupabaseLeadSource
import com.example.callog.data.remote.model.SupabaseNextAction
import com.example.callog.data.remote.model.SupabaseTeamMember
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

@Entity(tableName = "team_members")
data class TeamMemberEntity(
    @PrimaryKey val id: String,
    val name: String,
    val role: String = "",
    val phone: String = "",
    val email: String = "",
    val mobile: String = "",
    val isActive: Boolean = true,
    val supabaseUserId: String? = null
) {
    companion object {
        fun fromRemote(dto: SupabaseTeamMember): TeamMemberEntity = TeamMemberEntity(
            id = dto.id,
            name = dto.name,
            role = dto.role,
            phone = dto.phone,
            email = dto.email,
            mobile = dto.mobile,
            isActive = dto.isActive,
            supabaseUserId = dto.supabaseUserId
        )
    }
}

@Entity(tableName = "next_actions")
data class NextActionEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val sortOrder: Int = 0,
    val isActive: Boolean = true
) {
    companion object {
        fun fromRemote(dto: SupabaseNextAction): NextActionEntity = NextActionEntity(
            id = dto.id,
            name = dto.name,
            sortOrder = dto.sortOrder,
            isActive = dto.isActive
        )
    }
}

@Entity(tableName = "lead_sources")
data class LeadSourceEntity(
    @PrimaryKey val id: Long,
    val code: String = "",
    val name: String,
    val channel: String = "",
    val sortOrder: Int = 0,
    val isActive: Boolean = true
) {
    companion object {
        fun fromRemote(dto: SupabaseLeadSource): LeadSourceEntity = LeadSourceEntity(
            id = dto.id,
            code = dto.code,
            name = dto.name,
            channel = dto.channel,
            sortOrder = dto.sortOrder,
            isActive = dto.isActive
        )
    }
}

@Entity(
    tableName = "lead_consultations",
    indices = [
        Index(value = ["leadId"]),
        Index(value = ["scheduledAt"]),
        Index(value = ["status"])
    ]
)
data class LeadConsultationEntity(
    @PrimaryKey val id: Long,
    val leadId: Long,
    val scheduledAt: String,
    val durationMinutes: Int = 30,
    val mode: String = "office",
    val location: String = "",
    val status: String = "scheduled",
    val outcome: String = "",
    val fkConsultant: String? = null,
    val createdByName: String = "",
    val createdByRole: String = "",
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val syncStatus: String = "SYNCED",
    val isLocalOnly: Boolean = false
) {
    fun toRemoteInsert(tenantId: String? = null): com.example.callog.data.remote.model.SupabaseLeadConsultationInsert =
        com.example.callog.data.remote.model.SupabaseLeadConsultationInsert(
            leadId = leadId,
            scheduledAt = scheduledAt,
            durationMinutes = durationMinutes,
            mode = mode,
            location = location,
            status = status,
            outcome = outcome,
            fkConsultant = fkConsultant,
            createdByName = createdByName,
            createdByRole = createdByRole,
            tenantId = tenantId
        )

    fun toRemote(includeId: Boolean = !isLocalOnly): SupabaseLeadConsultation = SupabaseLeadConsultation(
        id = if (includeId && id > 0) id else null,
        leadId = leadId,
        scheduledAt = scheduledAt,
        durationMinutes = durationMinutes,
        mode = mode,
        location = location,
        status = status,
        outcome = outcome,
        fkConsultant = fkConsultant,
        createdByName = createdByName,
        createdByRole = createdByRole,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromRemote(dto: SupabaseLeadConsultation): LeadConsultationEntity = LeadConsultationEntity(
            id = dto.id ?: 0L,
            leadId = dto.leadId,
            scheduledAt = dto.scheduledAt,
            durationMinutes = dto.durationMinutes ?: 30,
            mode = dto.mode,
            location = dto.location,
            status = dto.status,
            outcome = dto.outcome,
            fkConsultant = dto.fkConsultant,
            createdByName = dto.createdByName,
            createdByRole = dto.createdByRole,
            createdAt = dto.createdAt,
            updatedAt = dto.updatedAt,
            syncStatus = "SYNCED",
            isLocalOnly = false
        )
    }
}

@Entity(
    tableName = "lead_requirements",
    indices = [
        Index(value = ["leadId"]),
        Index(value = ["updatedAt"])
    ]
)
data class LeadRequirementEntity(
    @PrimaryKey val id: Long,
    val leadId: Long,
    val localityText: String = "",
    val bhkText: String = "",
    val budgetMinLakhs: Double? = null,
    val budgetMaxLakhs: Double? = null,
    val possession: String? = null,
    val carpetMin: Double? = null,
    val carpetMax: Double? = null,
    val notes: String? = null,
    val capturedByName: String = "",
    val capturedByRole: String = "",
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val syncStatus: String = "SYNCED",
    val isLocalOnly: Boolean = false
) {
    fun toRemoteInsert(tenantId: String? = null): com.example.callog.data.remote.model.SupabaseLeadRequirementInsert =
        com.example.callog.data.remote.model.SupabaseLeadRequirementInsert(
            leadId = leadId,
            locality = encodeStringListJson(localityText),
            bhk = encodeStringListJson(bhkText),
            budgetMinLakhs = budgetMinLakhs,
            budgetMaxLakhs = budgetMaxLakhs,
            possession = possession,
            carpetMin = carpetMin,
            carpetMax = carpetMax,
            notes = notes,
            capturedByName = capturedByName,
            capturedByRole = capturedByRole,
            tenantId = tenantId
        )

    fun toRemote(includeId: Boolean = !isLocalOnly): SupabaseLeadRequirement = SupabaseLeadRequirement(
        id = if (includeId && id > 0) id else null,
        leadId = leadId,
        locality = encodeStringListJson(localityText),
        bhk = encodeStringListJson(bhkText),
        budgetMinLakhs = budgetMinLakhs,
        budgetMaxLakhs = budgetMaxLakhs,
        possession = possession,
        carpetMin = carpetMin,
        carpetMax = carpetMax,
        notes = notes,
        capturedByName = capturedByName,
        capturedByRole = capturedByRole,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        private fun decodeJsonToCommaText(element: JsonElement?): String {
            if (element == null) return ""
            return when (element) {
                is JsonArray -> element.mapNotNull { runCatching { it.jsonPrimitive.content.trim() }.getOrNull() }
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                is JsonPrimitive -> element.content.trim()
                else -> element.toString()
            }
        }

        private fun encodeStringListJson(commaText: String): JsonElement? {
            val items = commaText.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (items.isEmpty()) return null
            return JsonArray(items.map { JsonPrimitive(it) })
        }

        fun fromRemote(dto: SupabaseLeadRequirement): LeadRequirementEntity = LeadRequirementEntity(
            id = dto.id ?: 0L,
            leadId = dto.leadId,
            localityText = decodeJsonToCommaText(dto.locality),
            bhkText = decodeJsonToCommaText(dto.bhk),
            budgetMinLakhs = dto.budgetMinLakhs,
            budgetMaxLakhs = dto.budgetMaxLakhs,
            possession = dto.possession,
            carpetMin = dto.carpetMin,
            carpetMax = dto.carpetMax,
            notes = dto.notes,
            capturedByName = dto.capturedByName,
            capturedByRole = dto.capturedByRole,
            createdAt = dto.createdAt,
            updatedAt = dto.updatedAt,
            syncStatus = "SYNCED",
            isLocalOnly = false
        )
    }
}
