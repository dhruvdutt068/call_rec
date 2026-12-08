package com.example.callog.domain.repository

import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadNoteEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.LeadConsultationWithLead
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.model.LeadMasterSummary
import com.example.callog.domain.model.LeadTaskWithLead
import kotlinx.coroutines.flow.Flow

interface LeadMasterRepository {
    fun observeLookups(): Flow<CrmLookups>
    fun observeAllLeads(): Flow<List<LeadMasterSummary>>
    fun observeLeadProfileById(leadId: Long): Flow<LeadMasterProfile?>
    fun observeLeadProfileByPhone(rawPhone: String): Flow<LeadMasterProfile?>
    fun observeAllTasks(): Flow<List<LeadTaskWithLead>>
    fun observeAllConsultations(): Flow<List<LeadConsultationWithLead>>

    suspend fun findLeadByPhone(rawPhone: String): LeadMasterEntity?
    suspend fun getLeadById(leadId: Long): LeadMasterEntity?
    suspend fun searchLeads(query: String): List<LeadMasterSummary>

    suspend fun createLead(
        name: String,
        rawPhone: String,
        stageId: Long? = null,
        statusId: Long? = null,
        sourceName: String? = null,
        sourceId: Long? = null,
        salesOwnerId: String? = null,
        presalesOwnerId: String? = null
    ): Result<LeadMasterEntity>

    suspend fun updateLeadStage(leadId: Long, newStageId: Long): Result<Unit>
    suspend fun updateLeadStatus(leadId: Long, newStatusId: Long): Result<Unit>
    suspend fun updateLeadOwners(leadId: Long, presalesOwnerId: String?, salesOwnerId: String?): Result<Unit>
    suspend fun updateLeadNextAction(leadId: Long, nextActionId: Long?, nextActionAtIso: String?): Result<Unit>
    suspend fun updateLeadMilestones(
        leadId: Long,
        requirementCaptured: Boolean?,
        optionsShared: Boolean?,
        visitScheduledAtIso: String?,
        visitStatus: Boolean?
    ): Result<Unit>

    suspend fun recordCallTouchpoint(rawPhone: String, callTimestampIso: String)
    suspend fun recordWhatsAppTouchpoint(rawPhone: String, timestampIso: String)

    suspend fun addNote(
        leadId: Long,
        noteText: String,
        authorName: String,
        authorRole: String = "rep"
    ): Result<LeadNoteEntity>

    suspend fun createTask(
        leadId: Long,
        title: String,
        taskType: String = "call",
        dueAtIso: String,
        assigneeId: String? = null
    ): Result<LeadTaskEntity>

    suspend fun toggleTaskCompletion(
        taskId: Long,
        completed: Boolean,
        outcome: String = "",
        completedByName: String = "Sales Rep"
    ): Result<Unit>

    suspend fun scheduleConsultation(
        leadId: Long,
        scheduledAtIso: String,
        durationMinutes: Int = 30,
        mode: String = "office",
        location: String = "",
        consultantId: String? = null,
        createdByName: String = "Sales Rep"
    ): Result<LeadConsultationEntity>

    suspend fun updateConsultationOutcome(
        consultationId: Long,
        status: String,
        outcome: String
    ): Result<Unit>

    suspend fun saveRequirement(
        leadId: Long,
        localityText: String,
        bhkText: String,
        budgetMinLakhs: Double?,
        budgetMaxLakhs: Double?,
        possession: String?,
        carpetMin: Double?,
        carpetMax: Double?,
        notes: String?,
        capturedByName: String = "Sales Rep"
    ): Result<LeadRequirementEntity>

    /**
     * Bidirectional sync: pushes pending local edits first, then pulls lookups + delta leads + child records.
     */
    suspend fun syncAllCrmData(forceFull: Boolean = false): Result<Int>
}
