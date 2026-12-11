package com.example.callog.telecom

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.net.FakeUri
import com.example.callog.data.local.dao.LeadMasterDao
import com.example.callog.data.local.dao.LeadStatusDao
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.data.provider.ContactRingtoneSyncManager
import com.example.callog.data.telecom.MediaStoreRingtoneExporter
import com.example.callog.domain.call.CallCapabilities
import com.example.callog.domain.call.CallDirection
import com.example.callog.domain.call.CallState
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.domain.model.Person
import com.example.callog.domain.repository.RingtoneRepository
import com.example.callog.domain.service.CallSessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ContactRingtoneSyncTest {

    private lateinit var fakeContext: Context
    private lateinit var fakeRingtoneRepo: FakeRingtoneRepository
    private lateinit var fakeLeadStatusDao: FakeLeadStatusDao
    private lateinit var fakeLeadMasterDao: FakeLeadMasterDao
    private lateinit var mediaStoreExporter: MediaStoreRingtoneExporter
    private lateinit var syncManager: ContactRingtoneSyncManager
    private lateinit var fakeRingtoneController: CallSessionManagerTest.FakeRingtoneController
    private lateinit var fakeDialerRoleManager: FakeDialerRoleManager
    private lateinit var fakePersonRepo: CallSessionManagerTest.FakePersonRepository
    private lateinit var fakeLeadRepo: CallSessionManagerTest.FakeLeadRepository
    private lateinit var callSessionManager: CallSessionManager

    private fun createFakeContext(): Context {
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = "com.example.callog"
            override fun startActivity(intent: Intent?) {}
            override fun getApplicationContext(): Context = this
        }
    }

    @Before
    fun setUp() {
        fakeContext = createFakeContext()
        fakeRingtoneRepo = FakeRingtoneRepository()
        fakeLeadStatusDao = FakeLeadStatusDao()
        fakeLeadMasterDao = FakeLeadMasterDao()

        mediaStoreExporter = MediaStoreRingtoneExporter(fakeContext, fakeRingtoneRepo)
        syncManager = ContactRingtoneSyncManager(fakeContext, mediaStoreExporter, fakeLeadStatusDao)

        fakeRingtoneController = CallSessionManagerTest.FakeRingtoneController(fakeContext)
        fakeDialerRoleManager = FakeDialerRoleManager(fakeContext, isDefault = false)

        fakePersonRepo = CallSessionManagerTest.FakePersonRepository()
        fakeLeadRepo = CallSessionManagerTest.FakeLeadRepository()
        val fakeCallRepo = CallSessionManagerTest.FakeCallRepository()
        val fakeSimRepo = CallSessionManagerTest.FakeSimRepository(fakeContext)
        val fakeAudioCtrl = com.example.callog.core.telecom.CallAudioController(fakeContext)
        val fakeProximityCtrl = com.example.callog.core.telecom.ProximityController(fakeContext)
        val fakeNotificationMgr = CallSessionManagerTest.FakeCallNotificationManager(fakeContext)
        val fakeHapticMgr = CallSessionManagerTest.FakeCallHapticManager(fakeContext)
        val fakeDtmfPlayer = CallSessionManagerTest.FakeDtmfTonePlayer()

        callSessionManager = CallSessionManager(
            context = fakeContext,
            personRepository = fakePersonRepo,
            leadRepository = fakeLeadRepo,
            callRepository = fakeCallRepo,
            simRepository = fakeSimRepo,
            ringtoneController = fakeRingtoneController,
            callAudioController = fakeAudioCtrl,
            proximityController = fakeProximityCtrl,
            notificationManager = fakeNotificationMgr,
            callHapticManager = fakeHapticMgr,
            dtmfTonePlayer = fakeDtmfPlayer,
            contactsProvider = com.example.callog.data.provider.ContactsProvider(fakeContext),
            dialerRoleManager = fakeDialerRoleManager,
            callRecordingController = CallSessionManagerTest.FakeCallRecordingController(),
            recordingRepository = CallSessionManagerTest.FakeRecordingRepository(),
            contactRingtoneSyncManager = syncManager,
            leadMasterDao = fakeLeadMasterDao,
            crmRepository = null
        )
    }

    // ─────────────────────────────────────────────────────────────
    // 1. Status Mapping Verification
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testLeadStatusResolution() = runBlocking {
        fakeLeadStatusDao.insertLeadStatus(LeadStatusEntity(id = 1L, name = "HOT"))
        fakeLeadStatusDao.insertLeadStatus(LeadStatusEntity(id = 2L, name = "WARM"))
        fakeLeadStatusDao.insertLeadStatus(LeadStatusEntity(id = 3L, name = "COLD"))

        assertEquals(LeadStatus.HOT, syncManager.resolveLeadStatus(1L, null))
        assertEquals(LeadStatus.WARM, syncManager.resolveLeadStatus(2L, null))
        assertEquals(LeadStatus.COLD, syncManager.resolveLeadStatus(3L, null))
        assertEquals(LeadStatus.UNKNOWN, syncManager.resolveLeadStatus(null, null))
    }

    // ─────────────────────────────────────────────────────────────
    // 2. MediaStore Exporter Fallback Logic
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testMediaStoreExporterReturnsDefaultWhenNoCustomFile() {
        val uri = mediaStoreExporter.getExportedRingtoneUri(LeadStatus.HOT)
        assertNotNull(uri)
        assertEquals(fakeRingtoneRepo.default(), uri)
    }

    // ─────────────────────────────────────────────────────────────
    // 3. Bug C1: Default Dialer Mode Plays Ringtone for Saved Contacts
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testDefaultDialerModePlaysRingtoneForSavedContacts() = runBlocking {
        fakeDialerRoleManager.isDefault = true

        val person = Person(
            id = "P201",
            displayName = "Ananya Roy",
            phoneNumbers = listOf(
                com.example.callog.domain.model.PhoneNumber("PN201", "P201", "+91 91234 56789", "9123456789")
            )
        )
        fakePersonRepo.people["9123456789"] = person
        fakePersonRepo.peopleById["P201"] = person

        callSessionManager.onTelecomCallAdded(
            callId = "call_saved_contact",
            rawNumber = "+91 91234 56789",
            telecomDisplayName = "Ananya Roy",
            direction = CallDirection.INCOMING,
            initialState = CallState.RINGING,
            capabilities = CallCapabilities(),
            accountHandleId = null,
            accountComponentName = null
        )

        kotlinx.coroutines.delay(100)

        assertTrue(
            "Default dialer mode must always play ringtone for saved contacts (Bug C1 fix)",
            fakeRingtoneController.started
        )
        assertEquals("call_saved_contact", fakeRingtoneController.lastCallId)
    }

    // ─────────────────────────────────────────────────────────────
    // 4. Bug C2: Default Dialer Mode Plays Ringtone for Unknown Non-CRM
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testDefaultDialerModePlaysRingtoneForUnknownNonCrmCaller() = runBlocking {
        fakeDialerRoleManager.isDefault = true

        callSessionManager.onTelecomCallAdded(
            callId = "call_unknown_non_crm",
            rawNumber = "+91 77777 88888",
            telecomDisplayName = "Unknown Stranger",
            direction = CallDirection.INCOMING,
            initialState = CallState.RINGING,
            capabilities = CallCapabilities(),
            accountHandleId = null,
            accountComponentName = null
        )

        kotlinx.coroutines.delay(100)

        assertTrue(
            "Default dialer mode must play default ringtone for unknown non-CRM callers (Bug C2 fix)",
            fakeRingtoneController.started
        )
        assertEquals("call_unknown_non_crm", fakeRingtoneController.lastCallId)
    }

    // ─────────────────────────────────────────────────────────────
    // 5. Bug C3: Companion Mode Silences In-App Audio for Live Calls
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testCompanionModeSilencesInAppAudioForLiveIncomingCalls() = runBlocking {
        fakeDialerRoleManager.isDefault = false

        // Seed LeadMaster in Room
        val leadEntity = LeadMasterEntity(
            id = 501L,
            leadName = "Vikram Patel",
            leadMobile = 9988776655.0,
            fkLeadStatus = 1L // HOT
        )
        fakeLeadMasterDao.insertLeadMaster(leadEntity)
        fakeLeadStatusDao.insertLeadStatus(LeadStatusEntity(id = 1L, name = "HOT"))

        callSessionManager.onTelecomCallAdded(
            callId = "call_crm_live",
            rawNumber = "+91 99887 76655",
            telecomDisplayName = "Vikram Patel",
            direction = CallDirection.INCOMING,
            initialState = CallState.RINGING,
            capabilities = CallCapabilities(),
            accountHandleId = null,
            accountComponentName = null
        )

        kotlinx.coroutines.delay(100)

        // Verifies companion mode suppresses in-app audio so OEM dialer rings natively with zero dual-ringing collision
        assertFalse(
            "Companion mode must NOT play in-app ringtone on live calls to prevent dual-ringing collision (Bug C3 fix)",
            fakeRingtoneController.started
        )
    }

    // ─────────────────────────────────────────────────────────────
    // 6. Simulated Calls Play In-App Ringtone in Both Modes
    // ─────────────────────────────────────────────────────────────
    @Test
    fun testSimulatedCallPlaysInAppRingtoneInBothModes() = runBlocking {
        // Mode 1: Companion mode (isDefault = false)
        fakeDialerRoleManager.isDefault = false
        callSessionManager.onTelecomCallAdded(
            callId = "sim_100",
            rawNumber = "+91 99999 11111",
            telecomDisplayName = "Simulated Demo Caller",
            direction = CallDirection.INCOMING,
            initialState = CallState.RINGING,
            capabilities = CallCapabilities(),
            accountHandleId = null,
            accountComponentName = null
        )
        kotlinx.coroutines.delay(100)
        assertTrue("Simulated calls must play in-app audio even in companion mode", fakeRingtoneController.started)

        // Mode 2: Default dialer mode (isDefault = true)
        fakeRingtoneController.started = false
        fakeDialerRoleManager.isDefault = true
        callSessionManager.onTelecomCallAdded(
            callId = "sim_101",
            rawNumber = "+91 99999 22222",
            telecomDisplayName = "Simulated Demo Caller 2",
            direction = CallDirection.INCOMING,
            initialState = CallState.RINGING,
            capabilities = CallCapabilities(),
            accountHandleId = null,
            accountComponentName = null
        )
        kotlinx.coroutines.delay(100)
        assertTrue("Simulated calls must play in-app audio in default dialer mode", fakeRingtoneController.started)
    }

    // ─────────────────────────────────────────────────────────────
    // Fakes
    // ─────────────────────────────────────────────────────────────
    class FakeDialerRoleManager(context: Context, var isDefault: Boolean = false) : com.example.callog.domain.service.DialerRoleManager(context) {
        override fun isRoleHeld(): Boolean = isDefault
    }

    class FakeRingtoneRepository : RingtoneRepository {
        var hotUri: Uri? = null
        var warmUri: Uri? = null
        var coldUri: Uri? = null
        var defaultUri: Uri = FakeUri("content://media/internal/audio/media/default")

        override fun hotLead(): Uri? = hotUri
        override fun warmLead(): Uri? = warmUri
        override fun coldLead(): Uri? = coldUri
        override fun newLead(): Uri? = null
        override fun customer(): Uri? = null
        override fun personSpecific(personId: String): Uri? = null
        override fun default(): Uri = defaultUri

        override fun setRingtoneForPerson(personId: String, uri: Uri?) {}
        override fun setRingtoneForLeadHot(uri: Uri?) { hotUri = uri }
        override fun setRingtoneForLeadWarm(uri: Uri?) { warmUri = uri }
        override fun setRingtoneForLeadCold(uri: Uri?) { coldUri = uri }
        override fun setRingtoneForCustomer(uri: Uri?) {}
    }

    class FakeLeadStatusDao : LeadStatusDao {
        val statuses = mutableListOf<LeadStatusEntity>()

        override suspend fun insertLeadStatus(status: LeadStatusEntity) { statuses.add(status) }
        override suspend fun insertLeadStatuses(statuses: List<LeadStatusEntity>) { this.statuses.addAll(statuses) }
        override fun getAllLeadStatusesFlow(): Flow<List<LeadStatusEntity>> = flowOf(statuses)
        override suspend fun getAllLeadStatuses(): List<LeadStatusEntity> = statuses
        override suspend fun clearAll() { statuses.clear() }
    }

    class FakeLeadMasterDao : LeadMasterDao {
        val leads = mutableListOf<LeadMasterEntity>()

        override suspend fun insertLeadMaster(lead: LeadMasterEntity) { leads.add(lead) }
        override suspend fun insertLeadsMaster(leads: List<LeadMasterEntity>) { this.leads.addAll(leads) }
        override suspend fun updateLeadMaster(lead: LeadMasterEntity) {
            leads.removeAll { it.id == lead.id }
            leads.add(lead)
        }
        override suspend fun getLeadMasterById(id: Long): LeadMasterEntity? = leads.find { it.id == id }
        override fun getLeadMasterByIdFlow(id: Long): Flow<LeadMasterEntity?> = flowOf(leads.find { it.id == id })
        override fun getAllLeadsMasterFlow(): Flow<List<LeadMasterEntity>> = flowOf(leads)
        override fun getLeadsMasterForOwnerFlow(userId: String): Flow<List<LeadMasterEntity>> = flowOf(
            leads.filter {
                it.fkSalesOwner?.equals(userId, ignoreCase = true) == true ||
                    it.fkPresalesOwner?.equals(userId, ignoreCase = true) == true
            }
        )
        override suspend fun getAllLeadsMaster(): List<LeadMasterEntity> = leads
        override fun getLeadsMasterByStageFlow(stageId: Long): Flow<List<LeadMasterEntity>> = flowOf(leads.filter { it.fkLeadStage == stageId })
        override suspend fun getLeadsMasterByStage(stageId: Long): List<LeadMasterEntity> = leads.filter { it.fkLeadStage == stageId }
        override suspend fun updateLeadStage(id: Long, newStageId: Long, updatedAt: String, syncStatus: String) {}
        override suspend fun getPendingLeadsMaster(): List<LeadMasterEntity> = leads.filter { it.syncStatus != "SYNCED" }
        override suspend fun updateLeadStatus(id: Long, newStatusId: Long, updatedAt: String, syncStatus: String) {}
        override suspend fun updateLeadNextAction(id: Long, nextActionId: Long?, nextActionAt: String?, updatedAt: String, syncStatus: String) {}
        override suspend fun updateLeadMilestones(id: Long, requirementCaptured: Boolean?, requirementCapturedAt: String?, optionsShared: Boolean?, optionsSharedAt: String?, visitScheduledAt: String?, visitStatus: Boolean?, updatedAt: String, syncStatus: String) {}
        override suspend fun updateLeadOwners(id: Long, presalesOwnerId: String?, salesOwnerId: String?, updatedAt: String, syncStatus: String) {}
        override suspend fun updateTouchpoints(id: Long, lastCallAt: String?, lastWaAt: String?, updatedAt: String, syncStatus: String) {}
        override suspend fun markSynced(id: Long) {}
        override suspend fun getLeadMasterByMobile(mobile: Double): LeadMasterEntity? = leads.find { it.leadMobile == mobile }
        override suspend fun getLeadMasterByNormalizedMobile(normalized: String): LeadMasterEntity? = leads.find { it.normalizedMobile == normalized }
        override fun getLeadMasterByNormalizedMobileFlow(normalized: String): Flow<LeadMasterEntity?> = flowOf(leads.find { it.normalizedMobile == normalized })
        override suspend fun searchLeadsMaster(escapedQuery: String, limit: Int): List<LeadMasterEntity> = leads.take(limit)
        override suspend fun searchLeadsMasterForOwner(userId: String, escapedQuery: String, limit: Int): List<LeadMasterEntity> =
            leads.filter {
                it.fkSalesOwner?.equals(userId, ignoreCase = true) == true ||
                    it.fkPresalesOwner?.equals(userId, ignoreCase = true) == true
            }.take(limit)
        override suspend fun getSyncedLeadIds(): List<Long> =
            leads.filter { it.syncStatus == "SYNCED" && !it.isLocalOnly }.map { it.id }
        override suspend fun deleteLeadsByIds(ids: List<Long>) {
            val idSet = ids.toSet()
            leads.removeAll { it.id in idSet }
        }
        override suspend fun getSyncCursor(entityType: String): com.example.callog.data.local.entity.SyncCursorEntity? = null
        override suspend fun upsertSyncCursor(cursor: com.example.callog.data.local.entity.SyncCursorEntity) {}
        override suspend fun deleteSyncCursor(entityType: String) {}
        override suspend fun deleteLeadMaster(id: Long) { leads.removeAll { it.id == id } }
        override suspend fun clearAll() { leads.clear() }
    }
}
