package com.example.callog.domain.model

/**
 * Domain-level representation of synchronization lifecycle state for UI presentation.
 */
sealed interface ContactSyncState {
    data object Idle : ContactSyncState

    data class Syncing(
        val stage: String = "Syncing contacts...",
        val page: Int = 0
    ) : ContactSyncState

    data class Success(
        val syncedCount: Int,
        val deletedCount: Int,
        val durationMs: Long
    ) : ContactSyncState

    data class Failed(
        val error: SyncError,
        val retryable: Boolean
    ) : ContactSyncState
}

/**
 * Encapsulates the metric summary of a completed delta synchronization session.
 */
data class SyncResult(
    val syncedCount: Int,
    val deletedCount: Int,
    val pagesCount: Int,
    val hasMore: Boolean,
    val durationMs: Long
)

/**
 * Classified domain error hierarchy for synchronization failures.
 */
sealed class SyncError(
    open val message: String,
    open val cause: Throwable? = null
) {
    data class Network(
        override val message: String,
        override val cause: Throwable? = null
    ) : SyncError(message, cause)

    data class RateLimited(
        override val message: String,
        val retryAfterMs: Long = 5000L
    ) : SyncError(message)

    data class AuthExpired(
        override val message: String
    ) : SyncError(message)

    data class Server(
        override val message: String,
        val statusCode: Int? = null
    ) : SyncError(message)

    data class Database(
        override val message: String,
        override val cause: Throwable? = null
    ) : SyncError(message, cause)

    data class StaleCursor(
        override val message: String
    ) : SyncError(message)

    data class Unknown(
        override val message: String,
        override val cause: Throwable? = null
    ) : SyncError(message, cause)
}
