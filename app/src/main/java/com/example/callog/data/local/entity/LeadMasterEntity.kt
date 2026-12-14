package com.example.callog.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.remote.model.SupabaseLeadMaster
import com.example.callog.data.remote.model.SupabaseLeadMasterInsert
import com.example.callog.data.remote.model.SupabaseLeadMasterPatch
import java.math.BigDecimal

@Entity(
    tableName = "leads_master",
    indices = [
        Index(value = ["fkLeadStage"]),
        Index(value = ["fkLeadStatus"]),
        Index(value = ["leadMobile"]),
        Index(value = ["normalizedMobile"]),
        Index(value = ["updatedAt"])
    ]
)
data class LeadMasterEntity(
    @PrimaryKey val id: Long,
    val fkHashKey: String? = null,
    val leadName: String? = null,
    val leadMobile: Double? = null,
    val normalizedMobile: String = normalizeMobile(leadMobile),
    val fkLeadStatus: Long? = null,
    val fkLeadStage: Long? = null,
    val fkPresalesOwner: String? = null,
    val fkSalesOwner: String? = null,
    val fkNextAction: Long? = null,
    val nextActionAt: String? = null,
    val lastWaContactedAt: String? = null,
    val lastCallContactedAt: String? = null,
    val requirementCaptured: Boolean? = null,
    val requirementCapturedAt: String? = null,
    val optionsShared: Boolean? = null,
    val optionsSharedAt: String? = null,
    val visitScheduledAt: String? = null,
    val visitStatus: Boolean? = null,
    val leadSource: String? = null,
    val fkLeadSource: Long? = null,
    val fkLeadCommunicationId: Long? = null,
    val adId: String? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val syncStatus: String = "SYNCED",
    val isLocalOnly: Boolean = false,
    val tenantId: String? = null
) {
    fun formattedPhone(): String {
        val digits = mobileToDigits(leadMobile)
        return when {
            digits.length == 10 -> "+91$digits"
            digits.length > 10 -> "+$digits"
            digits.isNotBlank() -> digits
            normalizedMobile.length == 10 -> "+91$normalizedMobile"
            else -> normalizedMobile
        }
    }

    fun toRemote(): SupabaseLeadMaster = SupabaseLeadMaster(
        id = id,
        tenantId = tenantId,
        fkHashKey = fkHashKey,
        leadName = leadName,
        leadMobile = leadMobile,
        fkLeadStatus = fkLeadStatus,
        fkLeadStage = fkLeadStage,
        fkPresalesOwner = fkPresalesOwner,
        fkSalesOwner = fkSalesOwner,
        fkNextAction = fkNextAction,
        nextActionAt = nextActionAt,
        lastWaContactedAt = lastWaContactedAt,
        lastCallContactedAt = lastCallContactedAt,
        requirementCaptured = requirementCaptured,
        requirementCapturedAt = requirementCapturedAt,
        optionsShared = optionsShared,
        optionsSharedAt = optionsSharedAt,
        visitScheduledAt = visitScheduledAt,
        visitStatus = visitStatus,
        leadSource = leadSource,
        fkLeadSource = fkLeadSource,
        fkLeadCommunicationId = fkLeadCommunicationId,
        adId = adId,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    fun toRemoteInsert(nowIso: String): SupabaseLeadMasterInsert = SupabaseLeadMasterInsert(
        tenantId = tenantId,
        fkHashKey = fkHashKey?.ifBlank { null } ?: if (normalizedMobile.isNotBlank()) "app_$normalizedMobile" else null,
        leadName = leadName,
        leadMobile = leadMobile,
        fkLeadStatus = fkLeadStatus ?: 1L,
        fkLeadStage = fkLeadStage ?: 1L,
        fkPresalesOwner = fkPresalesOwner,
        fkSalesOwner = fkSalesOwner,
        fkNextAction = fkNextAction,
        nextActionAt = nextActionAt,
        leadSource = leadSource,
        fkLeadSource = fkLeadSource,
        requirementCaptured = requirementCaptured,
        optionsShared = optionsShared,
        visitScheduledAt = visitScheduledAt,
        visitStatus = visitStatus,
        updatedAt = updatedAt ?: nowIso
    )

    fun toRemotePatch(nowIso: String): SupabaseLeadMasterPatch = SupabaseLeadMasterPatch(
        leadName = leadName,
        fkLeadStatus = fkLeadStatus,
        fkLeadStage = fkLeadStage,
        fkPresalesOwner = fkPresalesOwner,
        fkSalesOwner = fkSalesOwner,
        fkNextAction = fkNextAction,
        nextActionAt = nextActionAt,
        lastCallContactedAt = lastCallContactedAt,
        lastWaContactedAt = lastWaContactedAt,
        requirementCaptured = requirementCaptured,
        requirementCapturedAt = requirementCapturedAt,
        optionsShared = optionsShared,
        optionsSharedAt = optionsSharedAt,
        visitScheduledAt = visitScheduledAt,
        visitStatus = visitStatus,
        leadSource = leadSource,
        updatedAt = updatedAt ?: nowIso
    )

    companion object {
        fun mobileToDigits(mobile: Double?): String {
            if (mobile == null || mobile.isNaN() || mobile.isInfinite()) return ""
            return try {
                BigDecimal.valueOf(mobile).toBigInteger().toString()
            } catch (_: Exception) {
                mobile.toLong().toString()
            }
        }

        fun normalizeMobile(mobile: Double?): String {
            val digits = mobileToDigits(mobile)
            return if (digits.isBlank()) "" else PhoneNumberNormalizer.normalize(digits)
        }

        fun parseMobileDouble(rawPhone: String): Double? {
            val digits = rawPhone.filter { it.isDigit() }
            if (digits.isBlank()) return null
            val canonical = if (digits.length == 10) "91$digits" else digits
            return canonical.toDoubleOrNull()
        }

        fun fromRemote(dto: SupabaseLeadMaster, syncStatus: String = "SYNCED"): LeadMasterEntity = LeadMasterEntity(
            id = dto.id,
            tenantId = dto.tenantId,
            fkHashKey = dto.fkHashKey,
            leadName = dto.leadName,
            leadMobile = dto.leadMobile,
            normalizedMobile = normalizeMobile(dto.leadMobile),
            fkLeadStatus = dto.fkLeadStatus,
            fkLeadStage = dto.fkLeadStage,
            fkPresalesOwner = dto.fkPresalesOwner,
            fkSalesOwner = dto.fkSalesOwner,
            fkNextAction = dto.fkNextAction,
            nextActionAt = dto.nextActionAt,
            lastWaContactedAt = dto.lastWaContactedAt,
            lastCallContactedAt = dto.lastCallContactedAt,
            requirementCaptured = dto.requirementCaptured,
            requirementCapturedAt = dto.requirementCapturedAt,
            optionsShared = dto.optionsShared,
            optionsSharedAt = dto.optionsSharedAt,
            visitScheduledAt = dto.visitScheduledAt,
            visitStatus = dto.visitStatus,
            leadSource = dto.leadSource,
            fkLeadSource = dto.fkLeadSource,
            fkLeadCommunicationId = dto.fkLeadCommunicationId,
            adId = dto.adId,
            createdAt = dto.createdAt,
            updatedAt = dto.updatedAt,
            syncStatus = syncStatus,
            isLocalOnly = false
        )
    }
}
