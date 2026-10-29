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
    @SerialName(Fields.UPDATED_AT) val updatedAt: String
)

@Serializable
data class SupabasePhoneNumber(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.PERSON_ID) val personId: String,
    @SerialName(Fields.PHONE_NUMBER) val phoneNumber: String,
    @SerialName(Fields.NORMALIZED_NUMBER) val normalizedNumber: String,
    @SerialName(Fields.PHONE_TYPE) val phoneType: String,
    @SerialName(Fields.IS_PRIMARY) val isPrimary: Boolean,
    @SerialName(Fields.CREATED_AT) val createdAt: String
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
    @SerialName(Fields.CREATED_AT) val createdAt: String
)

@Serializable
data class SupabaseDevice(
    @SerialName(Fields.ID) val id: String,
    @SerialName(Fields.DEVICE_NAME) val deviceName: String,
    @SerialName(Fields.DEVICE_PHONE) val devicePhone: String,
    @SerialName(Fields.DEVICE_IDENTIFIER) val deviceIdentifier: String,
    @SerialName(Fields.CREATED_AT) val createdAt: String,
    @SerialName(Fields.UPDATED_AT) val updatedAt: String,
    @SerialName(Fields.LAST_SYNC_AT) val lastSyncAt: String? = null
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
    @SerialName(Fields.ALIAS_ID) val aliasId: String? = null
)
