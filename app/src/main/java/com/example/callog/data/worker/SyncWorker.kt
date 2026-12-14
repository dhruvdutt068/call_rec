package com.example.callog.data.worker

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.callog.data.local.database.CallVaultDatabase
import com.example.callog.data.local.entity.CallEntity
import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.data.local.entity.SalesCallEntity
import com.example.callog.core.utils.ConnectivityService
import com.example.callog.data.local.dao.SalesCallDao
import com.example.callog.data.local.dao.SyncLogDao
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.remote.FirestoreService
import com.example.callog.domain.repository.CallRepository
import com.example.callog.domain.repository.RecordingRepository
import com.example.callog.domain.repository.SyncRepository
import com.example.callog.domain.service.UploadProgressState
import com.example.callog.domain.service.UploadService
import com.example.callog.data.remote.SupabaseService
import com.example.callog.data.repository.FirestoreRepositoryImpl
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.collect

class SyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val TAG = "SyncWorker"

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun syncRepository(): SyncRepository
        fun uploadService(): UploadService
        fun callRepository(): CallRepository
        fun recordingRepository(): RecordingRepository
        fun connectivityService(): ConnectivityService
        fun salesCallDao(): SalesCallDao
        fun syncLogDao(): SyncLogDao
        fun firestoreService(): FirestoreService
        fun supabaseService(): SupabaseService
        fun simManager(): com.example.callog.data.provider.SimManager
        fun personRepository(): com.example.callog.domain.repository.PersonRepository
        fun syncContactsDeltaUseCase(): com.example.callog.domain.usecase.SyncContactsDeltaUseCase
        fun personDao(): com.example.callog.data.local.dao.PersonDao
        fun leadMasterDao(): com.example.callog.data.local.dao.LeadMasterDao
        fun leadStageDao(): com.example.callog.data.local.dao.LeadStageDao
        fun leadStatusDao(): com.example.callog.data.local.dao.LeadStatusDao
        fun contactRingtoneSyncManager(): com.example.callog.data.provider.ContactRingtoneSyncManager
        fun recordingLogDao(): com.example.callog.data.local.dao.RecordingLogDao
        fun authRepository(): com.example.callog.domain.repository.AuthRepository
        fun leadMasterRepository(): com.example.callog.domain.repository.LeadMasterRepository
        fun crmSessionDao(): com.example.callog.data.local.dao.CrmSessionDao
        fun database(): CallVaultDatabase
    }

    override suspend fun doWork(): Result {
        Log.i(TAG, "Executing background SyncWorker")

        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            WorkerEntryPoint::class.java
        )

        val syncRepository = entryPoint.syncRepository()
        val uploadService = entryPoint.uploadService()
        val callRepository = entryPoint.callRepository()
        val recordingRepository = entryPoint.recordingRepository()
        val connectivityService = entryPoint.connectivityService()
        val salesCallDao = entryPoint.salesCallDao()
        val syncLogDao = entryPoint.syncLogDao()
        val firestoreService = entryPoint.firestoreService()
        val supabaseService = entryPoint.supabaseService()
        val simManager = entryPoint.simManager()
        val personRepository = entryPoint.personRepository()
        val syncContactsDeltaUseCase = entryPoint.syncContactsDeltaUseCase()
        val personDao = entryPoint.personDao()
        val leadMasterDao = entryPoint.leadMasterDao()
        val leadStageDao = entryPoint.leadStageDao()
        val leadStatusDao = entryPoint.leadStatusDao()
        val contactRingtoneSyncManager = entryPoint.contactRingtoneSyncManager()
        val recordingLogDao = entryPoint.recordingLogDao()
        val authRepository = entryPoint.authRepository()
        val leadMasterRepository = entryPoint.leadMasterRepository()
        val crmSessionDao = entryPoint.crmSessionDao()
        val database = entryPoint.database()

        suspend fun isTenantStillActive(tenant: com.example.callog.data.remote.SupabaseTenant): Boolean {
            val currentUid = supabaseService.getAuth().currentSessionOrNull()?.user?.id
            val session = crmSessionDao.current()
            return currentUid == tenant.userId &&
                session == CrmSessionEntity(tenant.userId, tenant.tenantId, enabled = true)
        }

        var shouldRetry = false

        // Start new logger session
        val syncId = DeveloperLogger.startNewSession()
        val network = if (connectivityService.isConnected()) {
            "ONLINE"
        } else {
            "OFFLINE"
        }

        // Abort background sync immediately if SIM card configuration mismatch is detected
        if (simManager.isSyncSuspendedDueToSimChange()) {
            DeveloperLogger.warning("SYNC_ABORTED", "Background sync aborted: SIM card configuration mismatch. Reconfiguration required.", network = network)
            return Result.success()
        }

        DeveloperLogger.info("SYNC_STARTED", "Background sync run started (Trigger: Auto, Network: $network)", network = network)
        setProgress(workDataOf("progress" to "Scanning system logs & local recordings...", "stage" to "SCANNING"))

        // Step 1: Ensure we are online before initiating sync
        if (!connectivityService.isConnected()) {
            Log.w(TAG, "Device is offline. Suspending sync run.")
            DeveloperLogger.warning("SYNC_STARTED", "Device is offline. Suspending sync run.", network = network)
            setProgress(workDataOf("progress" to "Device is offline. Waiting for network...", "stage" to "WAITING_FOR_NETWORK"))
            return Result.retry()
        }

        try {
            // Step 2: Fetch and import call logs from provider, match files, etc.
            DeveloperLogger.info("READ_PENDING_CALLS", "Scanning system logs & local recordings to refresh database", network = network)
            callRepository.syncCallLogs()

            // Verify Supabase authenticated session before executing Supabase RLS-protected operations
            val isSupabaseAuthenticated = authRepository.ensureValidSession()
            if (!isSupabaseAuthenticated) {
                Log.w(TAG, "Skipping Supabase sync steps: no active authenticated session.")
                DeveloperLogger.warning(
                    "SUPABASE_SYNC_SKIPPED_AUTH",
                    "Supabase sync skipped because no authenticated CRM session is active. Sign in to resume Supabase sync.",
                    network = network
                )
            }

            // Step 2a: Verify active company assignment via CRM sync FIRST so crm_session is validated/locked
            // before any contact or sales_calls reads/writes occur.
            var verifiedTenant: com.example.callog.data.remote.SupabaseTenant? = null
            if (isSupabaseAuthenticated && connectivityService.isConnected()) {
                try {
                    val crmResult = leadMasterRepository.syncAllCrmData(forceFull = false)
                    val session = crmSessionDao.current()
                    val signedInUserId = (authRepository.authState.value as? com.example.callog.domain.model.AuthSessionState.Authenticated)?.userId
                        ?: supabaseService.getAuth().currentSessionOrNull()?.user?.id
                    if (crmResult.isSuccess && session != null && session.enabled && !signedInUserId.isNullOrBlank() && session.userId == signedInUserId) {
                        verifiedTenant = com.example.callog.data.remote.SupabaseTenant(session.userId, session.tenantId)
                    } else {
                        DeveloperLogger.warning(
                            "TENANT_SYNC_PAUSED",
                            "Skipping contact & sales_calls Supabase sync: company assignment unavailable or paused.",
                            network = network
                        )
                    }
                } catch (e: Exception) {
                    DeveloperLogger.warning("SUPABASE_DATA_PULL_WARNING", "Warning during CRM master sync: ${e.message}", network = network)
                }
            }

            // Step 2b: Resolve local Contacts to canonical Person and sync to Supabase (only with verified tenant)
            if (verifiedTenant != null) try {
                DeveloperLogger.info("IDENTITY_SYNC_STARTED", "Resolving contacts to Person canonical identity and syncing to Supabase", network = network)
                setProgress(workDataOf("progress" to "Resolving contact identities with Supabase...", "stage" to "RESOLVING_IDENTITIES"))

                // 1. FIRST: Download latest global contacts delta from Supabase into local Room database
                // Keyset pagination + compound cursor (updated_at, id) + tombstone handling
                DeveloperLogger.info("GLOBAL_CONTACTS_SYNC", "Downloading latest global contacts delta from Supabase into local Room database", network = network)
                val initialDeltaState = syncContactsDeltaUseCase(forceFull = false)
                when (initialDeltaState) {
                    is com.example.callog.domain.model.ContactSyncState.Success -> {
                        DeveloperLogger.success("GLOBAL_CONTACTS_SYNC", "Delta sync completed: ${initialDeltaState.syncedCount} contacts synced, ${initialDeltaState.deletedCount} tombstones purged.", network = network)
                    }
                    is com.example.callog.domain.model.ContactSyncState.Failed -> {
                        DeveloperLogger.error("GLOBAL_CONTACTS_SYNC_FAILED", "Delta sync failed: ${initialDeltaState.error.message} (retryable=${initialDeltaState.retryable})", network = network)
                        if (initialDeltaState.retryable) {
                            shouldRetry = true
                        }
                    }
                    else -> {}
                }

                // 2. Scan and resolve local device contacts against refreshed Room cache and Supabase RPC
                personRepository.syncContactsFromDevice()

                // 3. Sync all Devices for verified tenant to guarantee contact_aliases foreign key
                if (!isTenantStillActive(verifiedTenant)) {
                    DeveloperLogger.warning("TENANT_CHANGED_MID_SYNC", "Aborting contact sync: active company changed mid-worker.", network = network)
                    return Result.success()
                }
                val devices = personDao.getAllDevices()
                    .filter { it.tenantId == verifiedTenant.tenantId }
                    .distinctBy { it.id }
                if (devices.isNotEmpty()) {
                    supabaseService.syncDevices(devices, explicitTenant = verifiedTenant)
                }

                // 4. Collect all pending records strictly for the verified tenant
                val pendingPhoneNumbers = personDao.getPendingPhoneNumbers()
                    .filter { it.tenantId == verifiedTenant.tenantId }
                val pendingAliases = personDao.getPendingAliases()
                    .filter { it.tenantId == verifiedTenant.tenantId }
                val pendingPeople = personDao.getPendingPeople()
                    .filter { it.tenantId == verifiedTenant.tenantId }

                // Guarantee that only valid People referenced by active pending phone numbers or aliases are upserted
                val allReferencedPersonIds = (pendingPeople.map { it.id } +
                        pendingPhoneNumbers.map { it.personId } +
                        pendingAliases.map { it.personId }).distinct()

                val peopleToUpsert = allReferencedPersonIds.mapNotNull { personDao.getPersonById(it) }
                    .filter { p ->
                        p.tenantId == verifiedTenant.tenantId &&
                            (personDao.getPhoneNumbersForPerson(p.id).isNotEmpty() || personDao.getAliasesForPerson(p.id).isNotEmpty())
                    }
                    .distinctBy { it.id }
                if (peopleToUpsert.isNotEmpty() && isTenantStillActive(verifiedTenant)) {
                    val res = supabaseService.syncPeople(peopleToUpsert, explicitTenant = verifiedTenant)
                    if (res.isSuccess) {
                        personDao.updatePeopleSyncStatus(peopleToUpsert.map { it.id }, "SYNCED")
                        DeveloperLogger.success("IDENTITY_PEOPLE_SYNCED", "Synced ${peopleToUpsert.size} people to Supabase.", network = network)
                    } else {
                        val errMsg = res.exceptionOrNull()?.message ?: "Unknown error"
                        DeveloperLogger.error("IDENTITY_PEOPLE_SYNC_FAILED", "Failed syncing people to Supabase: $errMsg", exception = res.exceptionOrNull(), network = network)
                    }
                }

                // 3. Sync phone numbers (deduplicated by normalized_number and ensuring valid personId)
                if (pendingPhoneNumbers.isNotEmpty() && isTenantStillActive(verifiedTenant)) {
                    val validPhoneNumbers = pendingPhoneNumbers
                        .filter { pn -> personDao.getPersonById(pn.personId) != null }
                        .distinctBy { it.normalizedNumber }

                    if (validPhoneNumbers.isNotEmpty()) {
                        val res = supabaseService.syncPhoneNumbers(validPhoneNumbers, explicitTenant = verifiedTenant)
                        if (res.isSuccess) {
                            personDao.updatePhoneNumbersSyncStatus(validPhoneNumbers.map { it.id }, "SYNCED")
                            DeveloperLogger.success("IDENTITY_PHONES_SYNCED", "Synced ${validPhoneNumbers.size} phone numbers to Supabase.", network = network)
                        } else {
                            val errMsg = res.exceptionOrNull()?.message ?: "Unknown error"
                            DeveloperLogger.error("IDENTITY_PHONES_SYNC_FAILED", "Failed syncing phone numbers to Supabase: $errMsg", exception = res.exceptionOrNull(), network = network)
                        }
                    }
                }

                // 4. Sync contact aliases (deduplicated by device_id + normalized_number and ensuring valid personId)
                if (pendingAliases.isNotEmpty() && isTenantStillActive(verifiedTenant)) {
                    val validAliases = pendingAliases
                        .filter { ca -> personDao.getPersonById(ca.personId) != null }
                        .distinctBy { "${it.deviceId}_${it.normalizedNumber}" }

                    if (validAliases.isNotEmpty()) {
                        val res = supabaseService.syncContactAliases(validAliases, explicitTenant = verifiedTenant)
                        if (res.isSuccess) {
                            personDao.updateAliasesSyncStatus(validAliases.map { it.id }, "SYNCED")
                            DeveloperLogger.success("IDENTITY_ALIASES_SYNCED", "Synced ${validAliases.size} aliases to Supabase.", network = network)
                        } else {
                            val errMsg = res.exceptionOrNull()?.message ?: "Unknown error"
                            DeveloperLogger.error("IDENTITY_ALIASES_SYNC_FAILED", "Failed syncing aliases to Supabase: $errMsg", exception = res.exceptionOrNull(), network = network)
                        }
                    }
                }

                // 7. Follow-up incremental delta sync pass to catch records newly committed by other devices
                val followUpDeltaState = syncContactsDeltaUseCase(forceFull = false)
                if (followUpDeltaState is com.example.callog.domain.model.ContactSyncState.Success) {
                    DeveloperLogger.info("GLOBAL_CONTACTS_DELTA_FOLLOWUP", "Follow-up delta sync completed with ${followUpDeltaState.syncedCount} new/updated contacts.", network = network)
                }
            } catch (e: Exception) {
                DeveloperLogger.error("IDENTITY_SYNC_FAILED", "Exception during Person identity sync: ${e.message}", exception = e, network = network)
            }

            // Step 2c: Populate / update sales_calls table strictly for the verified active company
            val localSalespersonPhoneRaw = firestoreService.getDevicePhoneNumber().trim()
            val localSalespersonPhone = if (localSalespersonPhoneRaw.isNotBlank()) {
                FirestoreRepositoryImpl.normalizePhoneNumber(localSalespersonPhoneRaw)
            } else {
                ""
            }
            if (verifiedTenant != null && localSalespersonPhone.isNotBlank() && isTenantStillActive(verifiedTenant)) {
                val salespersonName = firestoreService.getDeviceOwnerName().ifBlank { "Sales Rep" }
                val cutoffMillis = firestoreService.getSalesCallsCutoffMillis()
                val allCalls = callRepository.getAllCallsSnapshot().take(100)
                DeveloperLogger.info("SALES_CALL_CREATION_STARTED", "Generating/updating SalesCallEntity cache for last ${allCalls.size} calls.", network = network)
                var createdCount = 0
                var updatedCount = 0
                database.withTransaction {
                    if (!isTenantStillActive(verifiedTenant)) return@withTransaction
                    for (call in allCalls) {
                        if (cutoffMillis > 0L && call.timestamp < cutoffMillis) continue
                        val normBuyer = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(call.number)
                        val resolvedPersonId = (if (normBuyer.isNotBlank()) personDao.findPhoneNumberByNormalized(normBuyer)?.personId else null)
                            ?: call.personId?.takeIf { personDao.getPersonById(it) != null }
                        val existing = salesCallDao.getSalesCallBySalespersonAndCallId(localSalespersonPhone, call.id)
                        if (existing == null) {
                            salesCallDao.insertSalesCall(
                                SalesCallEntity(
                                    salespersonPhone = localSalespersonPhone,
                                    salespersonName  = salespersonName,
                                    buyerPhone       = call.number,
                                    buyerName        = call.name,
                                    callType         = call.callType,
                                    callId           = call.id,
                                    duration         = call.duration,
                                    personId         = resolvedPersonId,
                                    createdAt        = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US).apply {
                                        timeZone = java.util.TimeZone.getTimeZone("UTC")
                                    }.format(java.util.Date(call.timestamp)),
                                    syncStatus       = "PENDING",
                                    tenantId         = verifiedTenant.tenantId,
                                    isRemoteOnly     = false
                                )
                            )
                            createdCount++
                        } else if (!existing.isRemoteOnly && existing.syncStatus != "SIMULATED" &&
                            (existing.duration != call.duration || existing.buyerName != call.name || existing.personId != resolvedPersonId || existing.callType != call.callType)
                        ) {
                            salesCallDao.insertSalesCall(
                                existing.copy(
                                    salespersonPhone = localSalespersonPhone,
                                    duration = call.duration,
                                    buyerName = call.name,
                                    personId = resolvedPersonId ?: existing.personId,
                                    callType = call.callType,
                                    tenantId = verifiedTenant.tenantId,
                                    syncStatus = "PENDING"
                                )
                            )
                            updatedCount++
                        }
                    }
                }
                if (createdCount > 0 || updatedCount > 0) {
                    DeveloperLogger.success("SALES_CALL_CREATED", "Populated $createdCount new, updated $updatedCount sales call logs locally.", network = network)
                }
            }

            // Step 2d: Sync pending local sales_calls for the verified company to Supabase
            if (verifiedTenant != null && isTenantStillActive(verifiedTenant)) try {
                val pendingSalesCalls = salesCallDao.getPendingSalesCalls()
                    .filter { it.tenantId == verifiedTenant.tenantId }
                    .take(100)
                if (pendingSalesCalls.isNotEmpty()) {
                    DeveloperLogger.info("SUPABASE_UPLOAD_STARTED", "Syncing ${pendingSalesCalls.size} pending sales calls to Supabase.", network = network)
                    setProgress(workDataOf("progress" to "Syncing ${pendingSalesCalls.size} sales calls to Supabase...", "stage" to "SYNCING_SUPABASE"))
                    val startTime = System.currentTimeMillis()
                    val syncResult = supabaseService.syncSalesCalls(verifiedTenant, pendingSalesCalls)
                    val duration = System.currentTimeMillis() - startTime

                    if (syncResult.isSuccess) {
                        for (salesCall in pendingSalesCalls) {
                            salesCallDao.updateSyncStatus(salesCall.id, "SYNCED", null)
                            try {
                                if (!salesCall.buyerPhone.isNullOrBlank() && !salesCall.createdAt.isNullOrBlank()) {
                                    leadMasterRepository.recordCallTouchpoint(salesCall.buyerPhone, salesCall.createdAt)
                                }
                            } catch (_: Exception) {}
                        }
                        DeveloperLogger.success("SUPABASE_UPLOAD_SUCCESS", "Successfully synced ${pendingSalesCalls.size} rows to Supabase table sales_calls.", durationMs = duration, network = network)
                    } else {
                        val exception = syncResult.exceptionOrNull()
                        val errorMsg = exception?.message ?: "Unknown sync error"
                        for (salesCall in pendingSalesCalls) {
                            salesCallDao.updateSyncStatus(salesCall.id, "FAILED", errorMsg)
                        }
                        DeveloperLogger.error("SUPABASE_UPLOAD_FAILED", "Supabase sync failed: $errorMsg", exception = exception, network = network)
                    }
                }
            } catch (e: Exception) {
                DeveloperLogger.error("SUPABASE_UPLOAD_FAILED", "Exception occurred during Supabase sync execution", exception = e, network = network)
            }

            // Step 2e: Pull recent sales_calls for the verified company (transactional session verification)
            if (verifiedTenant != null && connectivityService.isConnected() && isTenantStillActive(verifiedTenant)) {
                try {
                    val salesCallsRes = supabaseService.fetchSalesCalls(verifiedTenant, limit = 200)
                    if (salesCallsRes.isSuccess) {
                        val remoteSalesCalls = salesCallsRes.getOrDefault(emptyList())
                        if (remoteSalesCalls.isNotEmpty()) {
                            database.withTransaction {
                                if (!isTenantStillActive(verifiedTenant)) return@withTransaction
                                val pendingKeys = salesCallDao.getPendingSalesCalls()
                                    .map { "${it.salespersonPhone}_${it.callId}" }
                                    .toSet()
                                val entities = remoteSalesCalls
                                    .filter { sc -> "${sc.salespersonPhone}_${sc.callId}" !in pendingKeys }
                                    .map { sc ->
                                        com.example.callog.data.local.entity.SalesCallEntity(
                                            salespersonPhone = sc.salespersonPhone,
                                            salespersonName = sc.salespersonName,
                                            buyerPhone = sc.buyerPhone,
                                            buyerName = sc.buyerName,
                                            callType = sc.callType,
                                            callId = sc.callId,
                                            duration = sc.duration,
                                            personId = sc.personId,
                                            createdAt = sc.createdAt,
                                            syncStatus = "SYNCED",
                                            tenantId = verifiedTenant.tenantId,
                                            isRemoteOnly = localSalespersonPhone.isBlank() || sc.salespersonPhone != localSalespersonPhone
                                        )
                                    }
                                if (entities.isNotEmpty()) {
                                    salesCallDao.insertSalesCalls(entities)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    DeveloperLogger.warning("SUPABASE_DATA_PULL_WARNING", "Warning during sales_calls pull to Room: ${e.message}", network = network)
                }
            }

            // Step 3: Fetch all pending items from local database for Firestore (limit to last 100)
            val pendingCalls = syncRepository.getPendingCalls().take(100)
            if (pendingCalls.isEmpty()) {
                DeveloperLogger.success("SYNC_COMPLETED", "All records up to date. Sync completed successfully.", network = network)
                setProgress(workDataOf("progress" to "Sync completed. All records up to date.", "stage" to "COMPLETED"))
                runLogsMaintenance(syncLogDao, recordingLogDao)
                return Result.success()
            }

            DeveloperLogger.info("FIRESTORE_METADATA_UPLOAD_STARTED", "Found ${pendingCalls.size} pending call logs to sync to Firestore.", network = network)
            setProgress(workDataOf("progress" to "Syncing ${pendingCalls.size} call records to Firebase Firestore...", "stage" to "SYNCING_FIRESTORE"))
            val currentTime = System.currentTimeMillis()

            var successCount = 0
            var failCount = 0
            val startTime = System.currentTimeMillis()

            for (call in pendingCalls) {
                if (!connectivityService.isConnected()) {
                    DeveloperLogger.warning("SYNC_FAILED", "Network connection lost during sync. Suspending loop.", network = network)
                    return Result.retry()
                }

                if (call.retryCount >= 5) {
                    DeveloperLogger.warning("FIRESTORE_METADATA_UPLOAD_FAILED", "Call ID: ${call.id} exceeded max retries. Skipping.", network = network)
                    continue
                }

                if (call.syncStatus == "FAILED" && call.lastAttempt != null) {
                    val backoffDuration = getBackoffDuration(call.retryCount)
                    if (currentTime < call.lastAttempt + backoffDuration) {
                        continue
                    }
                }

                syncRepository.markUploading(call.id)

                var recordingUrl: String? = null
                var cloudPath: String? = null
                var uploadFailed = false

                // Step 4: Upload recording to Firebase Storage if present
                if (call.recordingPath != null && call.recordingUploadStatus != "SUCCESS") {
                    var uploadResult: com.example.callog.domain.service.UploadProgressState? = null
                    
                    try {
                        DeveloperLogger.info("RECORDING_UPLOAD_STARTED", "Uploading audio recording file for Call ID: ${call.id} (${call.recordingPath})", network = network)
                        val recStartTime = System.currentTimeMillis()
                        uploadService.uploadRecording(call).collect { state ->
                            uploadResult = state
                            if (state is UploadProgressState.Progress) {
                                setProgress(workDataOf("progress" to "Uploading recording for ${call.id}: ${state.bytesTransferred}/${state.totalBytes}"))
                            }
                        }

                        val recDuration = System.currentTimeMillis() - recStartTime
                        when (val finalState = uploadResult) {
                            is UploadProgressState.Success -> {
                                recordingUrl = finalState.downloadUrl
                                cloudPath = finalState.cloudPath
                                DeveloperLogger.success("RECORDING_UPLOAD_SUCCESS", "Successfully uploaded recording. URL: $recordingUrl", durationMs = recDuration, network = network)
                            }
                            is UploadProgressState.Error -> {
                                val errMessage = finalState.exception.message ?: "Unknown upload error"
                                DeveloperLogger.error("RECORDING_UPLOAD_FAILED", "Recording upload failed for Call ID: ${call.id}: $errMessage", exception = finalState.exception, network = network)
                                syncRepository.markFailed(call.id, errMessage, call.retryCount + 1, currentTime)
                                recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.FAILED, reason = errMessage)
                                uploadFailed = true
                                failCount++
                            }
                            else -> {
                                DeveloperLogger.error("RECORDING_UPLOAD_FAILED", "Recording upload failed: Completed with empty state", network = network)
                                syncRepository.markFailed(call.id, "Completed with no result", call.retryCount + 1, currentTime)
                                recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.FAILED, reason = "Completed with no result")
                                uploadFailed = true
                                failCount++
                            }
                        }
                    } catch (e: Exception) {
                        DeveloperLogger.error("RECORDING_UPLOAD_FAILED", "Recording upload exception for Call ID: ${call.id}", exception = e, network = network)
                        syncRepository.markFailed(call.id, "Upload stream exception: ${e.message}", call.retryCount + 1, currentTime)
                        recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.FAILED, reason = e.message)
                        uploadFailed = true
                        failCount++
                    }
                }

                if (uploadFailed) continue

                // Step 5: Upload/Update metadata in Firestore
                try {
                    val metadataStartTime = System.currentTimeMillis()
                    val result = uploadService.uploadMetadata(call, recordingUrl)
                    val metadataDuration = System.currentTimeMillis() - metadataStartTime
                    if (result.isSuccess) {
                        syncRepository.markSynced(call.id, cloudPath, recordingUrl, currentTime)
                        recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.UPLOADED, recordingUrl)
                        DeveloperLogger.success("FIRESTORE_METADATA_UPLOAD_SUCCESS", "Successfully uploaded metadata to Firestore for Call ID: ${call.id}.", durationMs = metadataDuration, network = network)
                        successCount++
                    } else {
                        val exception = result.exceptionOrNull()
                        val errMsg = exception?.message ?: "Metadata upload failure"
                        DeveloperLogger.error("FIRESTORE_METADATA_UPLOAD_FAILED", "Failed uploading metadata for Call ID: ${call.id}: $errMsg", exception = exception, network = network)
                        syncRepository.markFailed(call.id, errMsg, call.retryCount + 1, currentTime)
                        recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.FAILED, reason = errMsg)
                        failCount++
                    }
                } catch (e: Exception) {
                    DeveloperLogger.error("FIRESTORE_METADATA_UPLOAD_FAILED", "Metadata upload exception for Call ID: ${call.id}", exception = e, network = network)
                    syncRepository.markFailed(call.id, "Metadata upload exception: ${e.message}", call.retryCount + 1, currentTime)
                    recordingRepository.updateRecordingUploadStatus(call.id, com.example.callog.data.local.entity.UploadStatus.FAILED, reason = e.message)
                    failCount++
                }
            }

            val totalDuration = System.currentTimeMillis() - startTime
            DeveloperLogger.success("SYNC_COMPLETED", "Background sync completed. Uploaded: $successCount, Failed: $failCount, Duration: ${totalDuration}ms", durationMs = totalDuration, network = network)
            val completionStage = if (failCount > 0 && successCount > 0) "PARTIALLY_COMPLETED" else if (failCount > 0) "FAILED" else "COMPLETED"
            setProgress(workDataOf("progress" to "Sync finished: $successCount synced, $failCount failed", "stage" to completionStage))
            runLogsMaintenance(syncLogDao, recordingLogDao)
            if (shouldRetry) {
                DeveloperLogger.warning("SYNC_WORKER_RETRY", "Sync finished with retryable contact delta sync failure. Requesting WorkManager retry.", network = network)
                return Result.retry()
            }
            return Result.success()

        } catch (e: Exception) {
            DeveloperLogger.error("SYNC_FAILED", "Sync worker execution crashed", exception = e, network = network)
            return Result.retry()
        }
    }

    private suspend fun runLogsMaintenance(
        syncLogDao: SyncLogDao,
        recordingLogDao: com.example.callog.data.local.dao.RecordingLogDao
    ) {
        try {
            val cutoff = System.currentTimeMillis() - (7L * 24 * 60 * 60 * 1000) // 7 days
            syncLogDao.deleteLogsOlderThan(cutoff)
            syncLogDao.trimLogs(150)
            recordingLogDao.deleteLogsOlderThan(cutoff)
            recordingLogDao.trimLogs(200)
        } catch (e: Exception) {
            Log.e(TAG, "Failed running log cleanup maintenance", e)
        }
    }

    private fun getBackoffDuration(retryCount: Int): Long {
        val exponent = (retryCount - 1).coerceIn(0, 4)
        val minutes = Math.pow(2.0, exponent.toDouble()).toLong()
        return minutes * 60 * 1000L
    }
}
