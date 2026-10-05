package com.example.callog.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.callog.data.local.entity.RecordingLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingLogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: RecordingLogEntity): Long

    @Query("SELECT * FROM recording_logs ORDER BY createdAt DESC LIMIT 300")
    fun getAllLogsFlow(): Flow<List<RecordingLogEntity>>

    @Query("DELETE FROM recording_logs")
    suspend fun clearAllLogs()

    @Query("DELETE FROM recording_logs WHERE createdAt < :cutoffTime")
    suspend fun deleteLogsOlderThan(cutoffTime: Long)

    @Query("DELETE FROM recording_logs WHERE id NOT IN (SELECT id FROM recording_logs ORDER BY createdAt DESC LIMIT :keepCount)")
    suspend fun trimLogs(keepCount: Int = 200)
}
