package com.example.callog.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.example.callog.domain.model.ContactDirectoryItem
import com.example.callog.domain.model.ContactSource
import com.example.callog.domain.repository.DeviceContactsRepository
import com.example.callog.domain.repository.PersonRepository
import com.example.callog.domain.usecase.GetCloudContactsUseCase
import com.example.callog.domain.usecase.GetDeviceContactsUseCase
import com.example.callog.domain.usecase.RefreshDeviceContactsUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class ContactsViewModel(
    private val personRepository: PersonRepository,
    private val deviceContactsRepository: DeviceContactsRepository,
    private val getCloudContactsUseCase: GetCloudContactsUseCase,
    private val getDeviceContactsUseCase: GetDeviceContactsUseCase,
    private val refreshDeviceContactsUseCase: RefreshDeviceContactsUseCase,
    sharingStarted: SharingStarted
) : ViewModel() {

    companion object {
        private const val CLOUD_SYNC_CACHE_TTL_MS = 5L * 60L * 1000L // 5 minutes
        private const val SEARCH_DEBOUNCE_MS = 200L
    }

    @Inject
    constructor(
        personRepository: PersonRepository,
        deviceContactsRepository: DeviceContactsRepository,
        getCloudContactsUseCase: GetCloudContactsUseCase,
        getDeviceContactsUseCase: GetDeviceContactsUseCase,
        refreshDeviceContactsUseCase: RefreshDeviceContactsUseCase
    ) : this(
        personRepository,
        deviceContactsRepository,
        getCloudContactsUseCase,
        getDeviceContactsUseCase,
        refreshDeviceContactsUseCase,
        SharingStarted.WhileSubscribed(5_000)
    )

    val usesPagedCloud: Boolean = personRepository.usesPagedCloudContacts()

    private val _selectedSource = MutableStateFlow(ContactSource.DEVICE)
    private val _searchQuery = MutableStateFlow("")
    private val _isRefreshing = MutableStateFlow(false)
    private val _hasContactsPermission = MutableStateFlow(true)
    private val _syncStatus = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)

    /**
     * Paged, SQLite-backed Cloud Contacts stream (loads ~60 lightweight summary rows at a time,
     * with 200ms debounced SQLite search — zero O(N^2) work and constant RAM even at 50k+ contacts).
     */
    val pagedCloudContacts: Flow<PagingData<ContactDirectoryItem.Cloud>> = _searchQuery
        .debounce { query -> if (query.isBlank()) 0L else SEARCH_DEBOUNCE_MS }
        .map { it.trim() }
        .distinctUntilChanged()
        .flatMapLatest { cleanQuery ->
            personRepository.getPagedCloudContacts(cleanQuery)
        }
        .cachedIn(viewModelScope)

    private val _metadataFlow = combine(
        _selectedSource,
        _searchQuery,
        _isRefreshing,
        _hasContactsPermission,
        _syncStatus
    ) { source, query, isRefreshing, hasPermission, syncStatus ->
        FilterMeta(source, query, isRefreshing, hasPermission, syncStatus)
    }

    // In production (usesPagedCloud == true), avoid hydrating all 4,500+ PersonWithDetails graphs
    // in memory — observe only the lightweight integer count and let Paging 3 stream the viewport.
    private val _cloudFallbackFlow: Flow<List<ContactDirectoryItem.Cloud>> = if (usesPagedCloud) {
        flowOf(emptyList())
    } else {
        getCloudContactsUseCase()
    }

    private val _cloudCountFlow: Flow<Int> = if (usesPagedCloud) {
        personRepository.getSyncedCloudContactsCountFlow()
            .debounce(150L)
            .distinctUntilChanged()
    } else {
        flowOf(0)
    }

    val uiState: StateFlow<ContactsUiState> = combine(
        _metadataFlow,
        _cloudFallbackFlow,
        getDeviceContactsUseCase(),
        _cloudCountFlow,
        _error
    ) { meta, cloud, device, cloudCount, error ->
        val (source, query, isRefreshing, hasPermission, syncStatus) = meta
        val filtered = when (source) {
            ContactSource.CLOUD -> {
                if (usesPagedCloud) {
                    emptyList()
                } else if (query.isBlank()) {
                    cloud
                } else {
                    val q = query.trim().lowercase()
                    cloud.filter { item ->
                        item.displayName.lowercase().contains(q) ||
                        (item.companyName?.lowercase()?.contains(q) == true) ||
                        (item.primaryPhone?.contains(q) == true) ||
                        item.person.phoneNumbers.any { it.phoneNumber.contains(q) || it.normalizedNumber.contains(q) } ||
                        item.person.aliases.any { it.aliasName.lowercase().contains(q) }
                    }
                }
            }
            ContactSource.DEVICE -> {
                if (!hasPermission) {
                    emptyList()
                } else if (query.isBlank()) {
                    device
                } else {
                    val q = query.trim().lowercase()
                    device.filter { item ->
                        item.displayName.lowercase().contains(q) ||
                        (item.primaryPhone?.contains(q) == true) ||
                        (item.deviceContact?.phoneNumbers?.any { it.number.contains(q) || it.normalizedNumber.contains(q) } == true)
                    }
                }
            }
        }

        ContactsUiState(
            source = source,
            query = query,
            contacts = filtered,
            cloudCount = if (usesPagedCloud) cloudCount else cloud.size,
            isLoading = false,
            isRefreshing = isRefreshing,
            hasContactsPermission = hasPermission,
            syncStatus = syncStatus,
            error = error
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            sharingStarted,
            ContactsUiState(source = ContactSource.DEVICE)
        )

    /** Called once by the screen via LaunchedEffect(Unit) — safe because all fields are initialized by this point. */
    fun triggerInitialSync() {
        refresh()
    }

    fun onEvent(event: ContactsEvent) {
        when (event) {
            is ContactsEvent.SelectSource -> selectSource(event.source)
            is ContactsEvent.SearchChanged -> onSearchQueryChanged(event.query)
            is ContactsEvent.Refresh -> refresh()
            is ContactsEvent.ContactClicked -> { /* Navigation handled in UI */ }
            is ContactsEvent.PermissionChanged -> setContactsPermission(event.granted)
            is ContactsEvent.CreateGlobalContact -> {
                createGlobalContact(event.name, event.phone, event.company, event.notes, event.onComplete)
            }
        }
    }

    fun selectSource(source: ContactSource) {
        _selectedSource.value = source
        if (source == ContactSource.CLOUD && !_isRefreshing.value) {
            // Instant display from Room Paging 3 cache; only run background delta sync if empty or stale (>5m)
            viewModelScope.launch {
                val cachedCount = personRepository.getSyncedCloudContactsCount()
                val lastSync = personRepository.getLastSyncTimestamp()
                val isCacheStale = lastSync == null || (System.currentTimeMillis() - lastSync) > CLOUD_SYNC_CACHE_TTL_MS
                if (cachedCount == 0 || isCacheStale) {
                    refresh()
                }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun setContactsPermission(granted: Boolean) {
        _hasContactsPermission.value = granted
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            when (_selectedSource.value) {
                ContactSource.CLOUD -> {
                    _syncStatus.value = "SYNCING"
                    val result = personRepository.syncGlobalContactsFromSupabase()
                    _syncStatus.value = if (result.isSuccess) "SYNC_SUCCESS" else "ERROR: ${result.exceptionOrNull()?.message}"
                }
                ContactSource.DEVICE -> {
                    refreshDeviceContactsUseCase()
                }
            }
            _isRefreshing.value = false
        }
    }

    fun createGlobalContact(
        name: String,
        phone: String,
        company: String?,
        notes: String?,
        onComplete: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val result = personRepository.createGlobalContact(name, phone, company, notes)
            onComplete(result.isSuccess)
            if (result.isFailure) {
                _error.value = result.exceptionOrNull()?.message ?: "Failed to create contact"
            }
        }
    }

    private data class FilterMeta(
        val source: ContactSource,
        val query: String,
        val isRefreshing: Boolean,
        val hasContactsPermission: Boolean,
        val syncStatus: String?
    )
}
