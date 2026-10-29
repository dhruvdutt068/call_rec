package com.example.callog.domain.model

/**
 * Result representation for contact ringtone operations, ensuring full type safety
 * and comprehensive error taxonomy for UI feedback.
 */
sealed interface ContactOperationResult {
    data class Success(
        val contactId: String,
        val ringtoneUri: String?,
        val message: String
    ) : ContactOperationResult

    data class PermissionRequired(
        val permission: String
    ) : ContactOperationResult

    data class ContactNotFound(
        val contactId: String
    ) : ContactOperationResult

    data class InvalidUri(
        val uriString: String,
        val reason: String
    ) : ContactOperationResult

    data class StaleOperation(
        val operationId: Long,
        val reason: String
    ) : ContactOperationResult

    data class ZeroRowsUpdated(
        val contactId: String
    ) : ContactOperationResult

    data class VerificationFailed(
        val contactId: String,
        val expectedUri: String?,
        val actualUri: String?
    ) : ContactOperationResult

    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : ContactOperationResult
}
