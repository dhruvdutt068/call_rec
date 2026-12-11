package com.example.callog.data.repository

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.example.callog.data.provider.ContactRingtoneSyncManager
import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.repository.ContactRingtoneRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactsContractRingtoneRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : ContactRingtoneRepository {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val titleCache = mutableMapOf<String, String>()

    private fun getContactUri(contactId: String): Uri {
        return Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
    }

    override suspend fun checkContactExists(contactId: String): Boolean = withContext(ioDispatcher) {
        val contactUri = getContactUri(contactId)
        try {
            context.contentResolver.query(
                contactUri,
                arrayOf(ContactsContract.Contacts._ID),
                null,
                null,
                null
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun validateRingtoneUri(uriString: String): Boolean = withContext(ioDispatcher) {
        if (uriString.isBlank()) return@withContext false
        val uri = try {
            Uri.parse(uriString)
        } catch (e: Exception) {
            return@withContext false
        }

        if (RingtoneManager.isDefault(uri)) {
            return@withContext true
        }

        try {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                return@withContext true
            } ?: run {
                val ringtone = RingtoneManager.getRingtone(context, uri)
                return@withContext ringtone != null
            }
        } catch (e: Exception) {
            try {
                val ringtone = RingtoneManager.getRingtone(context, uri)
                ringtone != null
            } catch (ex: Exception) {
                false
            }
        }
    }

    override suspend fun resolveRingtoneTitle(uriString: String?): String = withContext(ioDispatcher) {
        if (uriString == null) return@withContext "System Default"
        if (uriString.isBlank()) return@withContext "Silent"

        synchronized(titleCache) {
            titleCache[uriString]?.let { return@withContext it }
        }

        val resolved = try {
            val uri = Uri.parse(uriString)
            if (RingtoneManager.isDefault(uri)) {
                "System Default"
            } else {
                var title: String? = null
                try {
                    val ringtone = RingtoneManager.getRingtone(context, uri)
                    title = ringtone?.getTitle(context)
                } catch (ignored: Exception) {}

                if (title.isNullOrBlank()) {
                    try {
                        context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst()) {
                                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                if (nameIdx >= 0) {
                                    title = cursor.getString(nameIdx)
                                }
                            }
                        }
                    } catch (ignored: Exception) {}
                }

                title ?: uri.lastPathSegment ?: "Custom Audio"
            }
        } catch (e: Exception) {
            "Custom Ringtone"
        }

        synchronized(titleCache) {
            titleCache[uriString] = resolved
        }

        resolved
    }

    override suspend fun persistUriPermission(uriString: String) = withContext(ioDispatcher) {
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        } catch (ignored: Exception) {}
    }

    override suspend fun importAudioAsMediaStoreRingtone(sourceUriString: String): String =
        withContext(ioDispatcher) {
            val sourceUri = try {
                Uri.parse(sourceUriString)
            } catch (e: Exception) {
                return@withContext sourceUriString
            }

            if (isAlreadyMediaStoreRingtone(sourceUri)) {
                return@withContext sourceUriString
            }

            persistUriPermission(sourceUriString)

            var rawTitle = resolveRingtoneTitle(sourceUriString)
            if (rawTitle.isBlank() || rawTitle == "Custom Audio" || rawTitle == "Custom Ringtone") {
                rawTitle = "Contact_Ringtone_${System.currentTimeMillis()}"
            }
            val safeBaseName = rawTitle.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val fileName = if (safeBaseName.endsWith(".mp3", ignoreCase = true) ||
                safeBaseName.endsWith(".m4a", ignoreCase = true) ||
                safeBaseName.endsWith(".ogg", ignoreCase = true) ||
                safeBaseName.endsWith(".wav", ignoreCase = true)
            ) {
                safeBaseName
            } else {
                "$safeBaseName.mp3"
            }

            val mimeType = try {
                context.contentResolver.getType(sourceUri) ?: "audio/mpeg"
            } catch (e: Exception) {
                "audio/mpeg"
            }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.TITLE, rawTitle)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES)
                put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
                put(MediaStore.Audio.Media.IS_ALARM, 0)
                put(MediaStore.Audio.Media.IS_MUSIC, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
            }

            val newUri = try {
                context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            } catch (e: Exception) {
                null
            } ?: return@withContext sourceUriString

            try {
                context.contentResolver.openOutputStream(newUri)?.use { outputStream ->
                    context.contentResolver.openInputStream(sourceUri)?.use { inputStream ->
                        inputStream.copyTo(outputStream)
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val finishPending = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }
                    context.contentResolver.update(newUri, finishPending, null, null)
                }

                newUri.toString()
            } catch (e: Exception) {
                try {
                    context.contentResolver.delete(newUri, null, null)
                } catch (ignored: Exception) {}
                sourceUriString
            }
        }

    private fun isAlreadyMediaStoreRingtone(uri: Uri): Boolean {
        val str = uri.toString()
        if (str.startsWith("content://media/internal/audio/media") ||
            str.startsWith("content://media/external/audio/media")
        ) {
            return true
        }
        if (RingtoneManager.isDefault(uri)) {
            return true
        }
        return false
    }

    override suspend fun updateCustomRingtoneRaw(
        contactId: String,
        ringtoneUriString: String?
    ): Int = withContext(ioDispatcher) {
        val contactUri = getContactUri(contactId)
        val values = ContentValues().apply {
            if (ringtoneUriString != null) {
                put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUriString)
            } else {
                putNull(ContactsContract.Contacts.CUSTOM_RINGTONE)
            }
        }
        context.contentResolver.update(contactUri, values, null, null)
    }

    override suspend fun queryStoredRingtone(contactId: String): String? = withContext(ioDispatcher) {
        val contactUri = getContactUri(contactId)
        context.contentResolver.query(
            contactUri,
            arrayOf(ContactsContract.Contacts.CUSTOM_RINGTONE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(ContactsContract.Contacts.CUSTOM_RINGTONE)
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return@withContext cursor.getString(idx)
                }
            }
        }
        null
    }

    override suspend fun setCustomRingtone(
        contactId: String,
        ringtoneUriString: String
    ): ContactOperationResult = withContext(ioDispatcher) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        }

        if (!checkContactExists(contactId)) {
            return@withContext ContactOperationResult.ContactNotFound(contactId)
        }

        val effectiveRingtoneUri = importAudioAsMediaStoreRingtone(ringtoneUriString)

        if (!validateRingtoneUri(effectiveRingtoneUri)) {
            return@withContext ContactOperationResult.InvalidUri(
                effectiveRingtoneUri,
                "Ringtone URI could not be validated or accessed."
            )
        }

        persistUriPermission(effectiveRingtoneUri)

        try {
            val rowsUpdated = updateCustomRingtoneRaw(contactId, effectiveRingtoneUri)
            if (rowsUpdated == 0) {
                return@withContext ContactOperationResult.ZeroRowsUpdated(contactId)
            }

            val stored = queryStoredRingtone(contactId)
            if (stored != effectiveRingtoneUri) {
                return@withContext ContactOperationResult.VerificationFailed(
                    contactId = contactId,
                    expectedUri = effectiveRingtoneUri,
                    actualUri = stored
                )
            }

            ContactOperationResult.Success(
                contactId = contactId,
                ringtoneUri = effectiveRingtoneUri,
                message = "Custom ringtone assigned successfully."
            )
        } catch (se: SecurityException) {
            ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        } catch (e: Exception) {
            ContactOperationResult.Error(
                message = e.localizedMessage ?: "Provider error during ringtone update",
                cause = e
            )
        }
    }

    override suspend fun resetToDefaultRingtone(contactId: String): ContactOperationResult = withContext(ioDispatcher) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        }

        if (!checkContactExists(contactId)) {
            return@withContext ContactOperationResult.ContactNotFound(contactId)
        }

        try {
            val rowsUpdated = updateCustomRingtoneRaw(contactId, null)
            if (rowsUpdated == 0) {
                return@withContext ContactOperationResult.ZeroRowsUpdated(contactId)
            }

            val stored = queryStoredRingtone(contactId)
            if (!stored.isNullOrBlank()) {
                return@withContext ContactOperationResult.VerificationFailed(
                    contactId = contactId,
                    expectedUri = null,
                    actualUri = stored
                )
            }

            ContactOperationResult.Success(
                contactId = contactId,
                ringtoneUri = null,
                message = "Custom ringtone reset to system default."
            )
        } catch (se: SecurityException) {
            ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        } catch (e: Exception) {
            ContactOperationResult.Error(
                message = e.localizedMessage ?: "Provider error during ringtone reset",
                cause = e
            )
        }
    }

    override suspend fun findContactIdByPhone(phoneNumber: String): String? = withContext(ioDispatcher) {
        val cleanPhone = phoneNumber.trim()
        if (cleanPhone.isBlank()) return@withContext null
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext null
        }

        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(cleanPhone)
        )
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            arrayOf(ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup._ID)
        } else {
            arrayOf(ContactsContract.PhoneLookup._ID)
        }

        try {
            context.contentResolver.query(lookupUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val contactIdIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        cursor.getColumnIndex(ContactsContract.PhoneLookup.CONTACT_ID)
                    } else -1
                    val idIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup._ID)
                    val resolved = when {
                        contactIdIdx >= 0 && !cursor.isNull(contactIdIdx) -> cursor.getString(contactIdIdx)
                        idIdx >= 0 && !cursor.isNull(idIdx) -> cursor.getString(idIdx)
                        else -> null
                    }
                    return@withContext resolved?.takeIf { it.isNotBlank() }
                }
            }
        } catch (_: Exception) {
        }
        null
    }

    override suspend fun ensureContactExistsForPhone(
        displayName: String,
        phoneNumber: String
    ): ContactOperationResult = withContext(ioDispatcher) {
        val cleanPhone = phoneNumber.trim()
        if (cleanPhone.isBlank()) {
            return@withContext ContactOperationResult.Error("A phone number is required to assign a contact ringtone.")
        }

        findContactIdByPhone(cleanPhone)?.let { existingId ->
            return@withContext ContactOperationResult.Success(
                contactId = existingId,
                ringtoneUri = null,
                message = "Linked to existing phone contact."
            )
        }

        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        }

        try {
            val safeName = displayName.trim().ifBlank { cleanPhone }
            val ops = ArrayList<ContentProviderOperation>().apply {
                add(
                    ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, ContactRingtoneSyncManager.ACCOUNT_TYPE)
                        .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, ContactRingtoneSyncManager.ACCOUNT_NAME)
                        .build()
                )
                add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, safeName)
                        .build()
                )
                add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                        .withValue(
                            ContactsContract.Data.MIMETYPE,
                            ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                        )
                        .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, cleanPhone)
                        .withValue(
                            ContactsContract.CommonDataKinds.Phone.TYPE,
                            ContactsContract.CommonDataKinds.Phone.TYPE_WORK
                        )
                        .build()
                )
            }

            val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            val rawContactUri = results.firstOrNull()?.uri

            var resolvedContactId: String? = null
            if (rawContactUri != null) {
                context.contentResolver.query(
                    rawContactUri,
                    arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(ContactsContract.RawContacts.CONTACT_ID)
                        if (idx >= 0 && !cursor.isNull(idx)) {
                            resolvedContactId = cursor.getString(idx)
                        }
                    }
                }
            }

            if (resolvedContactId.isNullOrBlank()) {
                resolvedContactId = findContactIdByPhone(cleanPhone)
            }

            val finalId = resolvedContactId?.takeIf { it.isNotBlank() }
                ?: return@withContext ContactOperationResult.Error(
                    "Contact was saved, but its device ID could not be resolved."
                )

            ContactOperationResult.Success(
                contactId = finalId,
                ringtoneUri = null,
                message = "Saved CRM contact to phone address book."
            )
        } catch (se: SecurityException) {
            ContactOperationResult.PermissionRequired(Manifest.permission.WRITE_CONTACTS)
        } catch (e: Exception) {
            ContactOperationResult.Error(
                message = e.localizedMessage ?: "Failed to save contact to phone address book",
                cause = e
            )
        }
    }

    override suspend fun queryAllCustomRingtones(): Map<String, String> = withContext(ioDispatcher) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext emptyMap()
        }

        val result = HashMap<String, String>()
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.CUSTOM_RINGTONE
        )
        val selection = "${ContactsContract.Contacts.CUSTOM_RINGTONE} IS NOT NULL AND ${ContactsContract.Contacts.CUSTOM_RINGTONE} != ''"

        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                projection,
                selection,
                null,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val ringIdx = cursor.getColumnIndex(ContactsContract.Contacts.CUSTOM_RINGTONE)
                if (idIdx >= 0 && ringIdx >= 0) {
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(idIdx)
                        val uriStr = cursor.getString(ringIdx)
                        if (!id.isNullOrBlank() && !uriStr.isNullOrBlank()) {
                            result[id] = uriStr
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        result
    }
}
