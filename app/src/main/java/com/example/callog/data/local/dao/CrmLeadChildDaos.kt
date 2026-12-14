package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadSourceEntity
import com.example.callog.data.local.entity.NextActionEntity
import com.example.callog.data.local.entity.TeamMemberEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_CRM_SESSION_LOOKUP =
    "EXISTS (SELECT 1 FROM crm_session WHERE slot = 1 AND enabled = 1)"

@Dao
interface TeamMemberDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTeamMembers(members: List<TeamMemberEntity>)

    @Query("SELECT * FROM team_members WHERE $ACTIVE_CRM_SESSION_LOOKUP AND isActive = 1 ORDER BY name ASC")
    fun getActiveTeamMembersFlow(): Flow<List<TeamMemberEntity>>

    @Query("SELECT * FROM team_members WHERE $ACTIVE_CRM_SESSION_LOOKUP ORDER BY name ASC")
    suspend fun getAllTeamMembers(): List<TeamMemberEntity>

    @Query("SELECT * FROM team_members WHERE $ACTIVE_CRM_SESSION_LOOKUP AND id = :id LIMIT 1")
    suspend fun getTeamMemberById(id: String): TeamMemberEntity?

    @Query("DELETE FROM team_members")
    suspend fun clearAll()
}

@Dao
interface NextActionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNextActions(actions: List<NextActionEntity>)

    @Query("SELECT * FROM next_actions WHERE $ACTIVE_CRM_SESSION_LOOKUP AND isActive = 1 ORDER BY sortOrder ASC, name ASC")
    fun getActiveNextActionsFlow(): Flow<List<NextActionEntity>>

    @Query("SELECT * FROM next_actions WHERE $ACTIVE_CRM_SESSION_LOOKUP ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllNextActions(): List<NextActionEntity>

    @Query("DELETE FROM next_actions")
    suspend fun clearAll()
}

@Dao
interface LeadSourceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLeadSources(sources: List<LeadSourceEntity>)

    @Query("SELECT * FROM lead_sources WHERE $ACTIVE_CRM_SESSION_LOOKUP AND isActive = 1 ORDER BY sortOrder ASC, name ASC")
    fun getActiveLeadSourcesFlow(): Flow<List<LeadSourceEntity>>

    @Query("SELECT * FROM lead_sources WHERE $ACTIVE_CRM_SESSION_LOOKUP ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllLeadSources(): List<LeadSourceEntity>

    @Query("DELETE FROM lead_sources")
    suspend fun clearAll()
}

private const val ACTIVE_TENANT_CHILD_LEADS =
    "leadId IN (SELECT id FROM leads_master WHERE tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1))"

private const val ACTIVE_TENANT_OR_CONSULTANT_MEETING =
    """(
        $ACTIVE_TENANT_CHILD_LEADS
        OR (
            EXISTS (SELECT 1 FROM crm_session WHERE slot = 1 AND enabled = 1)
            AND lower(trim(COALESCE(fkConsultant, ''))) = lower(trim((SELECT userId FROM crm_session WHERE slot = 1 AND enabled = 1)))
        )
    )"""

@Dao
interface LeadConsultationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConsultation(consultation: LeadConsultationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConsultations(consultations: List<LeadConsultationEntity>)

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING ORDER BY scheduledAt DESC")
    fun getAllConsultationsFlow(): Flow<List<LeadConsultationEntity>>

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING ORDER BY scheduledAt ASC")
    suspend fun getAllConsultations(): List<LeadConsultationEntity>

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING AND leadId = :leadId ORDER BY scheduledAt DESC")
    fun getConsultationsForLeadFlow(leadId: Long): Flow<List<LeadConsultationEntity>>

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING AND leadId = :leadId ORDER BY scheduledAt DESC")
    suspend fun getConsultationsForLead(leadId: Long): List<LeadConsultationEntity>

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING AND id = :id LIMIT 1")
    suspend fun getConsultationById(id: Long): LeadConsultationEntity?

    @Query("SELECT * FROM lead_consultations WHERE $ACTIVE_TENANT_OR_CONSULTANT_MEETING AND id = :id LIMIT 1")
    fun getConsultationByIdFlow(id: Long): Flow<LeadConsultationEntity?>

    @Query("SELECT * FROM lead_consultations WHERE syncStatus != 'SYNCED' ORDER BY updatedAt ASC")
    suspend fun getPendingSyncConsultations(): List<LeadConsultationEntity>

    @Query("UPDATE lead_consultations SET leadId = :newLeadId WHERE leadId = :oldLeadId")
    suspend fun remapLeadId(oldLeadId: Long, newLeadId: Long)

    @Query(
        """
        UPDATE lead_consultations
        SET status = :status,
            outcome = :outcome,
            updatedAt = :updatedAt,
            syncStatus = :syncStatus
        WHERE id = :id AND $ACTIVE_TENANT_OR_CONSULTANT_MEETING
        """
    )
    suspend fun updateConsultationOutcome(
        id: Long,
        status: String,
        outcome: String,
        updatedAt: String,
        syncStatus: String = "PENDING"
    )

    @Query("UPDATE lead_consultations SET syncStatus = 'SYNCED', isLocalOnly = 0 WHERE id = :id")
    suspend fun markSynced(id: Long)

    @Query("SELECT id FROM lead_consultations WHERE syncStatus = 'SYNCED' AND isLocalOnly = 0")
    suspend fun getSyncedConsultationIds(): List<Long>

    @Query("DELETE FROM lead_consultations WHERE id IN (:ids)")
    suspend fun deleteConsultationsByIds(ids: List<Long>)

    @Query("DELETE FROM lead_consultations WHERE id = :id")
    suspend fun deleteConsultation(id: Long)

    @Query("DELETE FROM lead_consultations")
    suspend fun clearAll()
}

@Dao
interface LeadRequirementDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequirement(requirement: LeadRequirementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRequirements(requirements: List<LeadRequirementEntity>)

    @Query("SELECT * FROM lead_requirements WHERE $ACTIVE_TENANT_CHILD_LEADS AND leadId = :leadId ORDER BY updatedAt DESC LIMIT 1")
    fun getLatestRequirementForLeadFlow(leadId: Long): Flow<LeadRequirementEntity?>

    @Query("SELECT * FROM lead_requirements WHERE $ACTIVE_TENANT_CHILD_LEADS AND leadId = :leadId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestRequirementForLead(leadId: Long): LeadRequirementEntity?

    @Query("SELECT * FROM lead_requirements WHERE syncStatus != 'SYNCED' ORDER BY updatedAt ASC")
    suspend fun getPendingSyncRequirements(): List<LeadRequirementEntity>

    @Query("UPDATE lead_requirements SET leadId = :newLeadId WHERE leadId = :oldLeadId")
    suspend fun remapLeadId(oldLeadId: Long, newLeadId: Long)

    @Query("DELETE FROM lead_requirements WHERE id = :id")
    suspend fun deleteRequirement(id: Long)

    @Query("DELETE FROM lead_requirements")
    suspend fun clearAll()
}
