package com.example.callog.data.repository

import android.os.Build
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.local.dao.PersonDao
import com.example.callog.data.local.database.CallVaultDatabase
import com.example.callog.data.local.entity.*
import com.example.callog.data.provider.ContactsProvider
import com.example.callog.data.remote.FirestoreService
import com.example.callog.data.remote.SupabaseService
import com.example.callog.data.remote.SupabaseTenant
import com.example.callog.data.remote.model.PersonResolutionRequest
import com.example.callog.domain.model.*
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.domain.usecase.ResolveAndAttachContactUseCase
import dagger.Lazy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PersonRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CallVaultDatabase,
    private val personDao: PersonDao,
    private val callDao: com.example.callog.data.local.dao.CallDao,
    private val salesCallDao: com.example.callog.data.local.dao.SalesCallDao,
    private val contactsProvider: ContactsProvider,
    private val firestoreService: FirestoreService,
    private val supabaseService: SupabaseService,
    private val resolveAndAttachContactUseCase: ResolveAndAttachContactUseCase,
    private val authRepository: Lazy<AuthRepository>
) : PersonRepository {

    companion object {
        const val SYNC_ENTITY_GLOBAL_CONTACTS = "GLOBAL_CONTACTS"
        const val DEFAULT_PAGE_SIZE = 500
        const val TOMBSTONE_RETENTION_MS = 30L * 24 * 60 * 60 * 1000 // 30 days

        internal fun tenantScopedDeviceId(tenantId: String, deviceModel: String): String {
            val cleanPrefix = tenantId.trim().take(8)
            val cleanModel = deviceModel.trim().ifBlank { "AndroidDevice" }
            return if (cleanPrefix.isNotBlank()) "${cleanPrefix}_${cleanModel}" else cleanModel
        }
    }

    private fun currentAuthenticatedUserId(): String? =
        (authRepository.get().authState.value as? AuthSessionState.Authenticated)
            ?.userId
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: runCatching { supabaseService.getAuth().currentSessionOrNull()?.user?.id }.getOrNull()
                ?.trim()
                ?.takeIf { it.isNotBlank() }

    private suspend fun currentBoundTenantId(): String? {
        val session = database.crmSessionDao().current() ?: return null
        return if (session.enabled) session.tenantId else null
    }

    private suspend fun requireActiveTenant(refresh: Boolean): SupabaseTenant {
        val userId = checkNotNull(currentAuthenticatedUserId()) { "Sign in before syncing contacts." }
        val sessions = database.crmSessionDao()
        if (!refresh) {
            sessions.current()?.let { bound ->
                check(bound.enabled) { "Company access is paused. Refresh or switch company before editing contacts." }
                return SupabaseTenant(bound.userId, bound.tenantId).also { it.checkAccount(userId) }
            }
        }
        val tenant = supabaseService.resolveTenant()
        tenant?.checkAccount(userId)
        val usable = database.withTransaction {
            check(currentAuthenticatedUserId() == userId) { "Account changed during contact sync." }
            val bound = sessions.current()
            when {
                tenant == null || (bound != null && !bound.matches(tenant)) -> {
                    sessions.setEnabled(false)
                    false
                }
                else -> {
                    if (bound == null) sessions.bind(CrmSessionEntity(userId, tenant.tenantId))
                    else if (!bound.enabled) sessions.setEnabled(true)
                    true
                }
            }
        }
        check(usable && tenant != null) { "Company access changed. Contact sync is paused." }
        return tenant
    }

    private suspend fun verifyBoundSessionLocked(tenant: SupabaseTenant) {
        tenant.checkAccount(currentAuthenticatedUserId())
        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId, enabled = true)) {
            "Active company changed during contact operation."
        }
    }

    private val syncMutex = Mutex()
    private val isSyncing = AtomicBoolean(false)
    private val isPending = AtomicBoolean(false)

    private val _syncState = MutableStateFlow<ContactSyncState>(ContactSyncState.Idle)
    override fun getSyncStateFlow(): StateFlow<ContactSyncState> = _syncState.asStateFlow()

    override suspend fun getLastSyncTimestamp(): Long? = withContext(Dispatchers.IO) {
        personDao.getSyncCursor(SYNC_ENTITY_GLOBAL_CONTACTS)?.lastSyncCompletedAt
    }

    override suspend fun resetSyncCursor() = withContext(Dispatchers.IO) {
        personDao.clearSyncCursor(SYNC_ENTITY_GLOBAL_CONTACTS)
    }

    override fun getPersonByIdFlow(id: String): Flow<Person?> {
        return personDao.getPersonWithDetailsByIdFlow(id).map { it?.toDomain() }
    }

    override suspend fun getPersonById(id: String): Person? = withContext(Dispatchers.IO) {
        personDao.getPersonWithDetailsById(id)?.toDomain()
    }

    override fun getAllPeopleFlow(): Flow<List<Person>> {
        return personDao.getAllPeopleWithDetailsFlow().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun getAllPeople(): List<Person> = withContext(Dispatchers.IO) {
        personDao.getAllPeopleWithDetails().map { it.toDomain() }
    }

    override fun getSyncedPeopleFlow(): Flow<List<Person>> {
        return personDao.getSyncedPeopleWithDetailsFlow().map { list -> list.map { it.toDomain() } }
    }

    override fun usesPagedCloudContacts(): Boolean = true

    override fun getPagedCloudContacts(query: String): Flow<PagingData<ContactDirectoryItem.Cloud>> {
        val cleanQuery = query.trim()
        return Pager(
            config = PagingConfig(
                pageSize = 60,
                prefetchDistance = 30,
                initialLoadSize = 90,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { personDao.getPagedSyncedCloudContacts(cleanQuery) }
        ).flow.map { pagingData ->
            pagingData.map { row ->
                val cleanName = row.displayName.trim().ifBlank {
                    row.companyName?.trim()?.ifBlank { null }
                        ?: row.primaryPhone
                        ?: "Unknown Contact"
                }
                ContactDirectoryItem.Cloud(
                    person = Person(
                        id = row.id,
                        displayName = cleanName,
                        companyName = row.companyName,
                        notes = row.notes,
                        createdAt = row.createdAt,
                        updatedAt = row.updatedAt,
                        syncStatus = "SYNCED"
                    ),
                    displayName = cleanName,
                    primaryPhone = row.primaryPhone,
                    companyName = row.companyName,
                    aliasCount = row.aliasCount
                )
            }
        }
    }

    override fun getSyncedCloudContactsCountFlow(): Flow<Int> {
        return personDao.getSyncedPeopleCountFlow()
    }

    override suspend fun getSyncedCloudContactsCount(): Int = withContext(Dispatchers.IO) {
        personDao.getSyncedPeopleCount()
    }

    override suspend fun getSyncedPeople(): List<Person> = withContext(Dispatchers.IO) {
        personDao.getSyncedPeopleWithDetails().map { it.toDomain() }
    }

    override fun searchPeopleFlow(query: String): Flow<List<Person>> {
        return personDao.searchPeopleWithDetailsFlow(query).map { list -> list.map { it.toDomain() } }
    }

    override suspend fun searchPeople(query: String): List<Person> = withContext(Dispatchers.IO) {
        personDao.searchPeopleWithDetails(query).map { it.toDomain() }
    }

    override suspend fun findPersonByNormalizedPhone(normalizedPhone: String): Person? = withContext(Dispatchers.IO) {
        val norm = PhoneNumberNormalizer.normalize(normalizedPhone)
        val phoneMatch = personDao.findPhoneNumberByNormalized(norm) ?: return@withContext null
        personDao.getPersonWithDetailsById(phoneMatch.personId)?.toDomain()
    }

    override suspend fun insertOrUpdatePerson(person: Person) = withContext(Dispatchers.IO) {
        val tenantId = currentBoundTenantId() ?: return@withContext
        val entity = PersonEntity(
            id = person.id,
            displayName = person.displayName,
            companyName = person.companyName,
            notes = person.notes,
            createdAt = person.createdAt,
            updatedAt = System.currentTimeMillis(),
            tenantId = tenantId
        )
        personDao.insertPerson(entity)
    }

    override suspend fun savePhoneNumber(phoneNumber: PhoneNumber) = withContext(Dispatchers.IO) {
        val tenantId = currentBoundTenantId() ?: return@withContext
        val entity = PhoneNumberEntity(
            id = phoneNumber.id,
            personId = phoneNumber.personId,
            phoneNumber = phoneNumber.phoneNumber,
            normalizedNumber = phoneNumber.normalizedNumber,
            phoneType = phoneNumber.phoneType,
            isPrimary = phoneNumber.isPrimary,
            tenantId = tenantId
        )
        personDao.insertPhoneNumber(entity)
    }

    override suspend fun saveAlias(alias: ContactAlias) = withContext(Dispatchers.IO) {
        val tenantId = currentBoundTenantId() ?: return@withContext
        val entity = ContactAliasEntity(
            id = alias.id,
            personId = alias.personId,
            deviceId = alias.deviceId,
            androidContactId = alias.androidContactId,
            aliasName = alias.aliasName,
            phoneNumber = alias.phoneNumber,
            normalizedNumber = alias.normalizedNumber,
            tenantId = tenantId
        )
        personDao.insertAlias(entity)
    }

    override suspend fun getOrCreateCurrentDevice(): Device = withContext(Dispatchers.IO) {
        val tenant = requireActiveTenant(refresh = false)
        val deviceModel = (Build.MODEL ?: "Unknown Device").trim().ifBlank { "Unknown Device" }
        val phone = firestoreService.getDevicePhoneNumber().ifBlank { "Unknown Phone" }
        val ownerName = firestoreService.getDeviceOwnerName().ifBlank { deviceModel }
        val scopedDeviceId = tenantScopedDeviceId(tenant.tenantId, deviceModel)

        // 1. Check local Room first for this tenant by deviceIdentifier or scoped ID
        val existingLocal = personDao.getDeviceByIdentifier(deviceModel)
            ?: personDao.getDeviceById(scopedDeviceId)
            ?: personDao.getDeviceById(deviceModel)
        if (existingLocal != null) {
            return@withContext existingLocal.toDomain()
        }

        // 2. Reinstall / Fresh Room: Check Supabase for existing device in THIS tenant with this model
        try {
            val remoteDeviceResult = supabaseService.fetchDeviceByIdentifier(deviceModel, explicitTenant = tenant)
            val remoteDevice = remoteDeviceResult.getOrNull()
            if (remoteDevice != null) {
                val restoredDevice = DeviceEntity(
                    id = remoteDevice.id,
                    deviceName = remoteDevice.deviceName.ifBlank { ownerName },
                    devicePhone = remoteDevice.devicePhone.ifBlank { phone },
                    deviceIdentifier = remoteDevice.deviceIdentifier,
                    createdAt = parseTimestamp(remoteDevice.createdAt),
                    updatedAt = System.currentTimeMillis(),
                    tenantId = tenant.tenantId
                )
                database.withTransaction {
                    verifyBoundSessionLocked(tenant)
                    personDao.insertDevice(restoredDevice)
                }
                DeveloperLogger.info("DEVICE_RESTORED", "Restored existing device ${remoteDevice.id} for model $deviceModel from Supabase.")
                return@withContext restoredDevice.toDomain()
            }
        } catch (e: Exception) {
            DeveloperLogger.warning("DEVICE_LOOKUP_FAILED", "Failed checking Supabase for model $deviceModel: ${e.message}")
        }

        // 3. New device: Use tenant-scoped device ID so two companies on identical phone models never collide on PK
        val newDevice = DeviceEntity(
            id = scopedDeviceId,
            deviceName = ownerName,
            devicePhone = phone,
            deviceIdentifier = deviceModel,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            tenantId = tenant.tenantId
        )
        database.withTransaction {
            verifyBoundSessionLocked(tenant)
            personDao.insertDevice(newDevice)
        }

        try {
            val supabaseDev = com.example.callog.data.remote.model.SupabaseDevice(
                id = scopedDeviceId,
                deviceName = ownerName,
                devicePhone = phone,
                deviceIdentifier = deviceModel,
                createdAt = formatTimestamp(newDevice.createdAt),
                updatedAt = formatTimestamp(newDevice.updatedAt),
                tenantId = tenant.tenantId
            )
            supabaseService.insertDevice(supabaseDev, explicitTenant = tenant)
            DeveloperLogger.info("DEVICE_CREATED", "Registered new tenant-scoped device $scopedDeviceId in Supabase & Room.")
        } catch (e: Exception) {
            DeveloperLogger.warning("DEVICE_SYNC_PENDING", "Failed to sync device $scopedDeviceId to Supabase immediately: ${e.message}")
        }

        newDevice.toDomain()
    }

    override suspend fun promoteDeviceContactToCrm(contact: com.example.callog.domain.model.DeviceContact): Result<Person> = withContext(Dispatchers.IO) {
        try {
            val device = getOrCreateCurrentDevice()
            val contactDto = com.example.callog.data.provider.ContactDto(
                contactId = contact.androidContactId,
                name = contact.displayName,
                phoneNumbers = contact.phoneNumbers.map { it.number },
                emails = contact.emails,
                photoUri = contact.photoUri,
                isFavorite = contact.isFavorite
            )
            val resolution = resolveAndAttachContact(device.id, contactDto)
            val fullPerson = personDao.getPersonWithDetailsById(resolution.personId)?.toDomain()
            if (fullPerson != null) {
                DeveloperLogger.success("CONTACT_PROMOTED", "Promoted device contact '${contact.displayName}' to CRM Person ${fullPerson.id}")
                Result.success(fullPerson)
            } else {
                Result.failure(Exception("Failed to find resolved person ${resolution.personId} in local database"))
            }
        } catch (e: Exception) {
            DeveloperLogger.error("CONTACT_PROMOTE_FAILED", "Failed to promote device contact: ${e.message}", exception = e)
            Result.failure(e)
        }
    }

    override suspend fun resolveAndAttachContact(
        deviceId: String,
        contact: com.example.callog.data.provider.ContactDto
    ): PersonResolutionResult = withContext(Dispatchers.IO) {
        val tenant = requireActiveTenant(refresh = false)
        val primaryPhone = contact.phoneNumbers.firstOrNull() ?: ""
        val normalizedNumber = PhoneNumberNormalizer.normalize(primaryPhone)

        if (normalizedNumber.isBlank()) {
            val localEntity = database.withTransaction {
                verifyBoundSessionLocked(tenant)
                resolveAndAttachContactUseCase(contact, deviceId, tenant.tenantId)
            }
            return@withContext PersonResolutionResult(
                personId = localEntity.id,
                isFromRemote = false
            )
        }

        // Check local compound alias identity: (deviceId, androidContactId, normalizedNumber)
        val existingAlias = personDao.findAliasByDeviceContactAndPhone(deviceId, contact.contactId, normalizedNumber)
        if (existingAlias != null && existingAlias.syncStatus == "SYNCED") {
            val existingPerson = personDao.getPersonById(existingAlias.personId)
            if (existingPerson != null && existingPerson.syncStatus == "SYNCED") {
                // Already resolved and synced to Supabase - skip redundant remote RPC
                return@withContext PersonResolutionResult(
                    personId = existingAlias.personId,
                    aliasId = existingAlias.id,
                    isFromRemote = false
                )
            }
        }

        // Check if phone number is already canonical and synced locally
        val existingPhone = personDao.findPhoneNumberByNormalized(normalizedNumber)
        if (existingPhone != null && existingPhone.syncStatus == "SYNCED") {
            val existingPerson = personDao.getPersonById(existingPhone.personId)
            if (existingPerson != null && existingPerson.syncStatus == "SYNCED") {
                val aliasId = existingAlias?.id ?: ("ALIAS_" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase())
                if (existingAlias == null) {
                    val aliasEntity = ContactAliasEntity(
                        id = aliasId,
                        personId = existingPerson.id,
                        deviceId = deviceId,
                        androidContactId = contact.contactId,
                        aliasName = contact.name.ifBlank { "Unknown Contact" },
                        phoneNumber = primaryPhone,
                        normalizedNumber = normalizedNumber,
                        syncStatus = "PENDING",
                        tenantId = tenant.tenantId
                    )
                    database.withTransaction {
                        verifyBoundSessionLocked(tenant)
                        personDao.insertAlias(aliasEntity)
                    }
                }
                return@withContext PersonResolutionResult(
                    personId = existingPerson.id,
                    phoneNumberId = existingPhone.id,
                    aliasId = aliasId,
                    isFromRemote = false
                )
            }
        }

        val device = getOrCreateCurrentDevice()
        val request = PersonResolutionRequest(
            deviceId = device.id,
            androidContactId = contact.contactId,
            aliasName = contact.name.ifBlank { "Unknown Contact" },
            phoneNumber = primaryPhone,
            normalizedNumber = normalizedNumber,
            deviceName = device.deviceName,
            devicePhone = device.devicePhone,
            deviceIdentifier = device.deviceIdentifier
        )

        val remoteResult = supabaseService.resolveAndAttachContactRemote(request, explicitTenant = tenant)
        if (remoteResult.isSuccess) {
            val res = remoteResult.getOrThrow()
            val effectiveDeviceId = res.deviceId?.takeIf { it.isNotBlank() } ?: device.id

            // 1. Authoritative server Person: upsert into local Room
            val existing = personDao.getPersonById(res.personId)
            val personEntity = (existing ?: PersonEntity(
                id = res.personId,
                displayName = contact.name.ifBlank { "Unknown Contact" },
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                syncStatus = "SYNCED",
                tenantId = tenant.tenantId
            )).copy(updatedAt = System.currentTimeMillis(), syncStatus = "SYNCED", tenantId = tenant.tenantId)

            val existingPhoneRecord = personDao.findPhoneNumberByNormalized(normalizedNumber)
            val oldPersonId = existingAlias?.personId ?: existingPhoneRecord?.personId

            // 2. Attach phone numbers
            val phoneEntities = mutableListOf<PhoneNumberEntity>()
            contact.phoneNumbers.forEachIndexed { index, rawPhone ->
                val norm = PhoneNumberNormalizer.normalize(rawPhone)
                if (norm.isNotEmpty()) {
                    val existingPhoneRow = if (norm == normalizedNumber) existingPhoneRecord else personDao.findPhoneNumberByNormalized(norm)
                    val phoneEntity = PhoneNumberEntity(
                        id = if (index == 0 && res.phoneNumberId != null) res.phoneNumberId else (existingPhoneRow?.id ?: UUID.randomUUID().toString()),
                        personId = res.personId,
                        phoneNumber = rawPhone,
                        normalizedNumber = norm,
                        phoneType = if (index == 0) "PRIMARY" else (existingPhoneRow?.phoneType ?: "OTHER"),
                        isPrimary = index == 0,
                        syncStatus = "SYNCED",
                        tenantId = tenant.tenantId
                    )
                    phoneEntities.add(phoneEntity)
                }
            }

            // 3. Attach alias (idempotent with compound key deviceId + androidContactId + normalizedNumber)
            val aliasId = res.aliasId ?: existingAlias?.id ?: ("ALIAS_" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase())
            val aliasEntity = ContactAliasEntity(
                id = aliasId,
                personId = res.personId,
                deviceId = effectiveDeviceId,
                androidContactId = contact.contactId,
                aliasName = contact.name.ifBlank { "Unknown Contact" },
                phoneNumber = primaryPhone,
                normalizedNumber = normalizedNumber,
                syncStatus = "SYNCED",
                tenantId = tenant.tenantId
            )

            // Atomic insert within a single tenant-verified database transaction
            database.withTransaction {
                verifyBoundSessionLocked(tenant)
                if (effectiveDeviceId != device.id) {
                    personDao.insertDevicesIgnore(
                        listOf(
                            DeviceEntity(
                                id = effectiveDeviceId,
                                deviceName = device.deviceName,
                                devicePhone = device.devicePhone,
                                deviceIdentifier = device.deviceIdentifier,
                                tenantId = tenant.tenantId
                            )
                        )
                    )
                }
                personDao.insertPersonWithDetails(personEntity, phoneEntities, aliasEntity)
                if (oldPersonId != null && oldPersonId != res.personId) {
                    mergeAndCleanupStalePerson(oldPersonId, res.personId)
                }
            }

            PersonResolutionResult(
                personId = res.personId,
                phoneNumberId = res.phoneNumberId,
                aliasId = aliasId,
                isFromRemote = true
            )
        } else {
            val localEntity = database.withTransaction {
                verifyBoundSessionLocked(tenant)
                resolveAndAttachContactUseCase(contact, device.id, tenant.tenantId)
            }
            PersonResolutionResult(
                personId = localEntity.id,
                isFromRemote = false
            )
        }
    }

    override suspend fun syncContactsFromDevice(): List<Person> = withContext(Dispatchers.IO) {
        val device = getOrCreateCurrentDevice()
        val contacts = contactsProvider.fetchContacts()
        val resolvedPersonIds = mutableSetOf<String>()

        for (contact in contacts) {
            val res = resolveAndAttachContact(device.id, contact)
            resolvedPersonIds.add(res.personId)
        }

        resolvedPersonIds.mapNotNull { personId ->
            personDao.getPersonWithDetailsById(personId)?.toDomain()
        }
    }

    override suspend fun syncGlobalContactsFromSupabase(): Result<List<Person>> = withContext(Dispatchers.IO) {
        val deltaResult = syncGlobalContactsDelta(forceFull = false)
        if (deltaResult.isFailure) {
            val err = deltaResult.exceptionOrNull() ?: Exception("Global delta sync failed")
            DeveloperLogger.error("PersonRepositoryImpl", "Delta sync failed: ${err.message}", exception = err)
            return@withContext Result.failure(err)
        }

        Result.success(getAllPeople())
    }

    override suspend fun syncGlobalContactsDelta(forceFull: Boolean): Result<SyncResult> = withContext(Dispatchers.IO) {
        if (isSyncing.get()) {
            isPending.set(true)
            DeveloperLogger.info("SYNC_COORDINATOR", "Sync already running; single-flight SYNC_PENDING queued.")
            return@withContext Result.success(SyncResult(0, 0, 0, false, 0L))
        }

        syncMutex.withLock {
            isSyncing.set(true)
            var overallSynced = 0
            var overallDeleted = 0
            var overallPages = 0
            val startTime = System.currentTimeMillis()

            try {
                do {
                    isPending.set(false)
                    val passResult = executeDeltaSyncPass(forceFull = forceFull && overallPages == 0)
                    if (passResult.isFailure) {
                        val error = passResult.exceptionOrNull() ?: Exception("Sync pass failed")
                        val syncError = classifyError(error)
                        val retryable = supabaseService.isRetryableException(error)
                        _syncState.value = ContactSyncState.Failed(syncError, retryable)
                        return@withContext Result.failure(error)
                    }
                    val res = passResult.getOrThrow()
                    overallSynced += res.syncedCount
                    overallDeleted += res.deletedCount
                    overallPages += res.pagesCount
                } while (isPending.get())

                val duration = System.currentTimeMillis() - startTime
                val finalResult = SyncResult(
                    syncedCount = overallSynced,
                    deletedCount = overallDeleted,
                    pagesCount = overallPages,
                    hasMore = false,
                    durationMs = duration
                )
                _syncState.value = ContactSyncState.Success(overallSynced, overallDeleted, duration)
                DeveloperLogger.success("GLOBAL_DELTA_SYNC_COMPLETE", "Delta sync completed: $overallSynced contacts upserted, $overallDeleted deleted across $overallPages pages in ${duration}ms.")
                Result.success(finalResult)
            } finally {
                isSyncing.set(false)
            }
        }
    }

    private suspend fun executeDeltaSyncPass(forceFull: Boolean): Result<SyncResult> {
        val tenant = try {
            requireActiveTenant(refresh = true)
        } catch (e: Exception) {
            return Result.failure(e)
        }

        _syncState.value = ContactSyncState.Syncing("Syncing remote device directory...", 0)
        // Ensure all remote devices for THIS tenant exist in Room before applying aliases (prevents FK code 787)
        try {
            val remoteDevices = supabaseService.fetchGlobalDevices(explicitTenant = tenant).getOrNull().orEmpty()
            if (remoteDevices.isNotEmpty()) {
                val deviceEntities = remoteDevices
                    .filter { it.id.isNotBlank() }
                    .map { d ->
                        DeviceEntity(
                            id = d.id,
                            deviceName = d.deviceName.ifBlank { "Device ${d.id}" },
                            devicePhone = d.devicePhone,
                            deviceIdentifier = d.deviceIdentifier.ifBlank { d.id },
                            createdAt = parseTimestamp(d.createdAt),
                            updatedAt = parseTimestamp(d.updatedAt),
                            lastSyncAt = d.lastSyncAt?.let { parseTimestamp(it) },
                            tenantId = tenant.tenantId
                        )
                    }
                if (deviceEntities.isNotEmpty()) {
                    database.withTransaction {
                        verifyBoundSessionLocked(tenant)
                        personDao.insertDevicesIgnore(deviceEntities)
                    }
                }
            }
        } catch (e: Exception) {
            DeveloperLogger.warning("DEVICE_PREFETCH_WARNING", "Non-fatal error prefetching remote devices: ${e.message}")
        }

        _syncState.value = ContactSyncState.Syncing("Reading local checkpoint...", 0)
        val savedCursor = personDao.getSyncCursor(SYNC_ENTITY_GLOBAL_CONTACTS)

        // Stale cursor boundary / tombstone retention window check:
        val now = System.currentTimeMillis()
        val isStale = savedCursor != null && (now - savedCursor.lastSyncCompletedAt > TOMBSTONE_RETENTION_MS)

        val shouldFullSync = forceFull || savedCursor == null || savedCursor.requiresFullSync || isStale
        if (shouldFullSync) {
            DeveloperLogger.info("DELTA_SYNC_INITIAL", "Executing full initial contact synchronization (forceFull=$forceFull, isStale=$isStale).")
            if (forceFull || isStale) {
                database.withTransaction {
                    verifyBoundSessionLocked(tenant)
                    personDao.clearAllSyncedContacts(SYNC_ENTITY_GLOBAL_CONTACTS)
                }
            }
        }

        var currentSinceUpdatedAt: String? = if (shouldFullSync) null else formatTimestamp(savedCursor!!.lastUpdatedAt)
        var currentSinceId: String? = if (shouldFullSync) null else savedCursor!!.lastId
        val cursorDataOlderThanRpcWindow = savedCursor != null && (now - savedCursor.lastUpdatedAt > 25L * 24 * 60 * 60 * 1000)
        var usePostgrestFullSync = shouldFullSync || cursorDataOlderThanRpcWindow
        var hasResetForStaleCursor = false
        var pageIndex = 0
        var totalUpserted = 0
        var totalDeleted = 0
        var hasMore = true

        while (hasMore) {
            pageIndex++
            _syncState.value = ContactSyncState.Syncing("Fetching contacts page $pageIndex...", pageIndex)

            // Bounded retry with exponential backoff & jitter for HTTP 429 rate limiting
            var attempt = 0
            var pageResponse: com.example.callog.data.remote.model.SupabaseDeltaResponse? = null
            var lastFetchError: Throwable? = null

            while (attempt < 3 && pageResponse == null) {
                attempt++
                val fetchResult = supabaseService.fetchContactsDelta(
                    sinceUpdatedAt = currentSinceUpdatedAt,
                    sinceId = currentSinceId,
                    pageSize = DEFAULT_PAGE_SIZE,
                    bypassRpcStaleCheck = usePostgrestFullSync,
                    explicitTenant = tenant
                )
                if (fetchResult.isSuccess) {
                    pageResponse = fetchResult.getOrThrow()
                } else {
                    lastFetchError = fetchResult.exceptionOrNull()
                    if (supabaseService.isRateLimitException(lastFetchError ?: Exception())) {
                        val backoffMs = (1000L * (1 shl (attempt - 1))) + (0..500).random()
                        DeveloperLogger.warning("RATE_LIMIT_BACKOFF", "Supabase HTTP 429 received on page $pageIndex. Backing off ${backoffMs}ms (attempt $attempt/3).")
                        delay(backoffMs)
                    } else if (supabaseService.isAuthExpiredException(lastFetchError ?: Exception())) {
                        DeveloperLogger.warning("AUTH_EXPIRED_RETRY", "Supabase auth session expired on page $pageIndex. Invalidating client & retrying.")
                        supabaseService.invalidateClient()
                    } else {
                        break
                    }
                }
            }

            if (pageResponse == null) {
                val err = lastFetchError ?: Exception("Failed to fetch delta page $pageIndex")
                DeveloperLogger.error("DELTA_PAGE_FETCH_FAILED", "Failed fetching delta page $pageIndex: ${err.message}")
                return Result.failure(err)
            }

            // Stale cursor indicated by server (guard against infinite loop during full sync of >30-day-old records):
            if (pageResponse.requiresFullSync) {
                if (!hasResetForStaleCursor && pageIndex == 1) {
                    hasResetForStaleCursor = true
                    usePostgrestFullSync = true
                    DeveloperLogger.warning("SERVER_STALE_CURSOR", "Server indicated tombstone retention boundary exceeded. Switching to full PostgREST keyset sync.")
                    database.withTransaction {
                        verifyBoundSessionLocked(tenant)
                        personDao.clearAllSyncedContacts(SYNC_ENTITY_GLOBAL_CONTACTS)
                    }
                    currentSinceUpdatedAt = null
                    currentSinceId = null
                    pageIndex = 0
                    continue
                } else {
                    usePostgrestFullSync = true
                    pageIndex--
                    continue
                }
            }

            val contacts = pageResponse.contacts
            if (contacts.isEmpty()) {
                hasMore = false
                val serverTs = parseTimestamp(pageResponse.serverTimestamp)
                val lastUp = savedCursor?.lastUpdatedAt ?: serverTs
                val lastId = savedCursor?.lastId ?: ""
                database.withTransaction {
                    verifyBoundSessionLocked(tenant)
                    personDao.saveSyncCursor(
                        SyncCursorEntity(
                            entityType = SYNC_ENTITY_GLOBAL_CONTACTS,
                            lastUpdatedAt = lastUp,
                            lastId = lastId,
                            serverTimestamp = serverTs,
                            lastSyncCompletedAt = System.currentTimeMillis(),
                            requiresFullSync = false
                        )
                    )
                }
                break
            }

            // Extract and validate batch entities
            val peopleToUpsert = mutableListOf<PersonEntity>()
            val phonesToUpsert = mutableListOf<PhoneNumberEntity>()
            val aliasesToUpsert = mutableListOf<ContactAliasEntity>()
            val peopleIdsToDelete = mutableListOf<String>()

            for (c in contacts) {
                if (c.deletedAt != null) {
                    peopleIdsToDelete.add(c.id)
                    totalDeleted++
                } else {
                    val pUpdatedAt = parseTimestamp(c.updatedAt)
                    peopleToUpsert.add(
                        PersonEntity(
                            id = c.id,
                            displayName = c.displayName.trim().ifBlank { "Unknown Contact" },
                            companyName = c.companyName?.trim()?.ifBlank { null },
                            notes = c.notes?.trim()?.ifBlank { null },
                            createdAt = parseTimestamp(c.createdAt),
                            updatedAt = pUpdatedAt,
                            syncStatus = "SYNCED",
                            deletedAt = null,
                            tenantId = tenant.tenantId
                        )
                    )
                    totalUpserted++

                    for (pn in c.phoneNumbers) {
                        val norm = PhoneNumberNormalizer.normalize(pn.normalizedNumber.ifBlank { pn.phoneNumber })
                        if (norm.isNotBlank()) {
                            phonesToUpsert.add(
                                PhoneNumberEntity(
                                    id = pn.id,
                                    personId = c.id,
                                    phoneNumber = pn.phoneNumber,
                                    normalizedNumber = norm,
                                    phoneType = pn.phoneType,
                                    isPrimary = pn.isPrimary,
                                    createdAt = parseTimestamp(pn.createdAt),
                                    syncStatus = "SYNCED",
                                    updatedAt = pn.updatedAt?.let { parseTimestamp(it) } ?: pUpdatedAt,
                                    deletedAt = pn.deletedAt?.let { parseTimestamp(it) },
                                    tenantId = tenant.tenantId
                                )
                            )
                        }
                    }

                    for (al in c.aliases) {
                        val norm = PhoneNumberNormalizer.normalize(al.normalizedNumber.ifBlank { al.phoneNumber })
                        if (norm.isNotBlank()) {
                            aliasesToUpsert.add(
                                ContactAliasEntity(
                                    id = al.id,
                                    personId = c.id,
                                    deviceId = al.deviceId,
                                    androidContactId = al.androidContactId,
                                    aliasName = al.aliasName.trim().ifBlank { "Unknown Contact" },
                                    phoneNumber = al.phoneNumber,
                                    normalizedNumber = norm,
                                    createdAt = parseTimestamp(al.createdAt),
                                    syncStatus = "SYNCED",
                                    updatedAt = al.updatedAt?.let { parseTimestamp(it) } ?: pUpdatedAt,
                                    deletedAt = al.deletedAt?.let { parseTimestamp(it) },
                                    tenantId = tenant.tenantId
                                )
                            )
                        }
                    }
                }
            }

            val pageCursor = pageResponse.nextCursor
            val checkpointUpdatedAt = if (pageCursor != null) parseTimestamp(pageCursor.updatedAt) else (peopleToUpsert.lastOrNull()?.updatedAt ?: System.currentTimeMillis())
            val checkpointId = pageCursor?.id ?: (peopleToUpsert.lastOrNull()?.id ?: "")
            val serverTimestamp = parseTimestamp(pageResponse.serverTimestamp)

            val newCursor = SyncCursorEntity(
                entityType = SYNC_ENTITY_GLOBAL_CONTACTS,
                lastUpdatedAt = checkpointUpdatedAt,
                lastId = checkpointId,
                serverTimestamp = serverTimestamp,
                lastSyncCompletedAt = System.currentTimeMillis(),
                requiresFullSync = false
            )

            // Ensure any deviceId referenced by incoming aliases exists in Room for this tenant (prevents FK code 787)
            val missingDevicePlaceholders = aliasesToUpsert
                .map { it.deviceId.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .map { devId ->
                    DeviceEntity(
                        id = devId,
                        deviceName = "Remote Device ($devId)",
                        devicePhone = "",
                        deviceIdentifier = devId,
                        tenantId = tenant.tenantId
                    )
                }

            // Atomic tenant-verified Room batch application: aborts cleanly if account/company switched mid-pagination
            try {
                database.withTransaction {
                    verifyBoundSessionLocked(tenant)
                    personDao.applySyncBatch(
                        peopleToUpsert = peopleToUpsert.distinctBy { it.id },
                        phoneNumbersToUpsert = phonesToUpsert.distinctBy { it.normalizedNumber },
                        aliasesToUpsert = aliasesToUpsert.distinctBy { "${it.deviceId}_${it.androidContactId}_${it.normalizedNumber}" },
                        peopleIdsToDelete = peopleIdsToDelete,
                        cursor = newCursor,
                        devicesToEnsure = missingDevicePlaceholders
                    )
                }
                DeveloperLogger.info("DELTA_PAGE_COMMITTED", "Committed page $pageIndex (${contacts.size} records) to Room. Next cursor: (updated_at=$checkpointUpdatedAt, id=$checkpointId).")
            } catch (dbErr: Exception) {
                DeveloperLogger.error("ROOM_BATCH_COMMIT_FAILED", "Failed applying sync batch to Room: ${dbErr.message}", exception = dbErr)
                return Result.failure(dbErr)
            }

            hasMore = pageResponse.hasMore
            if (hasMore && pageCursor != null) {
                currentSinceUpdatedAt = pageCursor.updatedAt
                currentSinceId = pageCursor.id
            } else {
                hasMore = false
            }
        }

        return Result.success(SyncResult(totalUpserted, totalDeleted, pageIndex, false, 0L))
    }

    private fun classifyError(e: Throwable): SyncError {
        return when {
            supabaseService.isRateLimitException(e) -> SyncError.RateLimited(e.message ?: "Rate limit exceeded (HTTP 429)")
            supabaseService.isAuthExpiredException(e) -> SyncError.AuthExpired(e.message ?: "Authentication session expired")
            e is java.net.UnknownHostException || e is java.net.SocketTimeoutException || e is java.io.IOException -> {
                SyncError.Network(e.message ?: "Network connection unavailable", e)
            }
            e is android.database.sqlite.SQLiteException -> SyncError.Database(e.message ?: "Room SQLite error", e)
            else -> SyncError.Unknown(e.message ?: "Unknown sync error", e)
        }
    }

    override suspend fun createGlobalContact(
        name: String,
        phone: String,
        company: String?,
        notes: String?
    ): Result<Person> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = requireActiveTenant(refresh = false)
            val normalized = PhoneNumberNormalizer.normalize(phone)
            val remoteRes = supabaseService.createGlobalPerson(
                name = name,
                phone = phone,
                normalizedPhone = normalized,
                company = company,
                notes = notes,
                explicitTenant = tenant
            )
            val personId = if (remoteRes.isSuccess) {
                remoteRes.getOrThrow().id
            } else {
                "P" + UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
            }

            val now = System.currentTimeMillis()
            val entity = PersonEntity(
                id = personId,
                displayName = name.trim().ifBlank { "New Contact" },
                companyName = company?.trim()?.ifBlank { null },
                notes = notes?.trim()?.ifBlank { null },
                createdAt = now,
                updatedAt = now,
                syncStatus = if (remoteRes.isSuccess) "SYNCED" else "PENDING",
                tenantId = tenant.tenantId
            )

            database.withTransaction {
                verifyBoundSessionLocked(tenant)
                personDao.insertPerson(entity)
                if (normalized.isNotBlank()) {
                    val phoneEntity = PhoneNumberEntity(
                        id = UUID.randomUUID().toString(),
                        personId = personId,
                        phoneNumber = phone.trim(),
                        normalizedNumber = normalized,
                        phoneType = "PRIMARY",
                        isPrimary = true,
                        createdAt = now,
                        syncStatus = if (remoteRes.isSuccess) "SYNCED" else "PENDING",
                        tenantId = tenant.tenantId
                    )
                    personDao.insertPhoneNumber(phoneEntity)
                }
            }

            val created = personDao.getPersonWithDetailsById(personId)?.toDomain()
                ?: Person(
                    id = personId,
                    displayName = name,
                    companyName = company,
                    notes = notes,
                    phoneNumbers = if (normalized.isNotBlank()) listOf(PhoneNumber(id = UUID.randomUUID().toString(), personId = personId, phoneNumber = phone, normalizedNumber = normalized, isPrimary = true)) else emptyList(),
                    aliases = emptyList(),
                    createdAt = now,
                    updatedAt = now
                )

            Result.success(created)
        } catch (e: Exception) {
            DeveloperLogger.error("PersonRepositoryImpl", "Failed to create global contact: ${e.message}")
            Result.failure(e)
        }
    }

    private fun parseTimestamp(isoString: String?): Long {
        if (isoString.isNullOrBlank()) return System.currentTimeMillis()
        return try {
            // Try ISO format
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
            sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
            sdf.parse(isoString)?.time ?: isoString.toLongOrNull() ?: System.currentTimeMillis()
        } catch (e: Exception) {
            try {
                val altSdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
                altSdf.parse(isoString)?.time ?: isoString.toLongOrNull() ?: System.currentTimeMillis()
            } catch (e2: Exception) {
                isoString.toLongOrNull() ?: System.currentTimeMillis()
            }
        }
    }

    private fun formatTimestamp(epochMillis: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date(epochMillis))
    }

    private suspend fun mergeAndCleanupStalePerson(oldPersonId: String, newPersonId: String) {
        try {
            android.util.Log.i("PersonRepository", "Merging stale offline Person $oldPersonId into canonical Person $newPersonId")
            callDao.reassignCallsPersonId(oldPersonId, newPersonId)
            salesCallDao.reassignSalesCallsPersonId(oldPersonId, newPersonId)
            personDao.reassignAliasesPersonId(oldPersonId, newPersonId)
            personDao.deletePhoneNumbersForPerson(oldPersonId)
            personDao.deletePersonById(oldPersonId)
        } catch (e: Exception) {
            android.util.Log.w("PersonRepository", "Error during local person merge/cleanup: ${e.message}")
        }
    }
}

private fun PersonWithDetails.toDomain(): Person {
    return Person(
        id = person.id,
        displayName = person.displayName,
        companyName = person.companyName,
        notes = person.notes,
        phoneNumbers = phoneNumbers.map { it.toDomain() },
        aliases = aliases.map { it.toDomain() },
        createdAt = person.createdAt,
        updatedAt = person.updatedAt,
        syncStatus = person.syncStatus
    )
}

private fun PhoneNumberEntity.toDomain(): PhoneNumber {
    return PhoneNumber(
        id = id,
        personId = personId,
        phoneNumber = phoneNumber,
        normalizedNumber = normalizedNumber,
        phoneType = phoneType,
        isPrimary = isPrimary
    )
}

private fun ContactAliasEntity.toDomain(): ContactAlias {
    return ContactAlias(
        id = id,
        personId = personId,
        deviceId = deviceId,
        androidContactId = androidContactId,
        aliasName = aliasName,
        phoneNumber = phoneNumber,
        normalizedNumber = normalizedNumber
    )
}

private fun DeviceEntity.toDomain(): Device {
    return Device(
        id = id,
        deviceName = deviceName,
        devicePhone = devicePhone,
        deviceIdentifier = deviceIdentifier,
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastSyncAt = lastSyncAt
    )
}
