package com.example.callog.core.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.callog.data.local.dao.CrmSessionDao
import com.example.callog.data.local.dao.LeadTaskDao
import com.example.callog.data.local.dao.TeamMemberDao
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.repository.AuthRepository
import com.example.callog.domain.service.SyncManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Handles inline quick actions from CRM Meeting & Task notifications:
 * - Mark Done (Tasks): commits local PENDING completion directly against the active crm_session
 *   in Room (cold-start safe, offline safe, never blocks behind syncMutex/network inside goAsync),
 *   only cancels remaining alarms after verifying the update succeeded, and enqueues WorkManager
 *   sync to push the completion to Supabase.
 * - Snooze 10m (Meetings) / Snooze 15m (Tasks): dismisses the notification and schedules a snooze.
 */
class CrmReminderActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ActionEntryPoint {
        fun crmSessionDao(): CrmSessionDao
        fun leadTaskDao(): LeadTaskDao
        fun teamMemberDao(): TeamMemberDao
        fun authRepository(): AuthRepository
        fun syncManager(): SyncManager
        fun reminderScheduler(): CrmReminderScheduler
        fun notificationManager(): CrmReminderNotificationManager
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val entityId = intent.getLongExtra(EXTRA_ENTITY_ID, Long.MIN_VALUE)
        if (entityId == Long.MIN_VALUE) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val entryPoint = EntryPointAccessors.fromApplication(
                    appContext,
                    ActionEntryPoint::class.java
                )
                val scheduler = entryPoint.reminderScheduler()
                val notifier = entryPoint.notificationManager()

                when (action) {
                    ACTION_COMPLETE_TASK -> {
                        val session = entryPoint.crmSessionDao().current()
                        if (session == null || !session.enabled || session.userId.isBlank()) {
                            Log.w(TAG, "Ignoring Mark Done for task #$entityId: no active CRM session")
                            notifier.cancelItemNotification(CrmReminderType.TASK, entityId)
                            return@launch
                        }

                        val taskDao = entryPoint.leadTaskDao()
                        val existingTask = taskDao.getTaskById(entityId)
                        if (existingTask == null) {
                            Log.i(TAG, "Task #$entityId no longer exists; clearing stale notification")
                            scheduler.cancelItemAlarmsAndNotification(CrmReminderType.TASK, entityId)
                            return@launch
                        }
                        if (existingTask.isCompleted) {
                            scheduler.cancelItemAlarmsAndNotification(CrmReminderType.TASK, entityId)
                            return@launch
                        }

                        val completedByName = resolveCompletedByName(
                            authState = entryPoint.authRepository().authState.value,
                            userId = session.userId,
                            teamMemberDao = entryPoint.teamMemberDao()
                        )
                        val nowIso = Instant.now().toString()
                        val rowsUpdated = taskDao.completeTaskForActiveSession(
                            id = entityId,
                            outcome = "Completed from notification",
                            completedAt = nowIso,
                            completedByName = completedByName,
                            updatedAt = nowIso
                        )

                        if (rowsUpdated > 0) {
                            scheduler.cancelItemAlarmsAndNotification(CrmReminderType.TASK, entityId)
                            runCatching { entryPoint.syncManager().startSync() }
                        } else {
                            Log.w(TAG, "Mark Done rejected for task #$entityId (assignee or session mismatch)")
                        }
                    }
                    ACTION_SNOOZE_TASK -> {
                        val snoozeMinutes = intent.getIntExtra(
                            EXTRA_SNOOZE_MINUTES,
                            CrmReminderNotificationManager.DEFAULT_TASK_SNOOZE_MINUTES
                        )
                        notifier.cancelItemNotification(CrmReminderType.TASK, entityId)
                        scheduler.scheduleSnooze(CrmReminderType.TASK, entityId, snoozeMinutes)
                    }
                    ACTION_SNOOZE_MEETING -> {
                        val snoozeMinutes = intent.getIntExtra(
                            EXTRA_SNOOZE_MINUTES,
                            CrmReminderNotificationManager.DEFAULT_MEETING_SNOOZE_MINUTES
                        )
                        notifier.cancelItemNotification(CrmReminderType.MEETING, entityId)
                        scheduler.scheduleSnooze(CrmReminderType.MEETING, entityId, snoozeMinutes)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling notification action $action: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun resolveCompletedByName(
        authState: AuthSessionState,
        userId: String,
        teamMemberDao: TeamMemberDao
    ): String {
        val fromAuth = (authState as? AuthSessionState.Authenticated)
            ?.fullName
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (fromAuth != null) return fromAuth

        val fromTeam = runCatching {
            teamMemberDao.getAllTeamMembers()
                .firstOrNull { member ->
                    member.id.equals(userId, ignoreCase = true) ||
                        member.supabaseUserId?.equals(userId, ignoreCase = true) == true
                }
                ?.name
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()

        return fromTeam ?: "Sales Rep"
    }

    companion object {
        private const val TAG = "CrmReminderActionRx"

        const val ACTION_COMPLETE_TASK = "com.example.callog.ACTION_CRM_COMPLETE_TASK"
        const val ACTION_SNOOZE_TASK = "com.example.callog.ACTION_CRM_SNOOZE_TASK"
        const val ACTION_SNOOZE_MEETING = "com.example.callog.ACTION_CRM_SNOOZE_MEETING"

        const val EXTRA_ENTITY_ID = "extra_crm_action_entity_id"
        const val EXTRA_SNOOZE_MINUTES = "extra_crm_action_snooze_minutes"
    }
}
