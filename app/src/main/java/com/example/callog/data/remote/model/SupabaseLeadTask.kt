package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Object for Supabase `public.lead_tasks` table.
 */
@Serializable
data class SupabaseLeadTask(
    @SerialName(Fields.ID) val id: Long? = null,
    @SerialName(Fields.LEAD_ID) val leadId: Long,
    @SerialName(Fields.TASK_TYPE) val taskType: String = "call",
    @SerialName(Fields.TITLE) val title: String = "",
    @SerialName(Fields.FK_ASSIGNEE) val fkAssignee: String? = null,
    @SerialName(Fields.DUE_AT) val dueAt: String,
    @SerialName(Fields.STATUS) val status: String = "pending",
    @SerialName(Fields.OUTCOME) val outcome: String = "",
    @SerialName(Fields.SOURCE) val source: String = "auto",
    @SerialName(Fields.COMPLETED_AT) val completedAt: String? = null,
    @SerialName(Fields.COMPLETED_BY_NAME) val completedByName: String = "",
    @SerialName(Fields.COMPLETED_BY_ROLE) val completedByRole: String = "",
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
