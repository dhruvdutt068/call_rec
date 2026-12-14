package com.example.callog.data.repository

import android.util.Log
import androidx.room.withTransaction
import com.example.callog.core.config.SupabaseDefaults.Fields
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.local.dao.LeadConsultationDao
import com.example.callog.data.local.dao.LeadMasterDao
import com.example.callog.data.local.dao.LeadNoteDao
import com.example.callog.data.local.dao.LeadRequirementDao
import com.example.callog.data.local.dao.LeadSourceDao
import com.example.callog.data.local.dao.LeadStageDao
import com.example.callog.data.local.dao.LeadStatusDao
import com.example.callog.data.local.dao.LeadTaskDao
import com.example.callog.data.local.dao.NextActionDao
import com.example.callog.data.local.dao.TeamMemberDao
import com.example.callog.data.local.database.CallVaultDatabase
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadNoteEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadSourceEntity
import com.example.callog.data.local.entity.LeadStageEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.data.local.entity.NextActionEntity
import com.example.callog.data.local.entity.SyncCursorEntity
import com.example.callog.data.local.entity.TeamMemberEntity
import com.example.callog.data.provider.ContactRingtoneSyncManager
import com.example.callog.data.remote.SupabaseService
import com.example.callog.data.remote.SupabaseTenant
import com.example.callog.data.local.entity.CrmSessionEntity
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.LeadAccessScope
import com.example.callog.domain.model.LeadConsultationWithLead
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.model.LeadMasterSummary
import com.example.callog.domain.model.LeadOwnershipPolicy
import com.example.callog.domain.model.LeadTaskWithLead
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.repository.LeadMasterRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.example.callog.core.notification.CrmReminderScheduler
import com.example.callog.core.notification.CrmReminderType
import dagger.Lazy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LeadMasterRepositoryImpl @Inject constructor(
    private val database: CallVaultDatabase,
    private val leadMasterDao: LeadMasterDao,
    private val leadStageDao: LeadStageDao,
    private val leadStatusDao: LeadStatusDao,
    private val leadTaskDao: LeadTaskDao,
    private val leadNoteDao: LeadNoteDao,
    private val teamMemberDao: TeamMemberDao,
    private val nextActionDao: NextActionDao,
    private val leadSourceDao: LeadSourceDao,
    private val leadConsultationDao: LeadConsultationDao,
    private val leadRequirementDao: LeadRequirementDao,
    private val supabaseService: SupabaseService,
    private val contactRingtoneSyncManager: ContactRingtoneSyncManager,
    private val authRepository: AuthRepository,
    private val crmReminderScheduler: Lazy<CrmReminderScheduler>
) : LeadMasterRepository {

    companion object {
        private const val TAG = "LeadMasterRepository"
        private const val CURSOR_LEADS_MASTER = "LEADS_MASTER"
        private const val SYNC_PAGE_SIZE = 500L
        private const val SYNC_MAX_PAGES = 20

        fun escapeLikeQuery(raw: String): String {
            return raw.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
        }

        fun parseServerTimestampMillis(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
                ?: runCatching {
                    val normalized = iso.replace(" ", "T")
                    Instant.parse(if (normalized.endsWith("Z")) normalized else "${normalized}Z").toEpochMilli()
                }.getOrNull()
        }
    }

    // Serializes push/create/sync writes so concurrent UI actions and SyncWorker cannot double-insert rows.
    private val syncMutex = Mutex()
    private val tempIdGenerator = AtomicLong(-System.currentTimeMillis() * 1000L)

    private fun nextLocalTempId(): Long = tempIdGenerator.decrementAndGet()

    private fun nowIsoUtc(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date())
    }

    override fun observeLookups(): Flow<CrmLookups> {
        return combine(
            leadStageDao.getAllLeadStagesFlow(),
            leadStatusDao.getAllLeadStatusesFlow(),
            teamMemberDao.getActiveTeamMembersFlow(),
            nextActionDao.getActiveNextActionsFlow(),
            leadSourceDao.getActiveLeadSourcesFlow()
        ) { stages, statuses, members, actions, sources ->
            CrmLookups(
                stages = stages,
                statuses = statuses,
                teamMembers = members,
                nextActions = actions,
                leadSources = sources
            )
        }
    }

    private fun currentAccessScope(): LeadAccessScope {
        return LeadOwnershipPolicy.resolveScope(authRepository.authState.value)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeScopedLeadEntities(): Flow<List<LeadMasterEntity>> {
        return authRepository.authState.flatMapLatest { authState ->
            when (val scope = LeadOwnershipPolicy.resolveScope(authState)) {
                LeadAccessScope.None -> flowOf(emptyList())
                LeadAccessScope.All -> leadMasterDao.getAllLeadsMasterFlow()
                is LeadAccessScope.OwnedBy -> leadMasterDao.getLeadsMasterForOwnerFlow(scope.userId)
            }
        }
    }

    override fun observeAllLeads(): Flow<List<LeadMasterSummary>> {
        return combine(
            observeScopedLeadEntities(),
            observeLookups()
        ) { leads, lookups ->
            val stageMap = lookups.stages.associateBy { it.id }
            val statusMap = lookups.statuses.associateBy { it.id }
            val memberMap = lookups.teamMembers.associateBy { it.id }
            val actionMap = lookups.nextActions.associateBy { it.id }
            val sourceMap = lookups.leadSources.associateBy { it.id }
            leads.map { lead ->
                toSummary(lead, stageMap, statusMap, memberMap, actionMap, sourceMap)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLeadProfileById(leadId: Long): Flow<LeadMasterProfile?> {
        return combine(
            leadMasterDao.getLeadMasterByIdFlow(leadId),
            authRepository.authState
        ) { lead, authState ->
            val scope = LeadOwnershipPolicy.resolveScope(authState)
            lead?.takeIf { LeadOwnershipPolicy.isLeadVisible(it, scope) }
        }.flatMapLatest { lead ->
            if (lead == null) flowOf(null) else buildProfileFlow(lead)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLeadProfileByPhone(rawPhone: String): Flow<LeadMasterProfile?> {
        val norm = PhoneNumberNormalizer.normalize(rawPhone)
        if (norm.isBlank()) return flowOf(null)
        return combine(
            leadMasterDao.getLeadMasterByNormalizedMobileFlow(norm),
            authRepository.authState
        ) { lead, authState ->
            val scope = LeadOwnershipPolicy.resolveScope(authState)
            lead?.takeIf { LeadOwnershipPolicy.isLeadVisible(it, scope) }
        }.flatMapLatest { lead ->
            if (lead == null) flowOf(null) else buildProfileFlow(lead)
        }
    }

    private fun currentAuthenticatedUserId(): String? =
        (authRepository.authState.value as? AuthSessionState.Authenticated)
            ?.userId
            ?.trim()
            ?.takeIf { it.isNotBlank() }

    // A sync must re-check the server. Offline edits may reuse only this account's bound cache.
    private suspend fun requireTenant(refresh: Boolean): SupabaseTenant {
        val userId = checkNotNull(currentAuthenticatedUserId()) { "Sign in before opening leads." }
        check(currentAccessScope() !is LeadAccessScope.None) { "CRM access is unavailable." }
        val sessions = database.crmSessionDao()
        if (!refresh) {
            sessions.current()?.let {
                check(it.enabled) { "Company access is paused. Refresh CRM before editing." }
                return SupabaseTenant(it.userId, it.tenantId).also { tenant -> tenant.checkAccount(userId) }
            }
        }
        val tenant = supabaseService.resolveTenant()
        tenant?.checkAccount(userId)
        // Commit the lock before reporting a changed or removed assignment. A network
        // exception above leaves a previously verified offline cache untouched.
        val usable = database.withTransaction {
            check(currentAuthenticatedUserId() == userId) { "Account changed during sync." }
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
        check(usable && tenant != null) { "Company access changed. Lead sync is paused." }
        return tenant
    }

    private fun isTaskAssignedToUser(task: LeadTaskEntity, userId: String?): Boolean =
        task.isAssignedTo(userId)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun buildProfileFlow(lead: LeadMasterEntity): Flow<LeadMasterProfile> {
        val ownerTasksFlow = authRepository.authState.flatMapLatest { authState ->
            val currentUserId = (authState as? AuthSessionState.Authenticated)
                ?.userId
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            if (currentUserId == null) {
                flowOf(emptyList())
            } else {
                leadTaskDao.getTasksForLeadAndAssigneeFlow(lead.id, currentUserId)
            }
        }
        return combine(
            observeLookups(),
            ownerTasksFlow,
            leadNoteDao.getNotesForLeadFlow(lead.id),
            leadConsultationDao.getConsultationsForLeadFlow(lead.id),
            leadRequirementDao.getLatestRequirementForLeadFlow(lead.id)
        ) { lookups, tasks, notes, consultations, req ->
            val stage = lookups.stages.find { it.id == lead.fkLeadStage }
            val status = lookups.statuses.find { it.id == lead.fkLeadStatus }
            val salesOwner = lookups.teamMembers.find { it.id == lead.fkSalesOwner }
            val presalesOwner = lookups.teamMembers.find { it.id == lead.fkPresalesOwner }
            val nextAction = lookups.nextActions.find { it.id == lead.fkNextAction }
            val source = lookups.leadSources.find { it.id == lead.fkLeadSource }
            LeadMasterProfile(
                lead = lead,
                stageName = stage?.name,
                stageKind = stage?.kind ?: "pipeline",
                statusName = status?.name,
                salesOwnerName = salesOwner?.name,
                presalesOwnerName = presalesOwner?.name,
                nextActionName = nextAction?.name,
                sourceName = source?.name ?: lead.leadSource,
                tasks = tasks,
                notes = notes,
                consultations = consultations,
                requirement = req
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAllTasks(): Flow<List<LeadTaskWithLead>> {
        val ownerTasksFlow = authRepository.authState.flatMapLatest { authState ->
            val currentUserId = (authState as? AuthSessionState.Authenticated)
                ?.userId
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            if (currentUserId == null) {
                flowOf(emptyList())
            } else {
                leadTaskDao.getTasksForAssigneeFlow(currentUserId)
            }
        }
        return combine(
            ownerTasksFlow,
            leadMasterDao.getAllLeadsMasterFlow(),
            teamMemberDao.getActiveTeamMembersFlow(),
            authRepository.authState
        ) { tasks, leads, members, authState ->
            val currentUserId = (authState as? AuthSessionState.Authenticated)
                ?.userId
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: return@combine emptyList()
            val leadMap = leads.associateBy { it.id }
            val memberMap = members.associateBy { it.id }
            tasks
                .filter { isTaskAssignedToUser(it, currentUserId) }
                .map { task ->
                    val lead = leadMap[task.leadId]
                    LeadTaskWithLead(
                        task = task,
                        leadName = lead?.leadName?.ifBlank { null } ?: "Lead #${task.leadId}",
                        leadPhone = lead?.formattedPhone()?.ifBlank { null },
                        assigneeName = task.fkAssignee?.let { memberMap[it]?.name }
                    )
                }
        }
    }

    override fun observeAllConsultations(): Flow<List<LeadConsultationWithLead>> {
        return combine(
            leadConsultationDao.getAllConsultationsFlow(),
            observeScopedLeadEntities(),
            teamMemberDao.getActiveTeamMembersFlow(),
            authRepository.authState
        ) { consultations, leads, members, authState ->
            val scope = LeadOwnershipPolicy.resolveScope(authState)
            if (scope is LeadAccessScope.None) return@combine emptyList()
            val leadMap = leads.associateBy { it.id }
            val memberMap = members.associateBy { it.id }
            val visibleConsultations = when (scope) {
                LeadAccessScope.All -> consultations
                is LeadAccessScope.OwnedBy -> consultations.filter { item ->
                    leadMap.containsKey(item.leadId) ||
                        item.fkConsultant?.trim().equals(scope.userId, ignoreCase = true)
                }
                LeadAccessScope.None -> emptyList()
            }
            visibleConsultations.map { item ->
                val lead = leadMap[item.leadId]
                LeadConsultationWithLead(
                    consultation = item,
                    leadName = lead?.leadName?.ifBlank { null } ?: "Lead #${item.leadId}",
                    leadPhone = lead?.formattedPhone()?.ifBlank { null },
                    consultantName = item.fkConsultant?.let { memberMap[it]?.name }
                )
            }
        }
    }

    override suspend fun findLeadByPhone(rawPhone: String): LeadMasterEntity? = withContext(Dispatchers.IO) {
        val scope = currentAccessScope()
        if (scope is LeadAccessScope.None) return@withContext null
        val norm = PhoneNumberNormalizer.normalize(rawPhone)
        val matched = (if (norm.isNotBlank()) leadMasterDao.getLeadMasterByNormalizedMobile(norm) else null)
            ?: run {
                val digits = rawPhone.filter { it.isDigit() }
                val last10 = if (digits.length >= 10) digits.takeLast(10).toDoubleOrNull() else null
                val full = digits.toDoubleOrNull()
                (last10?.let { leadMasterDao.getLeadMasterByMobile(it) })
                    ?: (full?.let { leadMasterDao.getLeadMasterByMobile(it) })
            }
        matched?.takeIf { LeadOwnershipPolicy.isLeadVisible(it, scope) }
    }

    override suspend fun getLeadById(leadId: Long): LeadMasterEntity? = withContext(Dispatchers.IO) {
        val scope = currentAccessScope()
        if (scope is LeadAccessScope.None) return@withContext null
        leadMasterDao.getLeadMasterById(leadId)?.takeIf { LeadOwnershipPolicy.isLeadVisible(it, scope) }
    }

    override suspend fun searchLeads(query: String): List<LeadMasterSummary> = withContext(Dispatchers.IO) {
        val escaped = escapeLikeQuery(query)
        if (escaped.isBlank()) return@withContext emptyList()
        val matches = when (val scope = currentAccessScope()) {
            LeadAccessScope.None -> return@withContext emptyList()
            LeadAccessScope.All -> leadMasterDao.searchLeadsMaster(escaped)
            is LeadAccessScope.OwnedBy -> leadMasterDao.searchLeadsMasterForOwner(scope.userId, escaped)
        }
        val stageMap = leadStageDao.getAllLeadStages().associateBy { it.id }
        val statusMap = leadStatusDao.getAllLeadStatuses().associateBy { it.id }
        val memberMap = teamMemberDao.getAllTeamMembers().associateBy { it.id }
        val actionMap = nextActionDao.getAllNextActions().associateBy { it.id }
        val sourceMap = leadSourceDao.getAllLeadSources().associateBy { it.id }
        matches.map { toSummary(it, stageMap, statusMap, memberMap, actionMap, sourceMap) }
    }

    override suspend fun createLead(
        name: String,
        rawPhone: String,
        stageId: Long?,
        statusId: Long?,
        sourceName: String?,
        sourceId: Long?,
        salesOwnerId: String?,
        presalesOwnerId: String?
    ): Result<LeadMasterEntity> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            try {
                val now = nowIsoUtc()
                val tenant = requireTenant(refresh = false)
                val mobileDouble = LeadMasterEntity.parseMobileDouble(rawPhone)
                val norm = PhoneNumberNormalizer.normalize(rawPhone)
                val scope = currentAccessScope()
                val existing = if (norm.isNotBlank()) {
                    leadMasterDao.getLeadMasterByNormalizedMobile(norm)
                        ?.takeIf { LeadOwnershipPolicy.isLeadVisible(it, scope) }
                } else null
                if (existing != null) {
                    return@withContext Result.success(existing)
                }

                val (resolvedSalesOwnerId, resolvedPresalesOwnerId) = LeadOwnershipPolicy.defaultOwnersForNewLead(
                    authState = authRepository.authState.value,
                    explicitSalesOwnerId = salesOwnerId,
                    explicitPresalesOwnerId = presalesOwnerId
                )

                val defaultStageId = stageId ?: leadStageDao.getAllLeadStages().firstOrNull()?.id ?: 1L
                val defaultStatusId = statusId ?: leadStatusDao.getAllLeadStatuses().firstOrNull()?.id ?: 1L
                val tempId = nextLocalTempId()
                val hashKey = if (norm.isNotBlank()) "app_$norm" else null
                val localEntity = LeadMasterEntity(
                    id = tempId,
                    tenantId = tenant.tenantId,
                    fkHashKey = hashKey,
                    leadName = name.trim().ifBlank { null },
                    leadMobile = mobileDouble,
                    normalizedMobile = norm,
                    fkLeadStatus = defaultStatusId,
                    fkLeadStage = defaultStageId,
                    fkPresalesOwner = resolvedPresalesOwnerId,
                    fkSalesOwner = resolvedSalesOwnerId,
                    leadSource = sourceName?.trim()?.ifBlank { null },
                    fkLeadSource = sourceId,
                    createdAt = now,
                    updatedAt = now,
                    syncStatus = "PENDING",
                    isLocalOnly = true
                )
                database.withTransaction {
                    tenant.checkAccount(currentAuthenticatedUserId())
                    check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                    leadMasterDao.insertLeadMaster(localEntity)
                }

                val remoteRes = supabaseService.createLeadMaster(tenant, localEntity.toRemoteInsert(now))
                if (remoteRes.isSuccess) {
                    val created = LeadMasterEntity.fromRemote(remoteRes.getOrThrow(), syncStatus = "SYNCED")
                    replaceLeadAndRemapChildrenAtomically(tempId, created)
                    DeveloperLogger.success("CRM_LEAD_CREATED", "Created lead_master #${created.id} (${created.leadName})")
                    Result.success(created)
                } else {
                    DeveloperLogger.warning("CRM_LEAD_CREATE_QUEUED", "Saved lead locally (${localEntity.id}); will push on next sync.")
                    Result.success(localEntity)
                }
            } catch (e: Exception) {
                Log.e(TAG, "createLead failed", e)
                Result.failure(e)
            }
        }
    }

    private suspend fun editableTenant(leadId: Long): SupabaseTenant? {
        if (currentAccessScope() is LeadAccessScope.None) return null
        val session = database.crmSessionDao().current() ?: return null
        if (!session.enabled || session.userId != currentAuthenticatedUserId()) return null
        if (leadMasterDao.getLeadMasterById(leadId)?.tenantId != session.tenantId) return null
        return SupabaseTenant(session.userId, session.tenantId)
    }

    override suspend fun updateLeadStage(leadId: Long, newStageId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            leadMasterDao.updateLeadStage(leadId, newStageId, now, "PENDING")
            val lead = leadMasterDao.getLeadMasterById(leadId)
            if (lead != null && !lead.isLocalOnly && lead.id > 0) {
                val res = supabaseService.updateLeadMasterStage(tenant, leadId, newStageId)
                if (res.isSuccess) {
                    leadMasterDao.markSynced(leadId)
                    try {
                        contactRingtoneSyncManager.syncAllLeadsToContacts(listOf(lead.copy(fkLeadStage = newStageId)))
                    } catch (_: Exception) {}
                }
            }
            Result.success(Unit)
        }
    }

    override suspend fun updateLeadStatus(leadId: Long, newStatusId: Long): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            leadMasterDao.updateLeadStatus(leadId, newStatusId, now, "PENDING")
            val lead = leadMasterDao.getLeadMasterById(leadId)
            if (lead != null && !lead.isLocalOnly && lead.id > 0) {
                val res = supabaseService.updateLeadMasterStatus(tenant, leadId, newStatusId)
                if (res.isSuccess) {
                    leadMasterDao.markSynced(leadId)
                    try {
                        contactRingtoneSyncManager.syncAllLeadsToContacts(listOf(lead.copy(fkLeadStatus = newStatusId)))
                    } catch (_: Exception) {}
                }
            }
            Result.success(Unit)
        }
    }

    override suspend fun updateLeadOwners(
        leadId: Long,
        presalesOwnerId: String?,
        salesOwnerId: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            leadMasterDao.updateLeadOwners(leadId, presalesOwnerId, salesOwnerId, now, "PENDING")
            val lead = leadMasterDao.getLeadMasterById(leadId)
            if (lead != null && !lead.isLocalOnly && lead.id > 0) {
                // Field-scoped JSON patch — never clobbers unrelated remote columns!
                val patch = buildJsonObject {
                    put(Fields.FK_PRESALES_OWNER, presalesOwnerId?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.FK_SALES_OWNER, salesOwnerId?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.UPDATED_AT, JsonPrimitive(now))
                }
                if (supabaseService.updateLeadMasterFields(tenant, leadId, patch).isSuccess) {
                    leadMasterDao.markSynced(leadId)
                }
            }
            Result.success(Unit)
        }
    }

    override suspend fun updateLeadNextAction(
        leadId: Long,
        nextActionId: Long?,
        nextActionAtIso: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            leadMasterDao.updateLeadNextAction(leadId, nextActionId, nextActionAtIso, now, "PENDING")
            val lead = leadMasterDao.getLeadMasterById(leadId)
            if (lead != null && !lead.isLocalOnly && lead.id > 0) {
                val patch = buildJsonObject {
                    put(Fields.FK_NEXT_ACTION, nextActionId?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.NEXT_ACTION_AT, nextActionAtIso?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.UPDATED_AT, JsonPrimitive(now))
                }
                if (supabaseService.updateLeadMasterFields(tenant, leadId, patch).isSuccess) {
                    leadMasterDao.markSynced(leadId)
                }
            }
            Result.success(Unit)
        }
    }

    override suspend fun updateLeadMilestones(
        leadId: Long,
        requirementCaptured: Boolean?,
        optionsShared: Boolean?,
        visitScheduledAtIso: String?,
        visitStatus: Boolean?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            val current = leadMasterDao.getLeadMasterById(leadId)
                ?: return@withContext Result.failure(IllegalArgumentException("Lead $leadId not found"))
            val reqAt = when (requirementCaptured) {
                true -> if (current.requirementCaptured != true) now else current.requirementCapturedAt ?: now
                false -> null
                null -> current.requirementCapturedAt
            }
            val optAt = when (optionsShared) {
                true -> if (current.optionsShared != true) now else current.optionsSharedAt ?: now
                false -> null
                null -> current.optionsSharedAt
            }
            leadMasterDao.updateLeadMilestones(
                id = leadId,
                requirementCaptured = requirementCaptured,
                requirementCapturedAt = reqAt,
                optionsShared = optionsShared,
                optionsSharedAt = optAt,
                visitScheduledAt = visitScheduledAtIso,
                visitStatus = visitStatus,
                updatedAt = now,
                syncStatus = "PENDING"
            )
            if (!current.isLocalOnly && current.id > 0) {
                val patch = buildJsonObject {
                    put(Fields.REQUIREMENT_CAPTURED, requirementCaptured?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.REQUIREMENT_CAPTURED_AT, reqAt?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.OPTIONS_SHARED, optionsShared?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.OPTIONS_SHARED_AT, optAt?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.VISIT_SCHEDULED_AT, visitScheduledAtIso?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.VISIT_STATUS, visitStatus?.let { JsonPrimitive(it) } ?: JsonNull)
                    put(Fields.UPDATED_AT, JsonPrimitive(now))
                }
                if (supabaseService.updateLeadMasterFields(tenant, leadId, patch).isSuccess) {
                    leadMasterDao.markSynced(leadId)
                }
            }
            Result.success(Unit)
        }
    }

    override suspend fun recordCallTouchpoint(rawPhone: String, callTimestampIso: String) = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val lead = findLeadByPhone(rawPhone) ?: return@withContext
            val tenant = editableTenant(lead.id) ?: return@withContext
            val existing = lead.lastCallContactedAt
            if (!existing.isNullOrBlank() && existing >= callTimestampIso) return@withContext
            val now = nowIsoUtc()
            leadMasterDao.updateTouchpoints(lead.id, lastCallAt = callTimestampIso, lastWaAt = null, updatedAt = now, syncStatus = "PENDING")
            if (!lead.isLocalOnly && lead.id > 0) {
                val res = supabaseService.updateLeadMasterTouchpoint(tenant, lead.id, lastCallAt = callTimestampIso)
                if (res.isSuccess) {
                    leadMasterDao.markSynced(lead.id)
                }
            }
        }
    }

    override suspend fun recordWhatsAppTouchpoint(rawPhone: String, timestampIso: String) = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val lead = findLeadByPhone(rawPhone) ?: return@withContext
            val tenant = editableTenant(lead.id) ?: return@withContext
            val now = nowIsoUtc()
            leadMasterDao.updateTouchpoints(lead.id, lastCallAt = null, lastWaAt = timestampIso, updatedAt = now, syncStatus = "PENDING")
            if (!lead.isLocalOnly && lead.id > 0) {
                val res = supabaseService.updateLeadMasterTouchpoint(tenant, lead.id, lastWaAt = timestampIso)
                if (res.isSuccess) {
                    leadMasterDao.markSynced(lead.id)
                }
            }
        }
    }

    override suspend fun addNote(
        leadId: Long,
        noteText: String,
        authorName: String,
        authorRole: String
    ): Result<LeadNoteEntity> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            val tempId = nextLocalTempId()
            val localNote = LeadNoteEntity(
                id = tempId,
                leadId = leadId,
                noteText = noteText.trim(),
                authorName = authorName.ifBlank { "Sales Rep" },
                authorRole = authorRole,
                createdAt = now,
                updatedAt = now,
                syncStatus = "PENDING",
                isLocalOnly = true
            )
            leadNoteDao.insertNote(localNote)
            if (leadId > 0) {
                val res = supabaseService.createLeadNote(tenant, localNote.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadNoteEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadNoteDao.deleteNote(tempId)
                        leadNoteDao.insertNote(created)
                    }
                    return@withContext Result.success(created)
                }
            }
            Result.success(localNote)
        }
    }

    override suspend fun createTask(
        leadId: Long,
        title: String,
        taskType: String,
        dueAtIso: String,
        assigneeId: String?
    ): Result<LeadTaskEntity> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            val tempId = nextLocalTempId()
            val resolvedAssigneeId = assigneeId?.trim()?.takeIf { it.isNotBlank() }
                ?: currentAuthenticatedUserId()
            val localTask = LeadTaskEntity(
                id = tempId,
                leadId = leadId,
                taskType = taskType.trim().ifBlank { "call" },
                title = title.trim(),
                fkAssignee = resolvedAssigneeId,
                dueAt = dueAtIso,
                status = "pending",
                outcome = "",
                source = "manual",
                createdAt = now,
                updatedAt = now,
                syncStatus = "PENDING",
                isLocalOnly = true
            )
            leadTaskDao.insertTask(localTask)
            if (leadId > 0) {
                val res = supabaseService.createLeadTask(tenant, localTask.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadTaskEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadTaskDao.deleteTask(tempId)
                        leadTaskDao.insertTask(created)
                    }
                    runCatching {
                        crmReminderScheduler.get().markLocalItemCreated(CrmReminderType.TASK, created.id)
                        crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
                    }
                    return@withContext Result.success(created)
                }
            }
            runCatching {
                crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
            }
            Result.success(localTask)
        }
    }

    override suspend fun toggleTaskCompletion(
        taskId: Long,
        completed: Boolean,
        outcome: String,
        completedByName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val existingTask = leadTaskDao.getTaskById(taskId)
                ?: return@withContext Result.failure(IllegalArgumentException("Task $taskId not found"))
            val tenant = editableTenant(existingTask.leadId)
                ?: return@withContext Result.failure(IllegalStateException("Task unavailable for this company."))
            val now = nowIsoUtc()
            val status = if (completed) "completed" else "pending"
            val completedAt = if (completed) now else null
            leadTaskDao.updateTaskCompletion(
                id = taskId,
                status = status,
                outcome = outcome,
                completedAt = completedAt,
                completedByName = if (completed) completedByName else "",
                updatedAt = now,
                syncStatus = "PENDING"
            )
            val task = leadTaskDao.getTaskById(taskId)
            if (task != null && !task.isLocalOnly && task.id > 0) {
                val res = supabaseService.updateLeadTask(
                    tenant = tenant,
                    taskId = taskId,
                    status = status,
                    outcome = outcome,
                    completedAt = completedAt,
                    completedByName = if (completed) completedByName else ""
                )
                if (res.isSuccess) {
                    leadTaskDao.markSynced(taskId)
                }
            }
            runCatching {
                if (completed) {
                    crmReminderScheduler.get().cancelItemAlarmsAndNotification(CrmReminderType.TASK, taskId)
                }
                crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
            }
            Result.success(Unit)
        }
    }

    override suspend fun scheduleConsultation(
        leadId: Long,
        scheduledAtIso: String,
        durationMinutes: Int,
        mode: String,
        location: String,
        consultantId: String?,
        createdByName: String
    ): Result<LeadConsultationEntity> = withContext(Dispatchers.IO) {
        val safeDuration = durationMinutes.coerceIn(5, 480)
        syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            val tempId = nextLocalTempId()
            val local = LeadConsultationEntity(
                id = tempId,
                leadId = leadId,
                scheduledAt = scheduledAtIso,
                durationMinutes = safeDuration,
                mode = mode,
                location = location.trim(),
                status = "scheduled",
                outcome = "",
                fkConsultant = consultantId,
                createdByName = createdByName.ifBlank { "Sales Rep" },
                createdByRole = "rep",
                createdAt = now,
                updatedAt = now,
                syncStatus = "PENDING",
                isLocalOnly = true
            )
            leadConsultationDao.insertConsultation(local)
            if (leadId > 0) {
                val res = supabaseService.createLeadConsultation(tenant, local.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadConsultationEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadConsultationDao.deleteConsultation(tempId)
                        leadConsultationDao.insertConsultation(created)
                    }
                    runCatching {
                        crmReminderScheduler.get().markLocalItemCreated(CrmReminderType.MEETING, created.id)
                        crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
                    }
                    return@withContext Result.success(created)
                }
            }
            runCatching {
                crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
            }
            Result.success(local)
        }
    }

    override suspend fun updateConsultationOutcome(
        consultationId: Long,
        status: String,
        outcome: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val existing = leadConsultationDao.getConsultationById(consultationId)
                ?: return@withContext Result.failure(IllegalArgumentException("Consultation $consultationId not found"))
            val tenant = editableTenant(existing.leadId)
                ?: return@withContext Result.failure(IllegalStateException("Consultation unavailable for this company."))
            val now = nowIsoUtc()
            leadConsultationDao.updateConsultationOutcome(consultationId, status, outcome, now, "PENDING")
            val item = leadConsultationDao.getConsultationById(consultationId)
            if (item != null && !item.isLocalOnly && item.id > 0) {
                val res = supabaseService.updateLeadConsultationOutcome(tenant, consultationId, status, outcome)
                if (res.isSuccess) {
                    leadConsultationDao.markSynced(consultationId)
                }
            }
            runCatching {
                if (!status.trim().equals("scheduled", ignoreCase = true)) {
                    crmReminderScheduler.get().cancelItemAlarmsAndNotification(CrmReminderType.MEETING, consultationId)
                }
                crmReminderScheduler.get().reconcileAllReminders(emitNewAssignmentAlerts = false)
            }
            Result.success(Unit)
        }
    }

    override suspend fun saveRequirement(
        leadId: Long,
        localityText: String,
        bhkText: String,
        budgetMinLakhs: Double?,
        budgetMaxLakhs: Double?,
        possession: String?,
        carpetMin: Double?,
        carpetMax: Double?,
        notes: String?,
        capturedByName: String
    ): Result<LeadRequirementEntity> = withContext(Dispatchers.IO) {
        val safeMin = budgetMinLakhs?.takeIf { it >= 0.0 }
        val safeMax = budgetMaxLakhs?.takeIf { it >= 0.0 }
        if (safeMin != null && safeMax != null && safeMin > safeMax) {
            return@withContext Result.failure(IllegalArgumentException("Min budget cannot exceed max budget."))
        }

        val savedLocal = syncMutex.withLock {
            val tenant = editableTenant(leadId)
                ?: return@withContext Result.failure(IllegalStateException("Lead unavailable for this company."))
            val now = nowIsoUtc()
            val existing = leadRequirementDao.getLatestRequirementForLead(leadId)
            val localId = existing?.id ?: nextLocalTempId()
            val isLocalOnly = existing?.isLocalOnly ?: true
            val localReq = LeadRequirementEntity(
                id = localId,
                leadId = leadId,
                localityText = localityText.trim(),
                bhkText = bhkText.trim(),
                budgetMinLakhs = safeMin,
                budgetMaxLakhs = safeMax,
                possession = possession?.trim()?.ifBlank { null },
                carpetMin = carpetMin?.takeIf { it >= 0.0 },
                carpetMax = carpetMax?.takeIf { it >= 0.0 },
                notes = notes?.trim()?.ifBlank { null },
                capturedByName = capturedByName.ifBlank { "Sales Rep" },
                capturedByRole = "rep",
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                syncStatus = "PENDING",
                isLocalOnly = isLocalOnly
            )
            leadRequirementDao.insertRequirement(localReq)

            if (leadId > 0) {
                val res = if (!isLocalOnly && localId > 0) {
                    supabaseService.updateLeadRequirement(tenant, localId, localReq.toRemoteInsert(tenant.tenantId))
                } else {
                    supabaseService.createLeadRequirement(tenant, localReq.toRemoteInsert(tenant.tenantId))
                }
                if (res.isSuccess) {
                    val saved = LeadRequirementEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        if (isLocalOnly) leadRequirementDao.deleteRequirement(localId)
                        leadRequirementDao.insertRequirement(saved)
                    }
                    return@withLock saved
                }
            }
            localReq
        }

        // Also mark requirementCaptured = true on leads_master (outside lock to avoid re-entrancy deadlock)
        val lead = leadMasterDao.getLeadMasterById(leadId)
        if (lead != null && lead.requirementCaptured != true) {
            updateLeadMilestones(
                leadId = leadId,
                requirementCaptured = true,
                optionsShared = lead.optionsShared,
                visitScheduledAtIso = lead.visitScheduledAt,
                visitStatus = lead.visitStatus
            )
        }
        Result.success(savedLocal)
    }

    override suspend fun syncAllCrmData(forceFull: Boolean): Result<Int> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            try {
                // 0. Ensure auth session/profile is resolved before scoping remote queries
                if (authRepository.authState.value is AuthSessionState.Loading) {
                    if (authRepository.ensureValidSession()) {
                        authRepository.refreshUserProfile()
                    }
                }
                val accessScope = LeadOwnershipPolicy.resolveScope(authRepository.authState.value)
                if (accessScope is LeadAccessScope.None) {
                    Log.i(TAG, "Skipping CRM sync: no active authenticated user profile.")
                    return@withContext Result.success(0)
                }

                val tenant = requireTenant(refresh = true)
                val now = nowIsoUtc()
                // 1. Push pending local leads_master first (so child rows get authoritative remote lead_id)
                pushPendingLeadsMasterLocked(tenant, now)
                pushPendingTasksLocked(tenant)
                pushPendingNotesLocked(tenant)
                pushPendingConsultationsLocked(tenant)
                pushPendingRequirementsLocked(tenant)

                // 2. Pull & atomically replace reference/lookup tables (purging deactivated rows)
                supabaseService.fetchLeadStages(tenant).getOrNull()?.let { list ->
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        leadStageDao.clearAll()
                        if (list.isNotEmpty()) leadStageDao.insertLeadStages(list.map { LeadStageEntity.fromRemote(it) })
                    }
                }
                supabaseService.fetchLeadStatuses(tenant).getOrNull()?.let { list ->
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        leadStatusDao.clearAll()
                        if (list.isNotEmpty()) leadStatusDao.insertLeadStatuses(list.map { LeadStatusEntity.fromRemote(it) })
                    }
                }
                supabaseService.fetchTeamMembers(tenant).getOrNull()?.let { list ->
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        teamMemberDao.clearAll()
                        if (list.isNotEmpty()) teamMemberDao.insertTeamMembers(list.map { TeamMemberEntity.fromRemote(it) })
                    }
                }
                supabaseService.fetchNextActions(tenant).getOrNull()?.let { list ->
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        nextActionDao.clearAll()
                        if (list.isNotEmpty()) nextActionDao.insertNextActions(list.map { NextActionEntity.fromRemote(it) })
                    }
                }
                supabaseService.fetchLeadSources(tenant).getOrNull()?.let { list ->
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        leadSourceDao.clearAll()
                        if (list.isNotEmpty()) leadSourceDao.insertLeadSources(list.map { LeadSourceEntity.fromRemote(it) })
                    }
                }

                // 3. Pull leads_master scoped by user profile:
                //    - Full-access roles (admin/manager/tech/superadmin): incremental delta sync of all leads.
                //    - Regular reps: full owner-scoped snapshot (fk_sales_owner OR fk_presales_owner = userId)
                //      with local stale-row pruning so reassigned or previously cached leads are removed.
                val scopedOwnerId = (accessScope as? LeadAccessScope.OwnedBy)?.userId
                val sinceIso = if (scopedOwnerId != null || forceFull) {
                    null
                } else {
                    val cursor = leadMasterDao.getSyncCursor(CURSOR_LEADS_MASTER)
                    cursor?.takeIf { it.lastUpdatedAt > 0L && !it.requiresFullSync }?.let {
                        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
                        sdf.timeZone = TimeZone.getTimeZone("UTC")
                        // 60s overlap window to avoid missing same-second writes
                        sdf.format(Date((it.lastUpdatedAt - 60_000L).coerceAtLeast(0L)))
                    }
                }

                val remoteLeadsRes = supabaseService.fetchAllLeadsMasterPaginated(
                    tenant = tenant,
                    sinceUpdatedAt = sinceIso,
                    ownerUserId = scopedOwnerId,
                    pageSize = SYNC_PAGE_SIZE,
                    maxPages = SYNC_MAX_PAGES
                )
                val syncedLeadsCount = run {
                    val remoteLeads = remoteLeadsRes.getOrThrow()
                    val hitPaginationCap = remoteLeads.size >= (SYNC_PAGE_SIZE * SYNC_MAX_PAGES).toInt()
                    val remoteIdSet = remoteLeads.map { it.id }.toSet()
                    var insertedEntities: List<LeadMasterEntity> = emptyList()

                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        val pendingIds = leadMasterDao.getPendingLeadsMaster().map { it.id }.toSet()
                        val entities = remoteLeads
                            .filter { it.id !in pendingIds }
                            .map { LeadMasterEntity.fromRemote(it, syncStatus = "SYNCED") }
                        if (entities.isNotEmpty()) {
                            leadMasterDao.insertLeadsMaster(entities)
                            insertedEntities = entities
                        }
                        // For owner-scoped reps, prune synced local leads no longer assigned to them
                        // (reassigned on server or left over from pre-scoping app versions).
                        if (scopedOwnerId != null && !hitPaginationCap) {
                            val staleIds = leadMasterDao.getSyncedLeadIds().filter { it !in remoteIdSet }
                            staleIds.chunked(500).forEach { chunk ->
                                leadMasterDao.deleteLeadsByIds(chunk)
                            }
                        }
                    }

                    if (insertedEntities.isNotEmpty()) {
                        try {
                            contactRingtoneSyncManager.syncAllLeadsToContacts(insertedEntities)
                        } catch (e: Exception) {
                            Log.w(TAG, "Contact ringtone sync warning: ${e.message}")
                        }
                    }

                    // Advance delta cursor for full-access syncs from server MAX(updated_at)
                    val maxServerTs = remoteLeads.mapNotNull { parseServerTimestampMillis(it.updatedAt) }.maxOrNull()
                    if (scopedOwnerId == null && !hitPaginationCap && maxServerTs != null) {
                        val nowMs = System.currentTimeMillis()
                        leadMasterDao.upsertSyncCursor(
                            SyncCursorEntity(
                                entityType = CURSOR_LEADS_MASTER,
                                lastUpdatedAt = maxServerTs,
                                lastId = remoteLeads.firstOrNull()?.id?.toString() ?: "",
                                serverTimestamp = maxServerTs,
                                lastSyncCompletedAt = nowMs,
                                requiresFullSync = false
                            )
                        )
                    }
                    remoteLeads.size
                }

                // 4. Pull child tables without clobbering pending local rows
                val currentUserId = currentAuthenticatedUserId()
                val pendingTaskIds = leadTaskDao.getPendingSyncTasks().map { it.id }.toSet()
                var tasksSyncSucceeded = false
                if (currentUserId != null) {
                    val tasksResult = supabaseService.fetchLeadTasks(tenant = tenant, assigneeId = currentUserId, limit = 500)
                    if (tasksResult.isSuccess) {
                        val list = tasksResult.getOrThrow()
                        val remoteTaskIds = list.mapNotNull { it.id }.toSet()
                        val entities = list
                            .map { LeadTaskEntity.fromRemote(it) }
                            .filter { it.id !in pendingTaskIds && isTaskAssignedToUser(it, currentUserId) }
                        database.withTransaction {
                            tenant.checkAccount(currentAuthenticatedUserId())
                            check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                            leadTaskDao.deleteSyncedTasksNotAssignedTo(currentUserId)
                            if (entities.isNotEmpty()) leadTaskDao.insertTasks(entities)
                            if (list.size < 500) {
                                val staleTaskIds = leadTaskDao.getSyncedTaskIds()
                                    .filter { it !in remoteTaskIds && it !in pendingTaskIds }
                                staleTaskIds.chunked(500).forEach { chunk ->
                                    leadTaskDao.deleteTasksByIds(chunk)
                                }
                            }
                        }
                        tasksSyncSucceeded = true
                    }
                }

                val pendingNoteIds = leadNoteDao.getPendingSyncNotes().map { it.id }.toSet()
                supabaseService.fetchLeadNotes(tenant = tenant, limit = 500).getOrNull()?.let { list ->
                    val entities = list.map { LeadNoteEntity.fromRemote(it) }.filter { it.id !in pendingNoteIds }
                    if (entities.isNotEmpty()) {
                        database.withTransaction {
                            tenant.checkAccount(currentAuthenticatedUserId())
                            check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                            leadNoteDao.insertNotes(entities)
                        }
                    }
                }

                val pendingConsultIds = leadConsultationDao.getPendingSyncConsultations().map { it.id }.toSet()
                var meetingsSyncSucceeded = false
                val consultResult = supabaseService.fetchLeadConsultations(tenant = tenant, limit = 500)
                if (consultResult.isSuccess) {
                    val list = consultResult.getOrThrow()
                    val remoteConsultIds = list.mapNotNull { it.id }.toSet()
                    val entities = list.map { LeadConsultationEntity.fromRemote(it) }.filter { it.id !in pendingConsultIds }
                    database.withTransaction {
                        tenant.checkAccount(currentAuthenticatedUserId())
                        check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                        if (entities.isNotEmpty()) leadConsultationDao.insertConsultations(entities)
                        if (list.size < 500) {
                            val staleConsultIds = leadConsultationDao.getSyncedConsultationIds()
                                .filter { it !in remoteConsultIds && it !in pendingConsultIds }
                            staleConsultIds.chunked(500).forEach { chunk ->
                                leadConsultationDao.deleteConsultationsByIds(chunk)
                            }
                        }
                    }
                    meetingsSyncSucceeded = true
                }

                val pendingReqIds = leadRequirementDao.getPendingSyncRequirements().map { it.id }.toSet()
                supabaseService.fetchLeadRequirements(tenant = tenant, limit = 500).getOrNull()?.let { list ->
                    val entities = list.map { LeadRequirementEntity.fromRemote(it) }.filter { it.id !in pendingReqIds }
                    if (entities.isNotEmpty()) {
                        database.withTransaction {
                            tenant.checkAccount(currentAuthenticatedUserId())
                            check(database.crmSessionDao().current() == CrmSessionEntity(tenant.userId, tenant.tenantId))
                            leadRequirementDao.insertRequirements(entities)
                        }
                    }
                }

                runCatching {
                    crmReminderScheduler.get().reconcileAllReminders(
                        emitNewAssignmentAlerts = true,
                        tasksSyncSucceeded = tasksSyncSucceeded,
                        meetingsSyncSucceeded = meetingsSyncSucceeded
                    )
                }.onFailure { e ->
                    Log.w(TAG, "CRM reminder reconciliation warning: ${e.message}")
                }

                DeveloperLogger.success(
                    "CRM_MASTER_SYNCED",
                    "Synced $syncedLeadsCount leads_master rows plus lookups, tasks, notes, consultations, and requirements."
                )
                Result.success(syncedLeadsCount)
            } catch (e: Exception) {
                Log.e(TAG, "syncAllCrmData failed", e)
                DeveloperLogger.warning("CRM_MASTER_SYNC_WARNING", "CRM master sync failed: ${e.message}")
                Result.failure(e)
            }
        }
    }

    private suspend fun replaceLeadAndRemapChildrenAtomically(oldLeadId: Long, created: LeadMasterEntity) {
        database.withTransaction {
            val draft = checkNotNull(leadMasterDao.getLeadMasterById(oldLeadId)) { "Lead cache changed during upload." }
            check(draft.tenantId == created.tenantId)
            leadMasterDao.deleteLeadMaster(oldLeadId)
            leadMasterDao.insertLeadMaster(created)
            leadTaskDao.remapLeadId(oldLeadId, created.id)
            leadNoteDao.remapLeadId(oldLeadId, created.id)
            leadConsultationDao.remapLeadId(oldLeadId, created.id)
            leadRequirementDao.remapLeadId(oldLeadId, created.id)
        }
    }

    private suspend fun pushPendingLeadsMasterLocked(tenant: SupabaseTenant, nowIso: String) {
        val pending = leadMasterDao.getPendingLeadsMaster()
        for (lead in pending) {
            if (lead.tenantId != tenant.tenantId) continue
            if (lead.isLocalOnly || lead.id <= 0) {
                val res = supabaseService.createLeadMaster(tenant, lead.toRemoteInsert(nowIso))
                if (res.isSuccess) {
                    val created = LeadMasterEntity.fromRemote(res.getOrThrow(), syncStatus = "SYNCED")
                    replaceLeadAndRemapChildrenAtomically(lead.id, created)
                }
            } else {
                // Only send non-null fields during offline catch-up sync so null columns never wipe concurrent server edits
                val patch = buildJsonObject {
                    lead.leadName?.let { put(Fields.LEAD_NAME, JsonPrimitive(it)) }
                    lead.fkLeadStatus?.let { put(Fields.FK_LEAD_STATUS, JsonPrimitive(it)) }
                    lead.fkLeadStage?.let { put(Fields.FK_LEAD_STAGE, JsonPrimitive(it)) }
                    lead.fkPresalesOwner?.let { put(Fields.FK_PRESALES_OWNER, JsonPrimitive(it)) }
                    lead.fkSalesOwner?.let { put(Fields.FK_SALES_OWNER, JsonPrimitive(it)) }
                    lead.fkNextAction?.let { put(Fields.FK_NEXT_ACTION, JsonPrimitive(it)) }
                    lead.nextActionAt?.let { put(Fields.NEXT_ACTION_AT, JsonPrimitive(it)) }
                    lead.lastCallContactedAt?.let { put(Fields.LAST_CALL_CONTACTED_AT, JsonPrimitive(it)) }
                    lead.lastWaContactedAt?.let { put(Fields.LAST_WA_CONTACTED_AT, JsonPrimitive(it)) }
                    lead.requirementCaptured?.let { put(Fields.REQUIREMENT_CAPTURED, JsonPrimitive(it)) }
                    lead.requirementCapturedAt?.let { put(Fields.REQUIREMENT_CAPTURED_AT, JsonPrimitive(it)) }
                    lead.optionsShared?.let { put(Fields.OPTIONS_SHARED, JsonPrimitive(it)) }
                    lead.optionsSharedAt?.let { put(Fields.OPTIONS_SHARED_AT, JsonPrimitive(it)) }
                    lead.visitScheduledAt?.let { put(Fields.VISIT_SCHEDULED_AT, JsonPrimitive(it)) }
                    lead.visitStatus?.let { put(Fields.VISIT_STATUS, JsonPrimitive(it)) }
                    lead.leadSource?.let { put(Fields.LEAD_SOURCE, JsonPrimitive(it)) }
                    put(Fields.UPDATED_AT, JsonPrimitive(lead.updatedAt ?: nowIso))
                }
                val res = supabaseService.updateLeadMasterFields(tenant, lead.id, patch)
                if (res.isSuccess) {
                    leadMasterDao.markSynced(lead.id)
                }
            }
        }
    }

    private suspend fun pushPendingTasksLocked(tenant: SupabaseTenant) {
        for (task in leadTaskDao.getPendingSyncTasks()) {
            val parent = if (task.leadId > 0) leadMasterDao.getLeadMasterById(task.leadId) else null
            if (parent == null || parent.tenantId != tenant.tenantId) continue
            if (task.isLocalOnly || task.id <= 0) {
                val res = supabaseService.createLeadTask(tenant, task.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadTaskEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadTaskDao.deleteTask(task.id)
                        leadTaskDao.insertTask(created)
                    }
                    runCatching {
                        crmReminderScheduler.get().onLocalIdPromoted(
                            type = CrmReminderType.TASK,
                            oldTempId = task.id,
                            newServerId = created.id
                        )
                    }
                }
            } else {
                val res = supabaseService.updateLeadTask(
                    tenant = tenant,
                    taskId = task.id,
                    status = task.status,
                    outcome = task.outcome,
                    completedAt = task.completedAt,
                    completedByName = task.completedByName
                )
                if (res.isSuccess) leadTaskDao.markSynced(task.id)
            }
        }
    }

    private suspend fun pushPendingNotesLocked(tenant: SupabaseTenant) {
        for (note in leadNoteDao.getPendingSyncNotes()) {
            val parent = if (note.leadId > 0) leadMasterDao.getLeadMasterById(note.leadId) else null
            if (parent == null || parent.tenantId != tenant.tenantId) continue
            if (note.isLocalOnly || note.id <= 0) {
                val res = supabaseService.createLeadNote(tenant, note.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadNoteEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadNoteDao.deleteNote(note.id)
                        leadNoteDao.insertNote(created)
                    }
                }
            } else {
                leadNoteDao.markSynced(note.id)
            }
        }
    }

    private suspend fun pushPendingConsultationsLocked(tenant: SupabaseTenant) {
        for (item in leadConsultationDao.getPendingSyncConsultations()) {
            val parent = if (item.leadId > 0) leadMasterDao.getLeadMasterById(item.leadId) else null
            if (parent == null || parent.tenantId != tenant.tenantId) continue
            if (item.isLocalOnly || item.id <= 0) {
                val res = supabaseService.createLeadConsultation(tenant, item.toRemoteInsert(tenant.tenantId))
                if (res.isSuccess) {
                    val created = LeadConsultationEntity.fromRemote(res.getOrThrow())
                    database.withTransaction {
                        leadConsultationDao.deleteConsultation(item.id)
                        leadConsultationDao.insertConsultation(created)
                    }
                    runCatching {
                        crmReminderScheduler.get().onLocalIdPromoted(
                            type = CrmReminderType.MEETING,
                            oldTempId = item.id,
                            newServerId = created.id
                        )
                    }
                }
            } else {
                val res = supabaseService.updateLeadConsultationOutcome(tenant, item.id, item.status, item.outcome)
                if (res.isSuccess) leadConsultationDao.markSynced(item.id)
            }
        }
    }

    private suspend fun pushPendingRequirementsLocked(tenant: SupabaseTenant) {
        for (req in leadRequirementDao.getPendingSyncRequirements()) {
            val parent = if (req.leadId > 0) leadMasterDao.getLeadMasterById(req.leadId) else null
            if (parent == null || parent.tenantId != tenant.tenantId) continue
            val res = if (!req.isLocalOnly && req.id > 0) {
                supabaseService.updateLeadRequirement(tenant, req.id, req.toRemoteInsert(tenant.tenantId))
            } else {
                supabaseService.createLeadRequirement(tenant, req.toRemoteInsert(tenant.tenantId))
            }
            if (res.isSuccess) {
                val saved = LeadRequirementEntity.fromRemote(res.getOrThrow())
                database.withTransaction {
                    if (req.isLocalOnly) leadRequirementDao.deleteRequirement(req.id)
                    leadRequirementDao.insertRequirement(saved)
                }
            }
        }
    }

    private fun toSummary(
        lead: LeadMasterEntity,
        stageMap: Map<Long, LeadStageEntity>,
        statusMap: Map<Long, LeadStatusEntity>,
        memberMap: Map<String, TeamMemberEntity>,
        actionMap: Map<Long, NextActionEntity>,
        sourceMap: Map<Long, LeadSourceEntity>
    ): LeadMasterSummary {
        val stage = lead.fkLeadStage?.let { stageMap[it] }
        return LeadMasterSummary(
            lead = lead,
            stageName = stage?.name,
            stageKind = stage?.kind ?: "pipeline",
            statusName = lead.fkLeadStatus?.let { statusMap[it]?.name },
            salesOwnerName = lead.fkSalesOwner?.let { memberMap[it]?.name },
            presalesOwnerName = lead.fkPresalesOwner?.let { memberMap[it]?.name },
            nextActionName = lead.fkNextAction?.let { actionMap[it]?.name },
            sourceName = lead.fkLeadSource?.let { sourceMap[it]?.name } ?: lead.leadSource
        )
    }
}
