package com.example.callog.core.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.callog.core.config.CrmNotificationPreferences
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.local.dao.CrmSessionDao
import com.example.callog.data.local.dao.LeadConsultationDao
import com.example.callog.data.local.dao.LeadMasterDao
import com.example.callog.data.local.dao.LeadTaskDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reconciles Room CRM tasks & meetings with Android [AlarmManager] within a rolling
 * 14-day / 100-alarm budget, serializes fired-alarm cleanup & replenishment under a Mutex,
 * migrates active snoozes/notifications on offline temp-ID promotion, and isolates baselines
 * per (userId, tenantId) and per entity domain.
 */
@Singleton
class CrmReminderScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val crmSessionDao: CrmSessionDao,
    private val leadTaskDao: LeadTaskDao,
    private val leadConsultationDao: LeadConsultationDao,
    private val leadMasterDao: LeadMasterDao,
    private val preferences: CrmNotificationPreferences,
    private val stateStore: CrmReminderStateStore,
    private val notificationManager: CrmReminderNotificationManager
) {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private val reconcileMutex = Mutex()

    fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return alarmManager?.canScheduleExactAlarms() == true
    }

    /**
     * Reconciles active-tenant pending tasks and scheduled meetings against AlarmManager.
     * Uses [CrmSessionDao.current] directly so it works offline and immediately after reboot.
     */
    suspend fun reconcileAllReminders(
        emitNewAssignmentAlerts: Boolean = false,
        tasksSyncSucceeded: Boolean = false,
        meetingsSyncSucceeded: Boolean = false
    ) = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            reconcileLocked(
                emitNewAssignmentAlerts = emitNewAssignmentAlerts,
                tasksSyncSucceeded = tasksSyncSucceeded,
                meetingsSyncSucceeded = meetingsSyncSucceeded
            )
        }
    }

    /**
     * Serialized handler invoked by [CrmReminderAlarmReceiver] when an alarm fires.
     * Removes the fired key safely under [reconcileMutex] and replenishes the rolling
     * alarm horizon so future alarms past the cap automatically slide into AlarmManager.
     */
    suspend fun onAlarmFired(key: CrmAlarmKey) = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            stateStore.removeScheduledAlarmKey(key)
            reconcileLocked(
                emitNewAssignmentAlerts = false,
                tasksSyncSucceeded = false,
                meetingsSyncSucceeded = false
            )
        }
    }

    /**
     * Marks a locally created server-ID item as already seen so the next sync does not
     * treat the user's own creation as a remote "New Assignment" notification.
     */
    suspend fun markLocalItemCreated(type: CrmReminderType, entityId: Long) = withContext(Dispatchers.IO) {
        if (entityId <= 0L) return@withContext
        reconcileMutex.withLock {
            val session = crmSessionDao.current() ?: return@withLock
            if (!session.enabled || session.userId.isBlank() || session.tenantId.isBlank()) return@withLock
            val scopeKey = stateStore.sessionScopeKey(session.userId, session.tenantId)
            stateStore.markLocalItemSeen(scopeKey, type, entityId)
        }
    }

    /**
     * Migrates any active snooze alarm and refreshes any live shade notification when an
     * offline temp ID (< 0) is promoted to an authoritative server ID (> 0) during sync.
     */
    suspend fun onLocalIdPromoted(
        type: CrmReminderType,
        oldTempId: Long,
        newServerId: Long
    ) = withContext(Dispatchers.IO) {
        if (newServerId <= 0L) return@withContext
        reconcileMutex.withLock {
            val session = crmSessionDao.current() ?: return@withLock
            if (!session.enabled || session.userId.isBlank() || session.tenantId.isBlank()) return@withLock
            val scopeKey = stateStore.sessionScopeKey(session.userId, session.tenantId)
            stateStore.markLocalItemSeen(scopeKey, type, newServerId)

            val nowMillis = System.currentTimeMillis()
            val pendingSnoozeTrigger = stateStore.getSnoozeTriggerMillis(type, oldTempId)
                ?.takeIf { it > nowMillis }

            val wasNotificationShowing = notificationManager.isItemNotificationActive(type, oldTempId)

            // Cancel all old temp-ID alarms & dismiss the stale temp-ID notification
            CrmReminderSlot.entries.forEach { slot ->
                cancelAlarmInternal(CrmAlarmKey(type = type, entityId = oldTempId, slot = slot))
            }
            stateStore.removeScheduledAlarmKeysForEntity(type, oldTempId)
            notificationManager.cancelItemNotification(type, oldTempId)

            // Migrate active snooze to the promoted server ID
            if (pendingSnoozeTrigger != null) {
                val migratedKey = CrmAlarmKey(type = type, entityId = newServerId, slot = CrmReminderSlot.SNOOZE)
                val remainingMinutes = ((pendingSnoozeTrigger - nowMillis) / 60_000L).toInt().coerceAtLeast(1)
                if (
                    scheduleAlarmInternal(
                        key = migratedKey,
                        triggerAtMillis = pendingSnoozeTrigger,
                        userId = session.userId,
                        tenantId = session.tenantId,
                        leadTimeMinutes = remainingMinutes,
                        useExact = canScheduleExactAlarms()
                    )
                ) {
                    stateStore.addScheduledAlarmKey(migratedKey)
                    stateStore.saveSnoozeTriggerMillis(type, newServerId, pendingSnoozeTrigger)
                }
            }

            // Refresh live notification with the promoted server ID so tap & quick actions work
            if (wasNotificationShowing) {
                when (type) {
                    CrmReminderType.TASK -> {
                        val task = leadTaskDao.getTaskById(newServerId)
                        if (task != null && CrmReminderPlanner.isEligibleTask(task, session.userId)) {
                            val lead = leadMasterDao.getLeadMasterById(task.leadId)
                            notificationManager.showTaskReminder(task, lead, CrmReminderSlot.AT_TIME, nowMillis)
                        }
                    }
                    CrmReminderType.MEETING -> {
                        val meeting = leadConsultationDao.getConsultationById(newServerId)
                        val lead = meeting?.let { leadMasterDao.getLeadMasterById(it.leadId) }
                        if (meeting != null && CrmReminderPlanner.isEligibleMeeting(meeting, lead, session.userId)) {
                            notificationManager.showMeetingReminder(meeting, lead, CrmReminderSlot.AT_TIME, nowMillis)
                        }
                    }
                }
            }
        }
    }

    /**
     * Schedules a one-off snooze alarm for a meeting or task and persists its trigger time.
     */
    suspend fun scheduleSnooze(
        type: CrmReminderType,
        entityId: Long,
        snoozeMinutes: Int
    ) = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            val session = crmSessionDao.current() ?: return@withLock
            if (!session.enabled || session.userId.isBlank() || session.tenantId.isBlank()) return@withLock

            val safeMinutes = snoozeMinutes.coerceIn(1, 240)
            val triggerAtMillis = System.currentTimeMillis() + safeMinutes * 60_000L
            val key = CrmAlarmKey(type = type, entityId = entityId, slot = CrmReminderSlot.SNOOZE)
            val scheduled = scheduleAlarmInternal(
                key = key,
                triggerAtMillis = triggerAtMillis,
                userId = session.userId,
                tenantId = session.tenantId,
                leadTimeMinutes = safeMinutes,
                useExact = canScheduleExactAlarms()
            )
            if (scheduled) {
                stateStore.addScheduledAlarmKey(key)
                stateStore.saveSnoozeTriggerMillis(type, entityId, triggerAtMillis)
                DeveloperLogger.info(
                    "CRM_REMINDER_SNOOZED",
                    "Snoozed ${type.name} #$entityId for ${safeMinutes}m"
                )
            }
        }
    }

    /**
     * Immediately cancels all alarm slots (PRE_ALERT, AT_TIME, SNOOZE) and dismisses any
     * active notification for a specific meeting or task.
     */
    suspend fun cancelItemAlarmsAndNotification(
        type: CrmReminderType,
        entityId: Long
    ) = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            CrmReminderSlot.entries.forEach { slot ->
                cancelAlarmInternal(CrmAlarmKey(type = type, entityId = entityId, slot = slot))
            }
            stateStore.removeScheduledAlarmKeysForEntity(type, entityId)
            notificationManager.cancelItemNotification(type, entityId)
        }
    }

    /**
     * Cancels every tracked alarm and clears all active CRM notifications from the shade
     * (used on sign-out, automatic token expiry, and company/organization switch).
     */
    suspend fun cancelAllScheduledReminders(resetSessionBaseline: Boolean = true) = withContext(Dispatchers.IO) {
        reconcileMutex.withLock {
            cancelAllTrackedAlarmsLocked(resetBaselines = resetSessionBaseline)
        }
    }

    private suspend fun reconcileLocked(
        emitNewAssignmentAlerts: Boolean,
        tasksSyncSucceeded: Boolean,
        meetingsSyncSucceeded: Boolean
    ) {
        val session = crmSessionDao.current()
        if (session == null || !session.enabled || session.userId.isBlank() || session.tenantId.isBlank()) {
            cancelAllTrackedAlarmsLocked(resetBaselines = false)
            return
        }

        val settings = preferences.getSettings()
        val nowMillis = System.currentTimeMillis()
        val tasks = leadTaskDao.getAllTasks()
        val meetings = leadConsultationDao.getAllConsultations()
        val leadsById = leadMasterDao.getAllLeadsMaster().associateBy { it.id }

        val plannedAlarms = CrmReminderPlanner.planAlarms(
            tasks = tasks,
            meetings = meetings,
            leadsById = leadsById,
            currentUserId = session.userId,
            settings = settings,
            nowMillis = nowMillis,
            horizonMillis = CrmReminderPlanner.DEFAULT_HORIZON_MILLIS,
            maxAlarms = CrmReminderPlanner.MAX_SCHEDULED_ALARMS
        )

        val desiredKeys = plannedAlarms.map { it.key }.toSet()
        val previouslyScheduled = stateStore.getScheduledAlarmKeys()
        val eligibleTaskIds = tasks
            .filter { CrmReminderPlanner.isEligibleTask(it, session.userId) }
            .map { it.id }
            .toSet()
        val eligibleMeetingIds = meetings
            .filter { CrmReminderPlanner.isEligibleMeeting(it, leadsById[it.leadId], session.userId) }
            .map { it.id }
            .toSet()

        val staleKeys = CrmReminderPlanner.computeStaleKeys(
            previouslyScheduledKeys = previouslyScheduled,
            desiredKeys = desiredKeys,
            eligibleTaskIds = eligibleTaskIds,
            eligibleMeetingIds = eligibleMeetingIds,
            settings = settings
        )

        staleKeys.forEach { key ->
            cancelAlarmInternal(key)
            if (key.slot == CrmReminderSlot.SNOOZE) {
                stateStore.removeSnoozeTriggerMillis(key.type, key.entityId)
            }
        }

        val preservedSnoozeKeys = previouslyScheduled
            .filter { it.slot == CrmReminderSlot.SNOOZE && it !in staleKeys }
            .toSet()

        val exactMode = canScheduleExactAlarms()
        val acceptedKeys = mutableSetOf<CrmAlarmKey>()
        plannedAlarms.forEach { alarm ->
            val ok = scheduleAlarmInternal(
                key = alarm.key,
                triggerAtMillis = alarm.triggerAtMillis,
                userId = session.userId,
                tenantId = session.tenantId,
                leadTimeMinutes = alarm.leadTimeMinutes,
                useExact = exactMode
            )
            if (ok) {
                acceptedKeys.add(alarm.key)
            }
        }

        stateStore.saveScheduledAlarmKeys(acceptedKeys + preservedSnoozeKeys)

        if (emitNewAssignmentAlerts && (tasksSyncSucceeded || meetingsSyncSucceeded)) {
            val scopeKey = stateStore.sessionScopeKey(session.userId, session.tenantId)
            val diff = CrmReminderPlanner.computeNewAssignmentDiff(
                tasks = tasks,
                meetings = meetings,
                leadsById = leadsById,
                currentUserId = session.userId,
                tasksBaselineInitialized = stateStore.isTasksBaselineInitialized(scopeKey),
                meetingsBaselineInitialized = stateStore.isMeetingsBaselineInitialized(scopeKey),
                seenTaskIds = stateStore.getSeenTaskIds(scopeKey),
                seenMeetingIds = stateStore.getSeenMeetingIds(scopeKey),
                tasksSyncSucceeded = tasksSyncSucceeded,
                meetingsSyncSucceeded = meetingsSyncSucceeded
            )

            if (diff.shouldRecordTasksBaseline) {
                stateStore.recordSeenTaskIds(
                    scopeKey = scopeKey,
                    taskIds = diff.eligibleRemoteTaskIds,
                    markBaselineInitialized = true
                )
            }
            if (diff.shouldRecordMeetingsBaseline) {
                stateStore.recordSeenMeetingIds(
                    scopeKey = scopeKey,
                    meetingIds = diff.eligibleRemoteMeetingIds,
                    markBaselineInitialized = true
                )
            }

            if (settings.newAssignmentAlertsEnabled) {
                if (!diff.initializeTasksBaselineOnly && diff.newTasks.isNotEmpty()) {
                    notificationManager.showNewTaskAssignments(diff.newTasks, leadsById)
                }
                if (!diff.initializeMeetingsBaselineOnly && diff.newMeetings.isNotEmpty()) {
                    notificationManager.showNewMeetingAssignments(diff.newMeetings, leadsById)
                }
            }
        }

        DeveloperLogger.info(
            "CRM_REMINDERS_RECONCILED",
            "Scheduled ${acceptedKeys.size}/${plannedAlarms.size} reminders (cancelled ${staleKeys.size}, exact=$exactMode)"
        )
    }

    private fun cancelAllTrackedAlarmsLocked(resetBaselines: Boolean) {
        val tracked = stateStore.getScheduledAlarmKeys()
        tracked.forEach { cancelAlarmInternal(it) }
        notificationManager.cancelAllCrmNotifications()
        stateStore.clearAllState(resetBaselines = resetBaselines)
    }

    private fun scheduleAlarmInternal(
        key: CrmAlarmKey,
        triggerAtMillis: Long,
        userId: String,
        tenantId: String,
        leadTimeMinutes: Int,
        useExact: Boolean
    ): Boolean {
        val manager = alarmManager ?: return false
        val pendingIntent = buildAlarmPendingIntent(
            key = key,
            userId = userId,
            tenantId = tenantId,
            leadTimeMinutes = leadTimeMinutes,
            createIfMissing = true
        ) ?: return false

        return try {
            if (useExact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }
            true
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm security error for ${key.storageKey}: ${se.message}")
            runCatching {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
            }.isSuccess
        } catch (e: Exception) {
            Log.e(TAG, "Failed scheduling alarm ${key.storageKey}: ${e.message}")
            false
        }
    }

    private fun cancelAlarmInternal(key: CrmAlarmKey) {
        val manager = alarmManager ?: return
        val pendingIntent = buildAlarmPendingIntent(
            key = key,
            userId = "",
            tenantId = "",
            leadTimeMinutes = 0,
            createIfMissing = false
        ) ?: return
        runCatching {
            manager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun buildAlarmPendingIntent(
        key: CrmAlarmKey,
        userId: String,
        tenantId: String,
        leadTimeMinutes: Int,
        createIfMissing: Boolean
    ): PendingIntent? {
        val intent = Intent(context, CrmReminderAlarmReceiver::class.java).apply {
            action = CrmReminderAlarmReceiver.ACTION_CRM_REMINDER_ALARM
            data = Uri.parse(key.uniqueDataUriString)
            putExtra(CrmReminderAlarmReceiver.EXTRA_TYPE, key.type.name)
            putExtra(CrmReminderAlarmReceiver.EXTRA_ENTITY_ID, key.entityId)
            putExtra(CrmReminderAlarmReceiver.EXTRA_SLOT, key.slot.name)
            putExtra(CrmReminderAlarmReceiver.EXTRA_USER_ID, userId)
            putExtra(CrmReminderAlarmReceiver.EXTRA_TENANT_ID, tenantId)
            putExtra(CrmReminderAlarmReceiver.EXTRA_LEAD_TIME_MINUTES, leadTimeMinutes)
        }
        val flags = if (createIfMissing) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        }
        return PendingIntent.getBroadcast(context, key.requestCode(), intent, flags)
    }

    companion object {
        private const val TAG = "CrmReminderScheduler"
    }
}
