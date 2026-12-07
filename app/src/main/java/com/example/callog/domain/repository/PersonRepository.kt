package com.example.callog.domain.repository

import androidx.paging.PagingData
import com.example.callog.domain.model.ContactAlias
import com.example.callog.domain.model.ContactDirectoryItem
import com.example.callog.domain.model.ContactSyncState
import com.example.callog.domain.model.Device
import com.example.callog.domain.model.Person
import com.example.callog.domain.model.PhoneNumber
import com.example.callog.domain.model.SyncResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

interface PersonRepository {
    fun getPersonByIdFlow(id: String): Flow<Person?>
    suspend fun getPersonById(id: String): Person?
    fun getAllPeopleFlow(): Flow<List<Person>>
    suspend fun getAllPeople(): List<Person>
    fun getSyncedPeopleFlow(): Flow<List<Person>>
    suspend fun getSyncedPeople(): List<Person>
    fun usesPagedCloudContacts(): Boolean = false
    fun getPagedCloudContacts(query: String = ""): Flow<PagingData<ContactDirectoryItem.Cloud>> = flowOf(PagingData.empty())
    fun getSyncedCloudContactsCountFlow(): Flow<Int> = flowOf(0)
    suspend fun getSyncedCloudContactsCount(): Int = 0
    fun searchPeopleFlow(query: String): Flow<List<Person>>
    suspend fun searchPeople(query: String): List<Person>

    suspend fun findPersonByNormalizedPhone(normalizedPhone: String): Person?
    suspend fun insertOrUpdatePerson(person: Person)
    suspend fun savePhoneNumber(phoneNumber: PhoneNumber)
    suspend fun saveAlias(alias: ContactAlias)

    suspend fun getOrCreateCurrentDevice(): Device
    suspend fun syncContactsFromDevice(): List<Person>
    suspend fun syncGlobalContactsFromSupabase(): Result<List<Person>>
    suspend fun syncGlobalContactsDelta(forceFull: Boolean = false): Result<SyncResult> = Result.success(SyncResult(0, 0, 0, false, 0L))
    fun getSyncStateFlow(): StateFlow<ContactSyncState> = kotlinx.coroutines.flow.MutableStateFlow(ContactSyncState.Idle)
    suspend fun getLastSyncTimestamp(): Long? = null
    suspend fun resetSyncCursor() {}
    suspend fun createGlobalContact(name: String, phone: String, company: String?, notes: String?): Result<Person>
    suspend fun promoteDeviceContactToCrm(contact: com.example.callog.domain.model.DeviceContact): Result<Person> = Result.failure(NotImplementedError())
    suspend fun resolveAndAttachContact(deviceId: String, contact: com.example.callog.data.provider.ContactDto): com.example.callog.domain.model.PersonResolutionResult
}
