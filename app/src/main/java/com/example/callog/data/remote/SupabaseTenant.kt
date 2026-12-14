package com.example.callog.data.remote

import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.data.remote.model.SupabaseLeadMaster
import com.example.callog.data.remote.model.SupabaseLeadMasterInsert
import java.util.UUID

/** A snapshot of the signed-in account and the tenant returned by app_tenant_id(). */
data class SupabaseTenant(val userId: String, val tenantId: String) {
    init {
        require(userId.isNotBlank()) { "Sign in before syncing CRM data." }
        require(tenantId.length == 36 && UUID.fromString(tenantId).toString() == tenantId) {
            "Supabase returned an invalid company ID."
        }
    }

    fun checkAccount(currentUserId: String?) {
        check(currentUserId == userId) { "Account changed during sync." }
    }

    fun checkLead(row: SupabaseLeadMaster) {
        check(row.tenantId == tenantId) { "Unexpected company in lead response." }
    }

    fun checkInsert(row: SupabaseLeadMasterInsert) {
        check(row.tenantId == tenantId) { "Lead has no matching company. Upload paused." }
    }

    fun checkRow(rowTenantId: String?, tableName: String) {
        check(rowTenantId == tenantId) { "Unexpected company in $tableName response." }
    }

    fun checkWrite(rowTenantId: String?, tableName: String) {
        check(rowTenantId == tenantId) { "$tableName payload has no matching company. Upload paused." }
    }

    companion object {
        const val LEAD_CONFLICT = "${Fields.TENANT_ID},${Fields.FK_HASH_KEY}"
        const val PHONE_CONFLICT = "${Fields.TENANT_ID},${Fields.NORMALIZED_NUMBER}"
        const val ALIAS_CONFLICT = "${Fields.TENANT_ID},${Fields.DEVICE_ID},${Fields.NORMALIZED_NUMBER}"
        const val DEVICE_CONFLICT = "${Fields.TENANT_ID},${Fields.DEVICE_IDENTIFIER}"
        const val SALES_CALL_CONFLICT = "${Fields.TENANT_ID},${Fields.SALESPERSON_PHONE},${Fields.CALL_ID}"
    }
}
