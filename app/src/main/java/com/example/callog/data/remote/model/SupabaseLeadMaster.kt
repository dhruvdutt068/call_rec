package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Data Transfer Object for Supabase `public.leads_master` table.
 * Primary entity representing enterprise CRM leads.
 */
@Serializable
data class SupabaseLeadMaster(
    @SerialName(Fields.ID) val id: Long,
    @SerialName(Fields.FK_HASH_KEY) val fkHashKey: String? = null,
    @SerialName(Fields.LEAD_NAME) val leadName: String? = null,
    @SerialName(Fields.LEAD_MOBILE) val leadMobile: Double? = null,
    @SerialName(Fields.FK_LEAD_STATUS) val fkLeadStatus: Long? = null,
    @SerialName(Fields.FK_LEAD_STAGE) val fkLeadStage: Long? = null,
    @SerialName(Fields.FK_PRESALES_OWNER) val fkPresalesOwner: String? = null,
    @SerialName(Fields.FK_SALES_OWNER) val fkSalesOwner: String? = null,
    @SerialName(Fields.FK_NEXT_ACTION) val fkNextAction: Long? = null,
    @SerialName(Fields.NEXT_ACTION_AT) val nextActionAt: String? = null,
    @SerialName(Fields.LAST_WA_CONTACTED_AT) val lastWaContactedAt: String? = null,
    @SerialName(Fields.LAST_CALL_CONTACTED_AT) val lastCallContactedAt: String? = null,
    @SerialName(Fields.REQUIREMENT_CAPTURED) val requirementCaptured: Boolean? = null,
    @SerialName(Fields.REQUIREMENT_CAPTURED_AT) val requirementCapturedAt: String? = null,
    @SerialName(Fields.OPTIONS_SHARED) val optionsShared: Boolean? = null,
    @SerialName(Fields.OPTIONS_SHARED_AT) val optionsSharedAt: String? = null,
    @SerialName(Fields.VISIT_SCHEDULED_AT) val visitScheduledAt: String? = null,
    @SerialName(Fields.VISIT_STATUS) val visitStatus: Boolean? = null,
    @SerialName(Fields.LEAD_SOURCE) val leadSource: String? = null,
    @SerialName(Fields.FK_LEAD_SOURCE) val fkLeadSource: Long? = null,
    @SerialName(Fields.FK_LEAD_COMMUNICATION_ID) val fkLeadCommunicationId: Long? = null,
    @SerialName(Fields.AD_ID) val adId: String? = null,
    @SerialName(Fields.CREATED_AT) val createdAt: String? = null,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
