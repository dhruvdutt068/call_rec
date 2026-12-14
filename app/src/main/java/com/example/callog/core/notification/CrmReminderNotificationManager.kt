package com.example.callog.core.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.callog.CallVaultApp
import com.example.callog.MainActivity
import com.example.callog.R
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds, posts, and cancels notifications for CRM Meetings (Consultations) and Tasks,
 * with lockscreen privacy redaction (VISIBILITY_PRIVATE + publicVersion),
 * auth-required mutating quick actions, sanitized tel: URIs, dynamic display-time titles,
 * non-overwriting grouped assignment notifications, and collision-free notification IDs.
 */
@Singleton
class CrmReminderNotificationManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val notificationManager: NotificationManager?
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return notificationManager?.areNotificationsEnabled() != false
    }

    fun isItemNotificationActive(type: CrmReminderType, entityId: Long): Boolean {
        val targetId = notificationIdFor(type, entityId)
        return runCatching {
            notificationManager?.activeNotifications?.any { it.id == targetId } == true
        }.getOrDefault(false)
    }

    fun showMeetingReminder(
        meeting: LeadConsultationEntity,
        lead: LeadMasterEntity?,
        slot: CrmReminderSlot,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!canPostNotifications()) {
            Log.w(TAG, "Skipping meeting notification #${meeting.id}: notifications permission disabled")
            return
        }

        val leadName = lead?.leadName?.trim()?.takeIf { it.isNotBlank() } ?: "Lead #${meeting.leadId}"
        val safeLeadPhone = CrmReminderPlanner.sanitizeDialPhone(lead?.formattedPhone())
        val modeLabel = formatModeLabel(meeting.mode)
        val localTimeLabel = formatLocalDateTime(meeting.scheduledAt)
        val eventMillis = CrmReminderPlanner.parseIsoEpochMillis(meeting.scheduledAt)

        val title = CrmReminderPlanner.formatMeetingReminderTitle(
            leadName = leadName,
            slot = slot,
            eventAtMillis = eventMillis,
            nowMillis = nowMillis
        )

        val summaryLine = "$modeLabel Consultation • $localTimeLabel (${meeting.durationMinutes}m)"
        val expandedText = buildString {
            append(summaryLine)
            if (meeting.location.isNotBlank()) {
                append("\nLocation: ${meeting.location.trim()}")
            }
        }

        val notificationId = notificationIdFor(CrmReminderType.MEETING, meeting.id)
        val openPendingIntent = buildDeepLinkPendingIntent(
            uri = "allset://crm/meetings/${meeting.id}",
            requestCode = notificationId
        )

        val snoozeIntent = Intent(context, CrmReminderActionReceiver::class.java).apply {
            action = CrmReminderActionReceiver.ACTION_SNOOZE_MEETING
            data = Uri.parse("allset-action://meeting/${meeting.id}/snooze")
            putExtra(CrmReminderActionReceiver.EXTRA_ENTITY_ID, meeting.id)
            putExtra(CrmReminderActionReceiver.EXTRA_SNOOZE_MINUTES, DEFAULT_MEETING_SNOOZE_MINUTES)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            actionRequestCode(CrmReminderType.MEETING, meeting.id, 1),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicVersion = buildPublicVersion(
            channelId = CallVaultApp.MEETING_REMINDERS_CHANNEL_ID,
            title = "Upcoming CRM Meeting",
            text = "Unlock device to view meeting details"
        )

        val builder = NotificationCompat.Builder(context, CallVaultApp.MEETING_REMINDERS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.ic_lock_idle_alarm,
                    "Snooze ${DEFAULT_MEETING_SNOOZE_MINUTES}m",
                    snoozePendingIntent
                ).build()
            )

        if (safeLeadPhone != null) {
            builder.addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_call,
                    "Call Lead",
                    buildCallLeadPendingIntent(safeLeadPhone, actionRequestCode(CrmReminderType.MEETING, meeting.id, 2))
                ).setAuthenticationRequired(true).build()
            )
        }

        postSafely(notificationId, builder.build())
    }

    fun showTaskReminder(
        task: LeadTaskEntity,
        lead: LeadMasterEntity?,
        slot: CrmReminderSlot,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (!canPostNotifications()) {
            Log.w(TAG, "Skipping task notification #${task.id}: notifications permission disabled")
            return
        }

        val leadName = lead?.leadName?.trim()?.takeIf { it.isNotBlank() } ?: "Lead #${task.leadId}"
        val safeLeadPhone = CrmReminderPlanner.sanitizeDialPhone(lead?.formattedPhone())
        val taskTypeLabel = task.displayTaskType()
        val secondaryTitle = task.secondaryTitle()
        val localDueLabel = formatLocalDateTime(task.dueAt)
        val eventMillis = CrmReminderPlanner.parseIsoEpochMillis(task.dueAt)

        val title = CrmReminderPlanner.formatTaskReminderTitle(
            taskTypeLabel = taskTypeLabel,
            slot = slot,
            eventAtMillis = eventMillis,
            nowMillis = nowMillis
        )

        val summaryLine = buildString {
            append(leadName)
            if (!secondaryTitle.isNullOrBlank()) {
                append(" • $secondaryTitle")
            }
        }
        val expandedText = "$summaryLine\nDue: $localDueLabel"

        val notificationId = notificationIdFor(CrmReminderType.TASK, task.id)
        val openPendingIntent = buildDeepLinkPendingIntent(
            uri = "allset://crm/tasks/${task.id}",
            requestCode = notificationId
        )

        val markDoneIntent = Intent(context, CrmReminderActionReceiver::class.java).apply {
            action = CrmReminderActionReceiver.ACTION_COMPLETE_TASK
            data = Uri.parse("allset-action://task/${task.id}/complete")
            putExtra(CrmReminderActionReceiver.EXTRA_ENTITY_ID, task.id)
        }
        val markDonePendingIntent = PendingIntent.getBroadcast(
            context,
            actionRequestCode(CrmReminderType.TASK, task.id, 1),
            markDoneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, CrmReminderActionReceiver::class.java).apply {
            action = CrmReminderActionReceiver.ACTION_SNOOZE_TASK
            data = Uri.parse("allset-action://task/${task.id}/snooze")
            putExtra(CrmReminderActionReceiver.EXTRA_ENTITY_ID, task.id)
            putExtra(CrmReminderActionReceiver.EXTRA_SNOOZE_MINUTES, DEFAULT_TASK_SNOOZE_MINUTES)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            actionRequestCode(CrmReminderType.TASK, task.id, 2),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicVersion = buildPublicVersion(
            channelId = CallVaultApp.TASK_REMINDERS_CHANNEL_ID,
            title = "Upcoming CRM Task",
            text = "Unlock device to view task details"
        )

        val builder = NotificationCompat.Builder(context, CallVaultApp.TASK_REMINDERS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expandedText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.checkbox_on_background,
                    "Mark Done",
                    markDonePendingIntent
                ).setAuthenticationRequired(true).build()
            )
            .addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.ic_lock_idle_alarm,
                    "Snooze ${DEFAULT_TASK_SNOOZE_MINUTES}m",
                    snoozePendingIntent
                ).build()
            )

        if (safeLeadPhone != null) {
            builder.addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_call,
                    "Call Lead",
                    buildCallLeadPendingIntent(safeLeadPhone, actionRequestCode(CrmReminderType.TASK, task.id, 3))
                ).setAuthenticationRequired(true).build()
            )
        }

        postSafely(notificationId, builder.build())
    }

    /**
     * Posts per-item grouped notifications for newly synced remote tasks so consecutive
     * sync batches never overwrite unread notifications from earlier syncs.
     */
    fun showNewTaskAssignments(
        tasks: List<LeadTaskEntity>,
        leadsById: Map<Long, LeadMasterEntity>
    ) {
        if (tasks.isEmpty() || !canPostNotifications()) return

        val publicVersion = buildPublicVersion(
            channelId = CallVaultApp.TASK_REMINDERS_CHANNEL_ID,
            title = "New CRM Task Assigned",
            text = "Unlock device to view assigned tasks"
        )

        tasks.take(MAX_INDIVIDUAL_ASSIGNMENTS_PER_BATCH).forEach { task ->
            val leadName = leadsById[task.leadId]?.leadName?.trim()?.takeIf { it.isNotBlank() }
                ?: "Lead #${task.leadId}"
            val dueLabel = formatLocalDateTime(task.dueAt)
            val detail = buildString {
                append(leadName)
                task.secondaryTitle()?.let { append(" • $it") }
                append(" • Due $dueLabel")
            }
            val notifId = newAssignmentNotificationId(CrmReminderType.TASK, task.id)
            val openPendingIntent = buildDeepLinkPendingIntent(
                uri = "allset://crm/tasks/${task.id}",
                requestCode = notifId
            )
            val builder = NotificationCompat.Builder(context, CallVaultApp.TASK_REMINDERS_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("New Task Assigned • ${task.displayTaskType()}")
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setGroup(GROUP_NEW_TASKS)
                .setAutoCancel(true)
                .setContentIntent(openPendingIntent)
            postSafely(notifId, builder.build())
        }

        val activeTaskGroupCount = countActiveNotificationsInGroup(GROUP_NEW_TASKS)
        if (activeTaskGroupCount > 1 || tasks.size > 1) {
            val summaryText = if (tasks.size > MAX_INDIVIDUAL_ASSIGNMENTS_PER_BATCH) {
                "${tasks.size} new tasks assigned"
            } else {
                "Tap to review your newly assigned CRM tasks"
            }
            val openListIntent = buildDeepLinkPendingIntent(
                uri = "allset://crm/tasks",
                requestCode = NOTIFICATION_ID_NEW_TASKS_SUMMARY
            )
            val summaryBuilder = NotificationCompat.Builder(context, CallVaultApp.TASK_REMINDERS_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("New CRM Tasks")
                .setContentText(summaryText)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setGroup(GROUP_NEW_TASKS)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(openListIntent)
            postSafely(NOTIFICATION_ID_NEW_TASKS_SUMMARY, summaryBuilder.build())
        }
    }

    /**
     * Posts per-item grouped notifications for newly synced remote meetings so consecutive
     * sync batches never overwrite unread notifications from earlier syncs.
     */
    fun showNewMeetingAssignments(
        meetings: List<LeadConsultationEntity>,
        leadsById: Map<Long, LeadMasterEntity>
    ) {
        if (meetings.isEmpty() || !canPostNotifications()) return

        val publicVersion = buildPublicVersion(
            channelId = CallVaultApp.MEETING_REMINDERS_CHANNEL_ID,
            title = "New CRM Meeting Scheduled",
            text = "Unlock device to view scheduled meetings"
        )

        meetings.take(MAX_INDIVIDUAL_ASSIGNMENTS_PER_BATCH).forEach { meeting ->
            val leadName = leadsById[meeting.leadId]?.leadName?.trim()?.takeIf { it.isNotBlank() }
                ?: "Lead #${meeting.leadId}"
            val timeLabel = formatLocalDateTime(meeting.scheduledAt)
            val detail = "${formatModeLabel(meeting.mode)} Consultation • $timeLabel (${meeting.durationMinutes}m)"
            val notifId = newAssignmentNotificationId(CrmReminderType.MEETING, meeting.id)
            val openPendingIntent = buildDeepLinkPendingIntent(
                uri = "allset://crm/meetings/${meeting.id}",
                requestCode = notifId
            )
            val builder = NotificationCompat.Builder(context, CallVaultApp.MEETING_REMINDERS_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("New Meeting Scheduled • $leadName")
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setGroup(GROUP_NEW_MEETINGS)
                .setAutoCancel(true)
                .setContentIntent(openPendingIntent)
            postSafely(notifId, builder.build())
        }

        val activeMeetingGroupCount = countActiveNotificationsInGroup(GROUP_NEW_MEETINGS)
        if (activeMeetingGroupCount > 1 || meetings.size > 1) {
            val summaryText = if (meetings.size > MAX_INDIVIDUAL_ASSIGNMENTS_PER_BATCH) {
                "${meetings.size} new meetings scheduled"
            } else {
                "Tap to review your newly scheduled meetings"
            }
            val openListIntent = buildDeepLinkPendingIntent(
                uri = "allset://crm/meetings",
                requestCode = NOTIFICATION_ID_NEW_MEETINGS_SUMMARY
            )
            val summaryBuilder = NotificationCompat.Builder(context, CallVaultApp.MEETING_REMINDERS_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("New CRM Meetings")
                .setContentText(summaryText)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setGroup(GROUP_NEW_MEETINGS)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(openListIntent)
            postSafely(NOTIFICATION_ID_NEW_MEETINGS_SUMMARY, summaryBuilder.build())
        }
    }

    fun cancelItemNotification(type: CrmReminderType, entityId: Long) {
        notificationManager?.cancel(notificationIdFor(type, entityId))
        notificationManager?.cancel(newAssignmentNotificationId(type, entityId))
    }

    /**
     * Cancels every active notification posted on the Meeting Reminders or Task Reminders
     * channels (including reminders, snoozes, and grouped new-assignment notifications).
     */
    fun cancelAllCrmNotifications() {
        val manager = notificationManager ?: return
        runCatching {
            manager.activeNotifications
                .filter { sbn ->
                    val ch = sbn.notification.channelId
                    ch == CallVaultApp.MEETING_REMINDERS_CHANNEL_ID ||
                        ch == CallVaultApp.TASK_REMINDERS_CHANNEL_ID
                }
                .forEach { sbn ->
                    if (sbn.tag != null) {
                        manager.cancel(sbn.tag, sbn.id)
                    } else {
                        manager.cancel(sbn.id)
                    }
                }
        }
        manager.cancel(NOTIFICATION_ID_NEW_TASKS_SUMMARY)
        manager.cancel(NOTIFICATION_ID_NEW_MEETINGS_SUMMARY)
    }

    private fun countActiveNotificationsInGroup(groupKey: String): Int {
        return runCatching {
            notificationManager?.activeNotifications?.count { sbn ->
                sbn.notification.group == groupKey &&
                    (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            } ?: 0
        }.getOrDefault(0)
    }

    private fun buildPublicVersion(channelId: String, title: String, text: String): Notification {
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun buildDeepLinkPendingIntent(uri: String, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCallLeadPendingIntent(sanitizedPhone: String, requestCode: Int): PendingIntent {
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", sanitizedPhone, null)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            dialIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun postSafely(notificationId: Int, notification: Notification) {
        try {
            notificationManager?.notify(notificationId, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "POST_NOTIFICATIONS denied while posting notification #$notificationId: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed posting CRM notification #$notificationId: ${e.message}")
        }
    }

    private fun formatLocalDateTime(iso: String): String {
        val millis = CrmReminderPlanner.parseIsoEpochMillis(iso)
            ?: return iso.take(16).replace("T", " ").ifBlank { "Scheduled" }
        val localDateTime = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        return localDateTime.format(LOCAL_TIME_FORMATTER)
    }

    private fun formatModeLabel(rawMode: String): String {
        return rawMode.trim()
            .split("_", "-", " ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
            .ifBlank { "Client" }
    }

    companion object {
        private const val TAG = "CrmReminderNotifMgr"
        const val DEFAULT_MEETING_SNOOZE_MINUTES = 10
        const val DEFAULT_TASK_SNOOZE_MINUTES = 15

        private const val MAX_INDIVIDUAL_ASSIGNMENTS_PER_BATCH = 5
        private const val GROUP_NEW_TASKS = "com.example.callog.GROUP_NEW_CRM_TASKS"
        private const val GROUP_NEW_MEETINGS = "com.example.callog.GROUP_NEW_CRM_MEETINGS"

        private const val NOTIFICATION_ID_NEW_MEETINGS_SUMMARY = 0x5000_0001
        private const val NOTIFICATION_ID_NEW_TASKS_SUMMARY = 0x5000_0002

        private val LOCAL_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("EEE, dd MMM • hh:mm a", Locale.getDefault())

        private fun foldedEntityId(entityId: Long): Int =
            ((entityId xor (entityId ushr 32)).toInt() and 0x0FFF_FFFF)

        /**
         * Collision-free 28-bit partitioned notification IDs per reminder type:
         * - MEETING reminder: 0x1000_0000..0x1FFF_FFFF
         * - TASK reminder:    0x2000_0000..0x2FFF_FFFF
         */
        fun notificationIdFor(type: CrmReminderType, entityId: Long): Int {
            val folded = foldedEntityId(entityId)
            return when (type) {
                CrmReminderType.MEETING -> 0x1000_0000 or folded
                CrmReminderType.TASK -> 0x2000_0000 or folded
            }
        }

        /**
         * Collision-free 28-bit partitioned notification IDs for remote assignment alerts:
         * - NEW MEETING assignment: 0x3000_0000..0x3FFF_FFFF
         * - NEW TASK assignment:    0x4000_0000..0x4FFF_FFFF
         */
        fun newAssignmentNotificationId(type: CrmReminderType, entityId: Long): Int {
            val folded = foldedEntityId(entityId)
            return when (type) {
                CrmReminderType.MEETING -> 0x3000_0000 or folded
                CrmReminderType.TASK -> 0x4000_0000 or folded
            }
        }

        private fun actionRequestCode(type: CrmReminderType, entityId: Long, actionIndex: Int): Int {
            val hash = "${type.name}:$entityId:ACT:$actionIndex".hashCode() and 0x7FFFFFFF
            return 300_000 + (hash % 1_500_000_000)
        }
    }
}
