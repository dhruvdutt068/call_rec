package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Object for Supabase `public.lead_statuses` table.
 */
@Serializable
data class SupabaseLeadStatus(
    @SerialName(Fields.ID) val id: Long,
    @SerialName(Fields.NAME) val name: String,
    @SerialName(Fields.SORT_ORDER) val sortOrder: Int = 0,
    @SerialName(Fields.IS_ACTIVE) val isActive: Boolean = true,
    @SerialName(Fields.COUNTS_AS_ACTIVE) val countsAsActive: Boolean = false,
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
