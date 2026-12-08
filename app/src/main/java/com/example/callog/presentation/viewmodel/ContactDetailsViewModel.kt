package com.example.callog.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.provider.ContactDto
import com.example.callog.domain.model.*
import com.example.callog.domain.repository.CallRepository
import com.example.callog.domain.repository.FirestoreRepository
import com.example.callog.domain.repository.LeadMasterRepository
import com.example.callog.domain.repository.LeadRepository
import com.example.callog.domain.repository.PersonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
    private val firestoreRepository: FirestoreRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<ContactDetailUiState>(ContactDetailUiState.Loading)
    val uiState: StateFlow<ContactDetailUiState> = _uiState.asStateFlow()

    val crmLookups: StateFlow<CrmLookups> = leadMasterRepository.observeLookups()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CrmLookups())

    private var currentPersonId: String? = null
    private var currentLeadMasterId: Long? = null
    private var leadMasterObserverJob: Job? = null

    fun loadContact(contactId: String) {
        viewModelScope.launch {
            _uiState.value = ContactDetailUiState.Loading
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
            res.getOrNull()?.let { created ->
                if (created.isLocalOnly && created.normalizedMobile.isNotBlank()) {
                    observeLeadMasterByPhone(created.normalizedMobile)
                } else {
                    observeLeadMaster(created.id)
                }
            }
        }
    }

    fun updateMasterStage(stageId: Long) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            leadMasterRepository.updateLeadStage(leadId, stageId)
        }
    }

    fun updateMasterStatus(statusId: Long) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            leadMasterRepository.updateLeadStatus(leadId, statusId)
        }
    }

    fun updateMasterOwners(presalesOwnerId: String?, salesOwnerId: String?) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            leadMasterRepository.updateLeadOwners(leadId, presalesOwnerId, salesOwnerId)
        }
    }

    fun updateMasterNextAction(nextActionId: Long?, nextActionAtIso: String?) {
        val leadId = currentLeadMasterId ?: return
        viewModelScope.launch {
            leadMasterRepository.updateLeadNextAction(leadId, nextActionId, nextActionAtIso)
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
            leadMasterRepository.updateLeadMilestones(
                leadId = leadId,
                requirementCaptured = requirementCaptured,
                optionsShared = optionsShared,
                visitScheduledAtIso = visitScheduledAtIso,
                visitStatus = visitStatus
            )
        }
    }

    fun addMasterNote(noteText: String) {
        val leadId = currentLeadMasterId ?: return
        if (noteText.isBlank()) return
        viewModelScope.launch {
            val author = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            leadMasterRepository.addNote(leadId, noteText, author)
        }
    }

    fun addMasterTask(title: String, taskType: String = "call", dueAtIso: String, assigneeId: String? = null) {
        val leadId = currentLeadMasterId ?: return
        if (title.isBlank()) return
        viewModelScope.launch {
            leadMasterRepository.createTask(leadId, title, taskType, dueAtIso, assigneeId)
        }
    }

    fun toggleMasterTask(taskId: Long, completed: Boolean, outcome: String = "") {
        viewModelScope.launch {
            val rep = firestoreRepository.getDeviceOwnerName().ifBlank { "Sales Rep" }
            leadMasterRepository.toggleTaskCompletion(taskId, completed, outcome, rep)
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
            leadMasterRepository.scheduleConsultation(
                leadId = leadId,
                scheduledAtIso = scheduledAtIso,
                durationMinutes = durationMinutes,
                mode = mode,
                location = location,
                consultantId = consultantId,
                createdByName = rep
            )
        }
    }

    fun updateMasterConsultationOutcome(consultationId: Long, status: String, outcome: String) {
        viewModelScope.launch {
            leadMasterRepository.updateConsultationOutcome(consultationId, status, outcome)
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
            leadMasterRepository.saveRequirement(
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
        }
    }

    // ── Legacy Lead Compatibility Actions ──

    fun updateLeadStatus(status: LeadStatus) {
        val pId = currentPersonId ?: return
        viewModelScope.launch {
            leadRepository.updateLeadStatus(pId, status)
            val updatedLead = leadRepository.getLeadForPerson(pId)
            val current = _uiState.value
            if (current is ContactDetailUiState.Success && updatedLead != null) {
                _uiState.value = current.copy(lead = updatedLead)
            }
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

    fun applyFeedbackResult(rating: Int, notes: String) {
        updateLeadFeedback(notes, rating)
    }
}
