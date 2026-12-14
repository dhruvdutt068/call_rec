package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.SalesCallEntity
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_SALES_CALL_TENANT =
    "tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1)"

@Dao
interface SalesCallDao {

    /** Insert or replace a sales call record (unique per salespersonPhone + callId). */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSalesCall(salesCall: SalesCallEntity)

    /** Insert or replace multiple sales call records. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSalesCalls(salesCalls: List<SalesCallEntity>)

    /** All sales call records for the active company, newest first. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT ORDER BY createdAt DESC")
    fun getAllSalesCalls(): Flow<List<SalesCallEntity>>

    /** All sales call records for the active company synchronously, newest first. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT ORDER BY createdAt DESC")
    suspend fun getAllSalesCallsList(): List<SalesCallEntity>

    /** Look up the record tied to a specific call log entry in the active company. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT AND callId = :callId LIMIT 1")
    suspend fun getSalesCallByCallId(callId: Long): SalesCallEntity?

    /** Look up a specific salesperson's call record in the active company (avoids teammate callId collisions). */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT AND salespersonPhone = :salespersonPhone AND callId = :callId LIMIT 1")
    suspend fun getSalesCallBySalespersonAndCallId(salespersonPhone: String, callId: Long): SalesCallEntity?

    /** All calls made/received by a particular salesperson in the active company. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT AND salespersonPhone = :phone ORDER BY createdAt DESC")
    fun getSalesCallsBySalesperson(phone: String): Flow<List<SalesCallEntity>>

    /** All calls involving a specific buyer phone number in the active company. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT AND buyerPhone = :phone ORDER BY createdAt DESC")
    fun getSalesCallsByBuyer(phone: String): Flow<List<SalesCallEntity>>

    /** Delete a single record by its primary key. */
    @Query("DELETE FROM sales_calls WHERE id = :id")
    suspend fun deleteSalesCall(id: Long)

    /** Delete all records (for sign-out / data reset). */
    @Query("DELETE FROM sales_calls")
    suspend fun clearAll()

    /** Fetch all local pending/failed sales call records for the active company, newest first. */
    @Query("SELECT * FROM sales_calls WHERE $ACTIVE_SALES_CALL_TENANT AND isRemoteOnly = 0 AND syncStatus IN ('PENDING', 'FAILED') ORDER BY createdAt DESC")
    suspend fun getPendingSalesCalls(): List<SalesCallEntity>

    /** Update sync status and error message for a specific record. */
    @Query("UPDATE sales_calls SET syncStatus = :status, syncError = :error WHERE id = :id")
    suspend fun updateSyncStatus(id: Long, status: String, error: String? = null)

    /** Reset only locally captured, non-simulated sales calls for the active company back to PENDING. */
    @Query("UPDATE sales_calls SET syncStatus = 'PENDING' WHERE $ACTIVE_SALES_CALL_TENANT AND isRemoteOnly = 0 AND syncStatus != 'SIMULATED'")
    suspend fun resetSyncStatus()

    /** Reassign calls from old person ID to new person ID. */
    @Query("UPDATE sales_calls SET personId = :newPersonId WHERE personId = :oldPersonId")
    suspend fun reassignSalesCallsPersonId(oldPersonId: String, newPersonId: String)
}
