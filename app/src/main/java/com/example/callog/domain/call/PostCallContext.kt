package com.example.callog.domain.call

import android.content.Intent

/**
 * Immutable call snapshot delivered into PostCallCrmActivity after any call ends
 * (AllSet Default Dialer, Native OEM Dialer, or Simulated Call).
 */
data class PostCallContext(
    val callId: String,
    val phoneNumber: String,
    val callerName: String,
    val direction: CallDirection = CallDirection.UNKNOWN,
    val durationSeconds: Int = 0,
    val endedAtMillis: Long = System.currentTimeMillis(),
    val personId: String? = null,
    val initialNotes: String = "",
    val simLabel: String? = null,
    val isSimulated: Boolean = false
) {
    fun writeToIntent(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_CALL_ID, callId)
        putExtra(EXTRA_PHONE_NUMBER, phoneNumber)
        putExtra(EXTRA_CALLER_NAME, callerName)
        putExtra(EXTRA_DIRECTION, direction.name)
        putExtra(EXTRA_DURATION_SECONDS, durationSeconds)
        putExtra(EXTRA_ENDED_AT_MILLIS, endedAtMillis)
        putExtra(EXTRA_PERSON_ID, personId)
        putExtra(EXTRA_INITIAL_NOTES, initialNotes)
        putExtra(EXTRA_SIM_LABEL, simLabel)
        putExtra(EXTRA_IS_SIMULATED, isSimulated)
    }

    companion object {
        const val EXTRA_CALL_ID = "post_call_id"
        const val EXTRA_PHONE_NUMBER = "post_call_phone"
        const val EXTRA_CALLER_NAME = "post_call_name"
        const val EXTRA_DIRECTION = "post_call_direction"
        const val EXTRA_DURATION_SECONDS = "post_call_duration_sec"
        const val EXTRA_ENDED_AT_MILLIS = "post_call_ended_at"
        const val EXTRA_PERSON_ID = "post_call_person_id"
        const val EXTRA_INITIAL_NOTES = "post_call_initial_notes"
        const val EXTRA_SIM_LABEL = "post_call_sim_label"
        const val EXTRA_IS_SIMULATED = "post_call_is_simulated"

        fun fromIntent(intent: Intent?): PostCallContext? {
            if (intent == null) return null
            val phone = intent.getStringExtra(EXTRA_PHONE_NUMBER).orEmpty()
            val callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
            val name = intent.getStringExtra(EXTRA_CALLER_NAME).orEmpty()
            if (phone.isBlank() && callId.isBlank() && name.isBlank()) return null

            val directionStr = intent.getStringExtra(EXTRA_DIRECTION)
            val direction = runCatching {
                if (directionStr != null) CallDirection.valueOf(directionStr) else CallDirection.UNKNOWN
            }.getOrDefault(CallDirection.UNKNOWN)

            return PostCallContext(
                callId = callId.ifBlank { "post_${System.currentTimeMillis()}" },
                phoneNumber = phone,
                callerName = name.ifBlank { phone.ifBlank { "Unknown Caller" } },
                direction = direction,
                durationSeconds = intent.getIntExtra(EXTRA_DURATION_SECONDS, 0),
                endedAtMillis = intent.getLongExtra(EXTRA_ENDED_AT_MILLIS, System.currentTimeMillis()),
                personId = intent.getStringExtra(EXTRA_PERSON_ID)?.ifBlank { null },
                initialNotes = intent.getStringExtra(EXTRA_INITIAL_NOTES).orEmpty(),
                simLabel = intent.getStringExtra(EXTRA_SIM_LABEL)?.ifBlank { null },
                isSimulated = intent.getBooleanExtra(EXTRA_IS_SIMULATED, false)
            )
        }
    }
}
