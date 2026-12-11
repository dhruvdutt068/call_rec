package com.example.callog.telecom

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.example.callog.data.provider.ContactRingtoneSyncManager
import com.example.callog.data.provider.ManualRingtoneOverrideStore
import com.example.callog.data.telecom.MediaStoreRingtoneExporter
import com.example.callog.domain.coordinator.ContactRingtoneCoordinator
import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.repository.ContactRingtoneRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ManualRingtoneOverrideTest {

    @Test
    fun overrideStoreMatchesByContactIdAndNormalizedPhoneVariants() {
        val store = ManualRingtoneOverrideStore()

        store.markManualOverride(
            contactId = "42",
            phoneNumbers = listOf("+91 98765-43210")
        )

        assertTrue(store.isManuallyOverridden(contactId = "42", phoneNumber = null))
        assertTrue(store.isManuallyOverridden(contactId = null, phoneNumber = "9876543210"))
        assertTrue(store.isManuallyOverridden(contactId = "999", phoneNumber = "09876543210"))
        assertFalse(store.isManuallyOverridden(contactId = "999", phoneNumber = "9999988888"))

        store.clearManualOverride(
            contactId = "42",
            phoneNumbers = listOf("9876543210")
        )

        assertFalse(store.isManuallyOverridden(contactId = "42", phoneNumber = null))
        assertFalse(store.isManuallyOverridden(contactId = null, phoneNumber = "+91 98765 43210"))
    }

    @Test
    fun coordinatorAutoCreatesContactRecordsOverrideAndClearsOnReset() = runBlocking {
        val repo = FakeContactRingtoneRepository()
        val store = ManualRingtoneOverrideStore()
        val coordinator = ContactRingtoneCoordinator(repo, store)

        val assignResult = coordinator.assignRingtoneForContactOrPhone(
            existingContactId = null,
            displayName = "Priya Sharma",
            phoneNumbers = listOf("+91 91234 56789"),
            ringtoneUriString = "content://media/external/audio/media/77"
        )

        assertTrue(assignResult is ContactOperationResult.Success)
        val success = assignResult as ContactOperationResult.Success
        assertEquals("created_1", success.contactId)
        assertEquals("content://media/external/audio/media/77", repo.storedRingtones["created_1"])
        assertTrue(store.isManuallyOverridden("created_1", "9123456789"))

        val resetResult = coordinator.resetToDefault(
            contactId = "created_1",
            phoneNumbers = listOf("+91 91234 56789")
        )
        assertTrue(resetResult is ContactOperationResult.Success)
        assertNull(repo.storedRingtones["created_1"])
        assertFalse(store.isManuallyOverridden("created_1", "9123456789"))
    }

    @Test
    fun syncManagerRespectsManualOverrideFlag() {
        val fakeContext: Context = object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.example.callog"
            override fun startActivity(intent: Intent?) {}
            override fun getApplicationContext(): Context = this
        }
        val fakeRingtoneRepo = ContactRingtoneSyncTest.FakeRingtoneRepository()
        val exporter = MediaStoreRingtoneExporter(fakeContext, fakeRingtoneRepo)
        val dao = ContactRingtoneSyncTest.FakeLeadStatusDao()
        val store = ManualRingtoneOverrideStore()

        val syncManager = ContactRingtoneSyncManager(
            context = fakeContext,
            mediaStoreRingtoneExporter = exporter,
            leadStatusDao = dao,
            manualOverrideStore = store
        )

        assertFalse(syncManager.shouldPreserveManualOverride("101", "+91 99887 76655"))

        store.markManualOverride("101", listOf("+91 99887 76655"))
        assertTrue(syncManager.shouldPreserveManualOverride("101", "9988776655"))
        assertTrue(syncManager.shouldPreserveManualOverride(null, "919988776655"))

        store.clearManualOverride("101", listOf("9988776655"))
        assertFalse(syncManager.shouldPreserveManualOverride("101", "9988776655"))
    }

    private class FakeContactRingtoneRepository : ContactRingtoneRepository {
        val contactsByPhone = mutableMapOf<String, String>()
        val existingContactIds = mutableSetOf<String>()
        val storedRingtones = mutableMapOf<String, String?>()
        private var nextId = 1

        override suspend fun checkContactExists(contactId: String): Boolean =
            existingContactIds.contains(contactId)

        override suspend fun validateRingtoneUri(uriString: String): Boolean =
            uriString.isNotBlank()

        override suspend fun resolveRingtoneTitle(uriString: String?): String =
            if (uriString.isNullOrBlank()) "System Default" else "Custom Tone"

        override suspend fun persistUriPermission(uriString: String) {}

        override suspend fun importAudioAsMediaStoreRingtone(sourceUriString: String): String =
            sourceUriString

        override suspend fun updateCustomRingtoneRaw(contactId: String, ringtoneUriString: String?): Int {
            if (!existingContactIds.contains(contactId)) return 0
            storedRingtones[contactId] = ringtoneUriString
            return 1
        }

        override suspend fun queryStoredRingtone(contactId: String): String? =
            storedRingtones[contactId]

        override suspend fun setCustomRingtone(contactId: String, ringtoneUriString: String): ContactOperationResult {
            storedRingtones[contactId] = ringtoneUriString
            return ContactOperationResult.Success(contactId, ringtoneUriString, "OK")
        }

        override suspend fun resetToDefaultRingtone(contactId: String): ContactOperationResult {
            storedRingtones[contactId] = null
            return ContactOperationResult.Success(contactId, null, "Reset")
        }

        override suspend fun findContactIdByPhone(phoneNumber: String): String? =
            contactsByPhone[phoneNumber]

        override suspend fun ensureContactExistsForPhone(
            displayName: String,
            phoneNumber: String
        ): ContactOperationResult {
            val id = contactsByPhone.getOrPut(phoneNumber) { "created_${nextId++}" }
            existingContactIds.add(id)
            return ContactOperationResult.Success(id, null, "Created")
        }

        override suspend fun queryAllCustomRingtones(): Map<String, String> =
            storedRingtones.filterValues { !it.isNullOrBlank() }.mapValues { it.value!! }
    }
}
