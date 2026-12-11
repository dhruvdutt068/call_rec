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

            // Test connectivity using the centralized SupabaseClient instance
            getClient().from(SupabaseDefaults.TABLE_SALES_CALLS)
                .select {
                    limit(1)
                }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Supabase connection test failed", e)
            Result.failure(e)
        }
    }

    suspend fun syncSalesCalls(calls: List<SalesCallEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabaseCalls = calls.map { entity ->
                SupabaseSalesCall(
                    salespersonPhone = FirestoreRepositoryImpl.normalizePhoneNumber(entity.salespersonPhone),
                    salespersonName = entity.salespersonName,
                    buyerPhone = entity.buyerPhone,
                    buyerName = entity.buyerName,
                    callType = entity.callType,
                    callId = entity.callId,
                    duration = entity.duration,
                    createdAt = toUtcIsoString(entity.createdAt),
                    personId = entity.personId
                )
            }.distinctBy { "${it.salespersonPhone}_${it.callId}" }

            Log.i(TAG, "Syncing ${supabaseCalls.size} calls to Supabase in chunks (${getActiveConfig().url})...")
            
            val chunkSize = 100
            val chunks = supabaseCalls.chunked(chunkSize)
            chunks.forEachIndexed { index, chunk ->
                Log.d("SUPABASE", "Uploading chunk ${index + 1}/${chunks.size} (${chunk.size} calls) to Supabase")
                getClient().from(SupabaseDefaults.TABLE_SALES_CALLS).upsert(chunk) {
                    onConflict = "${Fields.SALESPERSON_PHONE},${Fields.CALL_ID}"
                }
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

    suspend fun syncPeople(people: List<com.example.callog.data.local.entity.PersonEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabasePeople = people.distinctBy { it.id }.map {
                com.example.callog.data.remote.model.SupabasePerson(
                    id = it.id,
                    displayName = it.displayName,
                    companyName = it.companyName,
                    notes = it.notes,
                    createdAt = formatTimestamp(it.createdAt),
                    updatedAt = formatTimestamp(it.updatedAt)
                )
            }
            getClient().from(SupabaseDefaults.TABLE_PEOPLE).upsert(supabasePeople) {
                onConflict = Fields.ID
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing people to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncPhoneNumbers(numbers: List<com.example.callog.data.local.entity.PhoneNumberEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabaseNumbers = numbers.mapNotNull {
                val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(it.normalizedNumber.ifBlank { it.phoneNumber })
                if (norm.isBlank()) null
                else com.example.callog.data.remote.model.SupabasePhoneNumber(
                    id = it.id,
                    personId = it.personId,
                    phoneNumber = it.phoneNumber,
                    normalizedNumber = norm,
                    phoneType = it.phoneType,
                    isPrimary = it.isPrimary,
                    createdAt = formatTimestamp(it.createdAt)
                )
            }.distinctBy { it.normalizedNumber }

            if (supabaseNumbers.isNotEmpty()) {
                getClient().from(SupabaseDefaults.TABLE_PHONE_NUMBERS).upsert(supabaseNumbers) {
                    onConflict = Fields.NORMALIZED_NUMBER
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing phone numbers to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncContactAliases(aliases: List<com.example.callog.data.local.entity.ContactAliasEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabaseAliases = aliases.mapNotNull {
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
                    createdAt = formatTimestamp(it.createdAt)
                )
            }.distinctBy { "${it.deviceId}_${it.normalizedNumber}" }

            if (supabaseAliases.isNotEmpty()) {
                getClient().from(SupabaseDefaults.TABLE_CONTACT_ALIASES).upsert(supabaseAliases) {
                    onConflict = "${Fields.DEVICE_ID},${Fields.NORMALIZED_NUMBER}"
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing contact aliases to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun syncDevices(devices: List<com.example.callog.data.local.entity.DeviceEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            val supabaseDevices = devices.map {
                com.example.callog.data.remote.model.SupabaseDevice(
                    id = it.id,
                    deviceName = it.deviceName,
                    devicePhone = it.devicePhone,
                    deviceIdentifier = it.deviceIdentifier,
                    createdAt = formatTimestamp(it.createdAt),
                    updatedAt = formatTimestamp(it.updatedAt),
                    lastSyncAt = it.lastSyncAt?.let { ts -> formatTimestamp(ts) }
                )
            }
            getClient().from(SupabaseDefaults.TABLE_DEVICES).upsert(supabaseDevices) {
                onConflict = Fields.ID
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing devices to Supabase", e)
            Result.failure(e)
        }
    }

    private fun sanitizeLeadStatusForDb(status: String?): String {
        return when (status?.trim()?.uppercase()) {
            "HOT" -> "HOT"
            "WARM" -> "WARM"
            "COLD" -> "COLD"
            else -> "UNKNOWN"
        }
    }

    private fun sanitizeLeadPriorityForDb(priority: String?): String {
        return when (priority?.trim()?.uppercase()) {
            "LOW" -> "LOW"
            "HIGH" -> "HIGH"
            "URGENT" -> "URGENT"
            else -> "MEDIUM"
        }
    }

    suspend fun syncLeads(leads: List<com.example.callog.data.local.entity.LeadEntity>): Result<Unit> = withContext(Dispatchers.IO) {
        if (leads.isEmpty()) return@withContext Result.success(Unit)
        return@withContext try {
            val supabaseLeads = leads.distinctBy { it.id }.map {
                com.example.callog.data.remote.model.SupabaseLead(
                    id = it.id,
                    personId = it.personId,
                    status = sanitizeLeadStatusForDb(it.status),
                    priority = sanitizeLeadPriorityForDb(it.priority),
                    feedback = it.feedback,
                    feedbackRating = it.feedbackRating,
                    notes = it.notes,
                    ownerId = it.ownerId,
                    source = it.source.uppercase(),
                    nextFollowUpAt = it.nextFollowUpAt?.let { ts -> formatTimestamp(ts) },
                    isArchived = it.isArchived,
                    archivedAt = it.archivedAt?.let { ts -> formatTimestamp(ts) },
                    createdAt = formatTimestamp(it.createdAt),
                    updatedAt = formatTimestamp(it.updatedAt)
                )
            }
            getClient().from(SupabaseDefaults.TABLE_LEADS).upsert(supabaseLeads) {
                onConflict = Fields.ID
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error syncing leads to Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadStatusInSupabase(leadId: String, status: String, updatedAt: Long): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            getClient().from(SupabaseDefaults.TABLE_LEADS).update(
                mapOf(
                    Fields.STATUS to sanitizeLeadStatusForDb(status),
                    Fields.UPDATED_AT to formatTimestamp(updatedAt)
                )
            ) {
                filter {
                    eq(Fields.ID, leadId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead status in Supabase for $leadId", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalPeople(): Result<List<com.example.callog.data.remote.model.SupabasePerson>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val people = getClient().from(SupabaseDefaults.TABLE_PEOPLE)
                .select()
                .decodeList<com.example.callog.data.remote.model.SupabasePerson>()
            Result.success(people)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global people from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalPhoneNumbers(): Result<List<com.example.callog.data.remote.model.SupabasePhoneNumber>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val numbers = getClient().from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                .select()
                .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()
            Result.success(numbers)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global phone numbers from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalContactAliases(): Result<List<com.example.callog.data.remote.model.SupabaseContactAlias>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val aliases = getClient().from(SupabaseDefaults.TABLE_CONTACT_ALIASES)
                .select()
                .decodeList<com.example.callog.data.remote.model.SupabaseContactAlias>()
            Result.success(aliases)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global contact aliases from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalDevices(): Result<List<com.example.callog.data.remote.model.SupabaseDevice>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val devices = getClient().from(SupabaseDefaults.TABLE_DEVICES)
                .select()
                .decodeList<com.example.callog.data.remote.model.SupabaseDevice>()
            Result.success(devices)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global devices from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchGlobalLeads(): Result<List<com.example.callog.data.remote.model.SupabaseLead>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val leads = getClient().from(SupabaseDefaults.TABLE_LEADS)
                .select()
                .decodeList<com.example.callog.data.remote.model.SupabaseLead>()
            Result.success(leads)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching global leads from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadByPersonId(personId: String): Result<com.example.callog.data.remote.model.SupabaseLead?> = withContext(Dispatchers.IO) {
        return@withContext try {
            val leads = getClient().from(SupabaseDefaults.TABLE_LEADS)
                .select {
                    filter {
                        eq(Fields.PERSON_ID, personId)
                    }
                    limit(1)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLead>()
            Result.success(leads.firstOrNull())
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead by personId from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchDeviceByIdentifier(identifier: String): Result<com.example.callog.data.remote.model.SupabaseDevice?> = withContext(Dispatchers.IO) {
        return@withContext try {
            val devices = getClient().from(SupabaseDefaults.TABLE_DEVICES)
                .select {
                    filter {
                        eq(Fields.DEVICE_IDENTIFIER, identifier)
                    }
                    limit(1)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseDevice>()
            Result.success(devices.firstOrNull())
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching device by identifier from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun insertDevice(device: com.example.callog.data.remote.model.SupabaseDevice): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            getClient().from(SupabaseDefaults.TABLE_DEVICES)
                .upsert(device)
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
        notes: String? = null
    ): Result<com.example.callog.data.remote.model.SupabasePerson> = withContext(Dispatchers.IO) {
        return@withContext try {
            val norm = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(if (normalizedPhone.isNotBlank()) normalizedPhone else phone)
            val client = getClient()
            val now = formatTimestamp(System.currentTimeMillis())

            if (norm.isNotBlank()) {
                val existingPhones = client.from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                    .select {
                        filter {
                            eq(Fields.NORMALIZED_NUMBER, norm)
                        }
                        limit(1)
                    }
                    .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()

                if (existingPhones.isNotEmpty()) {
                    val existingPersonId = existingPhones.first().personId
                    val existingPeople = client.from(SupabaseDefaults.TABLE_PEOPLE)
                        .select {
                            filter {
                                eq(Fields.ID, existingPersonId)
                            }
                            limit(1)
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabasePerson>()

                    if (existingPeople.isNotEmpty()) {
                        val existing = existingPeople.first()
                        val updated = existing.copy(
                            displayName = if (existing.displayName.isBlank() || existing.displayName == "Unknown Contact") name.trim() else existing.displayName,
                            companyName = company?.trim()?.ifBlank { null } ?: existing.companyName,
                            notes = notes?.trim()?.ifBlank { null } ?: existing.notes,
                            updatedAt = now
                        )
                        client.from(SupabaseDefaults.TABLE_PEOPLE).upsert(updated) { onConflict = Fields.ID }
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
                updatedAt = now
            )
            client.from(SupabaseDefaults.TABLE_PEOPLE).insert(person)

            if (norm.isNotBlank()) {
                val phoneRecord = com.example.callog.data.remote.model.SupabasePhoneNumber(
                    id = java.util.UUID.randomUUID().toString(),
                    personId = personId,
                    phoneNumber = phone.trim(),
                    normalizedNumber = norm,
                    phoneType = "PRIMARY",
                    isPrimary = true,
                    createdAt = now
                )
                client.from(SupabaseDefaults.TABLE_PHONE_NUMBERS).upsert(phoneRecord) {
                    onConflict = Fields.NORMALIZED_NUMBER
                }
            }

            Log.i(TAG, "Created new canonical person $personId for phone ${com.example.callog.core.utils.PhoneNumberNormalizer.mask(phone)}")
            Result.success(person)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating global person in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun resolveAndAttachContactRemote(
        request: com.example.callog.data.remote.model.PersonResolutionRequest
    ): Result<com.example.callog.data.remote.model.PersonResolutionResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val sanitizedRequest = request.copy(
                normalizedNumber = com.example.callog.core.utils.PhoneNumberNormalizer.normalize(
                    request.normalizedNumber.ifBlank { request.phoneNumber }
                )
            )
            val rpcResult = client.postgrest.rpc(
                function = SupabaseDefaults.RPC_RESOLVE_AND_ATTACH_CONTACT,
                parameters = sanitizedRequest
            ).decodeAs<com.example.callog.data.remote.model.PersonResolutionResponse>()

            Log.i(TAG, "Server resolved identity: person_id=${rpcResult.personId} for phone ${com.example.callog.core.utils.PhoneNumberNormalizer.mask(request.phoneNumber)}")
            Result.success(rpcResult)
        } catch (e: Exception) {
            Log.e(TAG, "Error executing resolve_and_attach_contact RPC on Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadStages(): Result<List<com.example.callog.data.remote.model.SupabaseLeadStage>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val stages = getClient().from(SupabaseDefaults.TABLE_LEAD_STAGES)
                .select {
                    filter {
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadStage>()
            Result.success(stages)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead stages from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadStatuses(): Result<List<com.example.callog.data.remote.model.SupabaseLeadStatus>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val statuses = getClient().from(SupabaseDefaults.TABLE_LEAD_STATUSES)
                .select {
                    filter {
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadStatus>()
            Result.success(statuses)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead statuses from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchTeamMembers(): Result<List<com.example.callog.data.remote.model.SupabaseTeamMember>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val profiles = getClient().from(SupabaseDefaults.TABLE_USER_PROFILES)
                .select {
                    filter {
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = "full_name", order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.domain.model.UserProfileDto>()
            val members = profiles.map { p ->
                com.example.callog.data.remote.model.SupabaseTeamMember(
                    id = p.userId,
                    name = p.fullName.ifBlank { p.email.ifBlank { p.userId.take(8) } },
                    role = p.roles.firstOrNull().orEmpty(),
                    phone = p.phone,
                    email = p.email,
                    mobile = p.phone,
                    isActive = p.isActive,
                    supabaseUserId = p.userId
                )
            }
            Result.success(members)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching team members from user_profiles", e)
            Result.failure(e)
        }
    }

    suspend fun fetchNextActions(): Result<List<com.example.callog.data.remote.model.SupabaseNextAction>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val actions = getClient().from(SupabaseDefaults.TABLE_NEXT_ACTIONS)
                .select {
                    filter {
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseNextAction>()
            Result.success(actions)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching next_actions from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadSources(): Result<List<com.example.callog.data.remote.model.SupabaseLeadSource>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val sources = getClient().from(SupabaseDefaults.TABLE_LEAD_SOURCES)
                .select {
                    filter {
                        eq(Fields.IS_ACTIVE, true)
                    }
                    order(column = Fields.SORT_ORDER, order = io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadSource>()
            Result.success(sources)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_sources from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadsMaster(
        stageId: Long? = null,
        sinceUpdatedAt: String? = null,
        ownerUserId: String? = null,
        offset: Long = 0,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadMaster>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val leads = getClient().from(SupabaseDefaults.TABLE_LEADS_MASTER)
                .select {
                    filter {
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
            Result.success(leads)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching leads_master from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchAllLeadsMasterPaginated(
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
                    sinceUpdatedAt = sinceUpdatedAt,
                    ownerUserId = ownerUserId,
                    offset = page * pageSize,
                    limit = pageSize
                )
                if (res.isFailure) {
                    if (all.isNotEmpty()) return@withContext Result.success(all)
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

    suspend fun createLeadMaster(
        payload: com.example.callog.data.remote.model.SupabaseLeadMasterInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadMaster> = withContext(Dispatchers.IO) {
        return@withContext try {
            // Upsert on unique fk_hash_key when present to guarantee idempotency across retries/races
            val created = if (!payload.fkHashKey.isNullOrBlank()) {
                getClient().from(SupabaseDefaults.TABLE_LEADS_MASTER)
                    .upsert(payload) {
                        onConflict = Fields.FK_HASH_KEY
                        select()
                    }
                    .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            } else {
                getClient().from(SupabaseDefaults.TABLE_LEADS_MASTER)
                    .insert(payload) {
                        select()
                    }
                    .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadMaster>()
            }
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead in leads_master", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadMaster(
        leadId: Long,
        patch: com.example.callog.data.remote.model.SupabaseLeadMasterPatch
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            getClient().from(SupabaseDefaults.TABLE_LEADS_MASTER).update(patch) {
                filter {
                    eq(Fields.ID, leadId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating leads_master row leadId=$leadId", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadMasterFields(
        leadId: Long,
        fields: kotlinx.serialization.json.JsonObject
    ): Result<Unit> = withContext(Dispatchers.IO) {
        return@withContext try {
            getClient().from(SupabaseDefaults.TABLE_LEADS_MASTER).update(fields) {
                filter {
                    eq(Fields.ID, leadId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error patching fields in leads_master for leadId=$leadId", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadMasterStage(leadId: Long, newStageId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val now = formatTimestamp(System.currentTimeMillis())
        val payload = kotlinx.serialization.json.buildJsonObject {
            put(Fields.FK_LEAD_STAGE, kotlinx.serialization.json.JsonPrimitive(newStageId))
            put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
        }
        updateLeadMasterFields(leadId, payload)
    }

    suspend fun updateLeadMasterStatus(leadId: Long, newStatusId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val now = formatTimestamp(System.currentTimeMillis())
        val payload = kotlinx.serialization.json.buildJsonObject {
            put(Fields.FK_LEAD_STATUS, kotlinx.serialization.json.JsonPrimitive(newStatusId))
            put(Fields.UPDATED_AT, kotlinx.serialization.json.JsonPrimitive(now))
        }
        updateLeadMasterFields(leadId, payload)
    }

    suspend fun updateLeadMasterTouchpoint(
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
        updateLeadMasterFields(leadId, payload)
    }

    suspend fun createLeadTask(task: com.example.callog.data.remote.model.SupabaseLeadTaskInsert): Result<com.example.callog.data.remote.model.SupabaseLeadTask> = withContext(Dispatchers.IO) {
        return@withContext try {
            val created = getClient().from(SupabaseDefaults.TABLE_LEAD_TASKS)
                .insert(task) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadTask>()
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead task in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadTask(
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
            getClient().from(SupabaseDefaults.TABLE_LEAD_TASKS).update(payload) {
                filter {
                    eq(Fields.ID, taskId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead task $taskId in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun createLeadNote(note: com.example.callog.data.remote.model.SupabaseLeadNoteInsert): Result<com.example.callog.data.remote.model.SupabaseLeadNote> = withContext(Dispatchers.IO) {
        return@withContext try {
            val created = getClient().from(SupabaseDefaults.TABLE_LEAD_NOTES)
                .insert(note) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadNote>()
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead note in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadConsultations(
        leadId: Long? = null,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadConsultation>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val items = getClient().from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
                .select {
                    if (leadId != null) {
                        filter {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.SCHEDULED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadConsultation>()
            Result.success(items)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_consultations from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun createLeadConsultation(
        consultation: com.example.callog.data.remote.model.SupabaseLeadConsultationInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadConsultation> = withContext(Dispatchers.IO) {
        return@withContext try {
            val created = getClient().from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS)
                .insert(consultation) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadConsultation>()
            Result.success(created)
        } catch (e: Exception) {
            Log.e(TAG, "Error creating lead_consultation in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadConsultationOutcome(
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
            getClient().from(SupabaseDefaults.TABLE_LEAD_CONSULTATIONS).update(payload) {
                filter {
                    eq(Fields.ID, consultationId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead_consultation $consultationId in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadRequirements(
        leadId: Long? = null,
        limit: Long = 200
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadRequirement>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val items = getClient().from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .select {
                    if (leadId != null) {
                        filter {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.UPDATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            Result.success(items)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_requirements from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun createLeadRequirement(
        requirement: com.example.callog.data.remote.model.SupabaseLeadRequirementInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadRequirement> = withContext(Dispatchers.IO) {
        return@withContext try {
            val saved = getClient().from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .insert(requirement) {
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            Result.success(saved)
        } catch (e: Exception) {
            Log.e(TAG, "Error inserting lead_requirement in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun updateLeadRequirement(
        requirementId: Long,
        requirement: com.example.callog.data.remote.model.SupabaseLeadRequirementInsert
    ): Result<com.example.callog.data.remote.model.SupabaseLeadRequirement> = withContext(Dispatchers.IO) {
        return@withContext try {
            val saved = getClient().from(SupabaseDefaults.TABLE_LEAD_REQUIREMENTS)
                .update(requirement) {
                    filter {
                        eq(Fields.ID, requirementId)
                    }
                    select()
                }
                .decodeSingle<com.example.callog.data.remote.model.SupabaseLeadRequirement>()
            Result.success(saved)
        } catch (e: Exception) {
            Log.e(TAG, "Error updating lead_requirement $requirementId in Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchSalesCalls(limit: Long = 500): Result<List<com.example.callog.data.remote.model.SupabaseSalesCall>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val calls = getClient().from(SupabaseDefaults.TABLE_SALES_CALLS)
                .select {
                    order(column = Fields.CREATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseSalesCall>()
            Result.success(calls)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching sales_calls from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadTasks(
        leadId: Long? = null,
        assigneeId: String? = null,
        limit: Long = 500
    ): Result<List<com.example.callog.data.remote.model.SupabaseLeadTask>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val tasks = getClient().from(SupabaseDefaults.TABLE_LEAD_TASKS)
                .select {
                    if (leadId != null || !assigneeId.isNullOrBlank()) {
                        filter {
                            if (leadId != null) {
                                eq(Fields.LEAD_ID, leadId)
                            }
                            if (!assigneeId.isNullOrBlank()) {
                                eq(Fields.FK_ASSIGNEE, assigneeId)
                            }
                        }
                    }
                    order(column = Fields.DUE_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadTask>()
            Result.success(tasks)
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching lead_tasks from Supabase", e)
            Result.failure(e)
        }
    }

    suspend fun fetchLeadNotes(leadId: Long? = null, limit: Long = 100): Result<List<com.example.callog.data.remote.model.SupabaseLeadNote>> = withContext(Dispatchers.IO) {
        return@withContext try {
            val notes = getClient().from(SupabaseDefaults.TABLE_LEAD_NOTES)
                .select {
                    if (leadId != null) {
                        filter {
                            eq(Fields.LEAD_ID, leadId)
                        }
                    }
                    order(column = Fields.CREATED_AT, order = io.github.jan.supabase.postgrest.query.Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<com.example.callog.data.remote.model.SupabaseLeadNote>()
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
        pageSize: Int = 100
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val request = com.example.callog.data.remote.model.GetContactsDeltaRequest(
                sinceUpdatedAt = sinceUpdatedAt?.ifBlank { null },
                sinceId = sinceId?.ifBlank { null },
                pageSize = pageSize
            )
            val response = client.postgrest.rpc(
                function = "get_contacts_delta",
                parameters = request
            ).decodeAs<com.example.callog.data.remote.model.SupabaseDeltaResponse>()

            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchContactsDeltaPostgrest(
        sinceUpdatedAt: String? = null,
        sinceId: String? = null,
        pageSize: Int = 100
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val limitWithOverflow = (pageSize + 1).toLong()

            val rawPeople = client.from(SupabaseDefaults.TABLE_PEOPLE)
                .select {
                    if (!sinceUpdatedAt.isNullOrBlank()) {
                        filter {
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
                        requiresFullSync = false
                    )
                )
            }

            val personIds = pagePeople.map { it.id }

            val phones = personIds.chunked(100).flatMap { chunk ->
                try {
                    client.from(SupabaseDefaults.TABLE_PHONE_NUMBERS)
                        .select {
                            filter {
                                isIn(Fields.PERSON_ID, chunk)
                            }
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabasePhoneNumber>()
                } catch (e: Exception) {
                    emptyList()
                }
            }

            val aliases = personIds.chunked(100).flatMap { chunk ->
                try {
                    client.from(SupabaseDefaults.TABLE_CONTACT_ALIASES)
                        .select {
                            filter {
                                isIn(Fields.PERSON_ID, chunk)
                            }
                        }
                        .decodeList<com.example.callog.data.remote.model.SupabaseContactAlias>()
                } catch (e: Exception) {
                    emptyList()
                }
            }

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
                    aliases = aliasesByPerson[p.id] ?: emptyList()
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
                    requiresFullSync = false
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
        bypassRpcStaleCheck: Boolean = false
    ): Result<com.example.callog.data.remote.model.SupabaseDeltaResponse> = withContext(Dispatchers.IO) {
        if (bypassRpcStaleCheck) {
            return@withContext fetchContactsDeltaPostgrest(sinceUpdatedAt, sinceId, pageSize)
        }

        val rpcResult = fetchContactsDeltaRpc(sinceUpdatedAt, sinceId, pageSize)
        if (rpcResult.isSuccess) {
            return@withContext rpcResult
        }

        val err = rpcResult.exceptionOrNull()
        val errMsg = err?.message.orEmpty()
        if (errMsg.contains("PGRST202") || errMsg.contains("Could not find the function", ignoreCase = true) || errMsg.contains("404")) {
            Log.w(TAG, "get_contacts_delta RPC not available on server; falling back to PostgREST keyset query: $errMsg")
            return@withContext fetchContactsDeltaPostgrest(sinceUpdatedAt, sinceId, pageSize)
        }

        Result.failure(err ?: Exception("Unknown error in fetchContactsDelta"))
    }

    suspend fun softDeletePersonRemote(personId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        return@withContext try {
            val client = getClient()
            val now = formatTimestamp(System.currentTimeMillis())
            try {
                client.postgrest.rpc(
                    function = "soft_delete_person",
                    parameters = mapOf("p_person_id" to personId)
                )
                return@withContext Result.success(true)
            } catch (rpcErr: Exception) {
                client.from(SupabaseDefaults.TABLE_PEOPLE).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter { eq(Fields.ID, personId) }
                }
                client.from(SupabaseDefaults.TABLE_PHONE_NUMBERS).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter { eq(Fields.PERSON_ID, personId) }
                }
                client.from(SupabaseDefaults.TABLE_CONTACT_ALIASES).update(
                    mapOf("deleted_at" to now, Fields.UPDATED_AT to now)
                ) {
                    filter { eq(Fields.PERSON_ID, personId) }
                }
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
