package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseTeamMember(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.NAME) val name: String,
    @SerialName(Fields.ROLE) val role: String = "",
    @SerialName(Fields.PHONE) val phone: String = "",
    @SerialName(Fields.EMAIL) val email: String = "",
    @SerialName(Fields.MOBILE) val mobile: String = "",
    @SerialName(Fields.IS_ACTIVE) val isActive: Boolean = true,
    @SerialName(Fields.SUPABASE_USER_ID) val supabaseUserId: String? = null,
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String? = null
)

@Serializable
data class SupabaseNextAction(
    @SerialName(Fields.ID) val id: Long,
    @SerialName(Fields.NAME) val name: String,
    @SerialName(Fields.SORT_ORDER) val sortOrder: Int = 0,
    @SerialName(Fields.IS_ACTIVE) val isActive: Boolean = true,
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null
)

@Serializable
data class SupabaseLeadSource(
    @SerialName(Fields.ID) val id: Long,
    @SerialName(Fields.CODE) val code: String = "",
    @SerialName(Fields.NAME) val name: String,
    @SerialName(Fields.CHANNEL) val channel: String = "",
    @SerialName(Fields.SORT_ORDER) val sortOrder: Int = 0,
    @SerialName(Fields.IS_ACTIVE) val isActive: Boolean = true,
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null
)
