package com.example.callog.data.provider

import android.content.Context
import android.content.SharedPreferences
import com.example.callog.core.utils.PhoneNumberNormalizer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks contacts whose custom ringtone was manually assigned by the user.
 *
 * Background CRM lead-status syncs ([ContactRingtoneSyncManager]) consult this store so they
 * never overwrite a user's per-contact custom ringtone until the user explicitly resets it.
 */
@Singleton
class ManualRingtoneOverrideStore @Inject constructor(
    @param:ApplicationContext private val context: Context?
) {
    /** Pure in-memory constructor for JVM unit tests without an Android Context. */
    constructor() : this(null)

    companion object {
        private const val PREFS_NAME = "manual_contact_ringtone_overrides"
        private const val KEY_CONTACT_IDS = "manual_override_contact_ids"
        private const val KEY_PHONES = "manual_override_phones"
    }

    private val lock = Any()
    private val inMemoryContactIds = mutableSetOf<String>()
    private val inMemoryPhones = mutableSetOf<String>()

    private fun prefs(): SharedPreferences? {
        return try {
            context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Throwable) {
            null
        }
    }

    fun markManualOverride(
        contactId: String?,
        phoneNumbers: Collection<String> = emptyList()
    ) {
        synchronized(lock) {
            val cleanId = contactId?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedPhones = phoneNumbers
                .map { PhoneNumberNormalizer.normalize(it) }
                .filter { it.isNotBlank() }

            if (cleanId != null) inMemoryContactIds.add(cleanId)
            inMemoryPhones.addAll(normalizedPhones)

            val sp = prefs() ?: return
            val ids = (sp.getStringSet(KEY_CONTACT_IDS, emptySet()) ?: emptySet()).toMutableSet()
            val phones = (sp.getStringSet(KEY_PHONES, emptySet()) ?: emptySet()).toMutableSet()
            if (cleanId != null) ids.add(cleanId)
            phones.addAll(normalizedPhones)
            sp.edit()
                .putStringSet(KEY_CONTACT_IDS, ids)
                .putStringSet(KEY_PHONES, phones)
                .apply()
        }
    }

    fun clearManualOverride(
        contactId: String?,
        phoneNumbers: Collection<String> = emptyList()
    ) {
        synchronized(lock) {
            val cleanId = contactId?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedPhones = phoneNumbers
                .map { PhoneNumberNormalizer.normalize(it) }
                .filter { it.isNotBlank() }
                .toSet()

            if (cleanId != null) inMemoryContactIds.remove(cleanId)
            inMemoryPhones.removeAll(normalizedPhones)

            val sp = prefs() ?: return
            val ids = (sp.getStringSet(KEY_CONTACT_IDS, emptySet()) ?: emptySet()).toMutableSet()
            val phones = (sp.getStringSet(KEY_PHONES, emptySet()) ?: emptySet()).toMutableSet()
            if (cleanId != null) ids.remove(cleanId)
            phones.removeAll(normalizedPhones)
            sp.edit()
                .putStringSet(KEY_CONTACT_IDS, ids)
                .putStringSet(KEY_PHONES, phones)
                .apply()
        }
    }

    fun isManuallyOverridden(
        contactId: String?,
        phoneNumber: String? = null
    ): Boolean {
        synchronized(lock) {
            val cleanId = contactId?.trim()?.takeIf { it.isNotEmpty() }
            val normPhone = PhoneNumberNormalizer.normalize(phoneNumber).takeIf { it.isNotBlank() }

            val sp = prefs()
            if (sp != null) {
                val ids = sp.getStringSet(KEY_CONTACT_IDS, emptySet()) ?: emptySet()
                val phones = sp.getStringSet(KEY_PHONES, emptySet()) ?: emptySet()
                if (cleanId != null && (ids.contains(cleanId) || inMemoryContactIds.contains(cleanId))) {
                    return true
                }
                if (normPhone != null && (phones.contains(normPhone) || inMemoryPhones.contains(normPhone))) {
                    return true
                }
                return false
            }

            if (cleanId != null && inMemoryContactIds.contains(cleanId)) return true
            if (normPhone != null && inMemoryPhones.contains(normPhone)) return true
            return false
        }
    }

    fun snapshotContactIds(): Set<String> = synchronized(lock) {
        val sp = prefs()
        val persisted = sp?.getStringSet(KEY_CONTACT_IDS, emptySet()) ?: emptySet()
        Collections.unmodifiableSet(persisted + inMemoryContactIds)
    }

    fun snapshotNormalizedPhones(): Set<String> = synchronized(lock) {
        val sp = prefs()
        val persisted = sp?.getStringSet(KEY_PHONES, emptySet()) ?: emptySet()
        Collections.unmodifiableSet(persisted + inMemoryPhones)
    }

    fun clearAll() {
        synchronized(lock) {
            inMemoryContactIds.clear()
            inMemoryPhones.clear()
            prefs()?.edit()
                ?.remove(KEY_CONTACT_IDS)
                ?.remove(KEY_PHONES)
                ?.apply()
        }
    }
}
