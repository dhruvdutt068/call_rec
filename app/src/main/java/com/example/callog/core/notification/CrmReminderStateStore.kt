package com.example.callog.core.notification

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thread-safe, crash-durable local persistence for scheduled AlarmManager keys,
 * active snooze trigger timestamps, and independent per-(userId, tenantId) seen remote IDs.
 *
 * Uses @Synchronized + synchronous commit() because mutations run on Dispatchers.IO inside
 * BroadcastReceivers (goAsync) and CrmReminderScheduler.
 */
@Singleton
class CrmReminderStateStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun sessionScopeKey(userId: String, tenantId: String): String =
        "${userId.trim()}:${tenantId.trim()}"

    @Synchronized
    fun getScheduledAlarmKeys(): Set<CrmAlarmKey> {
        val raw = prefs.getStringSet(KEY_SCHEDULED_ALARMS, emptySet()).orEmpty()
        return raw.mapNotNull { CrmAlarmKey.parse(it) }.toSet()
    }

    @Synchronized
    fun saveScheduledAlarmKeys(keys: Set<CrmAlarmKey>) {
        val serialized = keys.map { it.storageKey }.toSet()
        prefs.edit().putStringSet(KEY_SCHEDULED_ALARMS, serialized).commit()
    }

    @Synchronized
    fun addScheduledAlarmKey(key: CrmAlarmKey) {
        val updated = getScheduledAlarmKeys().toMutableSet()
        updated.add(key)
        saveScheduledAlarmKeys(updated)
    }

    @Synchronized
    fun removeScheduledAlarmKey(key: CrmAlarmKey) {
        val updated = getScheduledAlarmKeys().toMutableSet()
        val removed = updated.remove(key)
        if (removed || key.slot == CrmReminderSlot.SNOOZE) {
            prefs.edit().apply {
                if (removed) {
                    putStringSet(KEY_SCHEDULED_ALARMS, updated.map { it.storageKey }.toSet())
                }
                if (key.slot == CrmReminderSlot.SNOOZE) {
                    remove(snoozeTsKey(key.type, key.entityId))
                }
            }.commit()
        }
    }

    @Synchronized
    fun removeScheduledAlarmKeysForEntity(type: CrmReminderType, entityId: Long) {
        val updated = getScheduledAlarmKeys()
            .filterNot { it.type == type && it.entityId == entityId }
            .map { it.storageKey }
            .toSet()
        prefs.edit()
            .putStringSet(KEY_SCHEDULED_ALARMS, updated)
            .remove(snoozeTsKey(type, entityId))
            .commit()
    }

    @Synchronized
    fun saveSnoozeTriggerMillis(type: CrmReminderType, entityId: Long, triggerAtMillis: Long) {
        prefs.edit().putLong(snoozeTsKey(type, entityId), triggerAtMillis).commit()
    }

    @Synchronized
    fun getSnoozeTriggerMillis(type: CrmReminderType, entityId: Long): Long? {
        val key = snoozeTsKey(type, entityId)
        return if (prefs.contains(key)) prefs.getLong(key, 0L).takeIf { it > 0L } else null
    }

    @Synchronized
    fun removeSnoozeTriggerMillis(type: CrmReminderType, entityId: Long) {
        prefs.edit().remove(snoozeTsKey(type, entityId)).commit()
    }

    @Synchronized
    fun isTasksBaselineInitialized(scopeKey: String): Boolean =
        prefs.getBoolean(tasksBaselineKey(scopeKey), false)

    @Synchronized
    fun isMeetingsBaselineInitialized(scopeKey: String): Boolean =
        prefs.getBoolean(meetingsBaselineKey(scopeKey), false)

    @Synchronized
    fun getSeenTaskIds(scopeKey: String): Set<Long> =
        prefs.getStringSet(seenTasksKey(scopeKey), emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    @Synchronized
    fun getSeenMeetingIds(scopeKey: String): Set<Long> =
        prefs.getStringSet(seenMeetingsKey(scopeKey), emptySet())
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()

    @Synchronized
    fun recordSeenTaskIds(
        scopeKey: String,
        taskIds: Set<Long>,
        markBaselineInitialized: Boolean
    ) {
        val mergedTasks = (getSeenTaskIds(scopeKey) + taskIds)
            .filter { it > 0L }
            .sortedDescending()
            .take(MAX_SEEN_IDS_PER_TYPE)
            .map { it.toString() }
            .toSet()
        prefs.edit().apply {
            putStringSet(seenTasksKey(scopeKey), mergedTasks)
            if (markBaselineInitialized) {
                putBoolean(tasksBaselineKey(scopeKey), true)
            }
        }.commit()
    }

    @Synchronized
    fun recordSeenMeetingIds(
        scopeKey: String,
        meetingIds: Set<Long>,
        markBaselineInitialized: Boolean
    ) {
        val mergedMeetings = (getSeenMeetingIds(scopeKey) + meetingIds)
            .filter { it > 0L }
            .sortedDescending()
            .take(MAX_SEEN_IDS_PER_TYPE)
            .map { it.toString() }
            .toSet()
        prefs.edit().apply {
            putStringSet(seenMeetingsKey(scopeKey), mergedMeetings)
            if (markBaselineInitialized) {
                putBoolean(meetingsBaselineKey(scopeKey), true)
            }
        }.commit()
    }

    @Synchronized
    fun markLocalItemSeen(scopeKey: String, type: CrmReminderType, entityId: Long) {
        if (entityId <= 0L) return
        when (type) {
            CrmReminderType.TASK -> recordSeenTaskIds(scopeKey, setOf(entityId), markBaselineInitialized = false)
            CrmReminderType.MEETING -> recordSeenMeetingIds(scopeKey, setOf(entityId), markBaselineInitialized = false)
        }
    }

    @Synchronized
    fun clearAllState(resetBaselines: Boolean = true) {
        if (resetBaselines) {
            prefs.edit().clear().commit()
        } else {
            val editor = prefs.edit().remove(KEY_SCHEDULED_ALARMS)
            prefs.all.keys
                .filter { it.startsWith(SNOOZE_TS_PREFIX) }
                .forEach { editor.remove(it) }
            editor.commit()
        }
    }

    private fun tasksBaselineKey(scopeKey: String): String = "baseline_tasks_init_$scopeKey"
    private fun meetingsBaselineKey(scopeKey: String): String = "baseline_meetings_init_$scopeKey"
    private fun seenTasksKey(scopeKey: String): String = "seen_tasks_$scopeKey"
    private fun seenMeetingsKey(scopeKey: String): String = "seen_meetings_$scopeKey"
    private fun snoozeTsKey(type: CrmReminderType, entityId: Long): String =
        "$SNOOZE_TS_PREFIX${type.name}_$entityId"

    companion object {
        private const val PREFS_NAME = "crm_reminder_state"
        private const val KEY_SCHEDULED_ALARMS = "scheduled_alarm_keys"
        private const val SNOOZE_TS_PREFIX = "snooze_ts_"
        private const val MAX_SEEN_IDS_PER_TYPE = 1000
    }
}
