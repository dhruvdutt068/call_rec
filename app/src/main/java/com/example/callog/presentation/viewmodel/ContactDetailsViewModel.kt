package com.example.callog.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.provider.ContactDto
import com.example.callog.domain.coordinator.ContactRingtoneCoordinator
import com.example.callog.domain.model.*
import com.example.callog.domain.repository.CallRepository
import com.example.callog.domain.repository.DeviceContactsRepository
import com.example.callog.domain.repository.FirestoreRepository
import com.example.callog.domain.repository.LeadMasterRepository
import com.example.callog.domain.repository.LeadRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.domain.repository.RingtoneRepository
import com.example.callog.presentation.components.CrmUpdateFeedback
import com.example.callog.presentation.components.LeadMasterDraft
import com.example.callog.presentation.components.LocalLeadDraft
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ContactDetailUiState {
    data object Loading : ContactDetailUiState
    data class Success(
        val contact: ContactDto,
        val person: Person? = null,
        val lead: Lead? = null,
        val leadMasterProfile: LeadMasterProfile? = null,
        val aliases: List<ContactAlias> = emptyList(),
        val interactionHistory: List<CallLogEntry> = emptyList(),
        val lastFeedbackRating: Int? = null,
        val feedbackNotes: String? = null
    ) : ContactDetailUiState
    data class Error(val message: String) : ContactDetailUiState
}

data class ContactRingtoneUiState(
    val linkedAndroidContactId: String? = null,
    val ringtoneUri: String? = null,
    val ringtoneTitle: String = "System Default",
    val hasCustomRingtone: Boolean = false,
    val isLinkedToDeviceContact: Boolean = false,
    val isBusy: Boolean = false
)

/**
 * ViewModel for Contact & Lead Details screen.
 * Resolves canonical Person identity and links directly to enterprise `leads_master`
 * (stages, statuses, owners, next action, milestones, requirements, notes, tasks, consultations).
 */
@HiltViewModel
class ContactDetailsViewModel @Inject constructor(
    private val callRepository: CallRepository,
    private val personRepository: PersonRepository,
    private val leadRepository: LeadRepository,
    private val leadMasterRepository: LeadMasterRepository,
    private val firestoreRepository: FirestoreRepository,
    private val contactRingtoneCoordinator: ContactRingtoneCoordinator,
    private val ringtoneRepository: RingtoneRepository,
    private val deviceContactsRepository: DeviceContactsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<ContactDetailUiState>(ContactDetailUiState.Loading)
    val uiState: StateFlow<ContactDetailUiState> = _uiState.asStateFlow()

    private val _ringtoneState = MutableStateFlow(ContactRingtoneUiState())
    val ringtoneState: StateFlow<ContactRingtoneUiState> = _ringtoneState.asStateFlow()

    private val _updateFeedback = MutableSharedFlow<CrmUpdateFeedback>(extraBufferCapacity = 4)
    val updateFeedback: SharedFlow<CrmUpdateFeedback> = _updateFeedback.asSharedFlow()

    val crmLookups: StateFlow<CrmLookups> = leadMasterRepository.observeLookups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CrmLookups())

    private var currentPersonId: String? = null
    private var currentLeadMasterId: Long? = null
    private var leadMasterObserverJob: Job? = null

    fun loadContact(contactId: String) {
        viewModelScope.launch {
            _uiState.value = ContactDetailUiState.Loading
            _ringtoneState.value = ContactRingtoneUiState()
            leadMasterObserverJob?.cancel()
            currentLeadMasterId = null
            currentPersonId = null
            try {
                // 0. Fast-path: direct leads_master ID (e.g. "LM_123" or numeric ID)
                val directLeadId = contactId.removePrefix("LM_").toLongOrNull()
                val directLeadMaster = if (directLeadId != null) {
                    leadMasterRepository.getLeadById(directLeadId)
                } else null

                val lookupTarget = directLeadMaster?.formattedPhone()?.ifBlank { null } ?: contactId
                val normPhone = PhoneNumberNormalizer.normalize(lookupTarget)

                // Fast local Room lookups ONLY (never block UI on device-wide contact sync or remote RPCs)
                var person = personRepository.getPersonById(contactId)
                if (person == null && normPhone.isNotEmpty()) {
                    person = personRepository.findPersonByNormalizedPhone(normPhone)
                }

                val allLogs = callRepository.getCallLogsFlow().first()

                if (directLeadMaster != null) {
                    currentPersonId = person?.id
                    val leadPhone = directLeadMaster.formattedPhone()
                    val phoneList = buildList {
                        if (leadPhone.isNotBlank()) add(leadPhone)
                        person?.phoneNumbers?.map { it.phoneNumber }?.forEach { p ->
                            if (p.isNotBlank() && none { PhoneNumberNormalizer.normalize(it) == PhoneNumberNormalizer.normalize(p) }) {
                                add(p)
                            }
                        }
                    }
                    val normalizedSet = buildSet {
                        if (directLeadMaster.normalizedMobile.isNotBlank()) add(directLeadMaster.normalizedMobile)
                        if (normPhone.isNotEmpty()) add(normPhone)
                        person?.phoneNumbers?.forEach { add(it.normalizedNumber) }
                    }
                    val matchedLogs = allLogs.filter { log ->
                        (person != null && log.personId == person.id) ||
                            normalizedSet.contains(PhoneNumberNormalizer.normalize(log.number))
                    }
                    val legacyLead = person?.let { runCatching { leadRepository.getLeadForPerson(it.id) }.getOrNull() }

                    val dto = ContactDto(
                        contactId = person?.id ?: "LM_${directLeadMaster.id}",
                        name = directLeadMaster.leadName?.ifBlank { null }
                            ?: person?.displayName?.ifBlank { null }
                            ?: leadPhone.ifBlank { "Lead #${directLeadMaster.id}" },
                        phoneNumbers = phoneList,
                        emails = emptyList(),
                        photoUri = null,
                        isFavorite = false
                    )
                    _uiState.value = ContactDetailUiState.Success(
                        contact = dto,
                        person = person,
                        lead = legacyLead,
                        aliases = person?.aliases ?: emptyList(),
                        interactionHistory = matchedLogs,
                        lastFeedbackRating = legacyLead?.feedbackRating,
                        feedbackNotes = legacyLead?.feedback ?: legacyLead?.notes
                    )
                    refreshRingtoneState(dto, person)
                    if (directLeadMaster.isLocalOnly && directLeadMaster.normalizedMobile.isNotBlank()) {
                        observeLeadMasterByPhone(directLeadMaster.normalizedMobile)
                    } else {
                        observeLeadMaster(directLeadMaster.id)
                    }
                    return@launch
                }

                if (person != null) {
                    currentPersonId = person.id
                    val phoneList = person.phoneNumbers.map { it.phoneNumber }.ifEmpty {
                        if (lookupTarget.isNotBlank()) listOf(lookupTarget) else emptyList()
                    }
                    val normalizedSet = person.phoneNumbers.map { it.normalizedNumber }.toSet()

                    val personCalls = callRepository.getCallsForPerson(person.id)
                    val matchedLogs = personCalls.ifEmpty {
                        allLogs.filter { log ->
                            log.personId == person.id ||
                                normalizedSet.contains(PhoneNumberNormalizer.normalize(log.number)) ||
                                (normPhone.isNotEmpty() && PhoneNumberNormalizer.normalize(log.number) == normPhone)
                        }
                    }

                    val lead = runCatching { leadRepository.getLeadForPerson(person.id) }.getOrNull()

                    val dto = ContactDto(
                        contactId = person.id,
                        name = person.displayName,
                        phoneNumbers = phoneList,
                        emails = emptyList(),
                        photoUri = null,
                        isFavorite = false
                    )

                    _uiState.value = ContactDetailUiState.Success(
                        contact = dto,
                        person = person,
                        lead = lead,
                        aliases = person.aliases,
                        interactionHistory = matchedLogs,
                        lastFeedbackRating = lead?.feedbackRating,
                        feedbackNotes = lead?.feedback ?: lead?.notes
                    )
                    refreshRingtoneState(dto, person)

                    val resolvedMaster = phoneList.firstNotNullOfOrNull { leadMasterRepository.findLeadByPhone(it) }
                    if (resolvedMaster != null && !resolvedMaster.isLocalOnly) {
                        observeLeadMaster(resolvedMaster.id)
                    } else if (resolvedMaster != null && resolvedMaster.normalizedMobile.isNotBlank()) {
                        observeLeadMasterByPhone(resolvedMaster.normalizedMobile)
                    } else if (resolvedMaster != null) {
                        observeLeadMaster(resolvedMaster.id)
                    } else if (phoneList.isNotEmpty()) {
                        observeLeadMasterByPhone(phoneList.first())
                    }
                } else {
                    // Fallback: check local leads_master by phone or Android device contacts (no remote sync)
                    val masterByPhone = if (normPhone.isNotEmpty()) {
                        leadMasterRepository.findLeadByPhone(lookupTarget)
                    } else null

                    if (masterByPhone != null) {
                        val phone = masterByPhone.formattedPhone()
                        val matchedLogs = allLogs.filter { PhoneNumberNormalizer.normalize(it.number) == normPhone }
                        val dto = ContactDto(
                            contactId = "LM_${masterByPhone.id}",
                            name = masterByPhone.leadName?.ifBlank { null } ?: phone.ifBlank { "Lead #${masterByPhone.id}" },
                            phoneNumbers = if (phone.isNotBlank()) listOf(phone) else emptyList(),
                            emails = emptyList(),
                            photoUri = null,
                            isFavorite = false
                        )
                        _uiState.value = ContactDetailUiState.Success(
                            contact = dto,
                            interactionHistory = matchedLogs
                        )
                        refreshRingtoneState(dto, null)
                        observeLeadMaster(masterByPhone.id)
                    } else {
                        val contacts = callRepository.getContacts()
                        val contact = contacts.find {
                            it.contactId == contactId || (normPhone.isNotEmpty() && it.phoneNumbers.any { p -> PhoneNumberNormalizer.normalize(p) == normPhone })
                        }
                        if (contact == null && normPhone.isNotEmpty()) {
                            val matchedLogs = allLogs.filter { PhoneNumberNormalizer.normalize(it.number) == normPhone }
                            val fallbackName = matchedLogs.firstOrNull { !it.name.isNullOrBlank() }?.name ?: lookupTarget
                            val dto = ContactDto(
                                contactId = contactId,
                                name = fallbackName,
                                phoneNumbers = listOf(lookupTarget),
                                emails = emptyList(),
                                photoUri = null,
                                isFavorite = false
                            )
                            _uiState.value = ContactDetailUiState.Success(
                                contact = dto,
                                interactionHistory = matchedLogs
                            )
                            refreshRingtoneState(dto, null)
                            observeLeadMasterByPhone(lookupTarget)
                        } else if (contact == null) {
                            _uiState.value = ContactDetailUiState.Error("Contact not found.")
                        } else {
                            val contactNumbers = contact.phoneNumbers.map { PhoneNumberNormalizer.normalize(it) }
                            val matchedLogs = allLogs.filter { log ->
                                val logNorm = PhoneNumberNormalizer.normalize(log.number)
                                contactNumbers.any { it.isNotEmpty() && it == logNorm }
                            }
                            _uiState.value = ContactDetailUiState.Success(
                                contact = contact,
                                interactionHistory = matchedLogs
                            )
                            refreshRingtoneState(contact, null)
                            contact.phoneNumbers.firstOrNull()?.let { observeLeadMasterByPhone(it) }
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.value = ContactDetailUiState.Error(e.message ?: "Failed to load contact.")
            }
        }
    }

    fun recordWhatsAppContact(rawPhone: String) {
        if (rawPhone.isBlank()) return
        viewModelScope.launch {
            val nowIso = java.time.Instant.now().toString()
            leadMasterRepository.recordWhatsAppTouchpoint(rawPhone, nowIso)
        }
    }

    private fun observeLeadMaster(leadId: Long) {
        currentLeadMasterId = leadId
        leadMasterObserverJob?.cancel()
        leadMasterObserverJob = viewModelScope.launch {
            leadMasterRepository.observeLeadProfileById(leadId).collectLatest { profile ->
                if (profile != null) {
                    currentLeadMasterId = profile.lead.id
                }
                val current = _uiState.value
                if (current is ContactDetailUiState.Success) {
                    _uiState.value = current.copy(leadMasterProfile = profile)
                }
            }
        }
    }

    private fun observeLeadMasterByPhone(rawPhone: String) {
        leadMasterObserverJob?.cancel()
        leadMasterObserverJob = viewModelScope.launch {
            leadMasterRepository.observeLeadProfileByPhone(rawPhone).collectLatest { profile ->
                if (profile != null) {
                    currentLeadMasterId = profile.lead.id
                }
                val current = _uiState.value
                if (current is ContactDetailUiState.Success) {
                    _uiState.value = current.copy(leadMasterProfile = profile)
                }
            }
        }
    }

    // ── Enterprise `leads_master` Actions ──

    fun convertContactToCrmLead(sourceName: String = "Android App") {
        val current = _uiState.value as? ContactDetailUiState.Success ?: return
        val phone = current.contact.phoneNumbers.firstOrNull().orEmpty()
        viewModelScope.launch {
            val res = leadMasterRepository.createLead(
                name = current.contact.name,
                rawPhone = phone,
                sourceName = sourceName
            )
            res.onSuccess { created ->
                if (created.isLocalOnly && created.normalizedMobile.isNotBlank()) {
                    observeLeadMasterByPhone(created.normalizedMobile)
                } else {
                    observeLeadMaster(created.id)
                }
                _updateFeedback.tryEmit(CrmUpdateFeedback("Contact converted to CRM lead"))
            }.onFailure { err ->
                _updateFeedback.tryEmit(
                    CrmUpdateFeedback(err.message ?: "Failed to convert contact to CRM lead", isError = true)
                )
            }
        }
    }

    fun applyMasterLeadDraft(draft: LeadMasterDraft) {
        val leadId = currentLeadMasterId ?: return
        val currentLead = (_uiState.value as? ContactDetailUiState.Success)?.leadMasterProfile?.lead ?: return
        viewModelScope.launch {
            var updatedCount = 0
            var firstError: String? = null

            if (draft.stageId != null && draft.stageId != currentLead.fkLeadStage) {
                val res = leadMasterRepository.updateLeadStage(leadId, draft.stageId)
                if (res.isSuccess) updatedCount++ else firstError = firstError ?: res.exceptionOrNull()?.message
            }

            if (draft.statusId != null && draft.statusId != currentLead.fkLeadStatus) {
                val res = leadMasterRepository.updateLeadStatus(leadId, draft.statusId)
                if (res.isSuccess) updatedCount++ else firstError = firstError ?: res.exceptionOrNull()?.message
            }

            if (draft.nextActionId != currentLead.fkNextAction) {
                val res = leadMasterRepository.updateLeadNextAction(leadId, draft.nextActionId, null)
                if (res.isSuccess) updatedCount++ else firstError = firstError ?: res.exceptionOrNull()?.message
            }

            val reqChanged = draft.requirementCaptured != (currentLead.requirementCaptured == true)
            val optsChanged = draft.optionsShared != (currentLead.optionsShared == true)
            val visitChanged = draft.visitStatus != (currentLead.visitStatus == true)
            if (reqChanged || optsChanged || visitChanged) {
                val res = leadMasterRepository.updateLeadMilestones(
                    leadId = leadId,
                    requirementCaptured = draft.requirementCaptured,
                    optionsShared = draft.optionsShared,
                    visitScheduledAtIso = currentLead.visitScheduledAt,
                    visitStatus = draft.visitStatus
                )
                if (res.isSuccess) {
                    if (reqChanged) updatedCount++
                    if (optsChanged) updatedCount++
                    if (visitChanged) updatedCount++
                } else {
                    firstError = firstError ?: res.exceptionOrNull()?.message
                }
            }

            if (firstError != null) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Update failed: $firstError", isError = true))
            } else if (updatedCount > 0) {
                val msg = if (updatedCount == 1) "Lead detail updated" else "Updated $updatedCount lead details"
                _updateFeedback.tryEmit(CrmUpdateFeedback(msg))
            }
        }
    }

    fun updateMasterStage(stageId: Long) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadStage(leadId, stageId)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Pipeline stage updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update stage", isError = true))
            }
        }
    }

    fun updateMasterStatus(statusId: Long) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadStatus(leadId, statusId)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("CRM status updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update status", isError = true))
            }
        }
    }

    fun updateMasterOwners(presalesOwnerId: String?, salesOwnerId: String?) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadOwners(leadId, presalesOwnerId, salesOwnerId)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Lead owners updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update owners", isError = true))
            }
        }
    }

    fun updateMasterNextAction(nextActionId: Long?, nextActionAtIso: String?) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadNextAction(leadId, nextActionId, nextActionAtIso)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Next action updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update next action", isError = true))
            }
        }
    }

    fun updateMasterMilestones(
        requirementCaptured: Boolean?,
        optionsShared: Boolean?,
        visitScheduledAtIso: String?,
        visitStatus: Boolean?
    ) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val res = leadMasterRepository.updateLeadMilestones(
                leadId = leadId,
                requirementCaptured = requirementCaptured,
                optionsShared = optionsShared,
                visitScheduledAtIso = visitScheduledAtIso,
                visitStatus = visitStatus
            )
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Qualification milestones updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update milestones", isError = true))
            }
        }
    }

    fun addMasterNote(noteText: String) {
        val leadId = currentLeadMasterId ?: return
        if (noteText.isBlank()) return
        viewModelScope.launch {
            val author = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.addNote(leadId, noteText, author)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("CRM note saved"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to save note", isError = true))
            }
        }
    }

    fun addMasterTask(title: String, taskType: String = "call", dueAtIso: String, assigneeId: String? = null) {
        val leadId = currentLeadMasterId ?: return
        if (title.isBlank()) return
        viewModelScope.launch {
            val res = leadMasterRepository.createTask(leadId, title, taskType, dueAtIso, assigneeId)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Lead task created"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to create task", isError = true))
            }
        }
    }

    fun toggleMasterTask(taskId: Long, completed: Boolean, outcome: String = "") {
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.toggleTaskCompletion(taskId, completed, outcome, rep)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback(if (completed) "Task marked completed" else "Task reopened"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update task", isError = true))
            }
        }
    }

    fun scheduleMasterConsultation(
        scheduledAtIso: String,
        durationMinutes: Int = 30,
        mode: String = "office",
        location: String = "",
        consultantId: String? = null
    ) {
        val leadId = currentLeadMasterId ?: return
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
                _updateFeedback.tryEmit(CrmUpdateFeedback("Consultation scheduled"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to schedule consultation", isError = true))
            }
        }
    }

    fun updateMasterConsultationOutcome(consultationId: Long, status: String, outcome: String) {
        viewModelScope.launch {
            val res = leadMasterRepository.updateConsultationOutcome(consultationId, status, outcome)
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Consultation updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update consultation", isError = true))
            }
        }
    }

    fun saveMasterRequirement(
        localityText: String,
        bhkText: String,
        budgetMinLakhs: Double?,
        budgetMaxLakhs: Double?,
        possession: String?,
        notes: String?
    ) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            val res = leadMasterRepository.saveRequirement(
                leadId = leadId,
                localityText = localityText,
                bhkText = bhkText,
                budgetMinLakhs = budgetMinLakhs,
                budgetMaxLakhs = budgetMaxLakhs,
                possession = possession,
                carpetMin = null,
                carpetMax = null,
                notes = notes,
                capturedByName = rep
            )
            if (res.isSuccess) {
                _updateFeedback.tryEmit(CrmUpdateFeedback("Buyer requirements updated"))
            } else {
                _updateFeedback.tryEmit(CrmUpdateFeedback(res.exceptionOrNull()?.message ?: "Failed to update requirements", isError = true))
            }
        }
    }

    // ── Legacy Lead Compatibility Actions ──

    fun applyLocalLeadDraft(draft: LocalLeadDraft) {
        val pId = currentPersonId ?: return
        val currentLead = (_uiState.value as? ContactDetailUiState.Success)?.lead
        val currentStatus = currentLead?.status ?: LeadStatus.NEW
        val currentPriority = currentLead?.priority ?: LeadPriority.MEDIUM
        viewModelScope.launch {
            try {
                var updatedCount = 0
                if (draft.status != currentStatus) {
                    leadRepository.updateLeadStatus(pId, draft.status)
                    updatedCount++
                }
                if (draft.priority != currentPriority) {
                    leadRepository.updateLeadPriority(pId, draft.priority)
                    updatedCount++
                }
                val updatedLead = leadRepository.getLeadForPerson(pId)
                val current = _uiState.value
                if (current is ContactDetailUiState.Success && updatedLead != null) {
                    _uiState.value = current.copy(lead = updatedLead)
                }
                if (updatedCount > 0) {
                    val msg = if (updatedCount == 1) "Lead detail updated" else "Updated $updatedCount lead details"
                    _updateFeedback.tryEmit(CrmUpdateFeedback(msg))
                }
            } catch (e: Exception) {
                _updateFeedback.tryEmit(CrmUpdateFeedback(e.message ?: "Failed to update lead details", isError = true))
            }
        }
    }

    fun updateLeadStatus(status: LeadStatus) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadStatus(pId, status)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
            _updateFeedback.tryEmit(CrmUpdateFeedback("Lead status updated"))
        }
    }

    fun updateLeadPriority(priority: LeadPriority) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadPriority(pId, priority)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
            _updateFeedback.tryEmit(CrmUpdateFeedback("Lead priority updated"))
        }
    }

    fun updateLeadNotes(notes: String) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadNotes(pId, notes)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
            _updateFeedback.tryEmit(CrmUpdateFeedback("Local notes updated"))
        }
    }

    fun updateLeadFeedback(feedback: String, rating: Int? = null) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadFeedback(pId, feedback, rating)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(
                    lead = updatedLead,
                    lastFeedbackRating = rating,
                    feedbackNotes = feedback
                )
            }
            _updateFeedback.tryEmit(CrmUpdateFeedback("Client feedback saved"))
        }
    }

    fun updateLeadFollowUp(nextFollowUpAt: Long?) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadFollowUp(pId, nextFollowUpAt)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
            _updateFeedback.tryEmit(
                CrmUpdateFeedback(if (nextFollowUpAt == null) "Follow-up cleared" else "Follow-up scheduled")
            )
        }
    }

    fun archiveLead() {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.archiveLead(pId)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
        }
    }

    // ── Custom Contact Ringtone Actions ──

    private fun refreshRingtoneState(contact: ContactDto, person: Person?) {
        viewModelScope.launch {
            var resolvedAndroidId: String? = null
            for (phone in contact.phoneNumbers) {
                if (phone.isBlank()) continue
                val foundId = contactRingtoneCoordinator.findContactIdByPhone(phone)
                if (!foundId.isNullOrBlank()) {
                    resolvedAndroidId = foundId
                    break
                }
            }
            if (resolvedAndroidId == null && contact.contactId.all { it.isDigit() } && contact.contactId.isNotBlank()) {
                resolvedAndroidId = contact.contactId
            }

            if (resolvedAndroidId != null) {
                val (storedUri, title) = contactRingtoneCoordinator.getRingtoneInfo(resolvedAndroidId)
                _ringtoneState.value = ContactRingtoneUiState(
                    linkedAndroidContactId = resolvedAndroidId,
                    ringtoneUri = storedUri,
                    ringtoneTitle = title,
                    hasCustomRingtone = !storedUri.isNullOrBlank(),
                    isLinkedToDeviceContact = true,
                    isBusy = false
                )
            } else {
                val personUri = person?.id?.let { ringtoneRepository.personSpecific(it) }
                val personUriStr = personUri?.toString()
                val title = if (personUri != null) {
                    ringtoneRepository.getRingtoneTitle(personUri)
                } else {
                    "System Default"
                }
                _ringtoneState.value = ContactRingtoneUiState(
                    linkedAndroidContactId = null,
                    ringtoneUri = personUriStr,
                    ringtoneTitle = title,
                    hasCustomRingtone = personUri != null,
                    isLinkedToDeviceContact = false,
                    isBusy = false
                )
            }
        }
    }

    fun assignCustomRingtone(
        uriString: String,
        onPermissionRequired: () -> Unit
    ) {
        val current = _uiState.value as? ContactDetailUiState.Success ?: return
        val contact = current.contact
        val person = current.person
        viewModelScope.launch {
            _ringtoneState.value = _ringtoneState.value.copy(isBusy = true)
            val result = contactRingtoneCoordinator.assignRingtoneForContactOrPhone(
                existingContactId = _ringtoneState.value.linkedAndroidContactId,
                displayName = contact.name,
                phoneNumbers = contact.phoneNumbers,
                ringtoneUriString = uriString
            )
            when (result) {
                is ContactOperationResult.Success -> {
                    val (_, title) = contactRingtoneCoordinator.getRingtoneInfo(result.contactId)
                    val finalUri = result.ringtoneUri
                    if (person != null && !finalUri.isNullOrBlank()) {
                        runCatching { ringtoneRepository.setRingtoneForPerson(person.id, Uri.parse(finalUri)) }
                    }
                    _ringtoneState.value = ContactRingtoneUiState(
                        linkedAndroidContactId = result.contactId,
                        ringtoneUri = finalUri,
                        ringtoneTitle = title,
                        hasCustomRingtone = !finalUri.isNullOrBlank(),
                        isLinkedToDeviceContact = true,
                        isBusy = false
                    )
                    launch { deviceContactsRepository.refreshContacts() }
                    _updateFeedback.tryEmit(CrmUpdateFeedback("Custom ringtone set: $title"))
                }
                is ContactOperationResult.PermissionRequired -> {
                    _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                    onPermissionRequired()
                }
                is ContactOperationResult.Error -> {
                    _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                    _updateFeedback.tryEmit(CrmUpdateFeedback(result.message, isError = true))
                }
                else -> {
                    _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                    _updateFeedback.tryEmit(
                        CrmUpdateFeedback("Could not update ringtone (${result::class.simpleName})", isError = true)
                    )
                }
            }
        }
    }

    fun resetCustomRingtone(onPermissionRequired: () -> Unit) {
        val current = _uiState.value as? ContactDetailUiState.Success ?: return
        val contact = current.contact
        val person = current.person
        val linkedId = _ringtoneState.value.linkedAndroidContactId

        viewModelScope.launch {
            _ringtoneState.value = _ringtoneState.value.copy(isBusy = true)
            if (linkedId != null) {
                when (val result = contactRingtoneCoordinator.resetToDefault(linkedId, contact.phoneNumbers)) {
                    is ContactOperationResult.Success -> {
                        if (person != null) {
                            runCatching { ringtoneRepository.setRingtoneForPerson(person.id, null) }
                        }
                        _ringtoneState.value = _ringtoneState.value.copy(
                            ringtoneUri = null,
                            ringtoneTitle = "System Default",
                            hasCustomRingtone = false,
                            isBusy = false
                        )
                        _updateFeedback.tryEmit(CrmUpdateFeedback("Ringtone reset to System Default"))
                    }
                    is ContactOperationResult.PermissionRequired -> {
                        _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                        onPermissionRequired()
                    }
                    is ContactOperationResult.Error -> {
                        _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                        _updateFeedback.tryEmit(CrmUpdateFeedback(result.message, isError = true))
                    }
                    else -> {
                        _ringtoneState.value = _ringtoneState.value.copy(isBusy = false)
                        _updateFeedback.tryEmit(
                            CrmUpdateFeedback("Could not reset ringtone (${result::class.simpleName})", isError = true)
                        )
                    }
                }
            } else {
                if (person != null) {
                    runCatching { ringtoneRepository.setRingtoneForPerson(person.id, null) }
                }
                _ringtoneState.value = _ringtoneState.value.copy(
                    ringtoneUri = null,
                    ringtoneTitle = "System Default",
                    hasCustomRingtone = false,
                    isBusy = false
                )
                _updateFeedback.tryEmit(CrmUpdateFeedback("Ringtone reset to System Default"))
            }
        }
    }

    fun applyFeedbackResult(rating: Int, notes: String) {
        updateLeadFeedback(notes, rating)
    }
}
