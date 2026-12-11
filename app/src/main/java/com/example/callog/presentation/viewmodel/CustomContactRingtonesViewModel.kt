package com.example.callog.presentation.viewmodel

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.domain.coordinator.ContactRingtoneCoordinator
import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.DeviceContact
import com.example.callog.domain.model.Lead
import com.example.callog.domain.model.LeadMasterSummary
import com.example.callog.domain.model.LeadStatus
import com.example.callog.domain.model.Person
import com.example.callog.domain.repository.DeviceContactsRepository
import com.example.callog.domain.repository.LeadMasterRepository
import com.example.callog.domain.repository.LeadRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.domain.repository.RingtoneRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RingtoneLeadFilter {
    data object All : RingtoneLeadFilter
    data object HasCustomRingtone : RingtoneLeadFilter
    data class Status(val statusId: Long?, val statusName: String) : RingtoneLeadFilter
    data object Unlinked : RingtoneLeadFilter
}

@Immutable
data class StatusFilterOption(
    val statusId: Long?,
    val statusName: String,
    val count: Int
)

@Immutable
data class RingtoneContactItem(
    val key: String,
    val displayName: String,
    val primaryPhone: String,
    val allPhones: List<String>,
    val androidContactId: String?,
    val personId: String?,
    val leadMasterId: Long?,
    val leadStatusId: Long?,
    val leadStatusName: String?,
    val leadStageName: String?,
    val ringtoneUri: String?,
    val ringtoneTitle: String,
    val hasCustomRingtone: Boolean,
    val isBusy: Boolean = false
) {
    val profileNavigationId: String?
        get() = personId ?: leadMasterId?.let { "LM_$it" }
}

@Immutable
data class CustomContactRingtonesUiState(
    val items: List<RingtoneContactItem> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: RingtoneLeadFilter = RingtoneLeadFilter.All,
    val statusOptions: List<StatusFilterOption> = emptyList(),
    val allCount: Int = 0,
    val customRingtoneCount: Int = 0,
    val unlinkedCount: Int = 0,
    val isRefreshing: Boolean = false
)

data class RingtoneActionMessage(
    val message: String,
    val isError: Boolean = false
)

/**
 * Pure, testable merging and lead-status filtering engine for [CustomContactRingtonesViewModel].
 */
internal object RingtoneContactMerger {

    fun mergeContacts(
        deviceContacts: List<DeviceContact>,
        leadSummaries: List<LeadMasterSummary>,
        localLeadsWithPhones: List<Pair<Lead, List<String>>> = emptyList(),
        contactRingtones: Map<String, Pair<String, String>> = emptyMap(),
        personRingtones: Map<String, Pair<String, String>> = emptyMap(),
        busyKeys: Set<String> = emptySet()
    ): List<RingtoneContactItem> {
        val leadByNormPhone = LinkedHashMap<String, LeadMasterSummary>()
        for (summary in leadSummaries) {
            val norm = summary.lead.normalizedMobile.ifBlank {
                PhoneNumberNormalizer.normalize(summary.lead.formattedPhone())
            }
            if (norm.isNotBlank() && !leadByNormPhone.containsKey(norm)) {
                leadByNormPhone[norm] = summary
            }
        }

        val localLeadByNormPhone = LinkedHashMap<String, Lead>()
        for ((lead, phones) in localLeadsWithPhones) {
            if (lead.status == LeadStatus.UNKNOWN) continue
            for (phone in phones) {
                val norm = PhoneNumberNormalizer.normalize(phone)
                if (norm.isNotBlank() && !localLeadByNormPhone.containsKey(norm)) {
                    localLeadByNormPhone[norm] = lead
                }
            }
        }

        val matchedLeadMasterIds = HashSet<Long>()
        val result = ArrayList<RingtoneContactItem>(deviceContacts.size + leadSummaries.size)

        for (contact in deviceContacts) {
            val rawPhones = contact.phoneNumbers.map { it.number }.filter { it.isNotBlank() }
            val normPhones = contact.phoneNumbers
                .map { it.normalizedNumber.ifBlank { PhoneNumberNormalizer.normalize(it.number) } }
                .filter { it.isNotBlank() }

            val matchedLeadMaster = normPhones.firstNotNullOfOrNull { leadByNormPhone[it] }
            if (matchedLeadMaster != null) {
                matchedLeadMasterIds.add(matchedLeadMaster.lead.id)
            }
            val matchedLocalLead = if (matchedLeadMaster == null) {
                normPhones.firstNotNullOfOrNull { localLeadByNormPhone[it] }
            } else null

            val resolvedPersonId = matchedLocalLead?.personId
            val ringtonePair = contactRingtones[contact.androidContactId]
                ?: resolvedPersonId?.let { personRingtones[it] }

            val resolvedStatusId = matchedLeadMaster?.lead?.fkLeadStatus
            val resolvedStatusName = matchedLeadMaster?.statusName?.takeIf { it.isNotBlank() }
                ?: matchedLocalLead?.status?.takeIf { it != LeadStatus.UNKNOWN }?.displayLabel()

            val key = "device_${contact.androidContactId}"
            val primaryPhone = rawPhones.firstOrNull().orEmpty()
            val displayName = contact.displayName.ifBlank {
                matchedLeadMaster?.lead?.leadName?.ifBlank { null }
                    ?: primaryPhone.ifBlank { "Unnamed Contact" }
            }

            result.add(
                RingtoneContactItem(
                    key = key,
                    displayName = displayName,
                    primaryPhone = primaryPhone,
                    allPhones = rawPhones,
                    androidContactId = contact.androidContactId,
                    personId = resolvedPersonId,
                    leadMasterId = matchedLeadMaster?.lead?.id,
                    leadStatusId = resolvedStatusId,
                    leadStatusName = resolvedStatusName,
                    leadStageName = matchedLeadMaster?.stageName?.takeIf { it.isNotBlank() },
                    ringtoneUri = ringtonePair?.first,
                    ringtoneTitle = ringtonePair?.second ?: "System Default",
                    hasCustomRingtone = !ringtonePair?.first.isNullOrBlank(),
                    isBusy = busyKeys.contains(key)
                )
            )
        }

        for (summary in leadSummaries) {
            if (matchedLeadMasterIds.contains(summary.lead.id)) continue
            val phone = summary.lead.formattedPhone()
            val key = "lead_${summary.lead.id}"
            val displayName = summary.lead.leadName?.ifBlank { null }
                ?: phone.ifBlank { "Lead #${summary.lead.id}" }

            result.add(
                RingtoneContactItem(
                    key = key,
                    displayName = displayName,
                    primaryPhone = phone,
                    allPhones = if (phone.isNotBlank()) listOf(phone) else emptyList(),
                    androidContactId = null,
                    personId = null,
                    leadMasterId = summary.lead.id,
                    leadStatusId = summary.lead.fkLeadStatus,
                    leadStatusName = summary.statusName?.takeIf { it.isNotBlank() },
                    leadStageName = summary.stageName?.takeIf { it.isNotBlank() },
                    ringtoneUri = null,
                    ringtoneTitle = "System Default",
                    hasCustomRingtone = false,
                    isBusy = busyKeys.contains(key)
                )
            )
        }

        result.sortWith(
            compareByDescending<RingtoneContactItem> { it.hasCustomRingtone }
                .thenBy { it.displayName.lowercase() }
        )
        return result
    }

    fun buildStatusFilterOptions(
        allItems: List<RingtoneContactItem>,
        lookupStatuses: List<LeadStatusEntity>
    ): List<StatusFilterOption> {
        val options = ArrayList<StatusFilterOption>()
        val seenNamesLower = HashSet<String>()

        for (status in lookupStatuses.filter { it.isActive }.sortedBy { it.sortOrder }) {
            val cleanName = status.name.trim()
            if (cleanName.isEmpty()) continue
            val count = allItems.count { item ->
                matchesStatus(item, status.id, cleanName)
            }
            options.add(StatusFilterOption(status.id, cleanName, count))
            seenNamesLower.add(cleanName.lowercase())
        }

        for (item in allItems) {
            val name = item.leadStatusName?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (seenNamesLower.add(name.lowercase())) {
                val count = allItems.count { candidate ->
                    matchesStatus(candidate, item.leadStatusId, name)
                }
                options.add(StatusFilterOption(item.leadStatusId, name, count))
            }
        }

        return options
    }

    fun filterItems(
        allItems: List<RingtoneContactItem>,
        selectedFilter: RingtoneLeadFilter,
        searchQuery: String
    ): List<RingtoneContactItem> {
        val filterMatched = when (selectedFilter) {
            is RingtoneLeadFilter.All -> allItems
            is RingtoneLeadFilter.HasCustomRingtone -> allItems.filter { it.hasCustomRingtone }
            is RingtoneLeadFilter.Status -> allItems.filter { item ->
                matchesStatus(item, selectedFilter.statusId, selectedFilter.statusName)
            }
            is RingtoneLeadFilter.Unlinked -> allItems.filter { item ->
                item.leadStatusName.isNullOrBlank() && item.leadStatusId == null
            }
        }

        val q = searchQuery.trim()
        if (q.isEmpty()) return filterMatched

        val qDigits = q.filter { it.isDigit() }
        return filterMatched.filter { item ->
            item.displayName.contains(q, ignoreCase = true) ||
                item.allPhones.any { phone ->
                    phone.contains(q, ignoreCase = true) ||
                        (qDigits.length >= 3 && phone.filter { it.isDigit() }.contains(qDigits))
                } ||
                (item.leadStatusName?.contains(q, ignoreCase = true) == true) ||
                (item.leadStageName?.contains(q, ignoreCase = true) == true) ||
                item.ringtoneTitle.contains(q, ignoreCase = true)
        }
    }

    private fun matchesStatus(
        item: RingtoneContactItem,
        targetStatusId: Long?,
        targetStatusName: String
    ): Boolean {
        if (targetStatusId != null && item.leadStatusId != null && item.leadStatusId == targetStatusId) {
            return true
        }
        return item.leadStatusName?.equals(targetStatusName, ignoreCase = true) == true
    }

    private fun LeadStatus.displayLabel(): String {
        return name.lowercase().replaceFirstChar { it.uppercase() }
    }
}

@HiltViewModel
class CustomContactRingtonesViewModel @Inject constructor(
    private val deviceContactsRepository: DeviceContactsRepository,
    private val leadMasterRepository: LeadMasterRepository,
    private val leadRepository: LeadRepository,
    private val personRepository: PersonRepository,
    private val contactRingtoneCoordinator: ContactRingtoneCoordinator,
    private val ringtoneRepository: RingtoneRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _selectedFilter = MutableStateFlow<RingtoneLeadFilter>(RingtoneLeadFilter.All)
    private val _isRefreshing = MutableStateFlow(false)
    private val _contactRingtones = MutableStateFlow<Map<String, Pair<String, String>>>(emptyMap())
    private val _personRingtones = MutableStateFlow<Map<String, Pair<String, String>>>(emptyMap())
    private val _busyKeys = MutableStateFlow<Set<String>>(emptySet())

    private val _feedback = MutableSharedFlow<RingtoneActionMessage>(extraBufferCapacity = 4)
    val feedback: SharedFlow<RingtoneActionMessage> = _feedback.asSharedFlow()

    private val _localLeadsWithPhones = leadRepository.getAllLeadsFlow().map { leads ->
        val activeLeads = leads.filter { it.status != LeadStatus.UNKNOWN && !it.isArchived }
        val result = ArrayList<Pair<Lead, List<String>>>(activeLeads.size)
        val personRingtoneSnapshot = HashMap<String, Pair<String, String>>()
        for (lead in activeLeads) {
            val person: Person? = runCatching { personRepository.getPersonById(lead.personId) }.getOrNull()
            val phones = person?.phoneNumbers?.map { it.phoneNumber }.orEmpty()
            if (phones.isNotEmpty()) {
                result.add(lead to phones)
            }
            if (person != null) {
                val pUri = ringtoneRepository.personSpecific(person.id)
                if (pUri != null) {
                    personRingtoneSnapshot[person.id] = pUri.toString() to ringtoneRepository.getRingtoneTitle(pUri)
                }
            }
        }
        if (personRingtoneSnapshot.isNotEmpty()) {
            _personRingtones.value = _personRingtones.value + personRingtoneSnapshot
        }
        result
    }

    private val _mergedDataFlow = combine(
        deviceContactsRepository.observeContacts(),
        leadMasterRepository.observeAllLeads(),
        leadMasterRepository.observeLookups(),
        _localLeadsWithPhones,
        _contactRingtones
    ) { deviceContacts, leadSummaries, lookups, localLeads, ringtoneMap ->
        MergedSourceBundle(deviceContacts, leadSummaries, lookups, localLeads, ringtoneMap)
    }

    private val _uiControlsFlow = combine(
        _searchQuery,
        _selectedFilter,
        _busyKeys,
        _personRingtones,
        _isRefreshing
    ) { query, filter, busyKeys, personRingtones, isRefreshing ->
        UiControlsBundle(query, filter, busyKeys, personRingtones, isRefreshing)
    }

    val uiState: StateFlow<CustomContactRingtonesUiState> = combine(
        _mergedDataFlow,
        _uiControlsFlow
    ) { source, controls ->
        val allItems = RingtoneContactMerger.mergeContacts(
            deviceContacts = source.deviceContacts,
            leadSummaries = source.leadSummaries,
            localLeadsWithPhones = source.localLeads,
            contactRingtones = source.ringtoneMap,
            personRingtones = controls.personRingtones,
            busyKeys = controls.busyKeys
        )
        val statusOptions = RingtoneContactMerger.buildStatusFilterOptions(
            allItems = allItems,
            lookupStatuses = source.lookups.statuses
        )
        val filteredItems = RingtoneContactMerger.filterItems(
            allItems = allItems,
            selectedFilter = controls.selectedFilter,
            searchQuery = controls.searchQuery
        )
        val unlinkedCount = allItems.count { it.leadStatusName.isNullOrBlank() && it.leadStatusId == null }

        CustomContactRingtonesUiState(
            items = filteredItems,
            searchQuery = controls.searchQuery,
            selectedFilter = controls.selectedFilter,
            statusOptions = statusOptions,
            allCount = allItems.size,
            customRingtoneCount = allItems.count { it.hasCustomRingtone },
            unlinkedCount = unlinkedCount,
            isRefreshing = controls.isRefreshing
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CustomContactRingtonesUiState(isRefreshing = true)
        )

    init {
        refresh()
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onFilterSelected(filter: RingtoneLeadFilter) {
        _selectedFilter.value = filter
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            runCatching { deviceContactsRepository.refreshContacts() }
            val allCustom = runCatching { contactRingtoneCoordinator.getAllCustomRingtones() }
                .getOrDefault(emptyMap())
            _contactRingtones.value = allCustom
            _isRefreshing.value = false
        }
    }

    fun assignRingtone(
        item: RingtoneContactItem,
        uriString: String,
        onPermissionRequired: () -> Unit
    ) {
        viewModelScope.launch {
            _busyKeys.value = _busyKeys.value + item.key
            val result = contactRingtoneCoordinator.assignRingtoneForContactOrPhone(
                existingContactId = item.androidContactId,
                displayName = item.displayName,
                phoneNumbers = item.allPhones,
                ringtoneUriString = uriString
            )
            when (result) {
                is ContactOperationResult.Success -> {
                    val info = contactRingtoneCoordinator.getRingtoneInfo(result.contactId)
                    val finalUri = info.first
                    val title = info.second
                    if (!finalUri.isNullOrBlank()) {
                        _contactRingtones.value = _contactRingtones.value + (result.contactId to (finalUri to title))
                        val resolvedPersonId = item.personId ?: resolvePersonIdByPhone(item.primaryPhone)
                        if (resolvedPersonId != null) {
                            runCatching { ringtoneRepository.setRingtoneForPerson(resolvedPersonId, Uri.parse(finalUri)) }
                            _personRingtones.value = _personRingtones.value + (resolvedPersonId to (finalUri to title))
                        }
                    }
                    if (item.androidContactId == null) {
                        runCatching { deviceContactsRepository.refreshContacts() }
                    }
                    _feedback.tryEmit(RingtoneActionMessage("Custom ringtone set for ${item.displayName}: $title"))
                }
                is ContactOperationResult.PermissionRequired -> {
                    onPermissionRequired()
                }
                is ContactOperationResult.Error -> {
                    _feedback.tryEmit(RingtoneActionMessage(result.message, isError = true))
                }
                else -> {
                    _feedback.tryEmit(
                        RingtoneActionMessage("Could not update ringtone (${result::class.simpleName})", isError = true)
                    )
                }
            }
            _busyKeys.value = _busyKeys.value - item.key
        }
    }

    fun resetRingtone(
        item: RingtoneContactItem,
        onPermissionRequired: () -> Unit
    ) {
        viewModelScope.launch {
            _busyKeys.value = _busyKeys.value + item.key
            val androidId = item.androidContactId
            if (androidId != null) {
                when (val result = contactRingtoneCoordinator.resetToDefault(androidId, item.allPhones)) {
                    is ContactOperationResult.Success -> {
                        _contactRingtones.value = _contactRingtones.value - androidId
                        val resolvedPersonId = item.personId ?: resolvePersonIdByPhone(item.primaryPhone)
                        if (resolvedPersonId != null) {
                            runCatching { ringtoneRepository.setRingtoneForPerson(resolvedPersonId, null) }
                            _personRingtones.value = _personRingtones.value - resolvedPersonId
                        }
                        _feedback.tryEmit(RingtoneActionMessage("Ringtone reset to System Default"))
                    }
                    is ContactOperationResult.PermissionRequired -> {
                        onPermissionRequired()
                    }
                    is ContactOperationResult.Error -> {
                        _feedback.tryEmit(RingtoneActionMessage(result.message, isError = true))
                    }
                    else -> {
                        _feedback.tryEmit(
                            RingtoneActionMessage("Could not reset ringtone (${result::class.simpleName})", isError = true)
                        )
                    }
                }
            } else {
                val resolvedPersonId = item.personId ?: resolvePersonIdByPhone(item.primaryPhone)
                if (resolvedPersonId != null) {
                    runCatching { ringtoneRepository.setRingtoneForPerson(resolvedPersonId, null) }
                    _personRingtones.value = _personRingtones.value - resolvedPersonId
                }
                _feedback.tryEmit(RingtoneActionMessage("Ringtone reset to System Default"))
            }
            _busyKeys.value = _busyKeys.value - item.key
        }
    }

    private suspend fun resolvePersonIdByPhone(rawPhone: String): String? {
        val norm = PhoneNumberNormalizer.normalize(rawPhone)
        if (norm.isBlank()) return null
        return runCatching { personRepository.findPersonByNormalizedPhone(norm)?.id }.getOrNull()
    }

    private data class MergedSourceBundle(
        val deviceContacts: List<DeviceContact>,
        val leadSummaries: List<LeadMasterSummary>,
        val lookups: CrmLookups,
        val localLeads: List<Pair<Lead, List<String>>>,
        val ringtoneMap: Map<String, Pair<String, String>>
    )

    private data class UiControlsBundle(
        val searchQuery: String,
        val selectedFilter: RingtoneLeadFilter,
        val busyKeys: Set<String>,
        val personRingtones: Map<String, Pair<String, String>>,
        val isRefreshing: Boolean
    )
}
