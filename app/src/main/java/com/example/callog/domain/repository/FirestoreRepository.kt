package com.example.callog.domain.repository

import com.example.callog.data.local.entity.CallEntity
import kotlinx.coroutines.flow.StateFlow

interface FirestoreRepository {
    suspend fun uploadCallMetadata(call: CallEntity)
    suspend fun updateCallMetadata(call: CallEntity)
    suspend fun checkIfExists(callId: Long): Boolean
    suspend fun syncPendingCalls()
    suspend fun resetAllSyncStatus()

    suspend fun testFirebaseConnection(): Result<Unit>
    fun getLastUploadError(): StateFlow<String?>

    fun getDevicePhoneNumber(): String
    fun saveDevicePhoneNumber(number: String)

    fun getDeviceOwnerName(): String
    fun saveDeviceOwnerName(name: String)

    fun getCustomRecordingPath(): String
    fun saveCustomRecordingPath(path: String)

    fun getSalesCallsCutoffMillis(): Long
}
