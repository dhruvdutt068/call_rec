package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.LeadStatusEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_CRM_SESSION_STATUS =
    "EXISTS (SELECT 1 FROM crm_session WHERE slot = 1 AND enabled = 1)"

@Dao
interface LeadStatusDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadStatus(status: LeadStatusEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadStatuses(statuses: List<LeadStatusEntity>)

    @Query("SELECT * FROM lead_statuses WHERE $ACTIVE_CRM_SESSION_STATUS ORDER BY sortOrder ASC")
    fun getAllLeadStatusesFlow(): Flow<List<LeadStatusEntity>>

    @Query("SELECT * FROM lead_statuses WHERE $ACTIVE_CRM_SESSION_STATUS ORDER BY sortOrder ASC")
    suspend fun getAllLeadStatuses(): List<LeadStatusEntity>

    @Query("DELETE FROM lead_statuses")
    suspend fun clearAll()
}
