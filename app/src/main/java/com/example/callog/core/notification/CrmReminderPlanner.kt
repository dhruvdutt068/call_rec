package com.example.callog.core.notification

import com.example.callog.core.config.CrmNotificationSettings
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.domain.model.LeadOwnershipPolicy
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.math.ceil
import kotlin.math.floor

enum class CrmReminderType {
    MEETING,
    TASK
}

enum class CrmReminderSlot {
    PRE_ALERT,
    AT_TIME,
    SNOOZE
}

data class CrmAlarmKey(
    val type: CrmReminderType,
    val entityId: Long,
    val slot: CrmReminderSlot
) {
    val storageKey: String
        get() = "${type.name}:$entityId:${slot.name}"

    val uniqueDataUriString: String
        get() = "allset-alarm://${type.name.lowercase()}/$entityId/${slot.name.lowercase()}"

    fun requestCode(): Int {
        val positive = storageKey.hashCode() and 0x7FFFFFFF
        return REQUEST_CODE_BASE + (positive % REQUEST_CODE_MODULO)
    }

    companion object {
        private const val REQUEST_CODE_BASE = 50_000
        private const val REQUEST_CODE_MODULO = 1_900_000_000

        fun parse(raw: String): CrmAlarmKey? {
            val parts = raw.split(":")
            if (parts.size != 3) return null
            val type = runCatching { CrmReminderType.valueOf(parts[0]) }.getOrNull() ?: return null
            val entityId = parts[1].toLongOrNull() ?: return null
            val slot = runCatching { CrmReminderSlot.valueOf(parts[2]) }.getOrNull() ?: return null
            return CrmAlarmKey(type = type, entityId = entityId, slot = slot)
        }
    }
}

data class PlannedCrmAlarm(
    val key: CrmAlarmKey,
    val triggerAtMillis: Long,
    val eventAtMillis: Long,
    val leadTimeMinutes: Int
)

data class NewAssignmentDiff(
    val newTasks: List<LeadTaskEntity>,
    val newMeetings: List<LeadConsultationEntity>,
    val eligibleRemoteTaskIds: Set<Long>,
    val eligibleRemoteMeetingIds: Set<Long>,
    val shouldRecordTasksBaseline: Boolean,
    val shouldRecordMeetingsBaseline: Boolean,
    val initializeTasksBaselineOnly: Boolean,
    val initializeMeetingsBaselineOnly: Boolean
)

/**
 * Pure Kotlin planning engine for CRM meeting and task reminders.
 * Handles timestamp parsing, ownership scoping, rolling-horizon alarm slot scheduling,
 * stale-key pruning, independent sync baseline diffing, dial-URI sanitization,
 * and dynamic display-time titles without Android framework dependencies.
 */
object CrmReminderPlanner {

    private const val MILLIS_PER_MINUTE = 60_000L
    const val DEFAULT_HORIZON_MILLIS = 14L * 24L * 60L * 60L * 1000L // 14 days
    const val MAX_SCHEDULED_ALARMS = 100

    /**
     * Parses Supabase/ISO-8601 timestamps (Z, +00:00, +05:30, space-separated, fractional seconds)
     * into epoch milliseconds. Returns null if blank or unparseable.
     */
    fun parseIsoEpochMillis(iso: String?): Long? {
        val raw = iso?.trim()?.takeIf { it.isNotBlank() } ?: return null

        runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .getOrNull()
            ?.let { return it }

        runCatching { Instant.parse(raw).toEpochMilli() }
            .getOrNull()
            ?.let { return it }

        val spaceNormalized = raw.replace(" ", "T")
        runCatching { OffsetDateTime.parse(spaceNormalized).toInstant().toEpochMilli() }
            .getOrNull()
            ?.let { return it }

        val shortOffsetMatch = Regex("^(.+[+-]\\d{2})$").matchEntire(spaceNormalized)
        if (shortOffsetMatch != null) {
            runCatching {
                OffsetDateTime.parse("${shortOffsetMatch.groupValues[1]}:00").toInstant().toEpochMilli()
            }.getOrNull()?.let { return it }
        }

        runCatching {
            val withZ = if (spaceNormalized.endsWith("Z", ignoreCase = true)) {
                spaceNormalized.dropLast(1) + "Z"
            } else {
                "${spaceNormalized}Z"
            }
            Instant.parse(withZ).toEpochMilli()
        }.getOrNull()?.let { return it }

        return runCatching {
            LocalDateTime.parse(spaceNormalized).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    /**
     * Sanitizes a lead phone number for use with ACTION_DIAL `tel:` URIs.
     * Rejects USSD/control characters (`*`, `#`, `,`, `;`) and strips formatting separators,
     * keeping at most one leading `+` and ASCII digits.
     */
    fun sanitizeDialPhone(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.any { it == '*' || it == '#' || it == ',' || it == ';' }) return null
        val hasLeadingPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it in '0'..'9' }
        if (digits.length < 3) return null
        return if (hasLeadingPlus) "+$digits" else digits
    }

    /**
     * Computes a human-accurate meeting reminder title at display time so Doze-delayed
     * inexact alarms never display stale "Meeting in 15m" text.
     */
    fun formatMeetingReminderTitle(
        leadName: String,
        slot: CrmReminderSlot,
        eventAtMillis: Long?,
        nowMillis: Long
    ): String {
        if (slot == CrmReminderSlot.SNOOZE) {
            return "Meeting Reminder • $leadName"
        }
        if (eventAtMillis == null) {
            return "Meeting Starting Now • $leadName"
        }
        val diffMillis = eventAtMillis - nowMillis
        return when {
            diffMillis > MILLIS_PER_MINUTE -> {
                val mins = ceil(diffMillis.toDouble() / MILLIS_PER_MINUTE).toLong().coerceAtLeast(1L)
                "Meeting in ${mins}m • $leadName"
            }
            diffMillis >= -MILLIS_PER_MINUTE -> {
                "Meeting Starting Now • $leadName"
            }
            else -> {
                val overdueMins = floor((-diffMillis).toDouble() / MILLIS_PER_MINUTE).toLong().coerceAtLeast(1L)
                "Meeting Started ${overdueMins}m ago • $leadName"
            }
        }
    }

    /**
     * Computes a human-accurate task reminder title at display time so Doze-delayed
     * inexact alarms reflect the true remaining or overdue time.
     */
    fun formatTaskReminderTitle(
        taskTypeLabel: String,
        slot: CrmReminderSlot,
        eventAtMillis: Long?,
        nowMillis: Long
    ): String {
        if (slot == CrmReminderSlot.SNOOZE) {
            return "$taskTypeLabel reminder"
        }
        if (eventAtMillis == null) {
            return "$taskTypeLabel due now"
        }
        val diffMillis = eventAtMillis - nowMillis
        return when {
            diffMillis > MILLIS_PER_MINUTE -> {
                val mins = ceil(diffMillis.toDouble() / MILLIS_PER_MINUTE).toLong().coerceAtLeast(1L)
                "$taskTypeLabel due in ${mins}m"
            }
            diffMillis >= -MILLIS_PER_MINUTE -> {
                "$taskTypeLabel due now"
            }
            else -> {
                val overdueMins = floor((-diffMillis).toDouble() / MILLIS_PER_MINUTE).toLong().coerceAtLeast(1L)
                "$taskTypeLabel overdue by ${overdueMins}m"
            }
        }
    }

    /**
     * A task is eligible for reminders only when it is pending and strictly assigned to [currentUserId].
     */
    fun isEligibleTask(task: LeadTaskEntity, currentUserId: String?): Boolean {
        if (task.isCompleted) return false
        return task.isAssignedTo(currentUserId)
    }

    /**
     * A meeting (consultation) is eligible for reminders only when status is "scheduled"
     * AND [currentUserId] is either the assigned consultant OR owns the linked lead
     * (sales owner or presales owner). This prevents admins/managers from receiving
     * team-wide notification spam for other reps' meetings.
     */
    fun isEligibleMeeting(
        meeting: LeadConsultationEntity,
        lead: LeadMasterEntity?,
        currentUserId: String?
    ): Boolean {
        val uid = currentUserId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (!meeting.status.trim().equals("scheduled", ignoreCase = true)) return false
        val isConsultant = meeting.fkConsultant?.trim().equals(uid, ignoreCase = true)
        if (isConsultant) return true
        if (lead == null) return false
        return LeadOwnershipPolicy.isSalesOwner(lead, uid) ||
            LeadOwnershipPolicy.isPresalesOwner(lead, uid)
    }

    /**
     * Computes future PRE_ALERT and AT_TIME alarms within a rolling [horizonMillis] window,
     * capped at [maxAlarms] nearest triggers to stay safely below Android's 500-alarm UID limit.
     */
    fun planAlarms(
        tasks: List<LeadTaskEntity>,
        meetings: List<LeadConsultationEntity>,
        leadsById: Map<Long, LeadMasterEntity>,
        currentUserId: String?,
        settings: CrmNotificationSettings,
        nowMillis: Long,
        horizonMillis: Long = DEFAULT_HORIZON_MILLIS,
        maxAlarms: Int = MAX_SCHEDULED_ALARMS
    ): List<PlannedCrmAlarm> {
        val uid = currentUserId?.trim()?.takeIf { it.isNotBlank() } ?: return emptyList()
        if (maxAlarms <= 0) return emptyList()
        val leadMinutes = CrmNotificationSettings.normalizeLeadTime(settings.leadTimeMinutes)
        val leadOffsetMillis = leadMinutes * MILLIS_PER_MINUTE
        val horizonEndMillis = if (horizonMillis > 0L) nowMillis + horizonMillis else Long.MAX_VALUE
        val planned = mutableListOf<PlannedCrmAlarm>()

        if (settings.taskRemindersEnabled) {
            for (task in tasks) {
                if (!isEligibleTask(task, uid)) continue
                val dueMillis = parseIsoEpochMillis(task.dueAt) ?: continue
                appendSlots(
                    target = planned,
                    type = CrmReminderType.TASK,
                    entityId = task.id,
                    eventAtMillis = dueMillis,
                    leadMinutes = leadMinutes,
                    leadOffsetMillis = leadOffsetMillis,
                    nowMillis = nowMillis,
                    horizonEndMillis = horizonEndMillis
                )
            }
        }

        if (settings.meetingRemindersEnabled) {
            for (meeting in meetings) {
                val lead = leadsById[meeting.leadId]
                if (!isEligibleMeeting(meeting, lead, uid)) continue
                val scheduledMillis = parseIsoEpochMillis(meeting.scheduledAt) ?: continue
                appendSlots(
                    target = planned,
                    type = CrmReminderType.MEETING,
                    entityId = meeting.id,
                    eventAtMillis = scheduledMillis,
                    leadMinutes = leadMinutes,
                    leadOffsetMillis = leadOffsetMillis,
                    nowMillis = nowMillis,
                    horizonEndMillis = horizonEndMillis
                )
            }
        }

        return planned
            .sortedWith(compareBy<PlannedCrmAlarm> { it.triggerAtMillis }.thenBy { it.key.storageKey })
            .take(maxAlarms)
    }

    private fun appendSlots(
        target: MutableList<PlannedCrmAlarm>,
        type: CrmReminderType,
        entityId: Long,
        eventAtMillis: Long,
        leadMinutes: Int,
        leadOffsetMillis: Long,
        nowMillis: Long,
        horizonEndMillis: Long
    ) {
        if (leadOffsetMillis > 0L) {
            val preAlertMillis = eventAtMillis - leadOffsetMillis
            if (preAlertMillis > nowMillis && preAlertMillis <= horizonEndMillis) {
                target.add(
                    PlannedCrmAlarm(
                        key = CrmAlarmKey(type = type, entityId = entityId, slot = CrmReminderSlot.PRE_ALERT),
                        triggerAtMillis = preAlertMillis,
                        eventAtMillis = eventAtMillis,
                        leadTimeMinutes = leadMinutes
                    )
                )
            }
        }
        if (eventAtMillis > nowMillis && eventAtMillis <= horizonEndMillis) {
            target.add(
                PlannedCrmAlarm(
                    key = CrmAlarmKey(type = type, entityId = entityId, slot = CrmReminderSlot.AT_TIME),
                    triggerAtMillis = eventAtMillis,
                    eventAtMillis = eventAtMillis,
                    leadTimeMinutes = leadMinutes
                )
            )
        }
    }

    /**
     * Determines which previously scheduled alarm keys should be cancelled.
     * Active SNOOZE alarms are preserved only while their underlying entity remains eligible
     * and the corresponding reminder toggle is enabled.
     */
    fun computeStaleKeys(
        previouslyScheduledKeys: Set<CrmAlarmKey>,
        desiredKeys: Set<CrmAlarmKey>,
        eligibleTaskIds: Set<Long>,
        eligibleMeetingIds: Set<Long>,
        settings: CrmNotificationSettings
    ): Set<CrmAlarmKey> {
        return previouslyScheduledKeys.filter { key ->
            if (key in desiredKeys) {
                false
            } else if (key.slot == CrmReminderSlot.SNOOZE) {
                when (key.type) {
                    CrmReminderType.TASK -> !settings.taskRemindersEnabled || key.entityId !in eligibleTaskIds
                    CrmReminderType.MEETING -> !settings.meetingRemindersEnabled || key.entityId !in eligibleMeetingIds
                }
            } else {
                true
            }
        }.toSet()
    }

    /**
     * Computes newly synced remote tasks and meetings for "New Assignment" notifications.
     * Tracks task and meeting baselines independently and only initializes or diffs each
     * domain when its respective remote fetch explicitly succeeded.
     */
    fun computeNewAssignmentDiff(
        tasks: List<LeadTaskEntity>,
        meetings: List<LeadConsultationEntity>,
        leadsById: Map<Long, LeadMasterEntity>,
        currentUserId: String?,
        tasksBaselineInitialized: Boolean,
        meetingsBaselineInitialized: Boolean,
        seenTaskIds: Set<Long>,
        seenMeetingIds: Set<Long>,
        tasksSyncSucceeded: Boolean = true,
        meetingsSyncSucceeded: Boolean = true
    ): NewAssignmentDiff {
        val uid = currentUserId?.trim()?.takeIf { it.isNotBlank() }
            ?: return NewAssignmentDiff(
                newTasks = emptyList(),
                newMeetings = emptyList(),
                eligibleRemoteTaskIds = emptySet(),
                eligibleRemoteMeetingIds = emptySet(),
                shouldRecordTasksBaseline = false,
                shouldRecordMeetingsBaseline = false,
                initializeTasksBaselineOnly = false,
                initializeMeetingsBaselineOnly = false
            )

        val eligibleRemoteTasks = if (tasksSyncSucceeded) {
            tasks.filter { task -> task.id > 0L && !task.isLocalOnly && isEligibleTask(task, uid) }
        } else {
            emptyList()
        }
        val eligibleRemoteMeetings = if (meetingsSyncSucceeded) {
            meetings.filter { meeting ->
                meeting.id > 0L && !meeting.isLocalOnly && isEligibleMeeting(meeting, leadsById[meeting.leadId], uid)
            }
        } else {
            emptyList()
        }

        val allTaskIds = eligibleRemoteTasks.map { it.id }.toSet()
        val allMeetingIds = eligibleRemoteMeetings.map { it.id }.toSet()

        val initTasksOnly = tasksSyncSucceeded && !tasksBaselineInitialized
        val initMeetingsOnly = meetingsSyncSucceeded && !meetingsBaselineInitialized

        val newTasks = if (tasksSyncSucceeded && tasksBaselineInitialized) {
            eligibleRemoteTasks.filter { it.id !in seenTaskIds }
        } else {
            emptyList()
        }

        val newMeetings = if (meetingsSyncSucceeded && meetingsBaselineInitialized) {
            eligibleRemoteMeetings.filter { it.id !in seenMeetingIds }
        } else {
            emptyList()
        }

        return NewAssignmentDiff(
            newTasks = newTasks,
            newMeetings = newMeetings,
            eligibleRemoteTaskIds = allTaskIds,
            eligibleRemoteMeetingIds = allMeetingIds,
            shouldRecordTasksBaseline = tasksSyncSucceeded,
            shouldRecordMeetingsBaseline = meetingsSyncSucceeded,
            initializeTasksBaselineOnly = initTasksOnly,
            initializeMeetingsBaselineOnly = initMeetingsOnly
        )
    }
}
