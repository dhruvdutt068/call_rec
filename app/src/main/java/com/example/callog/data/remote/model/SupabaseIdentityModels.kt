package com.example.callog.data.remote.model

import com.example.callog.core.config.SupabaseDefaults.Fields
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SupabasePerson(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.DISPLAY_NAME) val displayName: String,
    @SerialName(Fields.COMPANY_NAME) val companyName: String? = null,
    @SerialName(Fields.NOTES) val notes: String? = null,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class SupabasePhoneNumber(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.PERSON_ID) val personId: String,
    @SerialName(Fields.PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.NORMALIZED_NUMBER) val normalizedNumber: String,
    @SerialName(Fields.PHONE_TYPE) val phoneType: String,
    @SerialName(Fields.IS_PRIMARY) val isPrimary: Boolean,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class SupabaseContactAlias(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.PERSON_ID) val personId: String,
    @SerialName(Fields.DEVICE_ID) val deviceId: String,
    @SerialName(Fields.ANDROID_CONTACT_ID) val androidContactId: String,
    @SerialName(Fields.ALIAS_NAME) val aliasName: String,
    @SerialName(Fields.PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.NORMALIZED_NUMBER) val normalizedNumber: String,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class GetContactsDeltaRequest(
    @SerialName("p_since_updated_at") val sinceUpdatedAt: String? = null,
    @SerialName("p_since_id") val sinceId: String? = null,
    @SerialName("p_page_size") val pageSize: Int = 100
)

@Serializable
data class SupabaseDeltaCursor(
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("id") val id: String
)

@Serializable
data class SupabaseDeltaContact(
    @SerialName("id") val id: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("company_name") val companyName: String? = null,
    @SerialName("notes") val notes: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
    @SerialName("phone_numbers") val phoneNumbers: List<SupabasePhoneNumber> = emptyList(),
    @SerialName("aliases") val aliases: List<SupabaseContactAlias> = emptyList(),
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class SupabaseDeltaResponse(
    @SerialName("contacts") val contacts: List<SupabaseDeltaContact> = emptyList(),
    @SerialName("server_timestamp") val serverTimestamp: String,
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_cursor") val nextCursor: SupabaseDeltaCursor? = null,
    @SerialName("minimum_supported_sync_timestamp") val minimumSupportedSyncTimestamp: String? = null,
    @SerialName("requires_full_sync") val requiresFullSync: Boolean = false,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class SupabaseDevice(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.DEVICE_NAME) val deviceName: String,
    @SerialName(Fields.DEVICE_PHONE) val devicePhone: String,
    @SerialName(Fields.DEVICE_IDENTIFIER) val deviceIdentifier: String,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String,
    @SerialName(Fields.LAST_SYNC_AT) val lastSyncAt: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)

@Serializable
data class PersonResolutionRequest(
    @SerialName(Fields.P_DEVICE_ID) val deviceId: String,
    @SerialName(Fields.P_ANDROID_CONTACT_ID) val androidContactId: String,
    @SerialName(Fields.P_ALIAS_NAME) val aliasName: String,
    @SerialName(Fields.P_PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.P_NORMALIZED_NUMBER) val normalizedNumber: String,
    @SerialName(Fields.P_DEVICE_NAME) val deviceName: String? = null,
    @SerialName(Fields.P_DEVICE_PHONE) val devicePhone: String? = null,
    @SerialName(Fields.P_DEVICE_IDENTIFIER) val deviceIdentifier: String? = null
)

@Serializable
data class PersonResolutionResponse(
    @SerialName(Fields.PERSON_ID) val personId: String,
    @SerialName(Fields.PHONE_NUMBER_ID) val phoneNumberId: String? = null,
    @SerialName(Fields.ALIAS_ID) val aliasId: String? = null,
    @SerialName(Fields.DEVICE_ID) val deviceId: String? = null,
    @SerialName(Fields.TENANT_ID) val tenantId: String? = null
)
