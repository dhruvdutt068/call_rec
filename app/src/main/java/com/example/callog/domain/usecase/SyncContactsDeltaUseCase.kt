package com.example.callog.domain.usecase

import com.example.callog.domain.model.SyncResult
import com.example.callog.domain.repository.PersonRepository
import javax.inject.Inject

/**
 * Executes high-performance global delta contact synchronization using keyset pagination
 * and server-authoritative timestamps.
 */
class SyncContactsDeltaUseCase @Inject constructor(
    private val personRepository: PersonRepository
) {
    suspend operator fun invoke(forceFull: Boolean = false): Result<SyncResult> {
        return personRepository.syncGlobalContactsDelta(forceFull)
    }
}
