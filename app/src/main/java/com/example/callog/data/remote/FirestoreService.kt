package com.example.callog.data.remote

import android.content.Context
import android.util.Log
import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.core.diagnostics.DeveloperLogger
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firebase Firestore & Storage service that strictly relies on `app/google-services.json`
 * via the default [FirebaseApp] instance, with zero dynamic runtime configuration.
 */
@Singleton
class FirestoreService @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val TAG = "FirestoreService"

    private val _lastUploadError = MutableStateFlow<String?>(null)
    val lastUploadError: StateFlow<String?> = _lastUploadError.asStateFlow()

    private fun getDefaultApp(): FirebaseApp {
        return if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance()
        } else {
            FirebaseApp.getInstance()
        }
    }

    fun getDevicePhoneNumber(): String {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        return prefs.getString(SupabaseDefaults.PREF_KEY_DEVICE_PHONE, "") ?: ""
    }

    fun saveDevicePhoneNumber(phoneNumber: String) {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        prefs.edit().putString(SupabaseDefaults.PREF_KEY_DEVICE_PHONE, phoneNumber).apply()
    }

    fun getDeviceOwnerName(): String {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        return prefs.getString(SupabaseDefaults.PREF_KEY_DEVICE_OWNER, "") ?: ""
    }

    fun saveDeviceOwnerName(name: String) {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        prefs.edit().putString(SupabaseDefaults.PREF_KEY_DEVICE_OWNER, name).apply()
    }

    fun getCustomRecordingPath(): String {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        return prefs.getString(SupabaseDefaults.PREF_KEY_CUSTOM_RECORDING_PATH, "") ?: ""
    }

    fun saveCustomRecordingPath(path: String) {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        prefs.edit().putString(SupabaseDefaults.PREF_KEY_CUSTOM_RECORDING_PATH, path).apply()
    }

    fun getLastSignedInUserId(): String {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        return prefs.getString(SupabaseDefaults.PREF_KEY_LAST_SIGNED_IN_USER_ID, "") ?: ""
    }

    fun saveLastSignedInUserId(userId: String) {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        prefs.edit().putString(SupabaseDefaults.PREF_KEY_LAST_SIGNED_IN_USER_ID, userId).apply()
    }

    fun getSalesCallsCutoffMillis(): Long {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        return prefs.getLong(SupabaseDefaults.PREF_KEY_SALES_CALLS_CUTOFF_MS, 0L)
    }

    fun saveSalesCallsCutoffMillis(cutoffMillis: Long) {
        val prefs = context.getSharedPreferences(SupabaseDefaults.PREFS_FIREBASE, Context.MODE_PRIVATE)
        prefs.edit().putLong(SupabaseDefaults.PREF_KEY_SALES_CALLS_CUTOFF_MS, cutoffMillis).apply()
    }

    private fun getNormalizedDevicePhoneNumber(): String {
        val raw = getDevicePhoneNumber()
        if (raw.isEmpty()) return "unknown_device"
        val clean = raw.replace(Regex("[\\s\\-()+]"), "")
        if (clean.length >= 10) {
            return "91" + clean.takeLast(10)
        }
        return clean.ifEmpty { "unknown_device" }
    }

    fun getStorageInstance(): FirebaseStorage? {
        return try {
            FirebaseStorage.getInstance(getDefaultApp(), SupabaseDefaults.STORAGE_BUCKET_URL)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firebase Storage for ${SupabaseDefaults.STORAGE_BUCKET_URL}", e)
            DeveloperLogger.error("STORAGE_INIT_FAILED", "Failed to initialize Firebase Storage (${SupabaseDefaults.STORAGE_BUCKET_URL}): ${e.message}", exception = e)
            null
        }
    }

    val db: FirebaseFirestore?
        get() {
            return try {
                val app = getDefaultApp()
                if (SupabaseDefaults.FIRESTORE_DATABASE_ID.isNotBlank()) {
                    FirebaseFirestore.getInstance(app, SupabaseDefaults.FIRESTORE_DATABASE_ID)
                } else {
                    FirebaseFirestore.getInstance(app)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Firebase Firestore from google-services.json", e)
                DeveloperLogger.error("FIRESTORE_INIT_FAILED", "Failed to initialize Firestore: ${e.message}", exception = e)
                null
            }
        }

    suspend fun testFirebaseConnection(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val defaultApp = getDefaultApp()
            val firestore = if (SupabaseDefaults.FIRESTORE_DATABASE_ID.isNotBlank()) {
                FirebaseFirestore.getInstance(defaultApp, SupabaseDefaults.FIRESTORE_DATABASE_ID)
            } else {
                FirebaseFirestore.getInstance(defaultApp)
            }
            val storage = FirebaseStorage.getInstance(defaultApp, SupabaseDefaults.STORAGE_BUCKET_URL)

            val docRef = firestore
                .collection(SupabaseDefaults.FIRESTORE_COLLECTION_TEST)
                .document(SupabaseDefaults.FIRESTORE_DOCUMENT_CONNECTION)
            docRef.set(
                mapOf(
                    "message" to "Firebase & Storage Connected",
                    "storageBucket" to SupabaseDefaults.STORAGE_BUCKET_URL,
                    Fields.FS_TIMESTAMP to System.currentTimeMillis()
                )
            ).await()

            val bucketName = storage.reference.bucket
            Log.i(TAG, "Firebase connection test passed: Firestore writable & Storage referenced (gs://$bucketName)")

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Firebase connection test failed", e)
            Result.failure(e)
        }
    }

    suspend fun checkIfExists(phoneNumber: String, callType: String, callId: String): Boolean {
        val firestore = db ?: return false
        val devicePhone = getNormalizedDevicePhoneNumber()
        return try {
            val doc = firestore.collection(SupabaseDefaults.FIRESTORE_COLLECTION_USERS)
                .document(devicePhone)
                .collection(SupabaseDefaults.FIRESTORE_COLLECTION_PHONELOGS)
                .document(phoneNumber)
                .collection(callType)
                .document("call_$callId")
                .get()
                .await()
            doc.exists()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking if call document exists: $callId under $devicePhone/$phoneNumber/$callType", e)
            false
        }
    }

    suspend fun getCallMetadata(phoneNumber: String, callType: String, callId: String): Map<String, Any>? {
        val firestore = db ?: return null
        val devicePhone = getNormalizedDevicePhoneNumber()
        return try {
            val doc = firestore.collection(SupabaseDefaults.FIRESTORE_COLLECTION_USERS)
                .document(devicePhone)
                .collection(SupabaseDefaults.FIRESTORE_COLLECTION_PHONELOGS)
                .document(phoneNumber)
                .collection(callType)
                .document("call_$callId")
                .get()
                .await()
            if (doc.exists()) doc.data else null
        } catch (e: Exception) {
            Log.e(TAG, "Error getting call metadata: $callId under $devicePhone/$phoneNumber/$callType", e)
            null
        }
    }

    suspend fun uploadCallMetadata(phoneNumber: String, callType: String, callId: String, metadata: Map<String, Any>): Boolean {
        val firestore = db ?: run {
            _lastUploadError.value = "Firestore is not initialized. Please verify google-services.json setup."
            null
        } ?: return false
        val devicePhone = getNormalizedDevicePhoneNumber()
        return try {
            DeveloperLogger.info("FIRESTORE_METADATA_UPLOAD_STARTED", "Uploading call $callId to Firestore")
            Log.d("SYNC", "Uploading call to Firestore:")
            Log.d("SYNC", "Salesperson Name = ${metadata[Fields.SALESPERSON_NAME]}")
            Log.d("SYNC", "Salesperson Phone = ${metadata[Fields.SALESPERSON_PHONE]}")
            Log.d("SYNC", "Buyer Name = ${metadata[Fields.BUYER_NAME]}")
            Log.d("SYNC", "Buyer Phone = ${metadata[Fields.BUYER_PHONE]}")
            Log.d("SYNC", "Payload Map = $metadata")

            firestore.collection(SupabaseDefaults.FIRESTORE_COLLECTION_USERS)
                .document(devicePhone)
                .collection(SupabaseDefaults.FIRESTORE_COLLECTION_PHONELOGS)
                .document(phoneNumber)
                .collection(callType)
                .document("call_$callId")
                .set(metadata)
                .await()
            Log.d("FIRESTORE", "Upload Successful for call: $callId")
            DeveloperLogger.success("FIRESTORE_METADATA_UPLOAD_SUCCESS", "Successfully uploaded call $callId metadata to Firestore")
            _lastUploadError.value = null
            true
        } catch (e: Exception) {
            Log.e("FIRESTORE", "Upload Failed for call: $callId", e)
            DeveloperLogger.error("FIRESTORE_METADATA_UPLOAD_FAILED", "Failed uploading call $callId to Firestore", e)
            _lastUploadError.value = e.message ?: e.toString()
            false
        }
    }

    suspend fun updateCallMetadata(phoneNumber: String, callType: String, callId: String, metadata: Map<String, Any>): Boolean {
        val firestore = db ?: run {
            _lastUploadError.value = "Firestore is not initialized. Please verify google-services.json setup."
            null
        } ?: return false
        val devicePhone = getNormalizedDevicePhoneNumber()
        return try {
            DeveloperLogger.info("FIRESTORE_RECORDING_URL_UPDATE", "Updating call $callId in Firestore")
            Log.d("SYNC", "Updating call in Firestore:")
            Log.d("SYNC", "Salesperson Name = ${metadata[Fields.SALESPERSON_NAME]}")
            Log.d("SYNC", "Salesperson Phone = ${metadata[Fields.SALESPERSON_PHONE]}")
            Log.d("SYNC", "Buyer Name = ${metadata[Fields.BUYER_NAME]}")
            Log.d("SYNC", "Buyer Phone = ${metadata[Fields.BUYER_PHONE]}")
            Log.d("SYNC", "Payload Map = $metadata")

            firestore.collection(SupabaseDefaults.FIRESTORE_COLLECTION_USERS)
                .document(devicePhone)
                .collection(SupabaseDefaults.FIRESTORE_COLLECTION_PHONELOGS)
                .document(phoneNumber)
                .collection(callType)
                .document("call_$callId")
                .set(metadata, SetOptions.merge())
                .await()
            Log.d("FIRESTORE", "Upload Successful for call: $callId")
            DeveloperLogger.success("FIRESTORE_RECORDING_URL_UPDATE", "Successfully updated call $callId recording URL / metadata in Firestore")
            _lastUploadError.value = null
            true
        } catch (e: Exception) {
            Log.e("FIRESTORE", "Upload Failed for call: $callId", e)
            DeveloperLogger.error("FIRESTORE_RECORDING_URL_UPDATE", "Failed updating call $callId recording URL in Firestore", e)
            _lastUploadError.value = e.message ?: e.toString()
            false
        }
    }
}
