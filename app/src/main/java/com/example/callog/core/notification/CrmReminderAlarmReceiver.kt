package com.example.callog.core.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.callog.core.config.CrmNotificationPreferences
import com.example.callog.data.local.dao.CrmSessionDao
import com.example.callog.data.local.dao.LeadConsultationDao
import com.example.callog.data.local.dao.LeadMasterDao
import com.example.callog.data.local.dao.LeadTaskDao
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Triggered by AlarmManager when a meeting or task reminder alarm fires.
 * Re-verifies live Room state, active tenant session, and user preferences before posting,
 * and delegates alarm-key cleanup + rolling-horizon replenishment to [CrmReminderScheduler]
 * under its reconciliation mutex.
 */
class CrmReminderAlarmReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun crmSessionDao(): CrmSessionDao
        fun leadTaskDao(): LeadTaskDao
        fun leadConsultationDao(): LeadConsultationDao
        fun leadMasterDao(): LeadMasterDao
        fun notificationPreferences(): CrmNotificationPreferences
        fun reminderScheduler(): CrmReminderScheduler
        fun notificationManager(): CrmReminderNotificationManager
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CRM_REMINDER_ALARM) return

        val typeName = intent.getStringExtra(EXTRA_TYPE) ?: return
        val slotName = intent.getStringExtra(EXTRA_SLOT) ?: return
        val type = runCatching { CrmReminderType.valueOf(typeName) }.getOrNull() ?: return
        val slot = runCatching { CrmReminderSlot.valueOf(slotName) }.getOrNull() ?: return
        val entityId = intent.getLongExtra(EXTRA_ENTITY_ID, Long.MIN_VALUE)
        if (entityId == Long.MIN_VALUE) return

        val expectedUserId = intent.getStringExtra(EXTRA_USER_ID).orEmpty().trim()
        val expectedTenantId = intent.getStringExtra(EXTRA_TENANT_ID).orEmpty().trim()

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val entryPoint = EntryPointAccessors.fromApplication(
                    appContext,
                    ReceiverEntryPoint::class.java
                )
                val alarmKey = CrmAlarmKey(type = type, entityId = entityId, slot = slot)
                entryPoint.reminderScheduler().onAlarmFired(alarmKey)

                val session = entryPoint.crmSessionDao().current()
                if (session == null || !session.enabled) {
                    Log.i(TAG, "Ignoring fired alarm ${alarmKey.storageKey}: no active CRM session")
                    return@launch
                }
                if (expectedUserId.isNotBlank() && !session.userId.equals(expectedUserId, ignoreCase = true)) {
                    Log.i(TAG, "Ignoring fired alarm ${alarmKey.storageKey}: user changed")
                    return@launch
                }
                if (expectedTenantId.isNotBlank() && !session.tenantId.equals(expectedTenantId, ignoreCase = true)) {
                    Log.i(TAG, "Ignoring fired alarm ${alarmKey.storageKey}: tenant changed")
                    return@launch
                }

                val settings = entryPoint.notificationPreferences().getSettings()
                val notifier = entryPoint.notificationManager()
                val nowMillis = System.currentTimeMillis()

                when (type) {
                    CrmReminderType.MEETING -> {
                        if (!settings.meetingRemindersEnabled) return@launch
                        val meeting = entryPoint.leadConsultationDao().getConsultationById(entityId) ?: return@launch
                        val lead = entryPoint.leadMasterDao().getLeadMasterById(meeting.leadId)
                        if (!CrmReminderPlanner.isEligibleMeeting(meeting, lead, session.userId)) {
                            return@launch
                        }
                        notifier.showMeetingReminder(
                            meeting = meeting,
                            lead = lead,
                            slot = slot,
                            nowMillis = nowMillis
                        )
                    }
                    CrmReminderType.TASK -> {
                        if (!settings.taskRemindersEnabled) return@launch
                        val task = entryPoint.leadTaskDao().getTaskById(entityId) ?: return@launch
                        if (!CrmReminderPlanner.isEligibleTask(task, session.userId)) {
                            return@launch
                        }
                        val lead = entryPoint.leadMasterDao().getLeadMasterById(task.leadId)
                        notifier.showTaskReminder(
                            task = task,
                            lead = lead,
                            slot = slot,
                            nowMillis = nowMillis
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling CRM reminder alarm: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "CrmReminderAlarmRx"

        const val ACTION_CRM_REMINDER_ALARM = "com.example.callog.ACTION_CRM_REMINDER_ALARM"
        const val EXTRA_TYPE = "extra_crm_reminder_type"
        const val EXTRA_ENTITY_ID = "extra_crm_reminder_entity_id"
        const val EXTRA_SLOT = "extra_crm_reminder_slot"
        const val EXTRA_USER_ID = "extra_crm_reminder_user_id"
        const val EXTRA_TENANT_ID = "extra_crm_reminder_tenant_id"
        const val EXTRA_LEAD_TIME_MINUTES = "extra_crm_reminder_lead_time_minutes"
    }
}
