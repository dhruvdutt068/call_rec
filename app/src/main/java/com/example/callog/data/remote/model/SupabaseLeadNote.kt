package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Object for Supabase `public.lead_notes` table.
 */
@Serializable
data class SupabaseLeadNote(
    @SerialName(Fields.ID) val id: Long? = null,
    @SerialName(Fields.LEAD_ID) val leadId: Long,
    @SerialName(Fields.NOTE_TEXT) val noteText: String,
    @SerialName(Fields.AUTHOR_NAME) val authorName: String,
    @SerialName(Fields.AUTHOR_ROLE) val authorRole: String = "rep",
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
