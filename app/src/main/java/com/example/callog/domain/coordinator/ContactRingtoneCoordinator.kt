package com.example.callog.domain.coordinator

import com.example.callog.domain.model.ContactOperationResult
import com.example.callog.domain.repository.ContactRingtoneRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ContactRingtoneCoordinator @Inject constructor(
    private val repository: ContactRingtoneRepository
) {
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
    private val contactMutexes = ConcurrentHashMap<String, Mutex>()
    private val operationTokenGenerator = AtomicLong(0L)
    private val latestContactOperationTokens = ConcurrentHashMap<String, Long>()
    private val inFlightWrites = ConcurrentHashMap<String, Boolean>()
    private val activeContactId = AtomicReference<String?>(null)
    private val activeSelectionGeneration = AtomicLong(0L)

    private fun getMutexForContact(contactId: String): Mutex {
        return contactMutexes.computeIfAbsent(contactId) { Mutex() }
    }

    fun startContactSelection(contactId: String): Long {
        activeContactId.set(contactId)
        return activeSelectionGeneration.incrementAndGet()
    }

    fun isSelectionCurrent(contactId: String, token: Long): Boolean {
        return activeContactId.get() == contactId && activeSelectionGeneration.get() == token
    }

    fun isWriteInProgress(contactId: String): Boolean {
        return inFlightWrites[contactId] == true
    }

    suspend fun getRingtoneInfo(contactId: String): Pair<String?, String> = withContext(dispatcher) {
        val stored = repository.queryStoredRingtone(contactId)
        val title = repository.resolveRingtoneTitle(stored)
        stored to title
    }

    suspend fun assignRingtone(
        contactId: String,
        ringtoneUriString: String
    ): ContactOperationResult = withContext(dispatcher) {
        val opToken = operationTokenGenerator.incrementAndGet()
        latestContactOperationTokens[contactId] = opToken

        inFlightWrites.putIfAbsent(contactId, true)

        val preparedUri = repository.importAudioAsMediaStoreRingtone(ringtoneUriString)
        val mutex = getMutexForContact(contactId)

        try {
            mutex.withLock {
                val latestToken = latestContactOperationTokens[contactId] ?: opToken
                if (latestToken > opToken) {
                    return@withLock ContactOperationResult.StaleOperation(
                        operationId = opToken,
                        reason = "Ringtone assignment was superseded by newer operation ($latestToken)"
                    )
                }

                if (!repository.checkContactExists(contactId)) {
                    return@withLock ContactOperationResult.ContactNotFound(contactId)
                }

                if (!repository.validateRingtoneUri(preparedUri)) {
                    return@withLock ContactOperationResult.InvalidUri(
                        uriString = preparedUri,
                        reason = "Selected ringtone URI is invalid or inaccessible"
                    )
                }

                repository.persistUriPermission(preparedUri)

                if (latestContactOperationTokens[contactId] != opToken) {
                    return@withLock ContactOperationResult.StaleOperation(
                        operationId = opToken,
                        reason = "Operation cancelled: newer operation scheduled"
                    )
                }

                val rowsUpdated = repository.updateCustomRingtoneRaw(contactId, preparedUri)
                if (rowsUpdated == 0) {
                    return@withLock ContactOperationResult.ZeroRowsUpdated(contactId)
                }

                val storedUri = repository.queryStoredRingtone(contactId)
                if (storedUri != preparedUri) {
                    return@withLock ContactOperationResult.VerificationFailed(
                        contactId = contactId,
                        expectedUri = preparedUri,
                        actualUri = storedUri
                    )
                }

                ContactOperationResult.Success(
                    contactId = contactId,
                    ringtoneUri = preparedUri,
                    message = "Custom ringtone assigned successfully."
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (se: SecurityException) {
            ContactOperationResult.PermissionRequired(android.Manifest.permission.WRITE_CONTACTS)
        } catch (e: Exception) {
            ContactOperationResult.Error(
                message = e.localizedMessage ?: "Unexpected error during ringtone assignment",
                cause = e
            )
        } finally {
            inFlightWrites.remove(contactId)
        }
    }

    suspend fun resetToDefault(
        contactId: String
    ): ContactOperationResult = withContext(dispatcher) {
        val opToken = operationTokenGenerator.incrementAndGet()
        latestContactOperationTokens[contactId] = opToken

        val mutex = getMutexForContact(contactId)
        try {
            mutex.withLock {
                val latestToken = latestContactOperationTokens[contactId] ?: opToken
                if (latestToken > opToken) {
                    return@withLock ContactOperationResult.StaleOperation(
                        operationId = opToken,
                        reason = "Reset operation was superseded by newer assignment ($latestToken)"
                    )
                }

                if (!repository.checkContactExists(contactId)) {
                    return@withLock ContactOperationResult.ContactNotFound(contactId)
                }

                val rowsUpdated = repository.updateCustomRingtoneRaw(contactId, null)
                if (rowsUpdated == 0) {
                    return@withLock ContactOperationResult.ZeroRowsUpdated(contactId)
                }

                val storedUri = repository.queryStoredRingtone(contactId)
                if (!storedUri.isNullOrBlank()) {
                    return@withLock ContactOperationResult.VerificationFailed(
                        contactId = contactId,
                        expectedUri = null,
                        actualUri = storedUri
                    )
                }

                ContactOperationResult.Success(
                    contactId = contactId,
                    ringtoneUri = null,
                    message = "Ringtone reset to system default."
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (se: SecurityException) {
            ContactOperationResult.PermissionRequired(android.Manifest.permission.WRITE_CONTACTS)
        } catch (e: Exception) {
            ContactOperationResult.Error(
                message = e.localizedMessage ?: "Unexpected error during ringtone reset",
                cause = e
            )
        } finally {
            inFlightWrites.remove(contactId)
        }
    }
}
