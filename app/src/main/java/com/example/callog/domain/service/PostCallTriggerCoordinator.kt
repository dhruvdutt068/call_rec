package com.example.callog.domain.service

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.example.callog.core.config.PostCallPreferences
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.core.utils.PhoneNumberNormalizer
import com.example.callog.data.provider.CallLogProvider
import com.example.callog.data.telecom.CallNotificationManager
import com.example.callog.domain.call.CallDirection
import com.example.callog.domain.call.CallSessionState
import com.example.callog.domain.call.PostCallContext
import com.example.callog.domain.repository.LeadMasterRepository
import com.example.callog.presentation.call.PostCallCrmActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure-Kotlin deduplication and eligibility gate for Post-Call CRM triggering.
 * Prevents duplicate popups when both InCallService and CallReceiver fire for the same call,
 * and prevents spurious popups on startup/idle broadcasts without a real preceding call.
 */
class PostCallTriggerGate(
    private val dedupWindowMs: Long = 8_000L,
    private val maxCallActivityAgeMs: Long = 3L * 60L * 60L * 1000L
) {
    private var lastCallActivityAtMs: Long = 0L
    private var lastTriggeredKey: String? = null
    private var lastTriggeredAtMs: Long = 0L
    private var lastHandledCallLogId: Long = -1L

    @Synchronized
    fun markCallActivity(nowMs: Long) {
        lastCallActivityAtMs = nowMs
    }

    @Synchronized
    fun hasRecentCallActivity(nowMs: Long): Boolean {
        return lastCallActivityAtMs > 0L && (nowMs - lastCallActivityAtMs) <= maxCallActivityAgeMs
    }

    @Synchronized
    fun shouldTrigger(
        enabled: Boolean,
        normalizedPhone: String,
        nowMs: Long,
        requireRecentCallActivity: Boolean = false,
        callLogId: Long? = null
    ): Boolean {
        if (!enabled) return false
        if (requireRecentCallActivity && !hasRecentCallActivity(nowMs)) return false
        if (callLogId != null && callLogId > 0L && callLogId == lastHandledCallLogId) return false

        val key = normalizedPhone.ifBlank { "unknown" }
        val isDuplicate = lastTriggeredKey == key && (nowMs - lastTriggeredAtMs) in 0L..dedupWindowMs
        if (isDuplicate) return false

        lastTriggeredKey = key
        lastTriggeredAtMs = nowMs
        if (callLogId != null && callLogId > 0L) {
            lastHandledCallLogId = callLogId
        }
        return true
    }

    @Synchronized
    fun reset() {
        lastCallActivityAtMs = 0L
        lastTriggeredKey = null
        lastTriggeredAtMs = 0L
        lastHandledCallLogId = -1L
    }
}

/**
 * Central coordinator that triggers the Post-Call CRM Hub after any call ends:
 * - AllSet Default Dialer / InCallService calls
 * - Simulated calls
 * - Native OEM Dialer calls (via CallReceiver EXTRA_STATE_IDLE + CallLog resolution)
 */
@Singleton
class PostCallTriggerCoordinator @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val postCallPreferences: PostCallPreferences,
    private val callLogProvider: CallLogProvider,
    private val notificationManager: CallNotificationManager,
    private val dialerRoleManager: DialerRoleManager,
    private val leadMasterRepository: LeadMasterRepository
) {
    companion object {
        private const val TAG = "PostCallTriggerCoord"
        private const val NATIVE_CALL_LOG_FLUSH_DELAY_MS = 650L
        private const val MAX_CALL_LOG_RECENCY_MS = 120_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = PostCallTriggerGate()

    fun onCallActivityObserved() {
        gate.markCallActivity(System.currentTimeMillis())
    }

    /**
     * Triggered by CallSessionManager right when an active/ringing session disconnects.
     */
    fun onSessionCallEnded(session: CallSessionState, liveNotes: String = "") {
        val nowMs = System.currentTimeMillis()
        val normalized = session.normalizedPhoneNumber.ifBlank {
            PhoneNumberNormalizer.normalize(session.phoneNumber)
        }
        val shouldFire = gate.shouldTrigger(
            enabled = postCallPreferences.isPostCallCrmEnabled(),
            normalizedPhone = normalized,
            nowMs = nowMs,
            requireRecentCallActivity = false
        )
        if (!shouldFire) {
            DeveloperLogger.info(TAG, "Skipping duplicate/disabled post-call trigger for ${session.phoneNumber}")
            return
        }

        val simLabel = session.simInfo?.let { sim ->
            val slot = "SIM ${sim.slotIndex + 1}"
            if (sim.carrierName.isNotBlank()) "$slot (${sim.carrierName})" else slot
        }

        val postCallContext = PostCallContext(
            callId = session.callId,
            phoneNumber = session.phoneNumber,
            callerName = session.callerDisplayName.ifBlank { session.phoneNumber.ifBlank { "Unknown Caller" } },
            direction = session.direction,
            durationSeconds = session.durationSeconds,
            endedAtMillis = nowMs,
            personId = session.personId,
            initialNotes = liveNotes,
            simLabel = simLabel,
            isSimulated = session.callId.startsWith("sim_")
        )

        recordTouchpointAsync(postCallContext.phoneNumber)
        dispatchPostCallHub(
            postCallContext = postCallContext,
            allowDirectLaunch = session.callId.startsWith("sim_") || dialerRoleManager.isRoleHeld() || canDrawOverlays()
        )
    }

    /**
     * Triggered by CallReceiver (EXTRA_STATE_IDLE) for Native OEM Dialer calls.
     * Waits briefly for Android to write CallLog.Calls so outgoing/masked numbers and real duration are resolved.
     */
    fun onNativeCallIdleDetected(rawNumberHint: String = "") {
        val detectedAtMs = System.currentTimeMillis()
        if (!postCallPreferences.isPostCallCrmEnabled()) return
        if (!gate.hasRecentCallActivity(detectedAtMs)) {
            DeveloperLogger.info(TAG, "Ignoring IDLE broadcast without preceding call activity.")
            return
        }

        scope.launch {
            delay(NATIVE_CALL_LOG_FLUSH_DELAY_MS)
            val nowMs = System.currentTimeMillis()

            val latestLog = runCatching {
                callLogProvider.fetchCallLogs(limit = 1).firstOrNull()
            }.getOrNull()

            val isRecentLog = latestLog != null && (nowMs - latestLog.timestamp) <= MAX_CALL_LOG_RECENCY_MS
            val resolvedNumber = when {
                isRecentLog && latestLog!!.number.isNotBlank() -> latestLog.number
                rawNumberHint.isNotBlank() -> rawNumberHint
                else -> ""
            }

            if (resolvedNumber.isBlank()) {
                DeveloperLogger.info(TAG, "Post-call IDLE could not resolve a phone number; skipping.")
                return@launch
            }

            val normalized = PhoneNumberNormalizer.normalize(resolvedNumber)
            val shouldFire = gate.shouldTrigger(
                enabled = postCallPreferences.isPostCallCrmEnabled(),
                normalizedPhone = normalized,
                nowMs = nowMs,
                requireRecentCallActivity = true,
                callLogId = if (isRecentLog) latestLog?.id else null
            )
            if (!shouldFire) {
                DeveloperLogger.info(TAG, "Skipping duplicate/handled native post-call trigger for $resolvedNumber")
                return@launch
            }

            val direction = when (latestLog?.callType?.uppercase()) {
                "INCOMING", "MISSED", "REJECTED" -> CallDirection.INCOMING
                "OUTGOING" -> CallDirection.OUTGOING
                else -> CallDirection.UNKNOWN
            }

            val callerName = latestLog?.name?.takeIf { it.isNotBlank() } ?: resolvedNumber
            val durationSec = if (isRecentLog) latestLog?.duration ?: 0 else 0

            val postCallContext = PostCallContext(
                callId = if (isRecentLog && latestLog != null) "native_${latestLog.id}" else "native_$nowMs",
                phoneNumber = resolvedNumber,
                callerName = callerName,
                direction = direction,
                durationSeconds = durationSec,
                endedAtMillis = nowMs,
                personId = null,
                initialNotes = "",
                simLabel = null,
                isSimulated = false
            )

            recordTouchpointAsync(postCallContext.phoneNumber)
            val keyguardLocked = isDeviceLocked()
            val canAutoLaunch = !keyguardLocked && (canDrawOverlays() || dialerRoleManager.isRoleHeld())
            dispatchPostCallHub(
                postCallContext = postCallContext,
                allowDirectLaunch = canAutoLaunch
            )
        }
    }

    private fun dispatchPostCallHub(
        postCallContext: PostCallContext,
        allowDirectLaunch: Boolean
    ) {
        DeveloperLogger.info(
            "POST_CALL_CRM_TRIGGER",
            "Dispatching Post-Call CRM Hub for ${postCallContext.callerName} (${postCallContext.phoneNumber}), directLaunch=$allowDirectLaunch"
        )

        if (allowDirectLaunch) {
            try {
                val intent = Intent(context, PostCallCrmActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
                postCallContext.writeToIntent(intent)
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "Direct launch of PostCallCrmActivity blocked; falling back to notification", e)
                DeveloperLogger.warning(TAG, "Direct launch blocked (${e.message}); showing heads-up notification.")
            }
        }

        // Guaranteed fallback on Android 10+ when background activity launch is restricted or screen is locked
        notificationManager.showPostCallWrapUpNotification(postCallContext)
    }

    private fun recordTouchpointAsync(rawPhone: String) {
        if (rawPhone.isBlank()) return
        scope.launch {
            runCatching {
                leadMasterRepository.recordCallTouchpoint(rawPhone, Instant.now().toString())
            }
        }
    }

    private fun canDrawOverlays(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
        } else {
            true
        }
    }

    private fun isDeviceLocked(): Boolean {
        return runCatching {
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.isKeyguardLocked == true
        }.getOrDefault(false)
    }
}
