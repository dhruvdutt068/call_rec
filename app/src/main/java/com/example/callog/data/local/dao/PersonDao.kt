package com.example.callog.data.local.dao

import androidx.paging.PagingSource
import androidx.room.*
import com.example.callog.data.local.entity.*
import kotlinx.coroutines.flow.Flow

/**
 * Lightweight flat SQLite projection for rendering Cloud Contacts in Paging 3
 * without hydrating full @Relation PersonWithDetails object graphs.
 */
data class CloudContactSummaryRow(
    val id: String,
    val displayName: String,
    val companyName: String?,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val primaryPhone: String?,
    val phoneCount: Int,
    val aliasCount: Int
)

private const val ACTIVE_CONTACT_TENANT =
    "tenantId = (SELECT tenantId FROM crm_session WHERE slot = 1 AND enabled = 1)"

@Dao
interface PersonDao {

    // --- People ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPerson(person: PersonEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeople(people: List<PersonEntity>)

    @Update
    suspend fun updatePerson(person: PersonEntity)

    @Query("SELECT * FROM people WHERE id = :id AND $ACTIVE_CONTACT_TENANT")
    fun getPersonByIdFlow(id: String): Flow<PersonEntity?>

    @Query("SELECT * FROM people WHERE id = :id AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPersonById(id: String): PersonEntity?

    @Transaction
    @Query("SELECT * FROM people WHERE id = :id AND $ACTIVE_CONTACT_TENANT")
    fun getPersonWithDetailsByIdFlow(id: String): Flow<PersonWithDetails?>

    @Transaction
    @Query("SELECT * FROM people WHERE id = :id AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPersonWithDetailsById(id: String): PersonWithDetails?

    @Transaction
    @Query("SELECT * FROM people WHERE deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT ORDER BY displayName ASC")
    fun getAllPeopleWithDetailsFlow(): Flow<List<PersonWithDetails>>

    @Transaction
    @Query("SELECT * FROM people WHERE deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT ORDER BY displayName ASC")
    suspend fun getAllPeopleWithDetails(): List<PersonWithDetails>

    @Transaction
    @Query("SELECT * FROM people WHERE syncStatus = 'SYNCED' AND deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT ORDER BY displayName ASC")
    fun getSyncedPeopleWithDetailsFlow(): Flow<List<PersonWithDetails>>

    @Transaction
    @Query("SELECT * FROM people WHERE syncStatus = 'SYNCED' AND deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT ORDER BY displayName ASC")
    suspend fun getSyncedPeopleWithDetails(): List<PersonWithDetails>

    /**
     * Paged, lightweight projection for Cloud Contacts directory (O(pageSize) memory & query time).
     * Performs indexed SQLite search across displayName, companyName, phone_numbers, and contact_aliases.
     */
    @Query("""
        SELECT
            p.id AS id,
            p.displayName AS displayName,
            p.companyName AS companyName,
            p.notes AS notes,
            p.createdAt AS createdAt,
            p.updatedAt AS updatedAt,
            (
                SELECT pn.phoneNumber
                FROM phone_numbers pn
                WHERE pn.personId = p.id AND pn.deletedAt IS NULL
                ORDER BY pn.isPrimary DESC, pn.createdAt ASC
                LIMIT 1
            ) AS primaryPhone,
            (
                SELECT COUNT(*)
                FROM phone_numbers pn
                WHERE pn.personId = p.id AND pn.deletedAt IS NULL
            ) AS phoneCount,
            (
                SELECT COUNT(*)
                FROM contact_aliases ca
                WHERE ca.personId = p.id AND ca.deletedAt IS NULL
            ) AS aliasCount
        FROM people p
        WHERE p.syncStatus = 'SYNCED'
          AND p.deletedAt IS NULL
          AND p.$ACTIVE_CONTACT_TENANT
          AND (
              :query = ''
              OR p.displayName LIKE '%' || :query || '%'
              OR (p.companyName IS NOT NULL AND p.companyName LIKE '%' || :query || '%')
              OR EXISTS (
                  SELECT 1 FROM phone_numbers pn
                  WHERE pn.personId = p.id
                    AND pn.deletedAt IS NULL
                    AND (pn.phoneNumber LIKE '%' || :query || '%' OR pn.normalizedNumber LIKE '%' || :query || '%')
              )
              OR EXISTS (
                  SELECT 1 FROM contact_aliases ca
                  WHERE ca.personId = p.id
                    AND ca.deletedAt IS NULL
                    AND ca.aliasName LIKE '%' || :query || '%'
              )
          )
        ORDER BY p.displayName COLLATE NOCASE ASC, p.id ASC
    """)
    fun getPagedSyncedCloudContacts(query: String): PagingSource<Int, CloudContactSummaryRow>

    @Query("SELECT COUNT(*) FROM people WHERE syncStatus = 'SYNCED' AND deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT")
    fun getSyncedPeopleCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM people WHERE syncStatus = 'SYNCED' AND deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT")
    suspend fun getSyncedPeopleCount(): Int

    @Query("SELECT * FROM people WHERE syncStatus != 'SYNCED' AND deletedAt IS NULL AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPendingPeople(): List<PersonEntity>

    @Query("DELETE FROM people WHERE id = :id")
    suspend fun deletePersonById(id: String)

    @Query("UPDATE people SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeletePerson(id: String, deletedAt: Long = System.currentTimeMillis(), updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE people SET syncStatus = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updatePersonSyncStatus(id: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE people SET syncStatus = :status, updatedAt = :updatedAt WHERE id IN (:ids)")
    suspend fun updatePeopleSyncStatus(ids: List<String>, status: String, updatedAt: Long = System.currentTimeMillis())

    // --- Phone Numbers ---
    @Query("DELETE FROM phone_numbers WHERE personId = :personId")
    suspend fun deletePhoneNumbersForPerson(personId: String)

    @Query("UPDATE contact_aliases SET personId = :newPersonId WHERE personId = :oldPersonId")
    suspend fun reassignAliasesPersonId(oldPersonId: String, newPersonId: String)

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT normalizedNumber 
            FROM phone_numbers 
            GROUP BY normalizedNumber 
            HAVING COUNT(DISTINCT personId) > 1
        )
    """)
    suspend fun getDuplicatePhonePeopleCount(): Int

    @Query("""
        DELETE FROM phone_numbers 
        WHERE id NOT IN (
            SELECT MIN(id) 
            FROM phone_numbers 
            GROUP BY normalizedNumber
        )
    """)
    suspend fun purgeDuplicatePhoneNumbers()

    @Query("""
        DELETE FROM people 
        WHERE id NOT IN (SELECT DISTINCT personId FROM phone_numbers)
          AND id NOT IN (SELECT DISTINCT personId FROM contact_aliases)
          AND id NOT IN (SELECT DISTINCT personId FROM sales_calls WHERE personId IS NOT NULL)
    """)
    suspend fun cleanupOrphanedPeople(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhoneNumber(phoneNumber: PhoneNumberEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPhoneNumbers(phoneNumbers: List<PhoneNumberEntity>)

    @Query("SELECT * FROM phone_numbers WHERE personId = :personId AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPhoneNumbersForPerson(personId: String): List<PhoneNumberEntity>

    @Query("SELECT * FROM phone_numbers WHERE normalizedNumber = :normalizedNumber AND $ACTIVE_CONTACT_TENANT LIMIT 1")
    suspend fun findPhoneNumberByNormalized(normalizedNumber: String): PhoneNumberEntity?

    @Query("SELECT * FROM phone_numbers WHERE normalizedNumber = :normalizedNumber AND $ACTIVE_CONTACT_TENANT")
    suspend fun findPhoneNumbersByNormalized(normalizedNumber: String): List<PhoneNumberEntity>

    @Query("SELECT * FROM phone_numbers WHERE syncStatus != 'SYNCED' AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPendingPhoneNumbers(): List<PhoneNumberEntity>

    @Query("UPDATE phone_numbers SET syncStatus = :status WHERE id = :id")
    suspend fun updatePhoneNumberSyncStatus(id: String, status: String)

    @Query("UPDATE phone_numbers SET syncStatus = :status WHERE id IN (:ids)")
    suspend fun updatePhoneNumbersSyncStatus(ids: List<String>, status: String)

    // --- Contact Aliases ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlias(alias: ContactAliasEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAliases(aliases: List<ContactAliasEntity>)

    @Query("SELECT * FROM contact_aliases WHERE personId = :personId AND $ACTIVE_CONTACT_TENANT")
    suspend fun getAliasesForPerson(personId: String): List<ContactAliasEntity>

    @Query("SELECT * FROM contact_aliases WHERE deviceId = :deviceId AND $ACTIVE_CONTACT_TENANT")
    suspend fun getAliasesForDevice(deviceId: String): List<ContactAliasEntity>

    @Query("SELECT * FROM contact_aliases WHERE personId = :personId AND deviceId = :deviceId AND normalizedNumber = :normalizedNumber AND $ACTIVE_CONTACT_TENANT LIMIT 1")
    suspend fun findAlias(personId: String, deviceId: String, normalizedNumber: String): ContactAliasEntity?

    @Query("SELECT * FROM contact_aliases WHERE deviceId = :deviceId AND androidContactId = :androidContactId AND normalizedNumber = :normalizedNumber AND $ACTIVE_CONTACT_TENANT LIMIT 1")
    suspend fun findAliasByDeviceContactAndPhone(deviceId: String, androidContactId: String, normalizedNumber: String): ContactAliasEntity?

    @Query("SELECT * FROM contact_aliases WHERE syncStatus != 'SYNCED' AND $ACTIVE_CONTACT_TENANT")
    suspend fun getPendingAliases(): List<ContactAliasEntity>

    @Query("UPDATE contact_aliases SET syncStatus = :status WHERE id = :id")
    suspend fun updateAliasSyncStatus(id: String, status: String)

    @Query("UPDATE contact_aliases SET syncStatus = :status WHERE id IN (:ids)")
    suspend fun updateAliasesSyncStatus(ids: List<String>, status: String)

    @Transaction
    suspend fun insertPersonWithDetails(
        person: PersonEntity,
        phoneNumbers: List<PhoneNumberEntity>,
        alias: ContactAliasEntity?
    ) {
        insertPerson(person)
        if (phoneNumbers.isNotEmpty()) {
            insertPhoneNumbers(phoneNumbers)
        }
        if (alias != null) {
            insertAlias(alias)
        }
    }

    // --- Devices ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevice(device: DeviceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevices(devices: List<DeviceEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDevicesIgnore(devices: List<DeviceEntity>)

    @Query("SELECT * FROM devices WHERE id = :id AND $ACTIVE_CONTACT_TENANT")
    suspend fun getDeviceById(id: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE deviceIdentifier = :identifier AND $ACTIVE_CONTACT_TENANT LIMIT 1")
    suspend fun getDeviceByIdentifier(identifier: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE $ACTIVE_CONTACT_TENANT")
    suspend fun getAllDevices(): List<DeviceEntity>

    @Query("UPDATE devices SET lastSyncAt = :lastSyncAt WHERE id = :id")
    suspend fun updateDeviceLastSync(id: String, lastSyncAt: Long)

    // --- Sync Cursors ---
    @Query("SELECT * FROM sync_cursors WHERE entityType = :entityType LIMIT 1")
    suspend fun getSyncCursor(entityType: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSyncCursor(cursor: SyncCursorEntity)

    @Query("DELETE FROM sync_cursors WHERE entityType = :entityType")
    suspend fun clearSyncCursor(entityType: String)

    @Query("DELETE FROM sync_cursors")
    suspend fun clearAllSyncCursors()

    @Query("DELETE FROM people WHERE syncStatus = 'SYNCED'")
    suspend fun clearAllSyncedPeople()

    @Query("DELETE FROM phone_numbers WHERE syncStatus = 'SYNCED'")
    suspend fun clearAllSyncedPhoneNumbers()

    @Query("DELETE FROM contact_aliases WHERE syncStatus = 'SYNCED'")
    suspend fun clearAllSyncedAliases()

    @Transaction
    suspend fun clearAllSyncedContacts(entityType: String = "GLOBAL_CONTACTS") {
        clearAllSyncedAliases()
        clearAllSyncedPhoneNumbers()
        clearAllSyncedPeople()
        clearSyncCursor(entityType)
    }

    @Query("DELETE FROM contact_aliases")
    suspend fun clearAllAliases()

    @Query("DELETE FROM phone_numbers")
    suspend fun clearAllPhoneNumbers()

    @Query("DELETE FROM people")
    suspend fun clearAllPeople()

    @Query("DELETE FROM devices")
    suspend fun clearAllDevices()

    @Transaction
    suspend fun clearAllContactIdentityData(entityType: String = "GLOBAL_CONTACTS") {
        clearAllAliases()
        clearAllPhoneNumbers()
        clearAllPeople()
        clearAllDevices()
        clearSyncCursor(entityType)
    }

    @Transaction
    suspend fun applySyncBatch(
        peopleToUpsert: List<PersonEntity>,
        phoneNumbersToUpsert: List<PhoneNumberEntity>,
        aliasesToUpsert: List<ContactAliasEntity>,
        peopleIdsToDelete: List<String>,
        cursor: SyncCursorEntity,
        devicesToEnsure: List<DeviceEntity> = emptyList()
    ) {
        if (devicesToEnsure.isNotEmpty()) {
            insertDevicesIgnore(devicesToEnsure)
        }
        if (peopleToUpsert.isNotEmpty()) {
            insertPeople(peopleToUpsert)
        }
        if (phoneNumbersToUpsert.isNotEmpty()) {
            insertPhoneNumbers(phoneNumbersToUpsert)
        }
        if (aliasesToUpsert.isNotEmpty()) {
            val validDeviceIds = getAllDevices().map { it.id }.toHashSet()
            val safeAliases = aliasesToUpsert.filter { it.deviceId in validDeviceIds }
            if (safeAliases.isNotEmpty()) {
                insertAliases(safeAliases)
            }
        }
        for (id in peopleIdsToDelete) {
            deletePersonById(id)
        }
        saveSyncCursor(cursor)
    }

    // --- Search Queries ---
    @Transaction
    @Query("""
        SELECT DISTINCT p.* FROM people p
        LEFT JOIN phone_numbers pn ON p.id = pn.personId
        LEFT JOIN contact_aliases ca ON p.id = ca.personId
        WHERE p.deletedAt IS NULL AND p.$ACTIVE_CONTACT_TENANT AND (
           p.displayName LIKE '%' || :query || '%'
           OR (p.companyName IS NOT NULL AND p.companyName LIKE '%' || :query || '%')
           OR pn.phoneNumber LIKE '%' || :query || '%'
           OR pn.normalizedNumber LIKE '%' || :query || '%'
           OR ca.aliasName LIKE '%' || :query || '%'
           OR ca.phoneNumber LIKE '%' || :query || '%'
        )
        ORDER BY p.displayName ASC
    """)
    fun searchPeopleWithDetailsFlow(query: String): Flow<List<PersonWithDetails>>

    @Transaction
    @Query("""
        SELECT DISTINCT p.* FROM people p
        LEFT JOIN phone_numbers pn ON p.id = pn.personId
        LEFT JOIN contact_aliases ca ON p.id = ca.personId
        WHERE p.deletedAt IS NULL AND p.$ACTIVE_CONTACT_TENANT AND (
           p.displayName LIKE '%' || :query || '%'
           OR (p.companyName IS NOT NULL AND p.companyName LIKE '%' || :query || '%')
           OR pn.phoneNumber LIKE '%' || :query || '%'
           OR pn.normalizedNumber LIKE '%' || :query || '%'
           OR ca.aliasName LIKE '%' || :query || '%'
           OR ca.phoneNumber LIKE '%' || :query || '%'
        )
        ORDER BY p.displayName ASC
    """)
    suspend fun searchPeopleWithDetails(query: String): List<PersonWithDetails>
}
