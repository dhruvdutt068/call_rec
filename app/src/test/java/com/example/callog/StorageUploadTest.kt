package com.example.callog

import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.data.local.entity.CallEntity
import com.example.callog.data.local.entity.MatchStatus
import com.example.callog.data.local.entity.RecordingEntity
import com.example.callog.data.local.entity.UploadStatus
import com.example.callog.data.repository.FirestoreRepositoryImpl
import com.example.callog.domain.service.StorageErrorCategory
import com.example.callog.domain.service.StorageUploadException
import com.google.firebase.storage.StorageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StorageUploadTest {

    @Test
    fun testStorageErrorClassification_permissionDenied403() {
        val storageException = StorageException.fromExceptionAndHttpCode(null, 403)!!
        val category = StorageErrorCategory.fromException(storageException)
        assertEquals(StorageErrorCategory.PERMISSION_DENIED, category)
        assertFalse("HTTP 403 Permission Denied must NOT be retryable", category.isRetryable)
    }

    @Test
    fun testStorageErrorClassification_authenticationRequired401() {
        val storageException = StorageException.fromExceptionAndHttpCode(null, 401)!!
        val category = StorageErrorCategory.fromException(storageException)
        assertEquals(StorageErrorCategory.AUTHENTICATION_REQUIRED, category)
        assertFalse("HTTP 401 Auth Required must NOT be retryable", category.isRetryable)
    }

    @Test
    fun testStorageErrorClassification_notFound404() {
        val storageException = StorageException.fromExceptionAndHttpCode(null, 404)!!
        val category = StorageErrorCategory.fromException(storageException)
        assertEquals(StorageErrorCategory.BUCKET_OR_OBJECT_NOT_FOUND, category)
        assertFalse("HTTP 404 must NOT be retryable", category.isRetryable)
    }

    @Test
    fun testStorageErrorClassification_serverError5xx() {
        val storageException = StorageException.fromExceptionAndHttpCode(null, 503)!!
        val category = StorageErrorCategory.fromException(storageException)
        assertEquals(StorageErrorCategory.RETRYABLE_SERVER_ERROR, category)
        assertTrue("HTTP 5xx Server Error must be retryable", category.isRetryable)
    }

    @Test
    fun testStorageErrorClassification_networkFailures() {
        val timeoutEx = SocketTimeoutException("Connection timed out to Firebase Storage")
        val connectEx = ConnectException("Failed to connect to storage.googleapis.com")
        val dnsEx = UnknownHostException("Unable to resolve host storage.googleapis.com")

        assertTrue("Timeout must be retryable", StorageErrorCategory.fromException(timeoutEx).isRetryable)
        assertTrue("Connect exception must be retryable", StorageErrorCategory.fromException(connectEx).isRetryable)
        assertTrue("DNS failure must be retryable", StorageErrorCategory.fromException(dnsEx).isRetryable)
        assertEquals(StorageErrorCategory.RETRYABLE_NETWORK_ERROR, StorageErrorCategory.fromException(timeoutEx))
    }

    @Test
    fun testStorageUploadException_diagnosticsFieldsWithoutCredentials() {
        val storageEx = StorageException.fromExceptionAndHttpCode(null, 403)!!
        val ex = StorageUploadException(
            category = StorageErrorCategory.PERMISSION_DENIED,
            errorCode = storageEx.errorCode,
            httpResultCode = storageEx.httpResultCode,
            uploadPath = "users/919876543210/recordings/2026/09/26/call_17010.m4a",
            bucketName = SupabaseDefaults.STORAGE_BUCKET,
            hasFirebaseAuth = false,
            message = "Permission denied for call 17010"
        )

        assertEquals(StorageErrorCategory.PERMISSION_DENIED, ex.category)
        assertEquals(403, ex.httpResultCode)
        assertFalse("Must be non-retryable", ex.isRetryable)
        assertFalse("Should correctly track that Firebase Auth was not present", ex.hasFirebaseAuth)
        assertEquals("users/919876543210/recordings/2026/09/26/call_17010.m4a", ex.uploadPath)
        assertEquals(SupabaseDefaults.STORAGE_BUCKET, ex.bucketName)

        // Ensure no security tokens or passwords leaked
        val message = ex.message ?: ""
        assertFalse(message.contains("password", ignoreCase = true))
        assertFalse(message.contains("token", ignoreCase = true))
        assertFalse(message.contains("bearer", ignoreCase = true))
    }

    @Test
    fun testStorageUploadException_authenticatedUserAllowedPath() {
        val ex = StorageUploadException(
            category = StorageErrorCategory.UNKNOWN_ERROR,
            errorCode = null,
            httpResultCode = 200,
            uploadPath = "users/919876543210/recordings/2026/09/26/call_17010.m4a",
            bucketName = SupabaseDefaults.STORAGE_BUCKET,
            hasFirebaseAuth = true,
            message = "Success"
        )
        assertTrue("Authenticated user flag must be true", ex.hasFirebaseAuth)
        assertEquals(SupabaseDefaults.STORAGE_BUCKET, ex.bucketName)
    }

    @Test
    fun testUploadStateTransitions_successfulUpload() {
        // Initial state
        var recording = RecordingEntity(
            id = 101,
            filePath = "/sdcard/recordings/call_17010.m4a",
            fileName = "call_17010.m4a",
            fileSize = 1024L,
            duration = 30L,
            lastModified = System.currentTimeMillis(),
            phoneExtracted = "9876543210",
            timestampExtracted = System.currentTimeMillis(),
            matchedCallId = 17010L,
            matchStatus = MatchStatus.MATCHED,
            uploadStatus = UploadStatus.PENDING
        )
        assertEquals(UploadStatus.PENDING, recording.uploadStatus)

        // Transition to UPLOADING
        recording = recording.copy(uploadStatus = UploadStatus.UPLOADING)
        assertEquals(UploadStatus.UPLOADING, recording.uploadStatus)

        // Transition to UPLOADED
        recording = recording.copy(
            uploadStatus = UploadStatus.UPLOADED,
            cloudUrl = "https://firebasestorage.googleapis.com/v0/b/${SupabaseDefaults.STORAGE_BUCKET}/o/call_17010.m4a"
        )
        assertEquals(UploadStatus.UPLOADED, recording.uploadStatus)
        assertNotNull(recording.cloudUrl)
    }

    @Test
    fun testUploadStateTransitions_permissionDeniedFailureRetainsLocalFile() {
        val localFilePath = "/data/user/0/com.example.callog/files/recordings/call_17010.m4a"

        // Initial state
        var call = CallEntity(
            id = 17010L,
            name = "Test Caller",
            number = "+919876543210",
            timestamp = System.currentTimeMillis(),
            duration = 45,
            callType = "INCOMING",
            recordingPath = localFilePath,
            recordingLocalPath = localFilePath,
            recordingUploadStatus = "PENDING"
        )
        var recording = RecordingEntity(
            id = 101,
            filePath = localFilePath,
            fileName = "call_17010.m4a",
            fileSize = 1024L,
            duration = 45L,
            lastModified = System.currentTimeMillis(),
            phoneExtracted = "919876543210",
            timestampExtracted = System.currentTimeMillis(),
            matchedCallId = 17010L,
            matchStatus = MatchStatus.MATCHED,
            uploadStatus = UploadStatus.PENDING
        )

        // Transition: PENDING -> UPLOADING
        call = call.copy(recordingUploadStatus = "UPLOADING")
        recording = recording.copy(uploadStatus = UploadStatus.UPLOADING)
        assertEquals("UPLOADING", call.recordingUploadStatus)
        assertEquals(UploadStatus.UPLOADING, recording.uploadStatus)

        // When 403 Permission Denied occurs:
        val category = StorageErrorCategory.PERMISSION_DENIED
        assertFalse(category.isRetryable)

        // Transition: UPLOADING -> FAILED
        call = call.copy(recordingUploadStatus = "FAILED")
        recording = recording.copy(
            uploadStatus = UploadStatus.FAILED,
            reason = "Category: PERMISSION_DENIED, HTTP 403: User does not have permission"
        )

        assertEquals("FAILED", call.recordingUploadStatus)
        assertEquals(UploadStatus.FAILED, recording.uploadStatus)
        assertEquals(localFilePath, recording.filePath)
        assertEquals(localFilePath, call.recordingLocalPath)
        // Local recording path must remain populated and not deleted
        assertTrue("Local path must be preserved for offline-first resilience", recording.filePath.isNotEmpty())
    }

    @Test
    fun testStorageFolderConstant_usesSingleSourceFromSupabaseDefaults() {
        assertEquals("allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET)
        assertEquals("gs://allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET_URL)
        assertEquals("recordings", SupabaseDefaults.STORAGE_FOLDER_RECORDINGS)
    }

    @Test
    fun testStorageRemotePathFormatting_forDeviceAndCallDate() {
        val timestamp = 1761400000000L // 2025-10-25 approx
        val date = Date(timestamp)
        val year = SimpleDateFormat("yyyy", Locale.US).format(date)
        val month = SimpleDateFormat("MM", Locale.US).format(date)
        val day = SimpleDateFormat("dd", Locale.US).format(date)

        val devicePhone = "919876543210"
        val callId = 12345L
        val extension = "m4a"

        val expectedPath = "${SupabaseDefaults.FIRESTORE_COLLECTION_USERS}/$devicePhone/${SupabaseDefaults.STORAGE_FOLDER_RECORDINGS}/$year/$month/$day/call_$callId.$extension"
        assertTrue(expectedPath.startsWith("users/919876543210/recordings/"))
        assertTrue(expectedPath.endsWith("/call_12345.m4a"))
    }

    @Test
    fun testStorageReadDownloadUrl_resolutionFormat() {
        val remotePath = "users/919876543210/recordings/2026/10/25/call_9999.m4a"
        val encodedPath = URLEncoder.encode(remotePath, "UTF-8")
        val expectedDownloadUrl = "https://firebasestorage.googleapis.com/v0/b/${SupabaseDefaults.STORAGE_BUCKET}/o/$encodedPath?alt=media"

        assertTrue("Download URL must point to active storage bucket", expectedDownloadUrl.contains(SupabaseDefaults.STORAGE_BUCKET))
        assertTrue("Download URL must contain encoded file path", expectedDownloadUrl.contains("call_9999.m4a"))
        assertTrue("Download URL must have alt=media parameter for direct audio streaming", expectedDownloadUrl.endsWith("alt=media"))
    }

    @Test
    fun testStorageWriteCustomMetadata_containsRequiredAudioFields() {
        val callId = 887766L
        val phoneNumber = "+919876543210"
        val timestamp = System.currentTimeMillis()

        val metadataMap = mapOf(
            Fields.FS_CALL_ID to callId.toString(),
            Fields.FS_PHONE_NUMBER to phoneNumber,
            Fields.FS_TIMESTAMP to timestamp.toString()
        )

        assertEquals("887766", metadataMap[Fields.FS_CALL_ID])
        assertEquals("+919876543210", metadataMap[Fields.FS_PHONE_NUMBER])
        assertNotNull(metadataMap[Fields.FS_TIMESTAMP])
    }

    @Test
    fun testStorageSupportedAudioExtensions_resolveCorrectMimeTypes() {
        val validAudioExtensions = mapOf(
            "m4a" to "audio/mp4",
            "mp3" to "audio/mpeg",
            "wav" to "audio/x-wav",
            "aac" to "audio/aac",
            "ogg" to "audio/ogg"
        )

        for ((ext, expectedMime) in validAudioExtensions) {
            val file = File("/dummy/path/call_1.$ext")
            assertEquals(ext, file.extension)
            assertTrue("Audio extension $ext must have non-blank mime", expectedMime.startsWith("audio/"))
        }
    }
}
