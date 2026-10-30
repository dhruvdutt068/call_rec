package com.example.callog.data.repository

import android.content.Context
import android.util.Log
import com.example.callog.data.local.dao.CallDao
import com.example.callog.data.local.dao.RecordingLogDao
import com.example.callog.data.local.entity.CallEntity
import com.example.callog.data.local.entity.RecordingLogEntity
import com.example.callog.data.provider.RecordingScanner
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.data.remote.FirestoreService
import com.example.callog.domain.repository.RecordingRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.storage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

import com.example.callog.data.local.entity.RecordingEntity
import com.example.callog.data.local.entity.MatchStatus
import com.example.callog.data.local.entity.UploadStatus
import kotlinx.coroutines.flow.Flow

@Singleton
class RecordingRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val callDao: CallDao,
    private val firestoreService: FirestoreService,
    private val recordingScanner: RecordingScanner,
    private val contactsProvider: com.example.callog.data.provider.ContactsProvider,
    private val recordingLogDao: com.example.callog.data.local.dao.RecordingLogDao,
    private val recordingDao: com.example.callog.data.local.dao.RecordingDao,
    private val uploadService: com.example.callog.domain.service.UploadService
) : RecordingRepository {
    private val TAG = "RecordingRepository"

    private fun getStorage(): FirebaseStorage? {
        return firestoreService.getStorageInstance()
    }

    private fun normalizePhoneNumber(num: String): String {
        val clean = num.replace(Regex("[^0-9]"), "")
        return when {
            clean.length == 10 -> "91$clean"
            clean.length > 10 && clean.startsWith("0") -> "91${clean.substring(1)}"
            else -> clean
        }
    }

    override suspend fun scanRecordings() = withContext(Dispatchers.IO) {
        try {
            val scanId = java.util.UUID.randomUUID().toString()
            val allExistingRecordings = recordingDao.getAllRecordings()
            val existingRecordingsMap = allExistingRecordings.associateBy { it.filePath }
            val knownDurations = allExistingRecordings.associate { it.filePath to it.duration }

            val recordings = recordingScanner.scanRecordings(knownDurations = knownDurations).toMutableList()
            Log.d(TAG, "RecordingRepository: Starting scan session $scanId of ${recordings.size} discovered recording(s)")
            if (recordings.isEmpty()) return@withContext

            val dbCalls = callDao.getAllCalls()
            val contacts = try {
                contactsProvider.fetchContacts()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch contacts in RecordingRepositoryImpl", e)
                emptyList()
            }

            recordings.forEach { rec ->
                val fileName = File(rec.filePath).name
                val existingRecording = existingRecordingsMap[rec.filePath]
                
                // If it is already matched or uploaded, make sure the CallEntity is synced, and don't re-run match
                if (existingRecording != null && (existingRecording.matchStatus == MatchStatus.MATCHED || existingRecording.uploadStatus == UploadStatus.UPLOADED)) {
                    existingRecording.matchedCallId?.let { cid ->
                        val call = callDao.getCallById(cid)
                        if (call != null && (call.recordingLocalPath == null || call.recordingPath == null || call.recordingLocalPath?.contains("Callog_") == true)) {
                            callDao.updateCall(
                                call.copy(
                                    recordingPath = rec.filePath,
                                    recordingLocalPath = rec.filePath,
                                    recordingUploadStatus = if (existingRecording.uploadStatus == UploadStatus.UPLOADED) "SUCCESS" else "PENDING"
                                )
                            )
                        }
                    }
                    return@forEach
                }

                val durationSec = rec.durationMs / 1000L

                // 1. Calculate time candidates for this recording

                // 2. Find call logs within window (start time or end time with tolerance)
                var candidates = dbCalls.filter { call ->
                    val callStart = call.timestamp
                    val callEnd = call.timestamp + (call.duration * 1000L)
                    val toleranceMs = 120_000L
                    (rec.timestamp >= (callStart - toleranceMs) && rec.timestamp <= (callEnd + toleranceMs)) ||
                    (rec.lastModified >= (callStart - toleranceMs) && rec.lastModified <= (callEnd + toleranceMs))
                }

                var matchedViaFallback = false
                // Fallback: If no candidate within ±120s, search by extracted phone number or contact name
                if (candidates.isEmpty() && (rec.phoneNumber != null || rec.contactName != null)) {
                    val phoneCalls = if (rec.phoneNumber != null) {
                        val normRecNum = normalizePhoneNumber(rec.phoneNumber)
                        dbCalls.filter { call ->
                            val normCallNum = normalizePhoneNumber(call.number)
                            normCallNum.isNotEmpty() && normRecNum.isNotEmpty() && (
                                normCallNum == normRecNum ||
                                (normCallNum.length >= 7 && normRecNum.endsWith(normCallNum.takeLast(7))) ||
                                (normRecNum.length >= 7 && normCallNum.endsWith(normRecNum.takeLast(7)))
                            )
                        }
                    } else emptyList()

                    val targetCalls = if (phoneCalls.isNotEmpty()) phoneCalls else {
                        val recNameClean = rec.contactName?.trim()?.lowercase() ?: ""
                        if (recNameClean.isNotEmpty()) {
                            dbCalls.filter { call ->
                                val callName = call.name?.trim()?.lowercase() ?: ""
                                callName.isNotEmpty() && (
                                    callName == recNameClean ||
                                    callName.contains(recNameClean) ||
                                    recNameClean.contains(callName)
                                )
                            }
                        } else emptyList()
                    }

                    if (targetCalls.isNotEmpty()) {
                        val nearbyCalls = targetCalls.filter { call ->
                            Math.abs(call.timestamp - rec.timestamp) <= 14_400_000L ||
                            Math.abs(call.timestamp - rec.lastModified) <= 14_400_000L
                        }
                        if (nearbyCalls.isNotEmpty()) {
                            candidates = nearbyCalls
                            matchedViaFallback = true
                        } else {
                            val sameDayCalls = targetCalls.filter { call ->
                                Math.abs(call.timestamp - rec.timestamp) <= 86_400_000L ||
                                Math.abs(call.timestamp - rec.lastModified) <= 86_400_000L
                            }
                            if (sameDayCalls.isNotEmpty()) {
                                candidates = sameDayCalls
                                matchedViaFallback = true
                            }
                        }
                    }
                }

                if (candidates.isEmpty()) {
                    if (existingRecording != null && existingRecording.matchStatus == MatchStatus.UNMATCHED) {
                        return@forEach
                    }
                    val recordingEntity = RecordingEntity(
                        id = existingRecording?.id ?: 0,
                        filePath = rec.filePath,
                        fileName = fileName,
                        fileSize = rec.fileSize,
                        duration = durationSec,
                        lastModified = rec.lastModified,
                        phoneExtracted = rec.phoneNumber,
                        contactExtracted = rec.contactName,
                        timestampExtracted = rec.timestamp,
                        matchedCallId = null,
                        matchStatus = MatchStatus.UNMATCHED,
                        uploadStatus = UploadStatus.PENDING,
                        parser = rec.parserName,
                        reason = "No call log found for extracted info (${rec.phoneNumber ?: rec.contactName ?: "none"})"
                    )
                    recordingDao.insertRecording(recordingEntity)
                    recordingLogDao.insertLog(
                        RecordingLogEntity(
                            scanId = scanId,
                            fileName = fileName,
                            path = rec.filePath,
                            parser = rec.parserName,
                            phoneExtracted = rec.phoneNumber ?: rec.contactName,
                            timestampExtracted = rec.timestamp,
                            candidateCount = 0,
                            matchedCallId = null,
                            status = "UNMATCHED",
                            reason = "No call log found for extracted info (${rec.phoneNumber ?: rec.contactName ?: "none"})"
                        )
                    )
                    return@forEach
                }

                // 3. If only one candidate -> Match
                if (candidates.size == 1) {
                    val bestCall = candidates[0]
                    val recordingEntity = RecordingEntity(
                        id = existingRecording?.id ?: 0,
                        filePath = rec.filePath,
                        fileName = fileName,
                        fileSize = rec.fileSize,
                        duration = durationSec,
                        lastModified = rec.lastModified,
                        phoneExtracted = rec.phoneNumber,
                        contactExtracted = rec.contactName,
                        timestampExtracted = rec.timestamp,
                        matchedCallId = bestCall.id,
                        matchStatus = MatchStatus.MATCHED,
                        uploadStatus = UploadStatus.PENDING,
                        parser = rec.parserName,
                        reason = if (matchedViaFallback) "Matched via phone/contact fallback (${rec.phoneNumber ?: rec.contactName})" else "Matched to unique call within ±120 seconds"
                    )
                    recordingDao.insertRecording(recordingEntity)
                    callDao.updateCall(
                        bestCall.copy(
                            recordingPath = rec.filePath,
                            recordingLocalPath = rec.filePath,
                            recordingUploadStatus = "PENDING"
                        )
                    )
                    Log.i(TAG, "Matched candidate: ${rec.filePath} -> Call ID ${bestCall.id}")
                    enqueueUploadWork(bestCall.id)

                    recordingLogDao.insertLog(
                        RecordingLogEntity(
                            scanId = scanId,
                            fileName = fileName,
                            path = rec.filePath,
                            parser = rec.parserName,
                            phoneExtracted = rec.phoneNumber ?: rec.contactName,
                            timestampExtracted = rec.timestamp,
                            candidateCount = 1,
                            matchedCallId = bestCall.id,
                            status = "MATCHED",
                            reason = null
                        )
                    )
                    return@forEach
                }

                // 4. If multiple candidates -> Use phone number (if available)
                var matchedByPhone: List<CallEntity> = emptyList()
                if (rec.phoneNumber != null) {
                    val normRecNum = normalizePhoneNumber(rec.phoneNumber)
                    matchedByPhone = candidates.filter { call ->
                        val normCallNum = normalizePhoneNumber(call.number)
                        normCallNum.isNotEmpty() && normRecNum.isNotEmpty() && (
                            normCallNum == normRecNum ||
                            (normCallNum.length >= 7 && normRecNum.endsWith(normCallNum.takeLast(7))) ||
                            (normRecNum.length >= 7 && normCallNum.endsWith(normRecNum.takeLast(7)))
                        )
                    }
                } else if (rec.contactName != null) {
                    val recNameClean = rec.contactName.trim().lowercase()
                    matchedByPhone = candidates.filter { call ->
                        val callNameClean = call.name?.trim()?.lowercase() ?: ""
                        if (callNameClean.isNotEmpty() && (
                            callNameClean == recNameClean ||
                            callNameClean.contains(recNameClean) ||
                            recNameClean.contains(callNameClean)
                        )) {
                            true
                        } else {
                            val matchedContacts = contacts.filter { contact ->
                                val cName = contact.name.trim().lowercase()
                                cName == recNameClean || cName.contains(recNameClean) || recNameClean.contains(cName)
                            }
                            val contactPhones = matchedContacts.flatMap { it.phoneNumbers }.map { normalizePhoneNumber(it) }
                            val normCallNum = normalizePhoneNumber(call.number)
                            
                            contactPhones.any { cPhone ->
                                cPhone.isNotEmpty() && normCallNum.isNotEmpty() && (
                                    cPhone == normCallNum ||
                                    (cPhone.length >= 7 && normCallNum.endsWith(cPhone.takeLast(7))) ||
                                    (normCallNum.length >= 7 && cPhone.endsWith(normCallNum.takeLast(7)))
                                )
                            }
                        }
                    }
                }

                if (matchedByPhone.size == 1) {
                    val bestCall = matchedByPhone[0]
                    val recordingEntity = RecordingEntity(
                        id = existingRecording?.id ?: 0,
                        filePath = rec.filePath,
                        fileName = fileName,
                        fileSize = rec.fileSize,
                        duration = durationSec,
                        lastModified = rec.lastModified,
                        phoneExtracted = rec.phoneNumber,
                        contactExtracted = rec.contactName,
                        timestampExtracted = rec.timestamp,
                        matchedCallId = bestCall.id,
                        matchStatus = MatchStatus.MATCHED,
                        uploadStatus = UploadStatus.PENDING,
                        parser = rec.parserName,
                        reason = "Matched by phone number from multiple candidates"
                    )
                    recordingDao.insertRecording(recordingEntity)
                    callDao.updateCall(
                        bestCall.copy(
                            recordingPath = rec.filePath,
                            recordingLocalPath = rec.filePath,
                            recordingUploadStatus = "PENDING"
                        )
                    )
                    Log.i(TAG, "Matched by phone: ${rec.filePath} -> Call ID ${bestCall.id}")
                    enqueueUploadWork(bestCall.id)

                    recordingLogDao.insertLog(
                        RecordingLogEntity(
                            scanId = scanId,
                            fileName = fileName,
                            path = rec.filePath,
                            parser = rec.parserName,
                            phoneExtracted = rec.phoneNumber ?: rec.contactName,
                            timestampExtracted = rec.timestamp,
                            candidateCount = candidates.size,
                            matchedCallId = bestCall.id,
                            status = "MATCHED",
                            reason = null
                        )
                    )
                    return@forEach
                }

                // 5. If still tied -> Use call duration
                val baseCandidatesForDuration = if (matchedByPhone.isNotEmpty()) matchedByPhone else candidates
                val durationTolerance = 5
                val durationMatched = baseCandidatesForDuration.filter { call ->
                    Math.abs(call.duration - durationSec) <= durationTolerance
                }

                if (durationMatched.size == 1) {
                    val bestCall = durationMatched[0]
                    val recordingEntity = RecordingEntity(
                        id = existingRecording?.id ?: 0,
                        filePath = rec.filePath,
                        fileName = fileName,
                        fileSize = rec.fileSize,
                        duration = durationSec,
                        lastModified = rec.lastModified,
                        phoneExtracted = rec.phoneNumber,
                        contactExtracted = rec.contactName,
                        timestampExtracted = rec.timestamp,
                        matchedCallId = bestCall.id,
                        matchStatus = MatchStatus.MATCHED,
                        uploadStatus = UploadStatus.PENDING,
                        parser = rec.parserName,
                        reason = "Matched by duration difference within 5s"
                    )
                    recordingDao.insertRecording(recordingEntity)
                    callDao.updateCall(
                        bestCall.copy(
                            recordingPath = rec.filePath,
                            recordingLocalPath = rec.filePath,
                            recordingUploadStatus = "PENDING"
                        )
                    )
                    Log.i(TAG, "Matched by duration: ${rec.filePath} -> Call ID ${bestCall.id}")
                    enqueueUploadWork(bestCall.id)

                    recordingLogDao.insertLog(
                        RecordingLogEntity(
                            scanId = scanId,
                            fileName = fileName,
                            path = rec.filePath,
                            parser = rec.parserName,
                            phoneExtracted = rec.phoneNumber ?: rec.contactName,
                            timestampExtracted = rec.timestamp,
                            candidateCount = candidates.size,
                            matchedCallId = bestCall.id,
                            status = "MATCHED",
                            reason = null
                        )
                    )
                    return@forEach
                }

                // 6. If still tied -> Manual review
                val reason = "Tied between ${baseCandidatesForDuration.size} candidates after timestamp, phone and duration checks"
                val recordingEntity = RecordingEntity(
                    id = existingRecording?.id ?: 0,
                    filePath = rec.filePath,
                    fileName = fileName,
                    fileSize = rec.fileSize,
                    duration = durationSec,
                    lastModified = rec.lastModified,
                    phoneExtracted = rec.phoneNumber,
                    contactExtracted = rec.contactName,
                    timestampExtracted = rec.timestamp,
                    matchedCallId = null,
                    matchStatus = MatchStatus.UNMATCHED,
                    uploadStatus = UploadStatus.PENDING,
                    parser = rec.parserName,
                    reason = reason
                )
                recordingDao.insertRecording(recordingEntity)

                recordingLogDao.insertLog(
                    RecordingLogEntity(
                        scanId = scanId,
                        fileName = fileName,
                        path = rec.filePath,
                        parser = rec.parserName,
                        phoneExtracted = rec.phoneNumber ?: rec.contactName,
                        timestampExtracted = rec.timestamp,
                        candidateCount = candidates.size,
                        matchedCallId = null,
                        status = "UNMATCHED",
                        reason = reason
                    )
                )
            }

            try {
                recordingLogDao.trimLogs(200)
            } catch (e: Exception) {
                Log.w(TAG, "Failed trimming recording logs: ${e.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in scanRecordings", e)
        }
    }

    override suspend fun uploadRecording(callId: Long): Result<String> = withContext(Dispatchers.IO) {
        val call = callDao.getCallById(callId)
            ?: return@withContext Result.failure(Exception("Call record not found in database: $callId"))

        if (call.recordingUploadStatus == "SUCCESS" && !call.recordingCloudPath.isNullOrEmpty()) {
            return@withContext Result.success(call.recordingCloudPath)
        }

        // Check if recording already exists in Firestore metadata to avoid duplicate upload
        try {
            val cleanNumber = FirestoreRepositoryImpl.normalizePhoneNumber(call.number)
            val firestoreType = FirestoreRepositoryImpl.getFirestoreCallType(call.callType)
            val remoteMetadata = firestoreService.getCallMetadata(cleanNumber, firestoreType, callId.toString())
            if (remoteMetadata != null) {
                val hasRec = remoteMetadata[Fields.FS_HAS_RECORDING] as? Boolean ?: false
                val remoteRecUrl = remoteMetadata[Fields.FS_RECORDING_URL] as? String ?: ""
                val remoteRecPath = remoteMetadata[Fields.FS_RECORDING_PATH] as? String ?: ""
                
                if (hasRec && remoteRecUrl.isNotEmpty() && remoteRecPath.isNotEmpty()) {
                    Log.i(TAG, "Recording already exists in Firestore for call $callId. Skipping upload and reusing: $remoteRecPath")
                    callDao.updateCall(
                        call.copy(
                            recordingCloudPath = remoteRecPath,
                            recordingUrl = remoteRecUrl,
                            recordingUploadStatus = "SUCCESS",
                            recordingUploadedAt = System.currentTimeMillis()
                        )
                    )
                    return@withContext Result.success(remoteRecPath)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking remote metadata in uploadRecording", e)
        }

        val localPath = call.recordingLocalPath ?: call.recordingPath
        if (localPath.isNullOrEmpty()) {
            return@withContext Result.failure(Exception("No local recording path found for call: $callId"))
        }

        val file = File(localPath)
        if (!file.exists()) {
            callDao.updateCall(call.copy(recordingUploadStatus = "FAILED"))
            updateRecordingUploadStatus(callId, UploadStatus.FAILED, reason = "Local recording file does not exist")
            return@withContext Result.failure(Exception("Local recording file does not exist: $localPath"))
        }

        callDao.updateCall(call.copy(recordingUploadStatus = "UPLOADING"))
        updateRecordingUploadStatus(callId, UploadStatus.UPLOADING)

        var finalResult: Result<String>? = null
        try {
            uploadService.uploadRecording(call).collect { state ->
                when (state) {
                    is com.example.callog.domain.service.UploadProgressState.Success -> {
                        val cloudPath = state.cloudPath
                        val downloadUrl = state.downloadUrl
                        val firestoreSuccess = updateFirestore(callId, cloudPath, downloadUrl)
                        if (firestoreSuccess) {
                            callDao.updateCall(
                                call.copy(
                                    recordingCloudPath = cloudPath,
                                    recordingUrl = downloadUrl,
                                    recordingUploadStatus = "SUCCESS",
                                    recordingUploadedAt = System.currentTimeMillis()
                                )
                            )
                            updateRecordingUploadStatus(callId, UploadStatus.UPLOADED, downloadUrl)
                            finalResult = Result.success(cloudPath)
                        } else {
                            callDao.updateCall(call.copy(recordingUploadStatus = "FAILED"))
                            updateRecordingUploadStatus(callId, UploadStatus.FAILED, reason = "Failed to update Firestore metadata")
                            finalResult = Result.failure(Exception("Failed to update Firestore metadata after upload"))
                        }
                    }
                    is com.example.callog.domain.service.UploadProgressState.Error -> {
                        Log.e(TAG, "Error uploading call recording $callId to GCS", state.exception)
                        callDao.updateCall(call.copy(recordingUploadStatus = "FAILED"))
                        updateRecordingUploadStatus(callId, UploadStatus.FAILED, reason = state.exception.message)
                        finalResult = Result.failure(state.exception)
                    }
                    is com.example.callog.domain.service.UploadProgressState.Progress -> {
                        // In-progress update
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error in uploadRecording stream for call $callId", e)
            callDao.updateCall(call.copy(recordingUploadStatus = "FAILED"))
            updateRecordingUploadStatus(callId, UploadStatus.FAILED, reason = e.message)
            finalResult = Result.failure(e)
        }

        return@withContext finalResult ?: Result.failure(Exception("Upload completed without terminal state"))
    }

    override suspend fun updateRecordingUploadStatus(callId: Long, status: UploadStatus, cloudUrl: String?, reason: String?) {
        try {
            val list = recordingDao.getAllRecordings().filter { it.matchedCallId == callId }
            for (rec in list) {
                recordingDao.updateRecording(
                    rec.copy(
                        uploadStatus = status,
                        cloudUrl = cloudUrl ?: rec.cloudUrl,
                        reason = reason ?: rec.reason
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to sync recording upload status", e)
        }
    }

    override suspend fun updateFirestore(callId: Long, cloudPath: String, downloadUrl: String): Boolean {
        val call = callDao.getCallById(callId) ?: return false
        val cleanNumber = FirestoreRepositoryImpl.normalizePhoneNumber(call.number)
        val firestoreType = FirestoreRepositoryImpl.getFirestoreCallType(call.callType)
        
        val updates = mapOf(
            Fields.FS_HAS_RECORDING to true,
            Fields.FS_RECORDING_PATH to cloudPath,
            Fields.FS_RECORDING_URL to downloadUrl,
            Fields.FS_UPLOADED_AT to SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date())
        )
        return firestoreService.updateCallMetadata(cleanNumber, firestoreType, callId.toString(), updates)
    }

    override suspend fun retryFailedUploads() {
        withContext(Dispatchers.IO) {
            try {
                val calls = callDao.getAllCalls()
                val pendingUploads = calls.filter { 
                    (it.recordingLocalPath != null || it.recordingPath != null) && 
                    (it.recordingUploadStatus == "FAILED" || it.recordingUploadStatus == "PENDING") 
                }
                
                Log.i(TAG, "Found ${pendingUploads.size} failed or pending GCS uploads to retry.")
                for (call in pendingUploads) {
                    enqueueUploadWork(call.id)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error retrying failed GCS uploads", e)
            }
        }
    }

    override suspend fun deleteRecording(callId: Long): Boolean = withContext(Dispatchers.IO) {
        val call = callDao.getCallById(callId) ?: return@withContext false
        val cloudPath = call.recordingCloudPath ?: return@withContext false
        
        val storageInstance = getStorage() ?: return@withContext false
        try {
            val ref = storageInstance.reference.child(cloudPath)
            ref.delete().await()
            Log.i(TAG, "Successfully deleted GCS recording object: $cloudPath")
            
            val cleanNumber = FirestoreRepositoryImpl.normalizePhoneNumber(call.number)
            val firestoreType = FirestoreRepositoryImpl.getFirestoreCallType(call.callType)
            val updates = mapOf(
                Fields.FS_HAS_RECORDING to false,
                Fields.FS_RECORDING_PATH to "",
                Fields.FS_RECORDING_URL to "",
                Fields.FS_UPDATED_AT to SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date())
            )
            firestoreService.updateCallMetadata(cleanNumber, firestoreType, callId.toString(), updates)

            callDao.updateCall(
                call.copy(
                    recordingCloudPath = null,
                    recordingUrl = null,
                    recordingUploadStatus = "PENDING",
                    recordingUploadedAt = null
                )
            )
            
            // Sync recordings table
            val recList = recordingDao.getAllRecordings().filter { it.matchedCallId == callId }
            for (rec in recList) {
                recordingDao.updateRecording(
                    rec.copy(
                        uploadStatus = UploadStatus.PENDING,
                        cloudUrl = null
                    )
                )
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error deleting call recording $callId from GCS", e)
            false
        }
    }

    override suspend fun associateRecording(callId: Long, localPath: String) {
        withContext(Dispatchers.IO) {
            val call = callDao.getCallById(callId)
            if (call != null) {
                callDao.updateCall(
                    call.copy(
                        recordingPath = localPath,
                        recordingLocalPath = localPath,
                        recordingUploadStatus = "PENDING"
                    )
                )
                Log.i(TAG, "Manually associated recording file $localPath with call $callId")
            }
        }
    }

    override fun getAllRecordingsFlow(): Flow<List<RecordingEntity>> {
        return recordingDao.getAllRecordingsFlow()
    }

    override suspend fun getAllRecordings(): List<RecordingEntity> {
        return recordingDao.getAllRecordings()
    }

    override suspend fun getRecordingById(id: Long): RecordingEntity? {
        return recordingDao.getRecordingById(id)
    }

    override suspend fun clearAllRecordings() {
        recordingDao.clearAllRecordings()
    }

    override suspend fun manualMatchRecording(recordingId: Long, callId: Long) {
        withContext(Dispatchers.IO) {
            val recording = recordingDao.getRecordingById(recordingId)
            val call = callDao.getCallById(callId)
            if (recording != null && call != null) {
                recordingDao.updateRecording(
                    recording.copy(
                        matchedCallId = callId,
                        matchStatus = MatchStatus.MATCHED,
                        reason = "Manually matched to call"
                    )
                )
                callDao.updateCall(
                    call.copy(
                        recordingPath = recording.filePath,
                        recordingLocalPath = recording.filePath,
                        recordingUploadStatus = "PENDING"
                    )
                )
                Log.i(TAG, "Manually matched recording ${recording.filePath} to call ${call.number} ($callId)")
                enqueueUploadWork(callId)
            }
        }
    }

    override suspend fun uploadRecordingDirect(recordingId: Long): Result<String> = withContext(Dispatchers.IO) {
        val recording = recordingDao.getRecordingById(recordingId)
            ?: return@withContext Result.failure(Exception("Recording not found in database: $recordingId"))
        
        val callId = recording.matchedCallId
            ?: return@withContext Result.failure(Exception("Recording is not matched to any call: $recordingId"))
        
        recordingDao.updateRecording(recording.copy(uploadStatus = UploadStatus.PENDING))
        
        val result = uploadRecording(callId)
        if (result.isSuccess) {
            val updatedCall = callDao.getCallById(callId)
            recordingDao.updateRecording(
                recording.copy(
                    uploadStatus = UploadStatus.UPLOADED,
                    cloudUrl = updatedCall?.recordingUrl ?: result.getOrNull()
                )
            )
        } else {
            recordingDao.updateRecording(
                recording.copy(
                    uploadStatus = UploadStatus.FAILED,
                    reason = "Upload failed: ${result.exceptionOrNull()?.message}"
                )
            )
        }
        result
    }

    override suspend fun registerCompletedRecording(
        session: com.example.callog.domain.call.RecordingSession
    ): Result<RecordingEntity> = withContext(Dispatchers.IO) {
        try {
            val file = File(session.filePath)
            if (!file.exists() || file.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("Recording file missing or empty: ${session.filePath}"))
            }

            val durationSec = (session.durationMillis / 1000L).coerceAtLeast(1L)
            val fileName = file.name
            val now = System.currentTimeMillis()

            val existing = recordingDao.getRecordingByPath(session.filePath)
            val callIdLong = session.callId.toLongOrNull()
            var matchedCall = if (callIdLong != null) callDao.getCallById(callIdLong) else null

            if (matchedCall == null && !session.phoneNumber.isNullOrBlank()) {
                val normNum = normalizePhoneNumber(session.phoneNumber)
                val recentCalls = callDao.getAllCalls().filter { call ->
                    val callNorm = normalizePhoneNumber(call.number)
                    callNorm.isNotEmpty() && normNum.isNotEmpty() && (
                        callNorm == normNum ||
                        (callNorm.length >= 7 && normNum.endsWith(callNorm.takeLast(7))) ||
                        (normNum.length >= 7 && callNorm.endsWith(normNum.takeLast(7)))
                    ) && Math.abs(call.timestamp - session.startedAt) <= 1_800_000L
                }
                matchedCall = recentCalls.minByOrNull { Math.abs(it.timestamp - session.startedAt) }
            }

            if (matchedCall == null && !session.contactName.isNullOrBlank()) {
                val contactClean = session.contactName.trim().lowercase()
                val recentCalls = callDao.getAllCalls().filter { call ->
                    val callName = call.name?.trim()?.lowercase() ?: ""
                    (callName == contactClean || (callName.isNotEmpty() && (callName.contains(contactClean) || contactClean.contains(callName)))) &&
                    Math.abs(call.timestamp - session.startedAt) <= 1_800_000L
                }
                matchedCall = recentCalls.minByOrNull { Math.abs(it.timestamp - session.startedAt) }
            }

            val checksum = com.example.callog.data.security.FileCryptoUtils.calculateSha256(file)
            val entity = RecordingEntity(
                id = existing?.id ?: 0L,
                filePath = session.filePath,
                fileName = fileName,
                fileSize = file.length(),
                duration = durationSec,
                lastModified = file.lastModified().takeIf { it > 0 } ?: now,
                phoneExtracted = session.phoneNumber,
                contactExtracted = session.contactName,
                timestampExtracted = session.startedAt,
                matchedCallId = matchedCall?.id ?: callIdLong,
                matchStatus = if (matchedCall != null || callIdLong != null) MatchStatus.MATCHED else MatchStatus.UNMATCHED,
                uploadStatus = UploadStatus.PENDING,
                parser = "InCallRecorder",
                reason = if (matchedCall != null) "Matched during active call (${session.callId})" else "Recorded during call (${session.callId})",
                checksum = checksum,
                mimeType = "audio/mp4"
            )

            val insertedId = recordingDao.insertRecording(entity)
            val finalEntity = entity.copy(id = if (entity.id == 0L) insertedId else entity.id)

            if (matchedCall != null) {
                val existingLocal = matchedCall.recordingLocalPath ?: matchedCall.recordingPath
                if (existingLocal != null && !existingLocal.contains("Callog_") && File(existingLocal).exists() && File(existingLocal).length() > 0) {
                    Log.i(TAG, "Call ${matchedCall.id} already has OEM recording $existingLocal. Skipping in-app recording override.")
                    return@withContext Result.success(finalEntity.copy(matchStatus = MatchStatus.UNMATCHED, reason = "Superseded by OEM recording"))
                }
                callDao.updateCall(
                    matchedCall.copy(
                        recordingPath = session.filePath,
                        recordingLocalPath = session.filePath,
                        recordingUploadStatus = "PENDING"
                    )
                )
                enqueueUploadWork(matchedCall.id)
                Log.i(TAG, "Linked live recording ${session.filePath} to call ID ${matchedCall.id} and enqueued upload.")
            } else {
                Log.i(TAG, "Registered live recording ${session.filePath} (callId=${session.callId}). Pending CallEntity association.")
            }

            Result.success(finalEntity)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register live recording", e)
            Result.failure(e)
        }
    }

    private fun enqueueUploadWork(callId: Long) {
        val data = androidx.work.Data.Builder()
            .putLong("call_id", callId)
            .build()
            
        val uploadWorkRequest = androidx.work.OneTimeWorkRequestBuilder<com.example.callog.data.worker.UploadRecordingWorker>()
            .setInputData(data)
            .setConstraints(
                androidx.work.Constraints.Builder()
                    .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                    .build()
            )
            .build()
            
        androidx.work.WorkManager.getInstance(context)
            .enqueueUniqueWork(
                "upload_recording_$callId",
                androidx.work.ExistingWorkPolicy.REPLACE,
                uploadWorkRequest
            )
    }
}
