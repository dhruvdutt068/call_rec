package com.example.callog.data.crm.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Object mapping directly to the client's external CRM `calls_log` table.
 * NOTE: In client's schema, `phone_number` is the Primary Key representing lead aggregated state.
 */
@Serializable
data class ClientCallsLogDto(
    @SerialName(Fields.PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.LEAD_NAME) val leadName: String? = null,
    @SerialName(Fields.JOURNEY_STAGE) val journeyStage: String? = null,
    @SerialName(Fields.BOT_STATUS) val botStatus: String? = null,
    @SerialName(Fields.PAUSE_REASON) val pauseReason: String? = null,
    @SerialName(Fields.BHK) val bhk: String? = null,
    @SerialName(Fields.LOCALITY) val locality: String? = null,
    @SerialName(Fields.BUDGET_MIN) val budgetMin: Double? = null,
    @SerialName(Fields.BUDGET_MAX) val budgetMax: Double? = null,
    @SerialName(Fields.TIMELINE) val timeline: String? = null,
    @SerialName(Fields.PURPOSE) val purpose: String? = null,
    @SerialName(Fields.AMENITIES) val amenities: String? = null,
    @SerialName(Fields.REQUIREMENTS_COMPLETE) val requirementsComplete: Boolean? = null,
    @SerialName(Fields.PDF_STATUS) val pdfStatus: String? = null,
    @SerialName(Fields.PDF_SENT_AT) val pdfSentAt: String? = null,
    @SerialName(Fields.MEETING_SCHEDULED_AT) val meetingScheduledAt: String? = null,
    @SerialName(Fields.CAMPAIGN_NAME) val campaignName: String? = null,
    @SerialName(Fields.BROKER_NAME) val brokerName: String? = null,
    @SerialName(Fields.LAST_MESSAGE_AT) val lastMessageAt: String? = null,
    @SerialName(Fields.LAST_MESSAGE_TEXT) val lastMessageText: String? = null
)
