package com.example.callog

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.example.callog.core.diagnostics.DeveloperLogger
import com.example.callog.data.local.dao.SyncLogDao
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class CallVaultApp : Application() {

    @Inject
    lateinit var syncLogDao: SyncLogDao

    override fun onCreate() {
        super.onCreate()
        DeveloperLogger.init(syncLogDao, this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val reminderChannel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Callback Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Used for callback reminders scheduled for call history logs."
            }

            val callsChannel = NotificationChannel(
                CALLS_NOTIFICATION_CHANNEL_ID,
                "Incoming & Active Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Displays live in-call controls, caller ID, and incoming call heads-up notifications."
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val missedCallsChannel = NotificationChannel(
                MISSED_CALLS_NOTIFICATION_CHANNEL_ID,
                "Missed Calls",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies of missed incoming calls with quick call-back actions."
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val postCallChannel = NotificationChannel(
                POST_CALL_NOTIFICATION_CHANNEL_ID,
                "Post-Call CRM Wrap-Up",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Prompts reps to log call outcome, notes, and CRM lead updates after calls end."
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }

            val meetingRemindersChannel = NotificationChannel(
                MEETING_REMINDERS_CHANNEL_ID,
                "Meeting Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Upcoming consultation and meeting alerts, snoozes, and new meeting assignments."
                setShowBadge(true)
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }

            val taskRemindersChannel = NotificationChannel(
                TASK_REMINDERS_CHANNEL_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Upcoming CRM task alerts, due reminders, and new task assignments."
                setShowBadge(true)
                enableVibration(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }

            // Safe migration: remove legacy noisy notification channel if it exists
            try {
                manager.deleteNotificationChannel(LEGACY_CALLS_NOTIFICATION_CHANNEL_ID)
                DeveloperLogger.info("NOTIFICATION_CHANNEL", "Deleted legacy noisy channel $LEGACY_CALLS_NOTIFICATION_CHANNEL_ID")
            } catch (e: Exception) {
                // Ignore if legacy channel was not present
            }

            manager.createNotificationChannel(reminderChannel)
            manager.createNotificationChannel(callsChannel)
            manager.createNotificationChannel(missedCallsChannel)
            manager.createNotificationChannel(postCallChannel)
            manager.createNotificationChannel(meetingRemindersChannel)
            manager.createNotificationChannel(taskRemindersChannel)
            DeveloperLogger.info("NOTIFICATION_CHANNEL", "Configured silent incoming call notification channel $CALLS_NOTIFICATION_CHANNEL_ID")
        }
    }

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "call_vault_reminders"
        const val CALLS_NOTIFICATION_CHANNEL_ID = "callog_incoming_calls_v2"
        const val LEGACY_CALLS_NOTIFICATION_CHANNEL_ID = "callog_incoming_calls"
        const val MISSED_CALLS_NOTIFICATION_CHANNEL_ID = "callog_missed_calls"
        const val POST_CALL_NOTIFICATION_CHANNEL_ID = "callog_post_call_crm"
        const val MEETING_REMINDERS_CHANNEL_ID = "callog_meeting_reminders"
        const val TASK_REMINDERS_CHANNEL_ID = "callog_task_reminders"
    }
}
