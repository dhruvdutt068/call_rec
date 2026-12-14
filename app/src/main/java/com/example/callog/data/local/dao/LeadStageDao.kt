package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.LeadStageEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_CRM_SESSION_STAGE =
    "EXISTS (SELECT 1 FROM crm_session WHERE slot = 1 AND enabled = 1)"

@Dao
interface LeadStageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadStage(stage: LeadStageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadStages(stages: List<LeadStageEntity>)

    @Query("SELECT * FROM lead_stages WHERE $ACTIVE_CRM_SESSION_STAGE ORDER BY sortOrder ASC")
    fun getAllLeadStagesFlow(): Flow<List<LeadStageEntity>>

    @Query("SELECT * FROM lead_stages WHERE $ACTIVE_CRM_SESSION_STAGE ORDER BY sortOrder ASC")
    suspend fun getAllLeadStages(): List<LeadStageEntity>

    @Query("SELECT * FROM lead_stages WHERE $ACTIVE_CRM_SESSION_STAGE AND id = :id LIMIT 1")
    suspend fun getLeadStageById(id: Long): LeadStageEntity?

    @Query("DELETE FROM lead_stages")
    suspend fun clearAll()
}
