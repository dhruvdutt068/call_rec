package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.callog.data.local.entity.LeadNoteEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_TENANT_NOTE_LEADS =
    "leadId IN (SELECT id FROM leads_master WHERE tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1))"

@Dao
interface LeadNoteDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(note: LeadNoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotes(notes: List<LeadNoteEntity>)

    @Update
    suspend fun updateNote(note: LeadNoteEntity)

    @Query("SELECT * FROM lead_notes WHERE $ACTIVE_TENANT_NOTE_LEADS AND leadId = :leadId ORDER BY createdAt DESC")
    fun getNotesForLeadFlow(leadId: Long): Flow<List<LeadNoteEntity>>

    @Query("SELECT * FROM lead_notes WHERE $ACTIVE_TENANT_NOTE_LEADS AND leadId = :leadId ORDER BY createdAt DESC")
    suspend fun getNotesForLead(leadId: Long): List<LeadNoteEntity>

    @Query("SELECT * FROM lead_notes WHERE $ACTIVE_TENANT_NOTE_LEADS AND id = :id LIMIT 1")
    suspend fun getNoteById(id: Long): LeadNoteEntity?

    @Query("SELECT * FROM lead_notes WHERE syncStatus != 'SYNCED' ORDER BY createdAt ASC")
    suspend fun getPendingSyncNotes(): List<LeadNoteEntity>

    @Query("UPDATE lead_notes SET leadId = :newLeadId WHERE leadId = :oldLeadId")
    suspend fun remapLeadId(oldLeadId: Long, newLeadId: Long)

    @Query("UPDATE lead_notes SET syncStatus = 'SYNCED', isLocalOnly = 0 WHERE id = :id")
    suspend fun markSynced(id: Long)

    @Query("DELETE FROM lead_notes WHERE id = :id")
    suspend fun deleteNote(id: Long)

    @Query("DELETE FROM lead_notes")
    suspend fun clearAll()
}
