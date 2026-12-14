package com.example.callog.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.callog.data.remote.model.SupabaseLeadTask

@Entity(
    tableName = "lead_tasks",
    indices = [
        Index(value = ["leadId"]),
        Index(value = ["status"]),
        Index(value = ["dueAt"])
    ]
)
data class LeadTaskEntity(
    @PrimaryKey val id: Long,
    val leadId: Long,
    val taskType: String = "call",
    val title: String = "",
    val fkAssignee: String? = null,
    val dueAt: String,
    val status: String = "pending",
    val outcome: String = "",
    val source: String = "manual",
    val completedAt: String? = null,
    val completedByName: String = "",
    val completedByRole: String = "",
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val syncStatus: String = "SYNCED",
    val isLocalOnly: Boolean = false
) {
    val isCompleted: Boolean
        get() = status.equals("completed", ignoreCase = true) || status.equals("done", ignoreCase = true)

    fun isAssignedTo(userId: String?): Boolean {
        val target = userId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return fkAssignee?.trim().equals(target, ignoreCase = true)
    }

    fun displayTaskType(): String = formatTaskTypeLabel(taskType)

    fun secondaryTitle(): String? {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return null
        val typeLabel = displayTaskType()
        return if (trimmed.equals(taskType.trim(), ignoreCase = true) ||
            trimmed.equals(typeLabel, ignoreCase = true)
        ) {
            null
        } else {
            trimmed
        }
    }

    fun toRemoteInsert(tenantId: String? = null): com.example.callog.data.remote.model.SupabaseLeadTaskInsert =
        com.example.callog.data.remote.model.SupabaseLeadTaskInsert(
            leadId = leadId,
            taskType = taskType,
            title = title,
            fkAssignee = fkAssignee,
            dueAt = dueAt,
            status = status,
            outcome = outcome,
            source = source,
            tenantId = tenantId
        )

    fun toRemote(includeId: Boolean = !isLocalOnly): SupabaseLeadTask = SupabaseLeadTask(
        id = if (includeId && id > 0) id else null,
        leadId = leadId,
        taskType = taskType,
        title = title,
        fkAssignee = fkAssignee,
        dueAt = dueAt,
        status = status,
        outcome = outcome,
        source = source,
        completedAt = completedAt,
        completedByName = completedByName,
        completedByRole = completedByRole,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun formatTaskTypeLabel(raw: String): String {
            val normalized = raw.trim().lowercase()
            return when (normalized) {
                "" -> "Task"
                "call" -> "Call"
                "whatsapp", "wa" -> "WhatsApp"
                "followup", "follow_up", "follow-up" -> "Follow-up"
                "visit", "site_visit", "site-visit" -> "Site Visit"
                else -> normalized
                    .split("_", "-", " ")
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                    .ifBlank { "Task" }
            }
        }

        fun fromRemote(dto: SupabaseLeadTask): LeadTaskEntity = LeadTaskEntity(
            id = dto.id ?: 0L,
            leadId = dto.leadId,
            taskType = dto.taskType,
            title = dto.title,
            fkAssignee = dto.fkAssignee,
            dueAt = dto.dueAt,
            status = dto.status,
            outcome = dto.outcome,
            source = dto.source,
            completedAt = dto.completedAt,
            completedByName = dto.completedByName,
            completedByRole = dto.completedByRole,
            createdAt = dto.createdAt,
            updatedAt = dto.updatedAt,
            syncStatus = "SYNCED",
            isLocalOnly = false
        )
    }
}
