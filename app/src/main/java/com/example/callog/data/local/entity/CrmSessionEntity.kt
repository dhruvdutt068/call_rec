package com.example.callog.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.callog.data.remote.SupabaseTenant

/** One cache owner, reset in the same transaction as the cached CRM data. */
@Entity(tableName = "crm_session")
data class CrmSessionEntity(
    val userId: String,
    val tenantId: String,
    val enabled: Boolean = true,
    @PrimaryKey val slot: Int = 1
) {
    internal fun matches(tenant: SupabaseTenant): Boolean =
        userId == tenant.userId && tenantId == tenant.tenantId
}
