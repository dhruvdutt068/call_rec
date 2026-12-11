package com.example.callog.data.provider

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.local.dao.LeadStatusDao
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.telecom.MediaStoreRingtoneExporter
import com.example.callog.domain.model.LeadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages two-way synchronization between CRM leads and Android's native ContactsContract.
 *
 * Injects MediaStore-exported custom ringtones directly into ContactsContract.Contacts.CUSTOM_RINGTONE
 * so Samsung's native Phone app rings with the designated CRM tone natively without runtime in-app audio races.
 */
@Singleton
class ContactRingtoneSyncManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val mediaStoreRingtoneExporter: MediaStoreRingtoneExporter,
    private val leadStatusDao: LeadStatusDao,
    private val manualOverrideStore: ManualRingtoneOverrideStore
) {
    constructor(
        context: Context,
        mediaStoreRingtoneExporter: MediaStoreRingtoneExporter,
        leadStatusDao: LeadStatusDao
    ) : this(context, mediaStoreRingtoneExporter, leadStatusDao, ManualRingtoneOverrideStore(context))

    internal fun shouldPreserveManualOverride(contactId: String?, phoneNumber: String?): Boolean {
        return manualOverrideStore.isManuallyOverridden(contactId, phoneNumber)
    }
    companion object {
        private const val TAG = "ContactRingtoneSyncManager"
        const val ACCOUNT_TYPE = "com.example.callog"
        const val ACCOUNT_NAME = "Callog CRM"
    }

    /**
     * Fast check (<5ms) to determine if a phone number already exists in device contacts.
     */
    fun isContactAlreadyInDevice(phoneNumber: String): Boolean {
        if (phoneNumber.isBlank()) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return false
        }

        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber.trim()))
        val projection = arrayOf(ContactsContract.PhoneLookup._ID)

        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        } catch (e: Exception) {
            Log.w(TAG, "Error checking PhoneLookup for $phoneNumber", e)
            false
        }
    }

    /**
     * Resolves the domain LeadStatus from the foreign key `fkLeadStatus`.
     */
    suspend fun resolveLeadStatus(fkLeadStatus: Long?, fkLeadStage: Long?): LeadStatus = withContext(Dispatchers.IO) {
        if (fkLeadStatus == null) return@withContext LeadStatus.UNKNOWN
        val allStatuses = try {
            leadStatusDao.getAllLeadStatuses()
        } catch (_: Exception) {
            emptyList()
        }
        val match = allStatuses.find { it.id == fkLeadStatus }
        if (match != null) {
            LeadStatus.fromString(match.name)
        } else {
            // Fallback heuristics based on ID or default
            when (fkLeadStatus) {
                1L -> LeadStatus.HOT
                2L -> LeadStatus.WARM
                3L -> LeadStatus.COLD
                4L -> LeadStatus.NEW
                else -> LeadStatus.CUSTOMER
            }
        }
    }

    /**
     * Extracts clean numeric phone digits from leadMobile Double without scientific notation or truncation.
     */
    fun extractCleanPhoneNumber(mobile: Double?): String? {
        if (mobile == null || mobile <= 0.0) return null
        val formatted = "%.0f".format(java.util.Locale.US, mobile)
        val digits = formatted.filter { it.isDigit() }
        return digits.ifBlank { null }
    }

    /**
     * Proactively syncs a list of CRM leads to Android ContactsContract with their respective custom ringtones.
     */
    suspend fun syncAllLeadsToContacts(leads: List<LeadMasterEntity>) = withContext(Dispatchers.IO) {
        if (leads.isEmpty()) return@withContext
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            DeveloperLogger.warning("CONTACT_SYNC_SKIPPED", "Missing READ_CONTACTS or WRITE_CONTACTS permission for sync.")
            return@withContext
        }

        DeveloperLogger.info("CONTACT_SYNC_STARTED", "Starting contact ringtone sync for ${leads.size} leads.")
        var updatedCount = 0
        var insertedCount = 0

        for (lead in leads) {
            val phoneStr = extractCleanPhoneNumber(lead.leadMobile) ?: continue

            try {
                val leadStatus = resolveLeadStatus(lead.fkLeadStatus, lead.fkLeadStage)
                val ringtoneUri = mediaStoreRingtoneExporter.getExportedRingtoneUri(leadStatus)

                val existingContact = getExistingContact(phoneStr)
                if (existingContact != null) {
                    if (shouldPreserveManualOverride(existingContact.contactId.toString(), phoneStr)) {
                        DeveloperLogger.info(
                            "CONTACT_RINGTONE_MANUAL_OVERRIDE_PRESERVED",
                            "Skipping auto-sync ringtone overwrite for manually configured contact ${existingContact.contactId}."
                        )
                    } else if (existingContact.currentRingtone != ringtoneUri.toString()) {
                        // Update existing contact's ringtone if null or outdated (Defect D2)
                        updateContactRingtone(existingContact.contactId, ringtoneUri)
                        updatedCount++
                    }
                } else {
                    // Insert new CRM contact with custom ringtone
                    val displayName = lead.leadName?.ifBlank { null } ?: "Lead #${lead.id}"
                    insertCrmContact(displayName, phoneStr, ringtoneUri)
                    insertedCount++
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed syncing lead ${lead.id} ($phoneStr): ${e.message}")
            }
        }

        DeveloperLogger.success(
            "CONTACT_SYNC_COMPLETED",
            "Finished contact ringtone sync: $updatedCount updated, $insertedCount inserted."
        )
    }

    /**
     * Inserts or updates a single lead on-demand (e.g. during an incoming call from an unsynced lead).
     */
    suspend fun insertOrUpdateSingleLead(lead: LeadMasterEntity): Uri? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return@withContext null
        }

        val phoneStr = extractCleanPhoneNumber(lead.leadMobile) ?: return@withContext null
        val leadStatus = resolveLeadStatus(lead.fkLeadStatus, lead.fkLeadStage)
        val ringtoneUri = mediaStoreRingtoneExporter.getExportedRingtoneUri(leadStatus)

        try {
            val existingContact = getExistingContact(phoneStr)
            if (existingContact != null) {
                if (shouldPreserveManualOverride(existingContact.contactId.toString(), phoneStr)) {
                    DeveloperLogger.info(
                        "CONTACT_RINGTONE_MANUAL_OVERRIDE_PRESERVED",
                        "Preserving manual custom ringtone for contact ${existingContact.contactId} during incoming lead sync."
                    )
                } else if (existingContact.currentRingtone != ringtoneUri.toString()) {
                    updateContactRingtone(existingContact.contactId, ringtoneUri)
                }
            } else {
                val displayName = lead.leadName?.ifBlank { null } ?: "Lead #${lead.id}"
                insertCrmContact(displayName, phoneStr, ringtoneUri)
            }
            DeveloperLogger.info("SINGLE_LEAD_SYNCED", "Single lead synced to contacts: $phoneStr -> $ringtoneUri")
            ringtoneUri
        } catch (e: Exception) {
            DeveloperLogger.error("SINGLE_LEAD_SYNC_FAILED", "Failed syncing single lead $phoneStr", e)
            null
        }
    }

    private data class ContactRingtoneInfo(val contactId: Long, val currentRingtone: String?)

    private fun getExistingContact(phoneNumber: String): ContactRingtoneInfo? {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
        val projection = arrayOf(
            ContactsContract.PhoneLookup._ID,
            ContactsContract.PhoneLookup.CUSTOM_RINGTONE
        )

        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup._ID)
                    val ringtoneIdx = cursor.getColumnIndex(ContactsContract.PhoneLookup.CUSTOM_RINGTONE)
                    if (idIdx != -1) {
                        val id = cursor.getLong(idIdx)
                        val ringtone = if (ringtoneIdx != -1) cursor.getString(ringtoneIdx) else null
                        ContactRingtoneInfo(id, ringtone)
                    } else null
                } else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun getExistingContactId(phoneNumber: String): Long? = getExistingContact(phoneNumber)?.contactId

    private fun updateContactRingtone(contactId: Long, ringtoneUri: Uri) {
        val contactUri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
        val values = ContentValues().apply {
            put(ContactsContract.Contacts.CUSTOM_RINGTONE, ringtoneUri.toString())
        }
        context.contentResolver.update(contactUri, values, null, null)
    }

    private fun insertCrmContact(name: String, phoneNumber: String, ringtoneUri: Uri) {
        val ops = ArrayList<ContentProviderOperation>()

        // 1. Raw Contact
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, ACCOUNT_TYPE)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, ACCOUNT_NAME)
                .withValue(ContactsContract.RawContacts.CUSTOM_RINGTONE, ringtoneUri.toString())
                .build()
        )

        // 2. Structured Name
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build()
        )

        // 3. Phone Number
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phoneNumber)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_WORK)
                .build()
        )

        context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }
}
