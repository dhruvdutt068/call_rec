package com.example.callog.presentation.call

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.call.PostCallContext
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.Lead
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.domain.model.Person
import com.example.callog.domain.repository.FirestoreRepository
import com.example.callog.domain.repository.LeadMasterRepository
import com.example.callog.domain.repository.LeadRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.domain.service.simulator.CallSimulatorManager
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.CrmUpdateFeedback
import com.example.callog.presentation.components.LeadMasterDraft
import com.example.callog.presentation.components.LocalLeadDraft
import com.example.callog.presentation.components.buildLeadMasterDraftChanges
import com.example.callog.presentation.components.buildLocalLeadDraftChanges
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

data class PostCallCrmUiState(
    val callContext: PostCallContext? = null,
    val isLoading: Boolean = true,
    val resolvedDisplayName: String = "",
    val person: Person? = null,
    val legacyLead: Lead? = null,
    val leadMasterProfile: LeadMasterProfile? = null,
    val isSaving: Boolean = false,
    val hasSavedWrapUp: Boolean = false
)

data class PostCallWrapUpRequest(
    val outcome: CallOutcome,
    val notes: String,
    val followUpDays: Int?,
    val followUpTaskTitle: String = "",
    val leadMasterDraft: LeadMasterDraft? = null,
    val localLeadDraft: LocalLeadDraft? = null
)

/**
 * Pure-Kotlin helper that builds the full list of field diffs shown in
 * [com.example.callog.presentation.components.CrmUpdateConfirmationDialog]
 * before committing a post-call wrap-up.
 */
fun buildPostCallWrapUpChanges(
    request: PostCallWrapUpRequest,
    profile: LeadMasterProfile?,
    legacyLead: Lead?,
    lookups: CrmLookups
): List<CrmFieldChange> {
    val changes = mutableListOf<CrmFieldChange>()

    changes.add(CrmFieldChange("Call Outcome", newValue = request.outcome.label))

    val trimmedNotes = request.notes.trim()
    if (trimmedNotes.isNotBlank()) {
        changes.add(CrmFieldChange("Interaction / CRM Note", newValue = trimmedNotes))
    }

    if (profile != null && request.leadMasterDraft != null) {
        changes.addAll(buildLeadMasterDraftChanges(profile, request.leadMasterDraft, lookups))
    } else if (profile == null && request.localLeadDraft != null) {
        changes.addAll(buildLocalLeadDraftChanges(legacyLead, request.localLeadDraft))
    }

    if (request.followUpDays != null) {
        val label = when (request.followUpDays) {
            1 -> "Tomorrow (+1 day)"
            3 -> "In 3 Days"
            7 -> "In 1 Week (+7 days)"
            else -> "In ${request.followUpDays} Days"
        }
        val titleSuffix = request.followUpTaskTitle.trim().takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""
        changes.add(CrmFieldChange("Follow-Up Task", newValue = "$label$titleSuffix"))
    }

    return changes
}

@HiltViewModel
class PostCallCrmViewModel @Inject constructor(
    private val leadMasterRepository: LeadMasterRepository,
    private val personRepository: PersonRepository,
    private val leadRepository: LeadRepository,
    private val firestoreRepository: FirestoreRepository,
    private val callSimulatorManager: CallSimulatorManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(PostCallCrmUiState())
    val uiState: StateFlow<PostCallCrmUiState> = _uiState.asStateFlow()

    val crmLookups: StateFlow<CrmLookups> = leadMasterRepository.observeLookups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CrmLookups())

    private val _feedback = MutableSharedFlow<CrmUpdateFeedback>(extraBufferCapacity = 4)
    val feedback: SharedFlow<CrmUpdateFeedback> = _feedback.asSharedFlow()

    private var leadMasterObserverJob: Job? = null

    fun loadPostCall(context: PostCallContext) {
        leadMasterObserverJob?.cancel()
        _uiState.value = PostCallCrmUiState(
            callContext = context,
            isLoading = true,
            resolvedDisplayName = context.callerName.ifBlank { context.phoneNumber.ifBlank { "Unknown Caller" } },
            hasSavedWrapUp = false
        )

        viewModelScope.launch {
            try {
                val normPhone = PhoneNumberNormalizer.normalize(context.phoneNumber)
                var person = context.personId?.let { runCatching { personRepository.getPersonById(it) }.getOrNull() }
                if (person == null && normPhone.isNotBlank()) {
                    person = runCatching { personRepository.findPersonByNormalizedPhone(normPhone) }.getOrNull()
                }
                val legacyLead = person?.let { runCatching { leadRepository.getLeadForPerson(it.id) }.getOrNull() }

                val directMaster = if (context.phoneNumber.isNotBlank()) {
                    runCatching { leadMasterRepository.findLeadByPhone(context.phoneNumber) }.getOrNull()
                } else null

                val bestName = directMaster?.leadName?.ifBlank { null }
                    ?: person?.displayName?.ifBlank { null }
                    ?: context.callerName.ifBlank { null }
                    ?: context.phoneNumber.ifBlank { "Unknown Caller" }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        resolvedDisplayName = bestName,
                        person = person,
                        legacyLead = legacyLead
                    )
                }

                if (directMaster != null && !directMaster.isLocalOnly) {
                    observeLeadMasterById(directMaster.id)
                } else if (context.phoneNumber.isNotBlank()) {
                    observeLeadMasterByPhone(context.phoneNumber)
                } else if (directMaster != null) {
                    observeLeadMasterById(directMaster.id)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun observeLeadMasterById(leadId: Long) {
        leadMasterObserverJob?.cancel()
        leadMasterObserverJob = viewModelScope.launch {
            leadMasterRepository.observeLeadProfileById(leadId).collectLatest { profile ->
                _uiState.update { current ->
                    val name = profile?.lead?.leadName?.ifBlank { null } ?: current.resolvedDisplayName
                    current.copy(
                        leadMasterProfile = profile,
                        resolvedDisplayName = name
                    )
                }
            }
        }
    }

    private fun observeLeadMasterByPhone(rawPhone: String) {
        leadMasterObserverJob?.cancel()
        leadMasterObserverJob = viewModelScope.launch {
            leadMasterRepository.observeLeadProfileByPhone(rawPhone).collectLatest { profile ->
                _uiState.update { current ->
                    val name = profile?.lead?.leadName?.ifBlank { null } ?: current.resolvedDisplayName
                    current.copy(
                        leadMasterProfile = profile,
                        resolvedDisplayName = name
                    )
                }
            }
        }
    }

    fun convertCallerToCrmLead(name: String, sourceName: String = "Android App") {
        val callCtx = _uiState.value.callContext ?: return
        val cleanName = name.trim().ifBlank { _uiState.value.resolvedDisplayName.ifBlank { callCtx.phoneNumber } }
        viewModelScope.launch {
            val res = leadMasterRepository.createLead(
                name = cleanName,
                rawPhone = callCtx.phoneNumber,
                sourceName = sourceName
            )
            res.onSuccess { created ->
                if (created.isLocalOnly && created.normalizedMobile.isNotBlank()) {
                    observeLeadMasterByPhone(created.normalizedMobile)
                } else {
                    observeLeadMasterById(created.id)
                }
                _feedback.tryEmit(CrmUpdateFeedback("Caller converted to CRM lead"))
            }.onFailure { err ->
                _feedback.tryEmit(CrmUpdateFeedback(err.message ?: "Failed to convert to CRM lead", isError = true))
            }
        }
    }

    fun commitPostCallWrapUp(request: PostCallWrapUpRequest) {
        val state = _uiState.value
        val callCtx = state.callContext ?: return
        if (state.isSaving) return

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val repName = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
                val profile = state.leadMasterProfile
                val leadId = profile?.lead?.id
                var savedCount = 0
                var firstError: String? = null

                // 1. Apply Enterprise `leads_master` draft changes if linked
                if (profile != null && leadId != null) {
                    val draft = request.leadMasterDraft
                    val currentLead = profile.lead
                    if (draft != null) {
                        if (draft.stageId != null && draft.stageId != currentLead.fkLeadStage) {
                            val r = leadMasterRepository.updateLeadStage(leadId, draft.stageId)
                            if (r.isSuccess) savedCount++ else firstError = firstError ?: r.exceptionOrNull()?.message
                        }
                        if (draft.statusId != null && draft.statusId != currentLead.fkLeadStatus) {
                            val r = leadMasterRepository.updateLeadStatus(leadId, draft.statusId)
                            if (r.isSuccess) savedCount++ else firstError = firstError ?: r.exceptionOrNull()?.message
                        }
                        if (draft.nextActionId != currentLead.fkNextAction) {
                            val r = leadMasterRepository.updateLeadNextAction(leadId, draft.nextActionId, null)
                            if (r.isSuccess) savedCount++ else firstError = firstError ?: r.exceptionOrNull()?.message
                        }
                        val reqChanged = draft.requirementCaptured != (currentLead.requirementCaptured == true)
                        val optsChanged = draft.optionsShared != (currentLead.optionsShared == true)
                        val visitChanged = draft.visitStatus != (currentLead.visitStatus == true)
                        if (reqChanged || optsChanged || visitChanged) {
                            val r = leadMasterRepository.updateLeadMilestones(
                                leadId = leadId,
                                requirementCaptured = draft.requirementCaptured,
                                optionsShared = draft.optionsShared,
                                visitScheduledAtIso = currentLead.visitScheduledAt,
                                visitStatus = draft.visitStatus
                            )
                            if (r.isSuccess) savedCount++ else firstError = firstError ?: r.exceptionOrNull()?.message
                        }
                    }

                    // 2. Always log post-call disposition + notes as a CRM timeline note
                    val trimmedNotes = request.notes.trim()
                    val formattedNote = buildString {
                        append("[Post-Call: ${request.outcome.label}]")
                        if (trimmedNotes.isNotBlank()) {
                            append(" ")
                            append(trimmedNotes)
                        }
                    }
                    val noteRes = leadMasterRepository.addNote(leadId, formattedNote, repName)
                    if (noteRes.isSuccess) savedCount++ else firstError = firstError ?: noteRes.exceptionOrNull()?.message

                    // 3. Create follow-up CRM task if selected
                    if (request.followUpDays != null) {
                        val dueIso = buildFutureIsoUtc(request.followUpDays)
                        val taskTitle = request.followUpTaskTitle.trim().ifBlank {
                            "Follow-up call (${request.outcome.label})"
                        }
                        val taskRes = leadMasterRepository.createTask(
                            leadId = leadId,
                            title = taskTitle,
                            taskType = "call",
                            dueAtIso = dueIso,
                            assigneeId = currentLead.fkSalesOwner ?: currentLead.fkPresalesOwner
                        )
                        if (taskRes.isSuccess) savedCount++ else firstError = firstError ?: taskRes.exceptionOrNull()?.message
                    }
                }

                // 4. Mirror updates to legacy local Person/Lead record if present
                val personId = state.person?.id ?: callCtx.personId
                if (personId != null) {
                    val localDraft = request.localLeadDraft
                    if (profile == null && localDraft != null) {
                        val curStatus = state.legacyLead?.status ?: LeadStatus.NEW
                        val curPriority = state.legacyLead?.priority ?: LeadPriority.MEDIUM
                        if (localDraft.status != curStatus) {
                            leadRepository.updateLeadStatus(personId, localDraft.status)
                            savedCount++
                        }
                        if (localDraft.priority != curPriority) {
                            leadRepository.updateLeadPriority(personId, localDraft.priority)
                            savedCount++
                        }
                    }
                    val trimmedNotes = request.notes.trim()
                    if (trimmedNotes.isNotBlank()) {
                        leadRepository.updateLeadNotes(personId, trimmedNotes)
                        if (profile == null) savedCount++
                    }
                    if (request.followUpDays != null) {
                        val followUpMillis = System.currentTimeMillis() + (request.followUpDays * 24L * 60L * 60L * 1000L)
                        leadRepository.updateLeadFollowUp(personId, followUpMillis)
                        if (profile == null) savedCount++
                    }
                    val refreshedLegacy = runCatching { leadRepository.getLeadForPerson(personId) }.getOrNull()
                    if (refreshedLegacy != null) {
                        _uiState.update { it.copy(legacyLead = refreshedLegacy) }
                    }
                }

                // 5. Persist simulated calls so they appear in local Call History / Analytics
                if (callCtx.isSimulated) {
                    callSimulatorManager.persistCompletedCall(
                        session = CallSessionState(
                            callId = callCtx.callId,
                            phoneNumber = callCtx.phoneNumber,
                            normalizedPhoneNumber = PhoneNumberNormalizer.normalize(callCtx.phoneNumber),
                            direction = callCtx.direction,
                            callerDisplayName = state.resolvedDisplayName,
                            durationSeconds = callCtx.durationSeconds,
                            personId = personId
                        ),
                        outcomeLabel = request.outcome.label,
                        notes = request.notes.trim(),
                        isFavorite = false
                    )
                    if (savedCount == 0) savedCount = 1
                }

                if (firstError != null) {
                    _uiState.update { it.copy(isSaving = false) }
                    _feedback.tryEmit(CrmUpdateFeedback("Saved with warning: $firstError", isError = true))
                } else {
                    _uiState.update { it.copy(isSaving = false, hasSavedWrapUp = true) }
                    val msg = if (savedCount <= 1) "Post-call CRM summary saved" else "Saved $savedCount post-call CRM updates"
                    _feedback.tryEmit(CrmUpdateFeedback(msg))
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _feedback.tryEmit(CrmUpdateFeedback(e.message ?: "Failed to save post-call summary", isError = true))
            }
        }
    }

    fun updateOwners(presalesId: String?, salesId: String?) {
        val leadId = _uiState.value.leadMasterProfile?.lead?.id ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadOwners(leadId, presalesId, salesId)
            if (res.isSuccess) {
                _feedback.tryEmit(CrmUpdateFeedback("Lead owners updated"))
            } else {
                _feedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update owners", isError = true))
            }
        }
    }

    fun saveRequirement(
        locality: String,
        bhk: String,
        minLakhs: Double?,
        maxLakhs: Double?,
        possession: String?,
        notes: String?
    ) {
        val leadId = _uiState.value.leadMasterProfile?.lead?.id ?: return
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.saveRequirement(
                leadId = leadId,
                localityText = locality,
                bhkText = bhk,
                budgetMinLakhs = minLakhs,
                budgetMaxLakhs = maxLakhs,
                possession = possession,
                carpetMin = null,
                carpetMax = null,
                notes = notes,
                capturedByName = rep
            )
            if (res.isSuccess) {
                _feedback.tryEmit(CrmUpdateFeedback("Buyer requirements updated"))
            } else {
                _feedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update requirements", isError = true))
            }
        }
    }

    fun scheduleConsultation(
        scheduledAtIso: String,
        durationMinutes: Int,
        mode: String,
        location: String,
        consultantId: String?
    ) {
        val leadId = _uiState.value.leadMasterProfile?.lead?.id ?: return
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.scheduleConsultation(
                leadId = leadId,
                scheduledAtIso = scheduledAtIso,
                durationMinutes = durationMinutes,
                mode = mode,
                location = location,
                consultantId = consultantId,
                createdByName = rep
            )
            if (res.isSuccess) {
                _feedback.tryEmit(CrmUpdateFeedback("Consultation scheduled"))
            } else {
                _feedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to schedule consultation", isError = true))
            }
        }
    }

    fun toggleTask(taskId: Long, completed: Boolean) {
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.toggleTaskCompletion(taskId, completed, "", rep)
            if (res.isSuccess) {
                _feedback.tryEmit(CrmUpdateFeedback(if (completed) "Task marked completed" else "Task reopened"))
            } else {
                _feedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update task", isError = true))
            }
        }
    }

    fun recordWhatsAppTouchpoint(rawPhone: String) {
        if (rawPhone.isBlank()) return
        viewModelScope.launch {
            runCatching {
                leadMasterRepository.recordWhatsAppTouchpoint(rawPhone, Instant.now().toString())
            }
        }
    }

    private fun buildFutureIsoUtc(daysAhead: Int): String {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            add(Calendar.DAY_OF_YEAR, daysAhead)
            set(Calendar.HOUR_OF_DAY, 10)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(cal.time)
    }
}
