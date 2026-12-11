package com.example.callog.domain.repository

import com.example.callog.domain.model.ContactOperationResult

/**
 * Repository interface defining operations on Android ContactsContract and Ringtone resources.
 */
interface ContactRingtoneRepository {

    /**
     * Checks if a contact with [contactId] exists in the Contacts Provider.
     */
    suspend fun checkContactExists(contactId: String): Boolean

    /**
     * Validates whether the given URI string can be resolved and accessed.
     */
    suspend fun validateRingtoneUri(uriString: String): Boolean

    /**
     * Resolves a human-readable display title for a ringtone URI.
     */
    suspend fun resolveRingtoneTitle(uriString: String?): String

    /**
     * Persists URI read permission if supported by the provider (e.g. Storage Access Framework).
     */
    suspend fun persistUriPermission(uriString: String)

    /**
     * Imports an external or SAF document audio URI into Android's public MediaStore Ringtones
     * directory (Environment.DIRECTORY_RINGTONES with IS_RINGTONE = 1).
     * This produces a native MediaStore URI accessible immediately by the system dialer
     * without cross-process SAF permission delays or stream buffering lag.
     */
    suspend fun importAudioAsMediaStoreRingtone(sourceUriString: String): String

    /**
     * Performs direct ContactsProvider update to write or clear CUSTOM_RINGTONE.
     * Passing null for [ringtoneUriString] clears the custom ringtone.
     * Returns the count of rows updated.
     */
    suspend fun updateCustomRingtoneRaw(contactId: String, ringtoneUriString: String?): Int

    /**
     * Directly queries the stored ContactsContract.Contacts.CUSTOM_RINGTONE column
     * for read-after-write verification.
     */
    suspend fun queryStoredRingtone(contactId: String): String?

    /**
     * Full assignment workflow: verifies permissions, validates URI, persists permission,
     * updates ContactsContract, and performs read-after-write verification.
     */
    suspend fun setCustomRingtone(contactId: String, ringtoneUriString: String): ContactOperationResult

    /**
     * Full reset workflow: clears ContactsContract.Contacts.CUSTOM_RINGTONE, restores default,
     * and performs read-after-write verification.
     */
    suspend fun resetToDefaultRingtone(contactId: String): ContactOperationResult

    /**
     * Resolves an existing Android ContactsContract contact ID for the given [phoneNumber],
     * or null if not saved on this device.
     */
    suspend fun findContactIdByPhone(phoneNumber: String): String? = null

    /**
     * Resolves an existing Android contact for [phoneNumber], or creates a new Callog CRM contact
     * in Android ContactsContract so custom ringtones work natively with the system dialer.
     */
    suspend fun ensureContactExistsForPhone(
        displayName: String,
        phoneNumber: String
    ): ContactOperationResult = ContactOperationResult.Error("Contact creation not supported")

    /**
     * Batch-queries all device contacts that currently have a non-empty CUSTOM_RINGTONE URI.
     * Returns a map of androidContactId -> ringtoneUriString.
     */
    suspend fun queryAllCustomRingtones(): Map<String, String> = emptyMap()
}
