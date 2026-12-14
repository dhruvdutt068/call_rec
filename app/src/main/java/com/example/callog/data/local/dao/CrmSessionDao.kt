package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.CrmSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CrmSessionDao {
    @Query("SELECT * FROM crm_session WHERE slot = 1")
    suspend fun current(): CrmSessionEntity?

    @Query("SELECT * FROM crm_session WHERE slot = 1")
    fun observeCurrent(): Flow<CrmSessionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun bind(session: CrmSessionEntity)

    @Query("UPDATE crm_session SET enabled = :enabled WHERE slot = 1")
    suspend fun setEnabled(enabled: Boolean)

    @Query("UPDATE crm_session SET enabled = 0 WHERE enabled = 1 AND userId != :userId")
    suspend fun lockOtherAccounts(userId: String)

    @Query("DELETE FROM crm_session")
    suspend fun clear()
}
