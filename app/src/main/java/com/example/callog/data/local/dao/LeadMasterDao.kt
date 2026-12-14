package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.SyncCursorEntity
import kotlinx.coroutines.flow.Flow

// Keep every lookup (including telecom and ringtone lookup) inside the bound cache.
private const val ACTIVE_TENANT = "tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1)"
private const val ACTIVE_LEADS = "(SELECT * FROM leads_master WHERE $ACTIVE_TENANT)"

@Dao
interface LeadMasterDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadMaster(lead: LeadMasterEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadsMaster(leads: List<LeadMasterEntity>)

    @Update
    suspend fun updateLeadMaster(lead: LeadMasterEntity)

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE id = :id LIMIT 1")
    suspend fun getLeadMasterById(id: Long): LeadMasterEntity?

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE id = :id LIMIT 1")
    fun getLeadMasterByIdFlow(id: Long): Flow<LeadMasterEntity?>

    @Query("SELECT * FROM $ACTIVE_LEADS ORDER BY updatedAt DESC")
    fun getAllLeadsMasterFlow(): Flow<List<LeadMasterEntity>>

    @Query(
        """
        SELECT * FROM $ACTIVE_LEADS
        WHERE LOWER(COALESCE(fkSalesOwner, '')) = LOWER(:userId)
           OR LOWER(COALESCE(fkPresalesOwner, '')) = LOWER(:userId)
        ORDER BY updatedAt DESC
        """
    )
    fun getLeadsMasterForOwnerFlow(userId: String): Flow<List<LeadMasterEntity>>

    @Query("SELECT * FROM $ACTIVE_LEADS ORDER BY updatedAt DESC")
    suspend fun getAllLeadsMaster(): List<LeadMasterEntity>

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE fkLeadStage = :stageId ORDER BY updatedAt DESC")
    fun getLeadsMasterByStageFlow(stageId: Long): Flow<List<LeadMasterEntity>>

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE fkLeadStage = :stageId ORDER BY updatedAt DESC")
    suspend fun getLeadsMasterByStage(stageId: Long): List<LeadMasterEntity>

    // Include unassigned drafts so a remote pull cannot replace a pending legacy edit.
    @Query("SELECT * FROM leads_master WHERE syncStatus != 'SYNCED' ORDER BY updatedAt ASC")
    suspend fun getPendingLeadsMaster(): List<LeadMasterEntity>

    @Query("UPDATE leads_master SET fkLeadStage = :newStageId, updatedAt = :updatedAt, syncStatus = :syncStatus WHERE id = :id AND $ACTIVE_TENANT")
    suspend fun updateLeadStage(id: Long, newStageId: Long, updatedAt: String, syncStatus: String = "PENDING")

    @Query("UPDATE leads_master SET fkLeadStatus = :newStatusId, updatedAt = :updatedAt, syncStatus = :syncStatus WHERE id = :id AND $ACTIVE_TENANT")
    suspend fun updateLeadStatus(id: Long, newStatusId: Long, updatedAt: String, syncStatus: String = "PENDING")

    @Query("UPDATE leads_master SET fkNextAction = :nextActionId, nextActionAt = :nextActionAt, updatedAt = :updatedAt, syncStatus = :syncStatus WHERE id = :id AND $ACTIVE_TENANT")
    suspend fun updateLeadNextAction(
        id: Long,
        nextActionId: Long?,
        nextActionAt: String?,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query(
        """
        UPDATE leads_master
        SET requirementCaptured = :requirementCaptured,
            requirementCapturedAt = :requirementCapturedAt,
            optionsShared = :optionsShared,
            optionsSharedAt = :optionsSharedAt,
            visitScheduledAt = :visitScheduledAt,
            visitStatus = :visitStatus,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id AND $ACTIVE_TENANT
        """
    )
    suspend fun updateLeadMilestones(
        id: Long,
        requirementCaptured: Boolean?,
        requirementCapturedAt: String?,
        optionsShared: Boolean?,
        optionsSharedAt: String?,
        visitScheduledAt: String?,
        visitStatus: Boolean?,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query(
        """
        UPDATE leads_master
        SET fkPresalesOwner = :presalesOwnerId,
            fkSalesOwner = :salesOwnerId,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id AND $ACTIVE_TENANT
        """
    )
    suspend fun updateLeadOwners(
        id: Long,
        presalesOwnerId: String?,
        salesOwnerId: String?,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query(
        """
        UPDATE leads_master
        SET lastCallContactedAt = COALESCE(:lastCallAt, lastCallContactedAt),
            lastWaContactedAt = COALESCE(:lastWaAt, lastWaContactedAt),
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id AND $ACTIVE_TENANT
        """
    )
    suspend fun updateTouchpoints(
        id: Long,
        lastCallAt: String?,
        lastWaAt: String?,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query("UPDATE leads_master SET syncStatus = 'SYNCED', isLocalOnly = 0 WHERE id = :id AND $ACTIVE_TENANT")
    suspend fun markSynced(id: Long)

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE leadMobile = :mobile LIMIT 1")
    suspend fun getLeadMasterByMobile(mobile: Double): LeadMasterEntity?

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE normalizedMobile = :normalized AND :normalized != '' ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLeadMasterByNormalizedMobile(normalized: String): LeadMasterEntity?

    @Query("SELECT * FROM $ACTIVE_LEADS WHERE normalizedMobile = :normalized AND :normalized != '' ORDER BY updatedAt DESC LIMIT 1")
    fun getLeadMasterByNormalizedMobileFlow(normalized: String): Flow<LeadMasterEntity?>

    @Query(
        """
        SELECT * FROM $ACTIVE_LEADS
        WHERE LOWER(COALESCE(leadName, '')) LIKE '%' || LOWER(:escapedQuery) || '%' ESCAPE '\'
           OR normalizedMobile LIKE '%' || :escapedQuery || '%' ESCAPE '\'
           OR LOWER(COALESCE(leadSource, '')) LIKE '%' || LOWER(:escapedQuery) || '%' ESCAPE '\'
        ORDER BY updatedAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchLeadsMaster(escapedQuery: String, limit: Int = 50): List<LeadMasterEntity>

    @Query(
        """
        SELECT * FROM $ACTIVE_LEADS
        WHERE (LOWER(COALESCE(fkSalesOwner, '')) = LOWER(:userId)
               OR LOWER(COALESCE(fkPresalesOwner, '')) = LOWER(:userId))
          AND (LOWER(COALESCE(leadName, '')) LIKE '%' || LOWER(:escapedQuery) || '%' ESCAPE '\'
               OR normalizedMobile LIKE '%' || :escapedQuery || '%' ESCAPE '\'
               OR LOWER(COALESCE(leadSource, '')) LIKE '%' || LOWER(:escapedQuery) || '%' ESCAPE '\')
        ORDER BY updatedAt DESC
        LIMIT :limit
        """
    )
    suspend fun searchLeadsMasterForOwner(userId: String, escapedQuery: String, limit: Int = 50): List<LeadMasterEntity>

    @Query("SELECT id FROM $ACTIVE_LEADS WHERE syncStatus = 'SYNCED' AND isLocalOnly = 0")
    suspend fun getSyncedLeadIds(): List<Long>

    @Query("DELETE FROM leads_master WHERE id IN (:ids) AND $ACTIVE_TENANT")
    suspend fun deleteLeadsByIds(ids: List<Long>)

    @Query("DELETE FROM sync_cursors WHERE entityType = :entityType")
    suspend fun deleteSyncCursor(entityType: String)

    @Query("SELECT * FROM sync_cursors WHERE entityType = :entityType LIMIT 1")
    suspend fun getSyncCursor(entityType: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSyncCursor(cursor: SyncCursorEntity)

    @Query("DELETE FROM leads_master WHERE id = :id AND $ACTIVE_TENANT")
    suspend fun deleteLeadMaster(id: Long)

    @Query("DELETE FROM leads_master")
    suspend fun clearAll()
}
