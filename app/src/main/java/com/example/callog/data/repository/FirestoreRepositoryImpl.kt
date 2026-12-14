package com.example.callog.data.repository

import android.util.Log
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.data.local.dao.CallDao
import com.example.callog.data.local.dao.TracebackDao
import com.example.callog.data.local.entity.CallEntity
import com.example.callog.data.local.entity.TracebackEntity
import com.example.callog.data.provider.ContactDto
import com.example.callog.data.provider.ContactsProvider
import com.example.callog.data.remote.FirestoreService
import com.example.callog.domain.repository.FirestoreRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirestoreRepositoryImpl @Inject constructor(
    private val callDao: CallDao,
    private val firestoreService: FirestoreService,
    private val contactsProvider: ContactsProvider,
    private val tracebackDao: TracebackDao
) : FirestoreRepository {

    private val TAG = "FirestoreRepository"

    companion object {
        internal fun normalizePhoneNumber(number: String): String {
            val clean = number.replace(Regex("[\\s\\-()+]"), "")
            if (clean.length >= 10) {
                return "91" + clean.takeLast(10)
            }
            return clean.ifEmpty { "unknown" }
        }

        internal fun getFirestoreCallType(localType: String): String {
            return when (localType.uppercase()) {
                "INCOMING" -> "incoming"
                "OUTGOING" -> "outgoing"
                "MISSED" -> "missed call"
                else -> "not connected"
            }
        }
    }

    override suspend fun uploadCallMetadata(call: CallEntity) {
        val contacts = contactsProvider.fetchContacts()
        val matchedContact = matchContact(call.number, contacts)
        val contactName = matchedContact?.name ?: call.name ?: ""

        val metadata = buildMetadataMap(call, contactName)
        val normalizedNumber = normalizePhoneNumber(call.number)
        val firestoreType = getFirestoreCallType(call.callType)

        val success = firestoreService.uploadCallMetadata(normalizedNumber, firestoreType, call.id.toString(), metadata)
        if (success) {
            callDao.updateSyncStatus(call.id, "SYNCED")
            insertTraceback(call, contactName)
        } else {
            callDao.updateSyncStatus(call.id, "FAILED")
        }
    }

    override suspend fun updateCallMetadata(call: CallEntity) {
        val contacts = contactsProvider.fetchContacts()
        val matchedContact = matchContact(call.number, contacts)
        val contactName = matchedContact?.name ?: call.name ?: ""

        val metadata = buildMetadataMap(call, contactName)
        val normalizedNumber = normalizePhoneNumber(call.number)
        val firestoreType = getFirestoreCallType(call.callType)

        val success = firestoreService.updateCallMetadata(normalizedNumber, firestoreType, call.id.toString(), metadata)
        if (success) {
            callDao.updateSyncStatus(call.id, "SYNCED")
            insertTraceback(call, contactName)
        } else {
            callDao.updateSyncStatus(call.id, "FAILED")
        }
    }

    override suspend fun checkIfExists(callId: Long): Boolean {
        val call = callDao.getCallById(callId) ?: return false
        val normalizedNumber = normalizePhoneNumber(call.number)
        val firestoreType = getFirestoreCallType(call.callType)
        return firestoreService.checkIfExists(normalizedNumber, firestoreType, callId.toString())
    }

    override suspend fun syncPendingCalls(): Unit = withContext(Dispatchers.IO) {
        try {
            val pendingCalls = callDao.getPendingCalls().take(100)
            if (pendingCalls.isEmpty()) {
                Log.d(TAG, "No pending calls to synchronize.")
                return@withContext
            }

            Log.i(TAG, "Found ${pendingCalls.size} pending calls to sync.")
            val contacts = contactsProvider.fetchContacts()

            for (call in pendingCalls) {
                callDao.updateSyncStatus(call.id, "UPLOADING")

                val matchedContact = matchContact(call.number, contacts)
                val contactName = matchedContact?.name ?: call.name ?: ""

                val normalizedNumber = normalizePhoneNumber(call.number)
                val firestoreType = getFirestoreCallType(call.callType)

                val exists = firestoreService.checkIfExists(normalizedNumber, firestoreType, call.id.toString())
                if (exists) {
                    val remote = firestoreService.getCallMetadata(normalizedNumber, firestoreType, call.id.toString())
                    if (remote != null) {
                        val remoteHasRecording = remote[Fields.FS_HAS_RECORDING] as? Boolean ?: false
                        val remoteContactName = remote[Fields.FS_CONTACT_NAME] as? String ?: ""
                        val remotePhoneNumber = remote[Fields.FS_PHONE_NUMBER] as? String ?: ""
                        val remoteCallType = remote[Fields.FS_CALL_TYPE] as? String ?: ""
                        val remoteDuration = (remote[Fields.FS_DURATION] as? Number)?.toInt() ?: 0
                        val remoteTimestamp = (remote[Fields.FS_TIMESTAMP] as? Number)?.toLong() ?: 0L
                        val remoteRecordingUrl = remote[Fields.FS_RECORDING_URL] as? String ?: ""

                        val localHasRecording = call.recordingPath != null
                        val localContactName = contactName

                        val hasChanged = remoteHasRecording != localHasRecording ||
                                remoteContactName != localContactName ||
                                remotePhoneNumber != call.number ||
                                remoteCallType != call.callType ||
                                remoteDuration != call.duration ||
                                remoteTimestamp != call.timestamp ||
                                remoteRecordingUrl != (call.recordingUrl ?: "")

                        if (hasChanged) {
                            Log.i(TAG, "Metadata for call ${call.id} changed. Updating Firestore.")
                            val updatedMetadata = buildMetadataMap(call, contactName).toMutableMap()
                            val remoteCreatedAt = remote[Fields.FS_CREATED_AT] as? String
                            if (remoteCreatedAt != null) {
                                updatedMetadata[Fields.FS_CREATED_AT] = remoteCreatedAt
                            }
                            val success = firestoreService.uploadCallMetadata(normalizedNumber, firestoreType, call.id.toString(), updatedMetadata)
                            if (success) {
                                callDao.updateSyncStatus(call.id, "SYNCED")
                                insertTraceback(call, contactName)
                            } else {
                                callDao.updateSyncStatus(call.id, "FAILED")
                            }
                        } else {
                            Log.i(TAG, "Metadata for call ${call.id} is already identical in Firestore. Skipping upload.")
                            callDao.updateSyncStatus(call.id, "SYNCED")
                            insertTraceback(call, contactName)
                        }
                    } else {
                        val success = firestoreService.uploadCallMetadata(normalizedNumber, firestoreType, call.id.toString(), buildMetadataMap(call, contactName))
                        if (success) {
                            callDao.updateSyncStatus(call.id, "SYNCED")
                            insertTraceback(call, contactName)
                        } else {
                            callDao.updateSyncStatus(call.id, "FAILED")
                        }
                    }
                } else {
                    Log.i(TAG, "Uploading new metadata for call: ${call.id}")
                    val success = firestoreService.uploadCallMetadata(normalizedNumber, firestoreType, call.id.toString(), buildMetadataMap(call, contactName))
                    if (success) {
                        callDao.updateSyncStatus(call.id, "SYNCED")
                        insertTraceback(call, contactName)
                    } else {
                        callDao.updateSyncStatus(call.id, "FAILED")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in syncPendingCalls execution", e)
        }
    }

    override suspend fun resetAllSyncStatus() {
        callDao.resetAllSyncStatus()
    }

    private fun buildMetadataMap(call: CallEntity, contactName: String): Map<String, Any> {
        val utcFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val nowIso = utcFormat.format(Date())
        val callTimeIso = utcFormat.format(Date(call.timestamp))
        
        val salespersonPhoneRaw = firestoreService.getDevicePhoneNumber()
        val salespersonPhone = normalizePhoneNumber(salespersonPhoneRaw)
        val salespersonName = firestoreService.getDeviceOwnerName()

        val metadata = mutableMapOf<String, Any>(
            Fields.FS_CALL_ID to call.id.toString(),
            Fields.FS_CONTACT_NAME to contactName,
            Fields.FS_PHONE_NUMBER to call.number,
            Fields.FS_CALL_TYPE to call.callType,
            Fields.FS_DURATION to call.duration.toLong(),
            Fields.FS_TIMESTAMP to call.timestamp,
            Fields.FS_DEVICE_MODEL to android.os.Build.MODEL,
            Fields.FS_MANUFACTURER to android.os.Build.MANUFACTURER,
            Fields.FS_HAS_RECORDING to (call.recordingPath != null),
            Fields.FS_RECORDING_URL to (call.recordingUrl ?: ""),
            Fields.FS_SYNC_STATUS to "SYNCED",
            Fields.FS_CREATED_AT to nowIso,
            Fields.FS_UPDATED_AT to nowIso,
            
            // Salesperson & Buyer fields
            Fields.SALESPERSON_NAME to salespersonName,
            Fields.SALESPERSON_PHONE to salespersonPhone,
            Fields.BUYER_NAME to contactName,
            Fields.BUYER_PHONE to call.number
        )
        if (call.callType.equals("OUTGOING", ignoreCase = true)) {
            metadata[Fields.FS_CALL_MADE_AT] = callTimeIso
        } else {
            metadata[Fields.FS_CALL_RECEIVED_AT] = callTimeIso
        }
        return metadata
    }

    private fun matchContact(callNumber: String, contacts: List<ContactDto>): ContactDto? {
        val cleanCallNum = callNumber.replace(Regex("[^0-9]"), "")
        if (cleanCallNum.isEmpty()) return null
        
        return contacts.firstOrNull { contact ->
            contact.phoneNumbers.any { phone ->
                val cleanPhone = phone.replace(Regex("[^0-9]"), "")
                cleanPhone.isNotEmpty() && (
                    cleanPhone == cleanCallNum ||
                    (cleanCallNum.length >= 7 && cleanPhone.endsWith(cleanCallNum.takeLast(7))) ||
                    (cleanPhone.length >= 7 && cleanCallNum.endsWith(cleanPhone.takeLast(7)))
                )
            }
        }
    }

    override suspend fun testFirebaseConnection(): Result<Unit> {
        return firestoreService.testFirebaseConnection()
    }

    override fun getLastUploadError(): StateFlow<String?> {
        return firestoreService.lastUploadError
    }

    override fun getDevicePhoneNumber(): String {
        return firestoreService.getDevicePhoneNumber()
    }

    override fun saveDevicePhoneNumber(number: String) {
        firestoreService.saveDevicePhoneNumber(number)
    }

    override fun getDeviceOwnerName(): String {
        return firestoreService.getDeviceOwnerName()
    }

    override fun saveDeviceOwnerName(name: String) {
        firestoreService.saveDeviceOwnerName(name)
    }

    override fun getCustomRecordingPath(): String {
        return firestoreService.getCustomRecordingPath()
    }

    override fun saveCustomRecordingPath(path: String) {
        firestoreService.saveCustomRecordingPath(path)
    }

    override fun getSalesCallsCutoffMillis(): Long {
        return firestoreService.getSalesCallsCutoffMillis()
    }

    private suspend fun insertTraceback(call: CallEntity, contactName: String) {
        try {
            val ownerPhone = firestoreService.getDevicePhoneNumber()
            val ownerName = firestoreService.getDeviceOwnerName()
            val traceback = TracebackEntity(
                ownerPhone = ownerPhone,
                ownerName = ownerName,
                callerType = call.callType,
                phoneNumber = call.number,
                callerName = contactName,
                hasRecording = (call.recordingPath != null),
                callLogId = call.id,
                recordingUrl = call.recordingUrl ?: ""
            )
            tracebackDao.insertTraceback(traceback)
            Log.d(TAG, "Successfully logged traceback entry for call ${call.id} in SQL database.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to log traceback for call ${call.id}", e)
        }
    }
}
