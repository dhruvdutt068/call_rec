package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseSalesCall(
    @SerialName(Fields.SALESPERSON_PHONE) val salespersonPhone: String,
    @SerialName(Fields.SALESPERSON_NAME) val salespersonName: String,
    @SerialName(Fields.BUYER_PHONE) val buyerPhone: String,
    @SerialName(Fields.BUYER_NAME) val buyerName: String?,
    @SerialName(Fields.CALL_TYPE) val callType: String,
    @SerialName(Fields.CALL_ID) val callId: Long,
    @SerialName(Fields.DURATION) val duration: Int,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName(Fields.PERSON_ID) val personId: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
