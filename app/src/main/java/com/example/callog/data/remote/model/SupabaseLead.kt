package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabaseLead(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.PERSON_ID) val personId: String,
    @SerialName(Fields.STATUS) val status: String,
    @SerialName(Fields.PRIORITY) val priority: String,
    @SerialName(Fields.FEEDBACK) val feedback: String? = null,
    @SerialName(Fields.FEEDBACK_RATING) val feedbackRating: Int? = null,
    @SerialName(Fields.NOTES) val notes: String? = null,
    @SerialName(Fields.OWNER_ID) val ownerId: String? = null,
    @SerialName(Fields.SOURCE) val source: String,
    @SerialName(Fields.NEXT_FOLLOW_UP_AT) val nextFollowUpAt: String? = null,
    @SerialName(Fields.IS_ARCHIVED) val isArchived: Boolean = false,
    @SerialName(Fields.ARCHIVED_AT) val archivedAt: String? = null,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String
)
