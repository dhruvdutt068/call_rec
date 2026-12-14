package com.example.callog.data.remote

import android.util.Log
import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.local.entity.SalesCallEntity
import com.example.callog.data.remote.model.SupabaseSalesCall
import com.example.callog.data.repository.FirestoreRepositoryImpl
import com.example.callog.domain.model.SupabaseConfig
import com.example.callog.domain.model.UserProfileDto
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SupabaseService @Inject constructor(
    private val supabaseConfig: SupabaseConfig
) {
    private val TAG = "SupabaseService"

    @Volatile
    private var currentClient: SupabaseClient? = null

    fun invalidateClient() {
        currentClient = null
        Log.d(TAG, "Supabase client invalidated.")
    }

    fun getActiveConfig(): SupabaseConfig = supabaseConfig

    fun getClient(): SupabaseClient {
        currentClient?.let { return it }
        synchronized(this) {
            currentClient?.let { return it }
            require(supabaseConfig.isValid()) {
                "Invalid Supabase configuration: URL must be a valid https://*.supabase.co endpoint and anon key must not be blank."
            }
            Log.d(TAG, "Initializing centralized SupabaseClient -> ${supabaseConfig.url}")
            val created = createSupabaseClient(
                supabaseUrl = supabaseConfig.url,
                supabaseKey = supabaseConfig.apiKey
            ) {
                install(Auth) {
                    autoLoadFromStorage = true
                    alwaysAutoRefresh = true
                    // Fallback to in-memory session storage in non-Android JVM unit tests
                    if (!isAndroidRuntime()) {
                        sessionManager = MemorySessionManager()
                        codeVerifierCache = MemoryCodeVerifierCache()
                    }
                }
                install(Postgrest)
            }
            currentClient = created
            return created
        }
    }

    private fun isAndroidRuntime(): Boolean {
        return try {
            val vmName = System.getProperty("java.vm.name").orEmpty()
            vmName.contains("Dalvik", ignoreCase = true) || vmName.contains("ART", ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    fun getAuth(): Auth = getClient().auth

    internal suspend fun resolveTenant(): SupabaseTenant? {
        val client = getClient()
        val userId = checkNotNull(client.auth.currentSessionOrNull()?.user?.id) {
            "Sign in before syncing company data."
        }
        val id = client.postgrest.rpc(SupabaseDefaults.RPC_APP_TENANT_ID).decodeAs<String?>()
        check(userId == getAuth().currentSessionOrNull()?.user?.id) { "Account changed during sync." }
        return id?.let { SupabaseTenant(userId, it) }
    }

    suspend fun listMyOrganizations(): Result<List<com.example.callog.domain.model.OrganizationMembership>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val userId = checkNotNull(client.auth.currentSessionOrNull()?.user?.id) {
                "Sign in before listing organizations."
            }
            val rows = client.postgrest
                .rpc(SupabaseDefaults.RPC_LIST_MY_ORGANIZATIONS)
                .decodeAs<List<com.example.callog.domain.model.SupabaseOrganizationMembershipDto>>()
            check(userId == getAuth().currentSessionOrNull()?.user?.id) { "Account changed while loading organizations." }
            Result.success(rows.map { it.toDomain() })
        } catch (e: Exception) {
            Log.w(TAG, "Failed listing organizations via RPC: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun setActiveTenant(targetTenantId: String): Result<com.example.callog.domain.model.OrganizationMembership> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val userId = checkNotNull(client.auth.currentSessionOrNull()?.user?.id) {
                "Sign in before switching organizations."
            }
            require(targetTenantId.isNotBlank()) { "Target organization ID is required." }
            val updated = client.postgrest
                .rpc(
                    function = SupabaseDefaults.RPC_SET_ACTIVE_TENANT,
                    parameters = mapOf("p_tenant_id" to targetTenantId)
                )
                .decodeAs<com.example.callog.domain.model.SupabaseOrganizationMembershipDto>()
            check(userId == getAuth().currentSessionOrNull()?.user?.id) { "Account changed while switching organizations." }
            check(updated.tenantId == targetTenantId) { "Server returned unexpected organization after switch." }
            Result.success(updated.toDomain())
        } catch (e: Exception) {
            Log.e(TAG, "Failed switching active organization to $targetTenantId: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun clientFor(tenant: SupabaseTenant): SupabaseClient = getClient().also {
        tenant.checkAccount(it.auth.currentSessionOrNull()?.user?.id)
    }

    private suspend fun resolveOrCheckTenant(explicitTenant: SupabaseTenant?): SupabaseTenant {
        return if (explicitTenant != null) {
            explicitTenant.checkAccount(getAuth().currentSessionOrNull()?.user?.id)
            explicitTenant
        } else {
            checkNotNull(resolveTenant()) { "No company assigned by Supabase." }
        }
    }

    suspend fun fetchUserProfile(userId: String): Result<UserProfileDto?> = withContext(Dispatchers.IO) {
        return@withContext try {
            val profile = getClient().from(SupabaseDefaults.TABLE_USER_PROFILES)
                .select {
                    filter {
                        eq("user_id", userId)
                    }
                    limit(1)
                }
                .decodeList<UserProfileDto>()
                .firstOrNull()
            Result.success(profile)
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching user_profiles for $userId: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun updateUserProfile(
        userId: String,
        fullName: String,
        phone: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val patch = kotlinx.serialization.json.buildJsonObject {
                put("full_name", kotlinx.serialization.json.JsonPrimitive(fullName.trim()))
                put("phone", kotlinx.serialization.json.JsonPrimitive(phone.trim()))
                put("updated_at", kotlinx.serialization.json.JsonPrimitive(java.time.Instant.now().toString()))
            }
            getClient().from(SupabaseDefaults.TABLE_USER_PROFILES).update(patch) {
                filter {
                    eq("user_id", userId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Failed updating user_profiles for $userId: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun testSupabaseConnection(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!supabaseConfig.isValid()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Supabase URL and API Key must be valid and non-blank")
                )
            }

            // Avoid downloading an arbitrary production call to test connectivity.
            checkNotNull(resolveTenant()) { "No company assigned by Supabase." }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Supabase connection test failed", e)
            Result.failure(e)
        }
    }

    internal suspend fun syncSalesCalls(
        tenant: SupabaseTenant,
        calls: List<SalesCallEntity>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabaseCalls = calls.map { entity ->
                tenant.checkWrite(entity.tenantId, SupabaseDefaults.TABLE_SALES_CALLS)
                SupabaseSalesCall(
                    salespersonPhone = FirestoreRepositoryImpl.normalizePhoneNumber(entity.salespersonPhone),
                    salespersonName = entity.salespersonName,
                    buyerPhone = entity.buyerPhone,
                    buyerName = entity.buyerName,
                    callType = entity.callType,
                    callId = entity.callId,
                    duration = entity.duration,
                    createdAt = toUtcIsoString(entity.createdAt),
                    personId = entity.personId,
                    tenantId = tenant.tenantId
                )
            }.distinctBy { "${it.tenantId}_${it.salespersonPhone}_${it.callId}" }

            Log.i(TAG, "Syncing ${supabaseCalls.size} calls to Supabase in chunks (${getActiveConfig().url})...")

            val chunkSize = 100
            val chunks = supabaseCalls.chunked(chunkSize)
            chunks.forEachIndexed { index, chunk ->
                Log.d("SUPABASE", "Uploading chunk ${index + 1}/${chunks.size} (${chunk.size} calls) to Supabase")
                clientFor(tenant).from(SupabaseDefaults.TABLE_SALES_CALLS).upsert(chunk) {
                    onConflict = SupabaseTenant.SALES_CALL_CONFLICT
                }
                clientFor(tenant)
            }

            Log.d("SUPABASE", "Upsert of all ${supabaseCalls.size} calls completed successfully.")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e("SUPABASE", "Error syncing sales calls to Supabase", e)
            DeveloperLogger.error("SUPABASE_UPLOAD_FAILED", "Failed syncing sales calls to Supabase", e)
            Result.failure(e)
        }
    }

    private fun toUtcIsoString(raw: String): String {
        return try {
            if (raw.endsWith("Z")) return raw
            val epoch = raw.toLongOrNull()
            if (epoch != null) {
                return formatTimestamp(epoch)
            }
            val legacySdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            val parsed = legacySdf.parse(raw)
            if (parsed != null) {
                formatTimestamp(parsed.time)
            } else {
                raw
            }
        } catch (e: Exception) {
            raw
        }
    }

    private fun formatTimestamp(epochMillis: Long): String {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
        sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return sdf.format(java.util.Date(epochMillis))
    }

    suspend fun syncPeople(
        people: List<com.example.callog.data.local.entity.PersonEntity>,
        explicitTenant: SupabaseTenant? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val supabasePeople = people.distinctBy { it.id }.map {
                tenant.checkWrite(it.tenantId, SupabaseDefaults.TABLE_PEOPLE)
                com.example.callog.data.remote.model.SupabasePerson(
                    id = it.id,
                    displayName = it.displayName,
                    companyName = it.companyName,
                    notes = it.notes,
                    createdAt = formatTimestamp(it.createdAt),
                    updatedAt = formatTimestamp(it.updatedAt),
                    tenantId = tenant.tenantId
                )
            }
            if (supabasePeople.isNotEmpty()) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_PEOPLE).upsert(supabasePeople) {
                    onConflict = Fields.ID
                }
                clientFor(tenant)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing people to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncPhoneNumbers(
        numbers: List<com.example.callog.data.local.entity.PhoneNumberEntity>,
        explicitTenant: SupabaseTenant? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val supabaseNumbers = numbers.mapNotNull {
                tenant.checkWrite(it.tenantId, SupabaseDefaults.TABLE_PHONE_NUMBERS)
                val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(it.normalizedNumber.ifBlank { it.phoneNumber })
                if (norm.isBlank()) null
                else com.example.callog.data.remote.model.SupabasePhoneNumber(
                    id = it.id,
                    personId = it.personId,
                    phoneNumber = it.phoneNumber,
                    normalizedNumber = norm,
                    phoneType = it.phoneType,
                    isPrimary = it.isPrimary,
                    createdAt = formatTimestamp(it.createdAt),
                    tenantId = tenant.tenantId
                )
            }.distinctBy { it.normalizedNumber }

            if (supabaseNumbers.isNotEmpty()) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_PHONE_NUMBERS).upsert(supabaseNumbers) {
                    onConflict = SupabaseTenant.PHONE_CONFLICT
                }
                clientFor(tenant)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing phone numbers to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncContactAliases(
        aliases: List<com.example.callog.data.local.entity.ContactAliasEntity>,
        explicitTenant: SupabaseTenant? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val supabaseAliases = aliases.mapNotNull {
                tenant.checkWrite(it.tenantId, SupabaseDefaults.TABLE_CONTACT_ALIASES)
                val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(it.normalizedNumber.ifBlank { it.phoneNumber })
                if (norm.isBlank()) null
                else com.example.callog.data.remote.model.SupabaseContactAlias(
                    id = it.id,
                    personId = it.personId,
                    deviceId = it.deviceId,
                    androidContactId = it.androidContactId,
                    aliasName = it.aliasName,
                    phoneNumber = it.phoneNumber,
                    normalizedNumber = norm,
                    createdAt = formatTimestamp(it.createdAt),
                    tenantId = tenant.tenantId
                )
            }.distinctBy { "${it.deviceId}_${it.normalizedNumber}" }

            if (supabaseAliases.isNotEmpty()) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_CONTACT_ALIASES).upsert(supabaseAliases) {
                    onConflict = SupabaseTenant.ALIAS_CONFLICT
                }
                clientFor(tenant)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing contact aliases to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncDevices(
        devices: List<com.example.callog.data.local.entity.DeviceEntity>,
        explicitTenant: SupabaseTenant? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val supabaseDevices = devices.map {
                tenant.checkWrite(it.tenantId, SupabaseDefaults.TABLE_DEVICES)
                com.example.callog.data.remote.model.SupabaseDevice(
                    id = it.id,
                    deviceName = it.deviceName,
                    devicePhone = it.devicePhone,
                    deviceIdentifier = it.deviceIdentifier,
                    createdAt = formatTimestamp(it.createdAt),
                    updatedAt = formatTimestamp(it.updatedAt),
                    lastSyncAt = it.lastSyncAt?.let { ts -> formatTimestamp(ts) },
                    tenantId = tenant.tenantId
                )
            }.distinctBy { it.deviceIdentifier }
            if (supabaseDevices.isNotEmpty()) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_DEVICES).upsert(supabaseDevices) {
                    onConflict = SupabaseTenant.DEVICE_CONFLICT
                }
                clientFor(tenant)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing devices to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalPeople(explicitTenant: SupabaseTenant? = null): Result<List<com.example.callog.data.remote.model.SupabasePerson>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val people = clientFor(tenant).from(SupabaseDefaults.TABLE_PEOPLE)
                .select {
                    filter { eq(Fields.TENANT_ID, tenant.tenantId) }
                }
                .decodeList<com.example.callog.data.remote.model.SupabasePerson>()
            clientFor(tenant)
            people.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PEOPLE) }
            Result.success(people)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global people from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalPhoneNumbers(explicitTenant: SupabaseTenant? = null): Result<List<com.example.callog.data.remote.model.SupabasePhoneNumber>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val numbers = clientFor(tenant).from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                .select {
                    filter { eq(Fields.TENANT_ID, tenant.tenantId) }
                }
                .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()
            clientFor(tenant)
            numbers.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PHONE_NUMBERS) }
            Result.success(numbers)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global phone numbers from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalContactAliases(explicitTenant: SupabaseTenant? = null): Result<List<com.example.callog.data.remote.model.SupabaseContactAlias>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val aliases = clientFor(tenant).from(SupabaseDefaults.TABLE_CONTACT_ALIASES)
                .select {
                    filter { eq(Fields.TENANT_ID, tenant.tenantId) }
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseContactAlias>()
            clientFor(tenant)
            aliases.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_CONTACT_ALIASES) }
            Result.success(aliases)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global contact aliases from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalDevices(explicitTenant: SupabaseTenant? = null): Result<List<com.example.callog.data.remote.model.SupabaseDevice>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val devices = clientFor(tenant).from(SupabaseDefaults.TABLE_DEVICES)
                .select {
                    filter { eq(Fields.TENANT_ID, tenant.tenantId) }
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseDevice>()
            clientFor(tenant)
            devices.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_DEVICES) }
            Result.success(devices)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global devices from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchDeviceByIdentifier(
        identifier: String,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.SupabaseDevice?> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val devices = clientFor(tenant).from(SupabaseDefaults.TABLE_DEVICES)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.DEVICE_IDENTIFIER, identifier)
                    }
                    limit(1)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseDevice>()
            clientFor(tenant)
            devices.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_DEVICES) }
            Result.success(devices.firstOrNull())
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching device by identifier from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun insertDevice(
        device: com.example.callog.data.remote.model.SupabaseDevice,
        explicitTenant: SupabaseTenant? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val scoped = device.copy(tenantId = tenant.tenantId)
            clientFor(tenant).from(SupabaseDefaults.TABLE_DEVICES)
                .upsert(scoped) {
                    onConflict = SupabaseTenant.DEVICE_CONFLICT
                }
            clientFor(tenant)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error upserting device to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun createGlobalPerson(
        name: String,
        phone: String,
        normalizedPhone: String,
        company: String? = null,
        notes: String? = null,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.SupabasePerson> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(if (normalizedPhone.isNotBlank()) normalizedPhone else phone)
            val client = clientFor(tenant)
            val now = formatTimestamp(System.currentTimeMillis())

            if (norm.isNotBlank()) {
                val existingPhones = client.from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                    .select {
                        filter {
                            eq(Fields.TENANT_ID, tenant.tenantId)
                            eq(Fields.NORMALIZED_NUMBER, norm)
                        }
                        limit(1)
                    }
                    .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()
                existingPhones.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PHONE_NUMBERS) }

                if (existingPhones.isNotEmpty()) {
                    val existingPersonId = existingPhones.first().personId
                    val existingPeople = client.from(SupabaseDefaults.TABLE_PEOPLE)
                        .select {
                            filter {
                                eq(Fields.TENANT_ID, tenant.tenantId)
                                eq(Fields.ID, existingPersonId)
                            }
                            limit(1)
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabasePerson>()
                    existingPeople.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PEOPLE) }

                    if (existingPeople.isNotEmpty()) {
                        val existing = existingPeople.first()
                        val updated = existing.copy(
                            displayName = if (existing.displayName.isBlank() || existing.displayName == "Unknown Contact") name.trim() else existing.displayName,
                            companyName = company?.trim()?.ifBlank { null } ?: existing.companyName,
                            notes = notes?.trim()?.ifBlank { null } ?: existing.notes,
                            updatedAt = now,
                            tenantId = tenant.tenantId
                        )
                        clientFor(tenant).from(SupabaseDefaults.TABLE_PEOPLE).upsert(updated) { onConflict = Fields.ID }
                        clientFor(tenant)
                        Log.i(TAG, "Reused existing canonical person ${existing.id} for phone ${com.example.callog.core.utils.PhoneNumberNormalizer.mask(phone)}")
                        return@withContext Result.success(updated)
                    }
                }
            }

            val personId = "P" + java.util.UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
            val person = com.example.callog.data.remote.model.SupabasePerson(
                id = personId,
                displayName = name.trim().ifBlank { "New Contact" },
                companyName = company?.trim()?.ifBlank { null },
                notes = notes?.trim()?.ifBlank { null },
                createdAt = now,
                updatedAt = now,
                tenantId = tenant.tenantId
            )
            clientFor(tenant).from(SupabaseDefaults.TABLE_PEOPLE).insert(person)

            if (norm.isNotBlank()) {
                val phoneRecord = com.example.callog.data.remote.model.SupabasePhoneNumber(
                    id = java.util.UUID.randomUUID().toString(),
                    personId = personId,
                    phoneNumber = phone.trim(),
                    normalizedNumber = norm,
                    phoneType = "PRIMARY",
                    isPrimary = true,
                    createdAt = now,
                    tenantId = tenant.tenantId
                )
                clientFor(tenant).from(SupabaseDefaults.TABLE_PHONE_NUMBERS).upsert(phoneRecord) {
                    onConflict = SupabaseTenant.PHONE_CONFLICT
                }
            }
            clientFor(tenant)

            Log.i(TAG, "Created new canonical person $personId for phone ${com.example.callog.core.utils.PhoneNumberNormalizer.mask(phone)}")
            Result.success(person)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating global person in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun resolveAndAttachContactRemote(
        request: com.example.callog.data.remote.model.PersonResolutionRequest,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.PersonResolutionResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val client = clientFor(tenant)
            val sanitizedRequest = request.copy(
                normalizedNumber = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(
                    request.normalizedNumber.ifBlank { request.phoneNumber }
                )
            )
            val rpcResult = client.postgrest.rpc(
                function = SupabaseDefaults.RPC_RESOLVE_AND_ATTACH_CONTACT,
                parameters = sanitizedRequest
            ).decodeAs<com.example.callog.data.remote.model.PersonResolutionResponse>()
            clientFor(tenant)
            tenant.checkRow(rpcResult.tenantId, SupabaseDefaults.RPC_RESOLVE_AND_ATTACH_CONTACT)

            Log.i(TAG, "Server resolved identity: person_id=${rpcResult.personId} for phone ${com.example.callog.core.utils.PhoneNumberNormalizer.mask(request.phoneNumber)}")
            Result.success(rpcResult)
        } catch (e: Exception) {
            Log.e(TAG, "Error executing resolve_and_attach_contact RPC on Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadStages(tenant: SupabaseTenant): Result<List<com.example.callog.data.remote.model.SupabaseLeadStage>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val stages = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_STAGES)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadStage>()
            clientFor(tenant)
            stages.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_STAGES) }
            Result.success(stages)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead stages from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadStatuses(tenant: SupabaseTenant): Result<List<com.example.callog.data.remote.model.SupabaseLeadStatus>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val statuses = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_STATUSES)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadStatus>()
            clientFor(tenant)
            statuses.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_STATUSES) }
            Result.success(statuses)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead statuses from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchTeamMembers(tenant: SupabaseTenant): Result<List<com.example.callog.data.remote.model.SupabaseTeamMember>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val rows = clientFor(tenant).postgrest
                .rpc(SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS)
                .decodeAs<List<com.example.callog.data.remote.model.SupabaseTenantTeamMemberDto>>()
            clientFor(tenant)
            rows.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.RPC_GET_TENANT_TEAM_MEMBERS) }
            val members = rows.map { p ->
                com.example.callog.data.remote.model.SupabaseTeamMember(
                    id = p.id,
                    name = p.fullName.ifBlank { p.email.ifBlank { p.id.take(8) } },
                    role = p.roles.firstOrNull().orEmpty(),
                    phone = p.phone,
                    email = p.email,
                    mobile = p.phone,
                    isActive = p.isActive,
                    supabaseUserId = p.id,
                    tenantId = p.tenantId
                )
            }
            Result.success(members)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching tenant team members via RPC", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchNextActions(tenant: SupabaseTenant): Result<List<com.example.callog.data.remote.model.SupabaseNextAction>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val actions = clientFor(tenant).from(SupabaseDefaults.TABLE_NEXT_ACTIONS)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseNextAction>()
            clientFor(tenant)
            actions.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_NEXT_ACTIONS) }
            Result.success(actions)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching next_actions from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadSources(tenant: SupabaseTenant): Result<List<com.example.callog.data.remote.model.SupabaseLeadSource>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val sources = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_SOURCES)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadSource>()
            clientFor(tenant)
            sources.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_SOURCES) }
            Result.success(sources)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_sources from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadsMaster(
        tenant: SupabaseTenant,
        stageId: Long? = null,
        sinceUpdatedAt: String? = null,
        ownerUserId: String? = null,
        offset: Long = 0,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadMaster>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val leads = clientFor(tenant).from(SupabaseDefaults.TABLE_LEADS_MASTER)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (stageId != null) {
                            eq(Fields.FK_LEAD_STAGE, stageId)
                        }
                        if (!sinceUpdatedAt.isNullOrBlank()) {
                            gte(Fields.UPDATED_AT, sinceUpdatedAt)
                        }
                        if (!ownerUserId.isNullOrBlank()) {
                            or {
                                eq(Fields.FK_SALES_OWNER, ownerUserId)
                                eq(Fields.FK_PRESALES_OWNER, ownerUserId)
                            }
                        }
                    }
                    order(column = Fields.UPDATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    order(column = Fields.ID, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    range(offset, offset + limit - 1)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            clientFor(tenant)
            leads.forEach(tenant::checkLead)
            Result.success(leads)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching leads_master from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchAllLeadsMasterPaginated(
        tenant: SupabaseTenant,
        sinceUpdatedAt: String? = null,
        ownerUserId: String? = null,
        pageSize: Long = 500,
        maxPages: Int = 20
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadMaster>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val all = mutableListOf<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            var page = 0
            while (page < maxPages) {
                val res = fetchLeadsMaster(
                    tenant = tenant,
                    sinceUpdatedAt = sinceUpdatedAt,
                    ownerUserId = ownerUserId,
                    offset = page * pageSize,
                    limit = pageSize
                )
                if (res.isFailure) {
                    return@withContext res
                }
                val batch = res.getOrDefault(emptyList())
                all.addAll(batch)
                if (batch.size < pageSize) break
                page++
            }
            Result.success(all)
        } catch (e: Exception) {
            Log.e(TAG, "Error paginating leads_master from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun createLeadMaster(
        tenant: SupabaseTenant,
        payload: com.example.callog.data.remote.model.SupabaseLeadMasterInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadMaster> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkInsert(payload)
            val created = if (!payload.fkHashKey.isNullOrBlank()) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_LEADS_MASTER)
                    .upsert(payload) {
                        onConflict = SupabaseTenant.LEAD_CONFLICT
                        select()
                    }
                    .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            } else {
                clientFor(tenant).from(SupabaseDefaults.TABLE_LEADS_MASTER)
                    .insert(payload) {
                        select()
                    }
                    .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            }
            clientFor(tenant)
            tenant.checkLead(created)
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead in leads_master", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadMaster(
        tenant: SupabaseTenant,
        leadId: Long,
        patch: com.example.callog.data.remote.model.SupabaseLeadMasterPatch
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            clientFor(tenant).from(SupabaseDefaults.TABLE_LEADS_MASTER).update(patch) {
                filter {
                    eq(Fields.TENANT_ID, tenant.tenantId)
                    eq(Fields.ID, leadId)
                }
                select()
            }.decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
                .also(tenant::checkLead)
            clientFor(tenant)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating leads_master row leadId=$leadId", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadMasterFields(
        tenant: SupabaseTenant,
        leadId: Long,
        fields: kotlinx.serialization.json.JsonObject
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            require(Fields.TENANT_ID !in fields) { "Cannot reassign a lead to another company." }
            clientFor(tenant).from(SupabaseDefaults.TABLE_LEADS_MASTER).update(fields) {
                filter {
                    eq(Fields.TENANT_ID, tenant.tenantId)
                    eq(Fields.ID, leadId)
                }
                select()
            }.decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
                .also(tenant::checkLead)
            clientFor(tenant)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error patching fields in leads_master for leadId=$leadId", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadMasterStage(tenant: SupabaseTenant, leadId: Long, newStageId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val now = formatTimestamp(System.currentTimeMillis())
        val payload = kotlinx.serialization.json.buildJsonObject {
            put(Fields.FK_LEAD_STAGE, kotlinx.serialization.json.JsonPrimitive(newStageId))
            put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
        }
        updateLeadMasterFields(tenant, leadId, payload)
    }

    internal suspend fun updateLeadMasterStatus(tenant: SupabaseTenant, leadId: Long, newStatusId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val now = formatTimestamp(System.currentTimeMillis())
        val payload = kotlinx.serialization.json.buildJsonObject {
            put(Fields.FK_LEAD_STATUS, kotlinx.serialization.json.JsonPrimitive(newStatusId))
            put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
        }
        updateLeadMasterFields(tenant, leadId, payload)
    }

    internal suspend fun updateLeadMasterTouchpoint(
        tenant: SupabaseTenant,
        leadId: Long,
        lastCallAt: String? = null,
        lastWaAt: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val now = formatTimestamp(System.currentTimeMillis())
        val payload = kotlinx.serialization.json.buildJsonObject {
            put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
            if (!lastCallAt.isNullOrBlank()) {
                put(Fields.LAST_CALL_CONTACTED_AT, kotlinx.serialization.json.JsonPrimitive(lastCallAt))
            }
            if (!lastWaAt.isNullOrBlank()) {
                put(Fields.LAST_WA_CONTACTED_AT, kotlinx.serialization.json.JsonPrimitive(lastWaAt))
            }
        }
        updateLeadMasterFields(tenant, leadId, payload)
    }

    internal suspend fun createLeadTask(
        tenant: SupabaseTenant,
        task: com.example.callog.data.remote.model.SupabaseLeadTaskInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadTask> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkWrite(task.tenantId, SupabaseDefaults.TABLE_LEAD_TASKS)
            val created = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_TASKS)
                .insert(task) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadTask>()
            clientFor(tenant)
            tenant.checkRow(created.tenantId, SupabaseDefaults.TABLE_LEAD_TASKS)
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead task in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadTask(
        tenant: SupabaseTenant,
        taskId: Long,
        status: String,
        outcome: String,
        completedAt: String?,
        completedByName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val now = formatTimestamp(System.currentTimeMillis())
            val payload = kotlinx.serialization.json.buildJsonObject {
                put(Fields.STATUS, kotlinx.serialization.json.JsonPrimitive(status))
                put(Fields.OUTCOME, kotlinx.serialization.json.JsonPrimitive(outcome))
                if (completedAt != null) {
                    put(Fields.COMPLETED_AT, kotlinx.serialization.json.JsonPrimitive(completedAt))
                } else {
                    put(Fields.COMPLETED_AT, kotlinx.serialization.json.JsonNull)
                }
                put(Fields.COMPLETED_BY_NAME, kotlinx.serialization.json.JsonPrimitive(completedByName))
                put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
            }
            val updated = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_TASKS).update(payload) {
                filter {
                    eq(Fields.TENANT_ID, tenant.tenantId)
                    eq(Fields.ID, taskId)
                }
                select()
            }.decodeSingle<com.example.callog.data.remote.model.SupabaseLeadTask>()
            clientFor(tenant)
            tenant.checkRow(updated.tenantId, SupabaseDefaults.TABLE_LEAD_TASKS)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead task $taskId in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun createLeadNote(
        tenant: SupabaseTenant,
        note: com.example.callog.data.remote.model.SupabaseLeadNoteInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadNote> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkWrite(note.tenantId, SupabaseDefaults.TABLE_LEAD_NOTES)
            val created = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_NOTES)
                .insert(note) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadNote>()
            clientFor(tenant)
            tenant.checkRow(created.tenantId, SupabaseDefaults.TABLE_LEAD_NOTES)
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead note in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadConsultations(
        tenant: SupabaseTenant,
        leadId: Long? = null,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadConsultation>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val items = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (leadId != null) {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.SCHEDULED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadConsultation>()
            clientFor(tenant)
            items.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_CONSULTATIONS) }
            Result.success(items)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_consultations from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun createLeadConsultation(
        tenant: SupabaseTenant,
        consultation: com.example.callog.data.remote.model.SupabaseLeadConsultationInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadConsultation> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkWrite(consultation.tenantId, SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
            val created = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
                .insert(consultation) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadConsultation>()
            clientFor(tenant)
            tenant.checkRow(created.tenantId, SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead_consultation in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadConsultationOutcome(
        tenant: SupabaseTenant,
        consultationId: Long,
        status: String,
        outcome: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val now = formatTimestamp(System.currentTimeMillis())
            val payload = kotlinx.serialization.json.buildJsonObject {
                put(Fields.STATUS, kotlinx.serialization.json.JsonPrimitive(status))
                put(Fields.OUTCOME, kotlinx.serialization.json.JsonPrimitive(outcome))
                put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
            }
            val updated = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS).update(payload) {
                filter {
                    eq(Fields.TENANT_ID, tenant.tenantId)
                    eq(Fields.ID, consultationId)
                }
                select()
            }.decodeSingle<com.example.callog.data.remote.model.SupabaseLeadConsultation>()
            clientFor(tenant)
            tenant.checkRow(updated.tenantId, SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead_consultation $consultationId in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadRequirements(
        tenant: SupabaseTenant,
        leadId: Long? = null,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadRequirement>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val items = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (leadId != null) {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.UPDATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            clientFor(tenant)
            items.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_REQUIREMENTS) }
            Result.success(items)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_requirements from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun createLeadRequirement(
        tenant: SupabaseTenant,
        requirement: com.example.callog.data.remote.model.SupabaseLeadRequirementInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadRequirement> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkWrite(requirement.tenantId, SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
            val saved = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .insert(requirement) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            clientFor(tenant)
            tenant.checkRow(saved.tenantId, SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
            Result.success(saved)
        } catch (e: Exception) {
            Log.e(TAG, "Error inserting lead_requirement in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun updateLeadRequirement(
        tenant: SupabaseTenant,
        requirementId: Long,
        requirement: com.example.callog.data.remote.model.SupabaseLeadRequirementInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadRequirement> = withContext(Dispatchers.IO) {
        return@withContext try {
            tenant.checkWrite(requirement.tenantId, SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
            val saved = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .update(requirement) {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.ID, requirementId)
                    }
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            clientFor(tenant)
            tenant.checkRow(saved.tenantId, SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
            Result.success(saved)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead_requirement $requirementId in Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchSalesCalls(
        tenant: SupabaseTenant,
        limit: Long = 500
    ): Result<List<com.example.callog.data.remote.model.SupabaseSalesCall>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val calls = clientFor(tenant).from(SupabaseDefaults.TABLE_SALES_CALLS)
                .select {
                    filter { eq(Fields.TENANT_ID, tenant.tenantId) }
                    order(column = Fields.CREATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseSalesCall>()
            clientFor(tenant)
            calls.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_SALES_CALLS) }
            Result.success(calls)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching sales_calls from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadTasks(
        tenant: SupabaseTenant,
        leadId: Long? = null,
        assigneeId: String? = null,
        limit: Long = 500
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadTask>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tasks = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_TASKS)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (leadId != null) {
                            eq(Fields.LEAD_ID, leadId)
                        }
                        if (!assigneeId.isNullOrBlank()) {
                            eq(Fields.FK_ASSIGNEE, assigneeId)
                        }
                    }
                    order(column = Fields.DUE_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadTask>()
            clientFor(tenant)
            tasks.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_TASKS) }
            Result.success(tasks)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_tasks from Supabase", e)
            Result.failure(e)
        }
    }

    internal suspend fun fetchLeadNotes(
        tenant: SupabaseTenant,
        leadId: Long? = null,
        limit: Long = 100
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadNote>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val notes = clientFor(tenant).from(SupabaseDefaults.TABLE_LEAD_NOTES)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (leadId != null) {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.CREATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadNote>()
            clientFor(tenant)
            notes.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_LEAD_NOTES) }
            Result.success(notes)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_notes from Supabase", e)
            Result.failure(e)
        }
    }

    // ====================================================================
    // GLOBAL CONTACTS DELTA SYNC
    // ====================================================================

    suspend fun fetchContactsDeltaRpc(
        sinceUpdatedAt: String? = null,
        sinceId: String? = null,
        pageSize: Int = 100,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val client = clientFor(tenant)
            val request = com.example.callog.data.remote.model.GetContactsDeltaRequest(
                sinceUpdatedAt = sinceUpdatedAt?.ifBlank { null },
                sinceId = sinceId?.ifBlank { null },
                pageSize = pageSize
            )
            val response = client.postgrest.rpc(
                function = "get_contacts_delta",
                parameters = request
            ).decodeAs<com.example.callog.data.remote.model.SupabaseDeltaResponse>()
            clientFor(tenant)
            tenant.checkRow(response.tenantId, "get_contacts_delta")
            response.contacts.forEach { contact ->
                tenant.checkRow(contact.tenantId, SupabaseDefaults.TABLE_PEOPLE)
                contact.phoneNumbers.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PHONE_NUMBERS) }
                contact.aliases.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_CONTACT_ALIASES) }
            }

            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchContactsDeltaPostgrest(
        sinceUpdatedAt: String? = null,
        sinceId: String? = null,
        pageSize: Int = 100,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val client = clientFor(tenant)
            val limitWithOverflow = (pageSize + 1).toLong()

            val rawPeople = client.from(SupabaseDefaults.TABLE_PEOPLE)
                .select {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        if (!sinceUpdatedAt.isNullOrBlank()) {
                            if (!sinceId.isNullOrBlank()) {
                                or {
                                    gt(Fields.UPDATED_AT, sinceUpdatedAt)
                                    and {
                                        eq(Fields.UPDATED_AT, sinceUpdatedAt)
                                        gt(Fields.ID, sinceId)
                                    }
                                }
                            } else {
                                gt(Fields.UPDATED_AT, sinceUpdatedAt)
                            }
                        }
                    }
                    order(column = Fields.UPDATED_AT, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                    order(column = Fields.ID, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                    limit(limitWithOverflow)
                }
                .decodeList<com.example.callog.data.remote.model.SupabasePerson>()
            clientFor(tenant)
            rawPeople.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PEOPLE) }

            val hasMore = rawPeople.size > pageSize
            val pagePeople = if (hasMore) rawPeople.take(pageSize) else rawPeople

            if (pagePeople.isEmpty()) {
                val serverNow = formatTimestamp(System.currentTimeMillis())
                return@withContext Result.success(
                    com.example.callog.data.remote.model.SupabaseDeltaResponse(
                        contacts = emptyList(),
                        serverTimestamp = serverNow,
                        hasMore = false,
                        nextCursor = null,
                        minimumSupportedSyncTimestamp = null,
                        requiresFullSync = false,
                        tenantId = tenant.tenantId
                    )
                )
            }

            val personIds = pagePeople.map { it.id }

            val phones = personIds.chunked(100).flatMap { chunk ->
                try {
                    clientFor(tenant).from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                        .select {
                            filter {
                                eq(Fields.TENANT_ID, tenant.tenantId)
                                isIn(Fields.PERSON_ID, chunk)
                            }
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()
                        .also { list -> list.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_PHONE_NUMBERS) } }
                } catch (e: Exception) {
                    emptyList()
                }
            }

            val aliases = personIds.chunked(100).flatMap { chunk ->
                try {
                    clientFor(tenant).from(SupabaseDefaults.TABLE_CONTACT_ALIASES)
                        .select {
                            filter {
                                eq(Fields.TENANT_ID, tenant.tenantId)
                                isIn(Fields.PERSON_ID, chunk)
                            }
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabaseContactAlias>()
                        .also { list -> list.forEach { tenant.checkRow(it.tenantId, SupabaseDefaults.TABLE_CONTACT_ALIASES) } }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            clientFor(tenant)

            val phonesByPerson = phones.groupBy { it.personId }
            val aliasesByPerson = aliases.groupBy { it.personId }

            val deltaContacts = pagePeople.map { p ->
                com.example.callog.data.remote.model.SupabaseDeltaContact(
                    id = p.id,
                    displayName = p.displayName,
                    companyName = p.companyName,
                    notes = p.notes,
                    createdAt = p.createdAt,
                    updatedAt = p.updatedAt,
                    deletedAt = p.deletedAt,
                    phoneNumbers = phonesByPerson[p.id] ?: emptyList(),
                    aliases = aliasesByPerson[p.id] ?: emptyList(),
                    tenantId = p.tenantId
                )
            }

            val lastPerson = pagePeople.lastOrNull()
            val nextCursor = if (lastPerson != null) {
                com.example.callog.data.remote.model.SupabaseDeltaCursor(
                    updatedAt = lastPerson.updatedAt,
                    id = lastPerson.id
                )
            } else null

            val serverNow = formatTimestamp(System.currentTimeMillis())

            Result.success(
                com.example.callog.data.remote.model.SupabaseDeltaResponse(
                    contacts = deltaContacts,
                    serverTimestamp = serverNow,
                    hasMore = hasMore,
                    nextCursor = nextCursor,
                    minimumSupportedSyncTimestamp = null,
                    requiresFullSync = false,
                    tenantId = tenant.tenantId
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error executing PostgREST keyset delta fetch: ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun fetchContactsDelta(
        sinceUpdatedAt: String? = null,
        sinceId: String? = null,
        pageSize: Int = 100,
        bypassRpcStaleCheck: Boolean = false,
        explicitTenant: SupabaseTenant? = null
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        if (bypassRpcStaleCheck) {
            return@withContext fetchContactsDeltaPostgrest(sinceUpdatedAt, sinceId, pageSize, explicitTenant)
        }

        val rpcResult = fetchContactsDeltaRpc(sinceUpdatedAt, sinceId, pageSize, explicitTenant)
        if (rpcResult.isSuccess) {
            return@withContext rpcResult
        }

        val err = rpcResult.exceptionOrNull()
        val errMsg = err?.message.orEmpty()
        if (errMsg.contains("PGRST202") || errMsg.contains("Could not find the function", ignoreCase = true) || errMsg.contains("404")) {
            Log.w(TAG, "get_contacts_delta RPC not available on server; falling back to PostgREST keyset query: $errMsg")
            return@withContext fetchContactsDeltaPostgrest(sinceUpdatedAt, sinceId, pageSize, explicitTenant)
        }

        Result.failure(err ?: Exception("Unknown error in fetchContactsDelta"))
    }

    suspend fun softDeletePersonRemote(
        personId: String,
        explicitTenant: SupabaseTenant? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tenant = resolveOrCheckTenant(explicitTenant)
            val client = clientFor(tenant)
            val now = formatTimestamp(System.currentTimeMillis())
            try {
                client.postgrest.rpc(
                    function = "soft_delete_person",
                    parameters = mapOf("p_person_id" to personId)
                )
                clientFor(tenant)
                return@withContext Result.success(true)
            } catch (rpcErr: Exception) {
                clientFor(tenant).from(SupabaseDefaults.TABLE_PEOPLE).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.ID, personId)
                    }
                }
                clientFor(tenant).from(SupabaseDefaults.TABLE_PHONE_NUMBERS).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.PERSON_ID, personId)
                    }
                }
                clientFor(tenant).from(SupabaseDefaults.TABLE_CONTACT_ALIASES).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter {
                        eq(Fields.TENANT_ID, tenant.tenantId)
                        eq(Fields.PERSON_ID, personId)
                    }
                }
                clientFor(tenant)
                Result.success(true)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error soft-deleting person $personId: ${e.message}", e)
            Result.failure(e)
        }
    }

    fun isRateLimitException(e: Throwable): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return msg.contains("429") || msg.contains("rate limit") || msg.contains("too many requests")
    }

    fun isAuthExpiredException(e: Throwable): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return msg.contains("401") || msg.contains("jwt") || msg.contains("expired") || msg.contains("unauthorized")
    }

    fun isRetryableException(e: Throwable): Boolean {
        if (isRateLimitException(e) || isAuthExpiredException(e)) return true
        val msg = e.message.orEmpty().lowercase()
        return msg.contains("timeout") || msg.contains("connect") || msg.contains("500") || msg.contains("502") || msg.contains("503") || msg.contains("504") || e is java.io.IOException
    }
}
