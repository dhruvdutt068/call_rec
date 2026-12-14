package com.example.callog.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.data.local.dao.ReminderWithCall
import com.example.callog.data.local.dao.SalesCallDao
import com.example.callog.data.local.entity.ReminderEntity
import com.example.callog.data.local.entity.SalesCallEntity
import com.example.callog.data.provider.ContactDto
import com.example.callog.domain.model.CallLogEntry
import com.example.callog.data.remote.SupabaseService
import com.example.callog.domain.repository.CallRepository
import com.example.callog.domain.repository.FirestoreRepository
import com.example.callog.domain.usecase.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

import com.example.callog.data.local.entity.RecordingEntity
import com.example.callog.data.local.entity.RecordingLogEntity
import com.example.callog.data.local.dao.RecordingLogDao
import com.example.callog.data.local.entity.SyncLogEntity
import com.example.callog.data.local.dao.SyncLogDao
import com.example.callog.domain.service.SyncManager
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.presentation.components.CrmUpdateFeedback

@HiltViewModel
class CallViewModel @Inject constructor(
    private val getCallLogsUseCase: GetCallLogsUseCase,
    private val syncCallLogsUseCase: SyncCallLogsUseCase,
    private val syncPendingCallsUseCase: SyncPendingCallsUseCase,
    private val updateCallNotesUseCase: UpdateCallNotesUseCase,
    private val updateCallTagsUseCase: UpdateCallTagsUseCase,
    private val toggleCallFavoriteUseCase: ToggleCallFavoriteUseCase,
    private val deleteCallUseCase: DeleteCallUseCase,
    private val getPendingRemindersUseCase: GetPendingRemindersUseCase,
    private val addReminderUseCase: AddReminderUseCase,
    private val completeReminderUseCase: CompleteReminderUseCase,
    private val deleteReminderUseCase: DeleteReminderUseCase,
    private val clearAllDataUseCase: ClearAllDataUseCase,
    private val repository: CallRepository, // For direct contacts lookup
    private val firestoreRepository: FirestoreRepository,
    private val recordingRepository: com.example.callog.domain.repository.RecordingRepository,
    private val syncManager: SyncManager,
    private val salesCallDao: SalesCallDao,
    private val syncLogDao: SyncLogDao,
    private val recordingLogDao: RecordingLogDao,
    private val simManager: com.example.callog.data.provider.SimManager,
    private val supabaseService: SupabaseService,
    private val personRepository: com.example.callog.domain.repository.PersonRepository,
    private val conversationRepository: com.example.callog.domain.repository.ConversationRepository,
    private val callSessionManager: com.example.callog.domain.service.CallSessionManager,
    private val authRepository: com.example.callog.domain.repository.AuthRepository,
    private val leadMasterRepository: com.example.callog.domain.repository.LeadMasterRepository,
    private val postCallPreferences: com.example.callog.core.config.PostCallPreferences,
    private val crmNotificationPreferences: com.example.callog.core.config.CrmNotificationPreferences,
    private val crmReminderScheduler: com.example.callog.core.notification.CrmReminderScheduler,
    private val crmSessionDao: com.example.callog.data.local.dao.CrmSessionDao
) : ViewModel() {

    val activeCallSession: StateFlow<com.example.callog.domain.call.CallSessionState?> = callSessionManager.activeCallSession
    val callSessions: StateFlow<List<com.example.callog.domain.call.CallSessionState>> = callSessionManager.callSessions

    private val _pendingNavigationKey = kotlinx.coroutines.flow.MutableStateFlow<com.example.callog.presentation.navigation3.Nav3Key?>(null)
    val pendingNavigationKey: StateFlow<com.example.callog.presentation.navigation3.Nav3Key?> = _pendingNavigationKey.asStateFlow()

    private val _crmUpdateFeedback = MutableSharedFlow<CrmUpdateFeedback>(extraBufferCapacity = 4)
    val crmUpdateFeedback: SharedFlow<CrmUpdateFeedback> = _crmUpdateFeedback.asSharedFlow()

    val postCallCrmEnabled: StateFlow<Boolean> = postCallPreferences.isEnabledFlow

    fun setPostCallCrmEnabled(enabled: Boolean) {
        postCallPreferences.setPostCallCrmEnabled(enabled)
    }

    val crmNotificationSettings: StateFlow<com.example.callog.core.config.CrmNotificationSettings> =
        crmNotificationPreferences.settingsFlow

    fun setMeetingRemindersEnabled(enabled: Boolean) {
        crmNotificationPreferences.setMeetingRemindersEnabled(enabled)
        refreshCrmReminders()
    }

    fun setTaskRemindersEnabled(enabled: Boolean) {
        crmNotificationPreferences.setTaskRemindersEnabled(enabled)
        refreshCrmReminders()
    }

    fun setNewAssignmentAlertsEnabled(enabled: Boolean) {
        crmNotificationPreferences.setNewAssignmentAlertsEnabled(enabled)
    }

    fun setReminderLeadTimeMinutes(minutes: Int) {
        crmNotificationPreferences.setLeadTimeMinutes(minutes)
        refreshCrmReminders()
    }

    fun canScheduleExactAlarms(): Boolean = crmReminderScheduler.canScheduleExactAlarms()

    fun refreshCrmReminders() {
        viewModelScope.launch {
            runCatching {
                crmReminderScheduler.reconcileAllReminders(emitNewAssignmentAlerts = false)
            }
        }
    }

    fun handleDeepLink(uri: android.net.Uri?) {
        if (uri == null) return
        val navKey = com.example.callog.presentation.navigation3.Nav3DeepLinkHandler.parseUri(uri)
        if (navKey != null) {
            _pendingNavigationKey.value = navKey
        }
    }

    fun setPendingNavigationKey(key: com.example.callog.presentation.navigation3.Nav3Key?) {
        _pendingNavigationKey.value = key
    }

    fun consumePendingNavigationKey(): com.example.callog.presentation.navigation3.Nav3Key? {
        val key = _pendingNavigationKey.value
        _pendingNavigationKey.value = null
        return key
    }

    fun disconnectActiveCall(callId: String? = null) {
        val targetId = callId ?: activeCallSession.value?.callId
        if (targetId != null) {
            callSessionManager.executeAction(com.example.callog.domain.call.CallAction.Disconnect(targetId))
        }
    }

    fun swapCalls() {
        callSessionManager.executeAction(com.example.callog.domain.call.CallAction.SwapCalls)
    }

    fun mergeCalls(callId1: String, callId2: String) {
        callSessionManager.executeAction(com.example.callog.domain.call.CallAction.MergeCalls(callId1, callId2))
    }

    fun startOutgoingCall(number: String, simSlot: Int = 0) {
        callSessionManager.startOutgoingCall(number, simSlot)
    }

    /**
     * Unified call initiation point for the entire application.
     * Hands off directly to the native device Call UI via TelecomManager.placeCall (never launches
     * our custom InCallActivity and never triggers an app chooser) so OEM 2-way call recording
     * works reliably, while recording the CRM call touchpoint in background.
     */
    fun initiateCall(context: android.content.Context, number: String, simSlot: Int = 0) {
        if (number.isBlank()) return
        val cleanNumber = number.trim()
        val uri = android.net.Uri.fromParts("tel", cleanNumber, null)

        // Record CRM lead call touchpoint asynchronously without blocking native dialer launch
        viewModelScope.launch {
            runCatching {
                leadMasterRepository.recordCallTouchpoint(cleanNumber, java.time.Instant.now().toString())
            }
        }

        val telecomManager = context.getSystemService(android.content.Context.TELECOM_SERVICE) as? android.telecom.TelecomManager
        val systemDialerPkg = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            telecomManager?.systemDialerPackage?.takeIf { it.isNotBlank() && it != context.packageName }
        } else null
        val selectedSim = _activeSims.value.getOrNull(simSlot)

        val hasCallPermission = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.CALL_PHONE
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (hasCallPermission) {
            // 1. Primary path: TelecomManager.placeCall goes straight to Android Telecom & native device Call UI (no chooser)
            if (telecomManager != null) {
                try {
                    val extras = android.os.Bundle().apply {
                        selectedSim?.let { sim ->
                            putInt("subscription_id", sim.subscriptionId)
                            putInt("android.telephony.extra.SUBSCRIPTION_INDEX", sim.subscriptionId)
                            putInt("com.android.phone.extra.slot", sim.slotIndex)
                            putInt("simSlot", sim.slotIndex)
                        }
                    }
                    telecomManager.placeCall(uri, extras)
                    return
                } catch (e: Exception) {
                    DeveloperLogger.warning("CallViewModel", "TelecomManager.placeCall failed (${e.message}), trying targeted ACTION_CALL")
                }
            }

            // 2. Fallback: ACTION_CALL explicitly targeted at system telecom package so chooser never appears
            try {
                val baseIntent = android.content.Intent(android.content.Intent.ACTION_CALL, uri)
                val targetPkg = context.packageManager.queryIntentActivities(baseIntent, 0)
                    .map { it.activityInfo.packageName }
                    .firstOrNull { it != context.packageName }
                    ?: "com.android.server.telecom"
                val callIntent = android.content.Intent(android.content.Intent.ACTION_CALL, uri).apply {
                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    setPackage(targetPkg)
                }
                context.startActivity(callIntent)
                return
            } catch (e: Exception) {
                DeveloperLogger.warning("CallViewModel", "Targeted ACTION_CALL failed (${e.message}), falling back to native ACTION_DIAL")
            }
        }

        // 3. Permission-less fallback: open native system dialer pre-filled (explicitly excluding our own app)
        try {
            val baseDial = android.content.Intent(android.content.Intent.ACTION_DIAL, uri)
            val dialPkg = systemDialerPkg ?: context.packageManager.queryIntentActivities(baseDial, 0)
                .map { it.activityInfo.packageName }
                .firstOrNull { it != context.packageName }
            val dialIntent = android.content.Intent(android.content.Intent.ACTION_DIAL, uri).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                if (dialPkg != null) setPackage(dialPkg)
            }
            context.startActivity(dialIntent)
        } catch (e: Exception) {
            try {
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_DIAL, uri).apply {
                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                )
            } catch (err: Exception) {
                DeveloperLogger.error("CallViewModel", "Failed to launch native device dialer: ${err.message}")
            }
        }
    }

    val recordingLogs: StateFlow<List<RecordingLogEntity>> = recordingLogDao.getAllLogsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recordingsFlow: StateFlow<List<RecordingEntity>> = recordingRepository.getAllRecordingsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncLogs: StateFlow<List<SyncLogEntity>> = syncLogDao.getAllLogsFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allSalesCalls: StateFlow<List<SalesCallEntity>> = salesCallDao.getAllSalesCalls()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearSyncLogs() {
        viewModelScope.launch {
            syncLogDao.clearLogs()
        }
    }

    fun forceLogsCleanup() {
        viewModelScope.launch {
            val cutoff = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000)
            syncLogDao.deleteLogsOlderThan(cutoff)
            syncLogDao.trimLogs(300)
        }
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _callTypeFilter = MutableStateFlow<String?>("ALL") // "ALL", "INCOMING", "OUTGOING", "MISSED", "REJECTED", "RECORDED"
    val callTypeFilter = _callTypeFilter.asStateFlow()

    private val _sortBy = MutableStateFlow("NEWEST") // "NEWEST", "OLDEST", "LONGEST", "SHORTEST"
    val sortBy = _sortBy.asStateFlow()

    val isSyncing: StateFlow<Boolean> = syncManager.isSyncing
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val syncProgress: StateFlow<String?> = syncManager.syncProgress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun cancelActiveSync() {
        viewModelScope.launch {
            syncManager.cancelAllSync()
            DeveloperLogger.warning("SYNC_CANCELLED", "Active synchronization cancelled by developer.")
        }
    }

    private val _contacts = MutableStateFlow<List<ContactDto>>(emptyList())
    val contacts = _contacts.asStateFlow()

    private val _contactsSyncStatus = MutableStateFlow<String?>("IDLE") // "IDLE", "SYNCING", "SUCCESS", "ERROR:<msg>"
    val contactsSyncStatus = _contactsSyncStatus.asStateFlow()

    private val _supabaseConnectionStatus = MutableStateFlow<String?>(null) // null/idle, "TESTING", "SUCCESS", "FAILED:<error>"
    val supabaseConnectionStatus = _supabaseConnectionStatus.asStateFlow()

    private val _devicePhoneNumber = MutableStateFlow("")
    val devicePhoneNumber = _devicePhoneNumber.asStateFlow()

    private val _deviceOwnerName = MutableStateFlow("")
    val deviceOwnerName = _deviceOwnerName.asStateFlow()

    private val _customRecordingPath = MutableStateFlow("")
    val customRecordingPath = _customRecordingPath.asStateFlow()

    private val _isDeveloperModeActive = MutableStateFlow(DeveloperLogger.isDeveloperModeEnabled)
    val isDeveloperModeActive = _isDeveloperModeActive.asStateFlow()

    private var autoLockJob: Job? = null
    private val _autoLockTimeoutMinutes = MutableStateFlow(5)
    val autoLockTimeoutMinutes = _autoLockTimeoutMinutes.asStateFlow()

    private val _lastActivityTimestamp = MutableStateFlow(System.currentTimeMillis())
    val lastActivityTimestamp = _lastActivityTimestamp.asStateFlow()

    fun setAutoLockTimeoutMinutes(minutes: Int) {
        _autoLockTimeoutMinutes.value = minutes.coerceIn(1, 60)
        if (_isDeveloperModeActive.value) {
            restartAutoLockTimer()
        }
    }

    fun recordDeveloperActivity() {
        _lastActivityTimestamp.value = System.currentTimeMillis()
        if (_isDeveloperModeActive.value) {
            restartAutoLockTimer()
        }
    }

    private fun restartAutoLockTimer() {
        autoLockJob?.cancel()
        val timeoutMs = _autoLockTimeoutMinutes.value * 60 * 1000L
        autoLockJob = viewModelScope.launch {
            delay(timeoutMs)
            setDeveloperModeActive(false)
            DeveloperLogger.info("AUTH", "Preferences and developer tools automatically locked after ${_autoLockTimeoutMinutes.value} minutes of inactivity.")
        }
    }

    fun setDeveloperModeActive(active: Boolean) {
        DeveloperLogger.isDeveloperModeEnabled = active
        _isDeveloperModeActive.value = active
        if (active) {
            _lastActivityTimestamp.value = System.currentTimeMillis()
            restartAutoLockTimer()
        } else {
            autoLockJob?.cancel()
            autoLockJob = null
        }
    }

    private val _connectionStatus = MutableStateFlow<String?>(null) // null/idle, "TESTING", "SUCCESS", "FAILED:<error>"
    val connectionStatus = _connectionStatus.asStateFlow()

    val lastUploadError: StateFlow<String?> = firestoreRepository.getLastUploadError()

    // Combined reactive flow of calls matching current search, filters, and sort configurations
    @OptIn(ExperimentalCoroutinesApi::class)
    val callLogs: StateFlow<List<CallLogEntry>> = combine(
        _searchQuery,
        _callTypeFilter,
        _sortBy
    ) { query, type, sort ->
        val apiType = if (type == "ALL") null else type
        Triple(query, apiType, sort)
    }.flatMapLatest { (query, type, sort) ->
        getCallLogsUseCase(
            searchQuery = query,
            callTypeFilter = type,
            favoriteFilter = false,
            sortBy = sort
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Favorites logs
    val favoriteLogs: StateFlow<List<CallLogEntry>> = getCallLogsUseCase(favoriteFilter = true)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Upcoming / pending reminders
    val pendingReminders: StateFlow<List<ReminderWithCall>> = getPendingRemindersUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // SIM State Flows
    private val _activeSims = MutableStateFlow<List<com.example.callog.data.provider.SimInfo>>(emptyList())
    val activeSims = _activeSims.asStateFlow()

    private val _selectedSimId = MutableStateFlow(android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    val selectedSimId = _selectedSimId.asStateFlow()

    private val _selectedSimSlot = MutableStateFlow(-1)
    val selectedSimSlot = _selectedSimSlot.asStateFlow()

    private val _selectedSimCarrier = MutableStateFlow("")
    val selectedSimCarrier = _selectedSimCarrier.asStateFlow()

    private val _selectedSimDisplayName = MutableStateFlow("")
    val selectedSimDisplayName = _selectedSimDisplayName.asStateFlow()

    private val _selectedSimPhoneNumber = MutableStateFlow("")
    val selectedSimPhoneNumber = _selectedSimPhoneNumber.asStateFlow()

    private val _detectionMethod = MutableStateFlow("MANUAL")
    val detectionMethod = _detectionMethod.asStateFlow()

    private val _isSimChangeRequired = MutableStateFlow(false)
    val isSimChangeRequired = _isSimChangeRequired.asStateFlow()

    private val _isMappingSupported = MutableStateFlow(false)
    val isMappingSupported = _isMappingSupported.asStateFlow()

    init {
        loadContacts()
        loadDeviceConfig()
        if (authRepository.isAuthenticated()) {
            syncLogs()
            populateSalesCalls()
        }
        loadSimConfigurations()
    }

    fun loadSimConfigurations() {
        viewModelScope.launch {
            if (simManager.hasPermission()) {
                simManager.checkSimChanges()
                simManager.checkPhoneAccountMappingSupport()
                
                _activeSims.value = simManager.getActiveSims()
                _selectedSimId.value = simManager.getSelectedSubscriptionId()
                _selectedSimSlot.value = simManager.getSelectedSlotIndex()
                _selectedSimCarrier.value = simManager.getSelectedCarrierName()
                _selectedSimDisplayName.value = simManager.getSelectedDisplayName()
                _selectedSimPhoneNumber.value = simManager.getSelectedPhoneNumber()
                _detectionMethod.value = simManager.getDetectionMethod()
                _isMappingSupported.value = simManager.isMappingSupported()

                val hasSims = _activeSims.value.isNotEmpty()
                val isNotConfigured = _selectedSimId.value == android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
                val isSuspended = simManager.isSyncSuspendedDueToSimChange()
                
                // The setup wizard is mandatory if there is any SIM card present and it is not configured yet
                _isSimChangeRequired.value = isSuspended || (hasSims && isNotConfigured)
            } else {
                _isSimChangeRequired.value = false
            }
        }
    }

    fun saveBusinessSim(sim: com.example.callog.data.provider.SimInfo) {
        simManager.saveSelectedSim(sim)
        _selectedSimId.value = sim.subscriptionId
        _selectedSimSlot.value = sim.slotIndex
        _selectedSimCarrier.value = sim.carrierName
        _selectedSimDisplayName.value = sim.displayName
        _selectedSimPhoneNumber.value = sim.phoneNumber
        _isSimChangeRequired.value = false
        // Trigger immediate sync
        syncLogs()
    }

    fun saveSyncAll() {
        simManager.setDetectionMethod("SYNC_ALL")
        simManager.clearSimChangeSuspension()
        _detectionMethod.value = "SYNC_ALL"
        _isSimChangeRequired.value = false
        syncLogs()
    }

    fun saveDetectionMethod(method: String) {
        simManager.setDetectionMethod(method)
        _detectionMethod.value = method
        loadSimConfigurations()
    }

    fun dismissSimChangeRequired() {
        simManager.clearSimChangeSuspension()
        _isSimChangeRequired.value = false
    }

    fun triggerSimCapabilityCheck() {
        viewModelScope.launch {
            val supported = simManager.checkPhoneAccountMappingSupport()
            _isMappingSupported.value = supported
        }
    }

    fun refreshDeviceConfig() {
        loadDeviceConfig()
    }

    private fun loadDeviceConfig() {
        _devicePhoneNumber.value = firestoreRepository.getDevicePhoneNumber()
        _deviceOwnerName.value = firestoreRepository.getDeviceOwnerName()
        _customRecordingPath.value = firestoreRepository.getCustomRecordingPath()
    }

    /**
     * Populates the sales_calls table from the existing local calls DB.
     * Runs immediately on ViewModel init — no network required.
     * Only inserts rows that don't already exist (checked by callId uniqueness).
     */
    fun populateSalesCalls() {
        viewModelScope.launch {
            val authUserId = (authRepository.authState.value as? com.example.callog.domain.model.AuthSessionState.Authenticated)
                ?.userId
                ?.takeIf { it.isNotBlank() }
                ?: return@launch
            val session = crmSessionDao.current()
                ?.takeIf { it.enabled && it.userId == authUserId }
                ?: return@launch

            val salespersonPhoneRaw = firestoreRepository.getDevicePhoneNumber().trim()
            if (salespersonPhoneRaw.isBlank()) return@launch
            val salespersonName = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val salespersonPhone = com.example.callog.data.repository.FirestoreRepositoryImpl.normalizePhoneNumber(salespersonPhoneRaw)
            val cutoffMillis = firestoreRepository.getSalesCallsCutoffMillis()
            val allCalls = repository.getAllCallsSnapshot()
            for (call in allCalls) {
                if (cutoffMillis > 0L && call.timestamp < cutoffMillis) continue
                val existing = salesCallDao.getSalesCallBySalespersonAndCallId(salespersonPhone, call.id)
                if (existing == null) {
                    salesCallDao.insertSalesCall(
                        SalesCallEntity(
                            salespersonPhone = salespersonPhone,
                            salespersonName  = salespersonName,
                            buyerPhone       = call.number,
                            buyerName        = call.name,
                            callType         = call.callType,
                            callId           = call.id,
                            duration         = call.duration,
                            personId         = call.personId,
                            createdAt        = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                                timeZone = java.util.TimeZone.getTimeZone("UTC")
                            }.format(java.util.Date(call.timestamp)),
                            syncStatus       = "PENDING",
                            tenantId         = session.tenantId,
                            isRemoteOnly     = false
                        )
                    )
                } else if (!existing.isRemoteOnly && existing.syncStatus != "SIMULATED" &&
                    (existing.duration != call.duration || existing.buyerName != call.name || existing.personId != call.personId || existing.callType != call.callType)
                ) {
                    salesCallDao.insertSalesCall(
                        existing.copy(
                            salespersonPhone = salespersonPhone,
                            duration = call.duration,
                            buyerName = call.name,
                            personId = call.personId ?: existing.personId,
                            callType = call.callType,
                            tenantId = session.tenantId,
                            syncStatus = "PENDING"
                        )
                    )
                }
            }
        }
    }

    fun saveDevicePhoneNumber(number: String) {
        firestoreRepository.saveDevicePhoneNumber(number)
        _devicePhoneNumber.value = number
        populateSalesCalls()  // backfill existing calls now that device is identified
    }

    fun saveDeviceOwnerName(name: String) {
        firestoreRepository.saveDeviceOwnerName(name)
        _deviceOwnerName.value = name
        populateSalesCalls()
    }

    fun saveCustomRecordingPath(path: String) {
        firestoreRepository.saveCustomRecordingPath(path)
        _customRecordingPath.value = path
    }
    fun testFirebaseConnection() {
        viewModelScope.launch {
            _connectionStatus.value = "TESTING"
            val result = firestoreRepository.testFirebaseConnection()
            if (result.isSuccess) {
                _connectionStatus.value = "SUCCESS"
            } else {
                val errorMsg = result.exceptionOrNull()?.message ?: "Unknown error"
                _connectionStatus.value = "FAILED:$errorMsg"
            }
        }
    }

    fun testDefaultSupabaseConnection() {
        viewModelScope.launch {
            _supabaseConnectionStatus.value = "TESTING"
            val result = supabaseService.testSupabaseConnection()
            if (result.isSuccess) {
                _supabaseConnectionStatus.value = "SUCCESS"
            } else {
                val errorMsg = result.exceptionOrNull()?.message ?: "Unknown error"
                _supabaseConnectionStatus.value = "FAILED:$errorMsg"
            }
        }
    }

    fun syncLogs() {
        viewModelScope.launch {
            loadContacts()
            syncManager.startSync()
        }
    }

    fun forceReSync() {
        viewModelScope.launch {
            loadContacts()
            salesCallDao.resetSyncStatus()
            syncManager.forceResetAndSync()
        }
    }

    private fun loadContacts() {
        viewModelScope.launch {
            // 1. Immediately load local Room cached People + device contacts for instant display
            updateCombinedContacts()

            // 2. Fetch latest from Supabase global repo in background (only if authenticated)
            if (authRepository.isAuthenticated()) {
                refreshGlobalContacts()
            }
        }
    }

    private suspend fun updateCombinedContacts() {
        val people = personRepository.getAllPeople()
        val deviceContacts = repository.getContacts()

        val peopleDtos = people.map { person ->
            val phoneList = person.phoneNumbers.map { it.phoneNumber }.ifEmpty {
                person.aliases.map { it.phoneNumber }.distinct()
            }
            val cleanName = person.displayName.trim().let {
                if (it.isBlank() || it == ".") {
                    person.companyName?.trim()?.ifBlank { null }
                        ?: phoneList.firstOrNull()
                        ?: "Cloud Contact ${person.id.takeLast(4)}"
                } else it
            }
            ContactDto(
                contactId = person.id,
                name = cleanName,
                phoneNumbers = phoneList,
                emails = emptyList(),
                photoUri = null,
                isFavorite = false
            )
        }

        // Merge Supabase People with device contacts (avoiding duplicates by normalized number)
        val existingNormNumbers = people.flatMap { p -> p.phoneNumbers.map { it.normalizedNumber } }.toSet()
        val uniqueDeviceContacts = deviceContacts.filter { dc ->
            val firstNorm = dc.phoneNumbers.firstOrNull()?.let { com.example.callog.core.utils.PhoneNumberNormalizer.normalize(it) } ?: ""
            firstNorm.isNotEmpty() && !existingNormNumbers.contains(firstNorm)
        }

        val combined = (peopleDtos + uniqueDeviceContacts).distinctBy { it.contactId }
        _contacts.value = combined
    }

    fun refreshGlobalContacts() {
        viewModelScope.launch {
            if (!authRepository.ensureValidSession()) {
                _contactsSyncStatus.value = "AUTH_REQUIRED"
                return@launch
            }
            _contactsSyncStatus.value = "SYNCING"
            val result = personRepository.syncGlobalContactsFromSupabase()
            if (result.isSuccess) {
                updateCombinedContacts()
                _contactsSyncStatus.value = "SUCCESS"
            } else {
                val err = result.exceptionOrNull()?.message ?: "Sync failed"
                _contactsSyncStatus.value = "ERROR:$err"
                // Ensure at least local device contacts & cached room people are visible
                updateCombinedContacts()
            }
        }
    }

    fun createGlobalContact(
        name: String,
        phone: String,
        company: String? = null,
        notes: String? = null,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            _contactsSyncStatus.value = "SYNCING"
            val result = personRepository.createGlobalContact(name, phone, company, notes)
            if (result.isSuccess) {
                updateCombinedContacts()
                _contactsSyncStatus.value = "SUCCESS"
                onComplete?.invoke(true)
            } else {
                val err = result.exceptionOrNull()?.message ?: "Creation failed"
                _contactsSyncStatus.value = "ERROR:$err"
                onComplete?.invoke(false)
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setCallTypeFilter(filter: String) {
        _callTypeFilter.value = filter
    }

    fun setSortBy(sort: String) {
        _sortBy.value = sort
    }

    // Call Intelligence Actions
    fun updateNotes(callId: Long, notes: String?) {
        viewModelScope.launch {
            updateCallNotesUseCase(callId, notes)
        }
    }

    fun updateTags(callId: Long, tags: List<String>) {
        viewModelScope.launch {
            updateCallTagsUseCase(callId, tags)
        }
    }

    fun toggleFavorite(callId: Long) {
        viewModelScope.launch {
            toggleCallFavoriteUseCase(callId)
        }
    }

    fun deleteCall(callId: Long) {
        viewModelScope.launch {
            deleteCallUseCase(callId)
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            clearAllDataUseCase()
            syncLogs()
        }
    }

    fun getCallLogByIdFlow(id: Long): Flow<CallLogEntry?> {
        return repository.getCallLogByIdFlow(id)
    }

    // Reminders
    fun scheduleReminder(callId: Long, reminderTime: Long, notes: String?) {
        viewModelScope.launch {
            addReminderUseCase(
                ReminderEntity(
                    callId = callId,
                    reminderTime = reminderTime,
                    notes = notes
                )
            )
        }
    }

    fun markReminderCompleted(reminderId: Long) {
        viewModelScope.launch {
            completeReminderUseCase(reminderId)
        }
    }

    fun deleteReminder(reminderId: Long) {
        viewModelScope.launch {
            deleteReminderUseCase(reminderId)
        }
    }

    // GCS Recording Uploads
    fun associateAndUploadRecording(callId: Long, localPath: String, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            recordingRepository.associateRecording(callId, localPath)
            val result = recordingRepository.uploadRecording(callId)
            onResult(result)
        }
    }

    fun uploadRecording(callId: Long, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val result = recordingRepository.uploadRecording(callId)
            onResult(result)
        }
    }

    fun retryFailedRecordingUploads() {
        viewModelScope.launch {
            recordingRepository.retryFailedUploads()
        }
    }

    fun deleteRecording(callId: Long, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val success = recordingRepository.deleteRecording(callId)
            onResult(success)
        }
    }

    fun rescanRecordings() {
        viewModelScope.launch {
            recordingRepository.scanRecordings()
        }
    }

    fun clearRecordingLogs() {
        viewModelScope.launch {
            recordingLogDao.clearAllLogs()
        }
    }

    fun exportRecordingDiagnostics(context: android.content.Context) {
        viewModelScope.launch {
            try {
                val logs = recordingLogs.value
                val sb = StringBuilder()
                sb.append("[\n")
                logs.forEachIndexed { index, log ->
                    sb.append("  {\n")
                    sb.append("    \"id\": ${log.id},\n")
                    sb.append("    \"scanId\": \"${log.scanId}\",\n")
                    sb.append("    \"fileName\": \"${log.fileName}\",\n")
                    sb.append("    \"path\": \"${log.path.replace("\\", "\\\\")}\",\n")
                    sb.append("    \"parser\": \"${log.parser}\",\n")
                    sb.append("    \"phoneExtracted\": ${if (log.phoneExtracted != null) "\"${log.phoneExtracted}\"" else "null"},\n")
                    sb.append("    \"timestampExtracted\": ${log.timestampExtracted ?: "null"},\n")
                    sb.append("    \"candidateCount\": ${log.candidateCount},\n")
                    sb.append("    \"matchedCallId\": ${log.matchedCallId ?: "null"},\n")
                    sb.append("    \"status\": \"${log.status}\",\n")
                    sb.append("    \"reason\": ${if (log.reason != null) "\"${log.reason}\"" else "null"},\n")
                    sb.append("    \"createdAt\": ${log.createdAt}\n")
                    sb.append("  }")
                    if (index < logs.size - 1) {
                        sb.append(",")
                    }
                    sb.append("\n")
                }
                sb.append("]")
                
                val dir = context.getExternalFilesDir(null) ?: context.filesDir
                val file = java.io.File(dir, "recording_diagnostics.json")
                file.writeText(sb.toString())
                
                android.widget.Toast.makeText(context, "Exported to: ${file.absolutePath}", android.widget.Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                android.util.Log.e("CallViewModel", "Failed to export logs", e)
                android.widget.Toast.makeText(context, "Export failed: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun clearAllRecordings() {
        viewModelScope.launch {
            recordingRepository.clearAllRecordings()
        }
    }

    fun manualMatchRecording(recordingId: Long, callId: Long) {
        viewModelScope.launch {
            recordingRepository.manualMatchRecording(recordingId, callId)
        }
    }

    fun uploadRecordingDirect(recordingId: Long, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val result = recordingRepository.uploadRecordingDirect(recordingId)
            onResult(result)
        }
    }

    // ==========================================
    // PHASE 7: WHATSAPP & HUMAN HANDOVER
    // ==========================================

    fun getConversationForPersonFlow(personId: String): Flow<com.example.callog.domain.model.Conversation?> {
        return conversationRepository.getConversationByPersonIdFlow(personId)
    }

    fun getMessagesForConversationFlow(conversationId: String): Flow<List<com.example.callog.domain.model.ConversationMessage>> {
        return conversationRepository.getMessagesFlow(conversationId)
    }

    fun initializeConversation(personId: String, whatsappNumber: String, onComplete: (com.example.callog.domain.model.Conversation) -> Unit = {}) {
        viewModelScope.launch {
            val conv = conversationRepository.createOrGetConversation(personId, whatsappNumber)
            onComplete(conv)
        }
    }

    fun handoverConversationToHuman(
        conversationId: String,
        reason: com.example.callog.domain.model.HandoverReason,
        assignedUserId: String? = "USER_REP_1",
        assignedUserName: String? = "Sales Rep"
    ) {
        viewModelScope.launch {
            conversationRepository.handoverToHuman(conversationId, reason, assignedUserId, assignedUserName)
            DeveloperLogger.info("Handover", "Conversation $conversationId escalated to human: ${reason.name}")
        }
    }

    fun releaseConversationToAi(conversationId: String) {
        viewModelScope.launch {
            conversationRepository.releaseToAi(conversationId)
            DeveloperLogger.info("Handover", "Conversation $conversationId released back to AI")
        }
    }

    fun assignConversationUser(conversationId: String, userId: String, userName: String) {
        viewModelScope.launch {
            conversationRepository.assignToUser(conversationId, userId, userName)
        }
    }

    fun sendHumanWhatsAppMessage(conversationId: String, text: String, senderName: String = "Sales Rep") {
        viewModelScope.launch {
            if (text.isNotBlank()) {
                conversationRepository.sendHumanMessage(conversationId, text.trim(), senderName)
            }
        }
    }

    // --- CRM Pipeline, Tasks & Consultations Integration (Offline-First leads_master) ---
    val authState: StateFlow<com.example.callog.domain.model.AuthSessionState> = authRepository.authState

    val currentUserId: StateFlow<String?> = authRepository.authState
        .map { (it as? com.example.callog.domain.model.AuthSessionState.Authenticated)?.userId?.takeIf { id -> id.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val crmLookups: StateFlow<com.example.callog.domain.model.CrmLookups> = leadMasterRepository.observeLookups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.callog.domain.model.CrmLookups())

    val leadMasterSummaries: StateFlow<List<com.example.callog.domain.model.LeadMasterSummary>> =
        leadMasterRepository.observeAllLeads()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLeadTasks: StateFlow<List<com.example.callog.domain.model.LeadTaskWithLead>> =
        leadMasterRepository.observeAllTasks()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLeadConsultations: StateFlow<List<com.example.callog.domain.model.LeadConsultationWithLead>> =
        leadMasterRepository.observeAllConsultations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    sealed interface CrmItemLoadState<out T> {
        data object Loading : CrmItemLoadState<Nothing>
        data class Loaded<T>(val item: T) : CrmItemLoadState<T>
        data object NotFound : CrmItemLoadState<Nothing>
    }

    fun observeTaskDetailsState(
        taskId: Long?
    ): Flow<CrmItemLoadState<com.example.callog.domain.model.LeadTaskWithLead>> {
        if (taskId == null) return flowOf(CrmItemLoadState.NotFound)
        return combine(
            authRepository.authState,
            leadMasterRepository.observeAllTasks()
        ) { authState, tasks ->
            if (authState is com.example.callog.domain.model.AuthSessionState.Loading) {
                CrmItemLoadState.Loading
            } else {
                val found = tasks.find { it.task.id == taskId }
                if (found != null) CrmItemLoadState.Loaded(found) else CrmItemLoadState.NotFound
            }
        }
    }

    fun observeMeetingDetailsState(
        meetingId: Long?
    ): Flow<CrmItemLoadState<com.example.callog.domain.model.LeadConsultationWithLead>> {
        if (meetingId == null) return flowOf(CrmItemLoadState.NotFound)
        return combine(
            authRepository.authState,
            leadMasterRepository.observeAllConsultations()
        ) { authState, consultations ->
            if (authState is com.example.callog.domain.model.AuthSessionState.Loading) {
                CrmItemLoadState.Loading
            } else {
                val found = consultations.find { it.consultation.id == meetingId }
                if (found != null) CrmItemLoadState.Loaded(found) else CrmItemLoadState.NotFound
            }
        }
    }

    val leadStages: StateFlow<List<com.example.callog.data.remote.model.SupabaseLeadStage>> = crmLookups
        .map { lookups ->
            lookups.stages.map {
                com.example.callog.data.remote.model.SupabaseLeadStage(
                    id = it.id,
                    name = it.name,
                    sortOrder = it.sortOrder,
                    isActive = it.isActive,
                    kind = it.kind,
                    createdAt = it.createdAt
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val leadsMaster: StateFlow<List<com.example.callog.data.remote.model.SupabaseLeadMaster>> = leadMasterSummaries
        .map { list -> list.map { it.lead.toRemote() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isCrmLoading = MutableStateFlow(false)
    val isCrmLoading: StateFlow<Boolean> = _isCrmLoading.asStateFlow()

    fun loadCrmPipeline(forceFull: Boolean = false) {
        viewModelScope.launch {
            _isCrmLoading.value = true
            try {
                leadMasterRepository.syncAllCrmData(forceFull = forceFull).onFailure {
                    _crmUpdateFeedback.tryEmit(
                        CrmUpdateFeedback("Lead sync paused. Check your connection and company access.", isError = true)
                    )
                }
            } catch (e: Exception) {
                DeveloperLogger.warning("CRM_LOAD_FAILED", "Failed syncing CRM pipeline from Supabase: ${e.message}")
            } finally {
                _isCrmLoading.value = false
            }
        }
    }

    fun updateLeadStage(leadId: Long, newStageId: Long) {
        viewModelScope.launch {
            val result = leadMasterRepository.updateLeadStage(leadId, newStageId)
            if (result.isSuccess) {
                DeveloperLogger.success("CRM_STAGE_UPDATED", "Lead $leadId moved to stage $newStageId")
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("Lead stage updated"))
            } else {
                DeveloperLogger.warning("CRM_STAGE_UPDATE_FAILED", "Failed updating stage for lead $leadId: ${result.exceptionOrNull()?.message}")
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(result.exceptionOrNull()?.message ?: "Failed to update stage", isError = true)
                )
            }
        }
    }

    fun updateLeadStatus(leadId: Long, newStatusId: Long) {
        viewModelScope.launch {
            val result = leadMasterRepository.updateLeadStatus(leadId, newStatusId)
            if (result.isSuccess) {
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("Lead status updated"))
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(result.exceptionOrNull()?.message ?: "Failed to update status", isError = true)
                )
            }
        }
    }

    fun createLeadMaster(
        name: String,
        phone: String,
        stageId: Long? = null,
        statusId: Long? = null,
        sourceName: String? = null,
        salesOwnerId: String? = null,
        presalesOwnerId: String? = null,
        onResult: (Long?) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = leadMasterRepository.createLead(
                name = name,
                rawPhone = phone,
                stageId = stageId,
                statusId = statusId,
                sourceName = sourceName,
                salesOwnerId = salesOwnerId,
                presalesOwnerId = presalesOwnerId
            )
            if (res.isSuccess) {
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("CRM lead created"))
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to create lead", isError = true)
                )
            }
            onResult(res.getOrNull()?.id)
        }
    }

    fun createCrmTask(
        leadId: Long,
        title: String,
        taskType: String,
        dueAtIso: String,
        assigneeId: String? = null,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = leadMasterRepository.createTask(
                leadId = leadId,
                title = title,
                taskType = taskType,
                dueAtIso = dueAtIso,
                assigneeId = assigneeId
            )
            if (res.isSuccess) {
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("CRM task created"))
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to create task", isError = true)
                )
            }
            onDone()
        }
    }

    fun toggleCrmTask(taskId: Long, completed: Boolean, outcome: String = "") {
        viewModelScope.launch {
            val repName = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.toggleTaskCompletion(taskId, completed, outcome, repName)
            if (res.isSuccess) {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(if (completed) "Task marked completed" else "Task reopened")
                )
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update task", isError = true)
                )
            }
        }
    }

    fun scheduleCrmConsultation(
        leadId: Long,
        scheduledAtIso: String,
        durationMinutes: Int = 30,
        mode: String = "office",
        location: String = "",
        consultantId: String? = null,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val repName = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.scheduleConsultation(
                leadId = leadId,
                scheduledAtIso = scheduledAtIso,
                durationMinutes = durationMinutes,
                mode = mode,
                location = location,
                consultantId = consultantId,
                createdByName = repName
            )
            if (res.isSuccess) {
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("Consultation scheduled"))
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to schedule consultation", isError = true)
                )
            }
            onDone()
        }
    }

    fun updateCrmConsultationOutcome(consultationId: Long, status: String, outcome: String) {
        viewModelScope.launch {
            val res = leadMasterRepository.updateConsultationOutcome(consultationId, status, outcome)
            if (res.isSuccess) {
                _crmUpdateFeedback.tryEmit(CrmUpdateFeedback("Consultation updated"))
            } else {
                _crmUpdateFeedback.tryEmit(
                    CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update consultation", isError = true)
                )
            }
        }
    }

    suspend fun findLeadMasterByPhoneOrId(contactIdOrPhone: String): com.example.callog.data.local.entity.LeadMasterEntity? {
        val numericId = contactIdOrPhone.removePrefix("LM_").toLongOrNull()
        if (numericId != null) {
            leadMasterRepository.getLeadById(numericId)?.let { return it }
        }
        return leadMasterRepository.findLeadByPhone(contactIdOrPhone)
    }

    suspend fun searchLeadsMaster(query: String): List<com.example.callog.domain.model.LeadMasterSummary> {
        return leadMasterRepository.searchLeads(query)
    }
}
