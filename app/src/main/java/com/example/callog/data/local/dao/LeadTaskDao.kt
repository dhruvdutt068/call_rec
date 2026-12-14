package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.callog.data.local.entity.LeadTaskEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_TENANT_LEADS =
    "leadId IN (SELECT id FROM leads_master WHERE tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1))"

@Dao
interface LeadTaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: LeadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTasks(tasks: List<LeadTaskEntity>)

    @Update
    suspend fun updateTask(task: LeadTaskEntity)

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS ORDER BY dueAt ASC")
    fun getAllTasksFlow(): Flow<List<LeadTaskEntity>>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND fkAssignee = :assigneeId ORDER BY dueAt ASC")
    fun getTasksForAssigneeFlow(assigneeId: String): Flow<List<LeadTaskEntity>>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS ORDER BY dueAt ASC")
    suspend fun getAllTasks(): List<LeadTaskEntity>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND leadId = :leadId ORDER BY dueAt ASC")
    fun getTasksForLeadFlow(leadId: Long): Flow<List<LeadTaskEntity>>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND leadId = :leadId AND fkAssignee = :assigneeId ORDER BY dueAt ASC")
    fun getTasksForLeadAndAssigneeFlow(leadId: Long, assigneeId: String): Flow<List<LeadTaskEntity>>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND leadId = :leadId ORDER BY dueAt ASC")
    suspend fun getTasksForLead(leadId: Long): List<LeadTaskEntity>

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND id = :id LIMIT 1")
    suspend fun getTaskById(id: Long): LeadTaskEntity?

    @Query("SELECT * FROM lead_tasks WHERE $ACTIVE_TENANT_LEADS AND id = :id LIMIT 1")
    fun getTaskByIdFlow(id: Long): Flow<LeadTaskEntity?>

    @Query("SELECT * FROM lead_tasks WHERE syncStatus != 'SYNCED' ORDER BY updatedAt ASC")
    suspend fun getPendingSyncTasks(): List<LeadTaskEntity>

    @Query("UPDATE lead_tasks SET leadId = :newLeadId WHERE leadId = :oldLeadId")
    suspend fun remapLeadId(oldLeadId: Long, newLeadId: Long)

    @Query(
        """
        UPDATE lead_tasks
        SET status = :status,
            outcome = :outcome,
            completedAt = :completedAt,
            completedByName = :completedByName,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id AND $ACTIVE_TENANT_LEADS
        """
    )
    suspend fun updateTaskCompletion(
        id: Long,
        status: String,
        outcome: String,
        completedAt: String?,
        completedByName: String,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query(
        """
        UPDATE lead_tasks
        SET status = 'completed',
            outcome = :outcome,
            completedAt = :completedAt,
            completedByName = :completedByName,
            updatedAt = :updatedAt,
            syncStatus = 'PENDING'
        WHERE id = :id
          AND $ACTIVE_TENANT_LEADS
          AND lower(trim(COALESCE(fkAssignee, ''))) = lower(trim((SELECT userId FROM crm_session WHERE slot = 1 AND enabled = 1)))
        """
    )
    suspend fun completeTaskForActiveSession(
        id: Long,
        outcome: String,
        completedAt: String,
        completedByName: String,
        updatedAt: String
    ): Int

    @Query("UPDATE lead_tasks SET syncStatus = 'SYNCED', isLocalOnly = 0 WHERE id = :id")
    suspend fun markSynced(id: Long)

    @Query("SELECT id FROM lead_tasks WHERE syncStatus = 'SYNCED' AND isLocalOnly = 0")
    suspend fun getSyncedTaskIds(): List<Long>

    @Query("DELETE FROM lead_tasks WHERE id IN (:ids)")
    suspend fun deleteTasksByIds(ids: List<Long>)

    @Query("DELETE FROM lead_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    @Query("DELETE FROM lead_tasks WHERE syncStatus = 'SYNCED' AND (fkAssignee IS NULL OR fkAssignee != :assigneeId)")
    suspend fun deleteSyncedTasksNotAssignedTo(assigneeId: String)

    @Query("DELETE FROM lead_tasks")
    suspend fun clearAll()
}
