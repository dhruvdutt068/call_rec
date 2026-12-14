package com.example.callog.core.config

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class CrmNotificationSettings(
    val meetingRemindersEnabled: Boolean = true,
    val taskRemindersEnabled: Boolean = true,
    val newAssignmentAlertsEnabled: Boolean = true,
    val leadTimeMinutes: Int = DEFAULT_LEAD_TIME_MINUTES
) {
    val anyReminderEnabled: Boolean
        get() = meetingRemindersEnabled || taskRemindersEnabled

    companion object {
        const val DEFAULT_LEAD_TIME_MINUTES = 15
        val ALLOWED_LEAD_TIME_MINUTES = listOf(5, 10, 15, 30, 60)

        fun normalizeLeadTime(minutes: Int): Int {
            return if (minutes in ALLOWED_LEAD_TIME_MINUTES) {
                minutes
            } else {
                DEFAULT_LEAD_TIME_MINUTES
            }
        }
    }
}

/**
 * Persists user preferences for CRM Meeting & Task notifications and reminder timing.
 */
@Singleton
class CrmNotificationPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settingsFlow = MutableStateFlow(readSettings())
    val settingsFlow: StateFlow<CrmNotificationSettings> = _settingsFlow.asStateFlow()

    fun getSettings(): CrmNotificationSettings = readSettings()

    fun setMeetingRemindersEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MEETING_REMINDERS_ENABLED, enabled).apply()
        _settingsFlow.value = readSettings()
    }

    fun setTaskRemindersEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TASK_REMINDERS_ENABLED, enabled).apply()
        _settingsFlow.value = readSettings()
    }

    fun setNewAssignmentAlertsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NEW_ASSIGNMENT_ALERTS_ENABLED, enabled).apply()
        _settingsFlow.value = readSettings()
    }

    fun setLeadTimeMinutes(minutes: Int) {
        val safeMinutes = CrmNotificationSettings.normalizeLeadTime(minutes)
        prefs.edit().putInt(KEY_REMINDER_LEAD_TIME_MINUTES, safeMinutes).apply()
        _settingsFlow.value = readSettings()
    }

    private fun readSettings(): CrmNotificationSettings {
        return CrmNotificationSettings(
            meetingRemindersEnabled = prefs.getBoolean(KEY_MEETING_REMINDERS_ENABLED, true),
            taskRemindersEnabled = prefs.getBoolean(KEY_TASK_REMINDERS_ENABLED, true),
            newAssignmentAlertsEnabled = prefs.getBoolean(KEY_NEW_ASSIGNMENT_ALERTS_ENABLED, true),
            leadTimeMinutes = CrmNotificationSettings.normalizeLeadTime(
                prefs.getInt(KEY_REMINDER_LEAD_TIME_MINUTES, CrmNotificationSettings.DEFAULT_LEAD_TIME_MINUTES)
            )
        )
    }

    companion object {
        private const val PREFS_NAME = "app_prefs"
        private const val KEY_MEETING_REMINDERS_ENABLED = "crm_meeting_reminders_enabled"
        private const val KEY_TASK_REMINDERS_ENABLED = "crm_task_reminders_enabled"
        private const val KEY_NEW_ASSIGNMENT_ALERTS_ENABLED = "crm_new_assignment_alerts_enabled"
        private const val KEY_REMINDER_LEAD_TIME_MINUTES = "crm_reminder_lead_time_minutes"
    }
}
