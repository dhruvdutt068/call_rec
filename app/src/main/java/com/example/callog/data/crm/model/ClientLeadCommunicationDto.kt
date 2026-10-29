package com.example.callog.data.crm.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * DTO mapping to the external CRM `lead_communications` table for multi-call logging per lead.
 */
@Serializable
data class ClientLeadCommunicationDto(
    @SerialName(Fields.ID) val id: Long? = null,
    @SerialName(Fields.PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.LEAD_NAME) val leadName: String? = null,
    @SerialName(Fields.COMMUNICATION_TYPE) val communicationType: String = "CALL",
    @SerialName(Fields.CALL_TYPE) val callType: String,
    @SerialName(Fields.DURATION) val duration: Int,
    @SerialName(Fields.AGENT_PHONE) val agentPhone: String? = null,
    @SerialName(Fields.AGENT_NAME) val agentName: String? = null,
    @SerialName(Fields.RECORDING_URL) val recordingUrl: String? = null,
    @SerialName(Fields.NOTES) val notes: String? = null,
    @SerialName(Fields.CALL_ID) val callId: Long? = null,
    @SerialName(Fields.CREATED_AT) val createdAt: String
)
