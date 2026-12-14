package com.example.callog.notification

import com.example.callog.core.config.CrmNotificationSettings
import com.example.callog.core.notification.CrmAlarmKey
import com.example.callog.core.notification.CrmReminderNotificationManager
import com.example.callog.core.notification.CrmReminderPlanner
import com.example.callog.core.notification.CrmReminderSlot
import com.example.callog.core.notification.CrmReminderType
import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CrmReminderPlannerTest {

    private val userA = "11111111-1111-1111-1111-111111111111"
    private val userB = "22222222-2222-2222-2222-222222222222"

    private fun sampleLead(
        id: Long = 100L,
        salesOwner: String? = userA,
        presalesOwner: String? = null
    ) = LeadMasterEntity(
        id = id,
        leadName = "Aarav Sharma",
        leadMobile = 9876543210.0,
        fkSalesOwner = salesOwner,
        fkPresalesOwner = presalesOwner
    )

    private fun sampleTask(
        id: Long = 10L,
        leadId: Long = 100L,
        assignee: String? = userA,
        dueAt: String = "2026-12-15T10:00:00.000Z",
        status: String = "pending",
        isLocalOnly: Boolean = false
    ) = LeadTaskEntity(
        id = id,
        leadId = leadId,
        taskType = "call",
        title = "Follow up on brochure",
        fkAssignee = assignee,
        dueAt = dueAt,
        status = status,
        isLocalOnly = isLocalOnly
    )

    private fun sampleMeeting(
        id: Long = 20L,
        leadId: Long = 100L,
        consultant: String? = userA,
        scheduledAt: String = "2026-12-15T11:00:00.000Z",
        status: String = "scheduled",
        isLocalOnly: Boolean = false
    ) = LeadConsultationEntity(
        id = id,
        leadId = leadId,
        scheduledAt = scheduledAt,
        durationMinutes = 30,
        mode = "office",
        location = "Main Office",
        status = status,
        fkConsultant = consultant,
        isLocalOnly = isLocalOnly
    )

    @Test
    fun parseIsoEpochMillis_handlesUtcOffsetsFractionalAndInvalidFormats() {
        val expected = Instant.parse("2026-12-15T10:00:00Z").toEpochMilli()

        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15T10:00:00.000Z"))
        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15T10:00:00Z"))
        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15T10:00:00+00:00"))
        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15T15:30:00+05:30"))
        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15 10:00:00+00"))
        assertEquals(expected, CrmReminderPlanner.parseIsoEpochMillis("2026-12-15 10:00:00"))

        assertNull(CrmReminderPlanner.parseIsoEpochMillis(null))
        assertNull(CrmReminderPlanner.parseIsoEpochMillis(""))
        assertNull(CrmReminderPlanner.parseIsoEpochMillis("not-a-timestamp"))
    }

    @Test
    fun isEligibleTask_matchesOnlyPendingTasksAssignedToCurrentUser() {
        assertTrue(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = userA, status = "pending"), userA))
        assertTrue(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = userA.uppercase(), status = "pending"), userA))
        assertFalse(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = userA, status = "completed"), userA))
        assertFalse(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = userA, status = "done"), userA))
        assertFalse(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = userB, status = "pending"), userA))
        assertFalse(CrmReminderPlanner.isEligibleTask(sampleTask(assignee = null, status = "pending"), userA))
    }

    @Test
    fun isEligibleMeeting_matchesConsultantOrLeadOwnerAndExcludesOtherTeamMeetings() {
        val ownedLead = sampleLead(id = 100L, salesOwner = userA, presalesOwner = null)
        val presalesLead = sampleLead(id = 101L, salesOwner = userB, presalesOwner = userA)
        val otherLead = sampleLead(id = 102L, salesOwner = userB, presalesOwner = userB)

        // Explicit consultant match even when lead is owned by another rep or absent from local cache
        assertTrue(
            CrmReminderPlanner.isEligibleMeeting(
                sampleMeeting(leadId = 102L, consultant = userA, status = "scheduled"),
                otherLead,
                userA
            )
        )
        assertTrue(
            CrmReminderPlanner.isEligibleMeeting(
                sampleMeeting(leadId = 999L, consultant = userA, status = "scheduled"),
                null,
                userA
            )
        )
        // Sales owner match (consultant unassigned)
        assertTrue(
            CrmReminderPlanner.isEligibleMeeting(
                sampleMeeting(leadId = 100L, consultant = null, status = "scheduled"),
                ownedLead,
                userA
            )
        )
        // Presales owner match
        assertTrue(
            CrmReminderPlanner.isEligibleMeeting(
                sampleMeeting(leadId = 101L, consultant = userB, status = "scheduled"),
                presalesLead,
                userA
            )
        )
        // Team meeting for another rep -> excluded (even for admins)
        assertFalse(
            CrmReminderPlanner.isEligibleMeeting(
                sampleMeeting(leadId = 102L, consultant = userB, status = "scheduled"),
                otherLead,
                userA
            )
        )
        // Non-scheduled statuses excluded
        assertFalse(CrmReminderPlanner.isEligibleMeeting(sampleMeeting(status = "completed"), ownedLead, userA))
        assertFalse(CrmReminderPlanner.isEligibleMeeting(sampleMeeting(status = "cancelled"), ownedLead, userA))
        assertFalse(CrmReminderPlanner.isEligibleMeeting(sampleMeeting(status = "no_show"), ownedLead, userA))
    }

    @Test
    fun planAlarms_generatesPreAlertAndAtTimeAndSkipsPastSlots() {
        val now = Instant.parse("2026-12-15T09:50:00Z").toEpochMilli()
        val leads = mapOf(100L to sampleLead(id = 100L, salesOwner = userA))

        val soonTask = sampleTask(id = 10L, dueAt = "2026-12-15T10:00:00Z")
        val futureTask = sampleTask(id = 11L, dueAt = "2026-12-15T10:50:00Z")
        val pastTask = sampleTask(id = 12L, dueAt = "2026-12-15T09:00:00Z")
        val futureMeeting = sampleMeeting(id = 20L, scheduledAt = "2026-12-15T11:00:00Z")

        val planned = CrmReminderPlanner.planAlarms(
            tasks = listOf(soonTask, futureTask, pastTask),
            meetings = listOf(futureMeeting),
            leadsById = leads,
            currentUserId = userA,
            settings = CrmNotificationSettings(
                meetingRemindersEnabled = true,
                taskRemindersEnabled = true,
                leadTimeMinutes = 15
            ),
            nowMillis = now
        )

        val keys = planned.map { it.key }
        assertEquals(
            listOf(
                CrmAlarmKey(CrmReminderType.TASK, 10L, CrmReminderSlot.AT_TIME),
                CrmAlarmKey(CrmReminderType.TASK, 11L, CrmReminderSlot.PRE_ALERT),
                CrmAlarmKey(CrmReminderType.MEETING, 20L, CrmReminderSlot.PRE_ALERT),
                CrmAlarmKey(CrmReminderType.TASK, 11L, CrmReminderSlot.AT_TIME),
                CrmAlarmKey(CrmReminderType.MEETING, 20L, CrmReminderSlot.AT_TIME)
            ),
            keys
        )

        val meetingPre = planned.first { it.key == CrmAlarmKey(CrmReminderType.MEETING, 20L, CrmReminderSlot.PRE_ALERT) }
        assertEquals(Instant.parse("2026-12-15T10:45:00Z").toEpochMilli(), meetingPre.triggerAtMillis)
    }

    @Test
    fun planAlarms_enforcesRollingHorizonAndMaxAlarmQuotaCap() {
        val now = Instant.parse("2026-12-15T09:00:00Z").toEpochMilli()
        val leads = mapOf(100L to sampleLead(id = 100L, salesOwner = userA))

        // 80 tasks within 14 days (= 160 alarms) + 1 far-future task 30 days out (beyond 14d horizon)
        val withinHorizonTasks = (1L..80L).map { idx ->
            val dueIso = Instant.ofEpochMilli(now + idx * 3_600_000L).toString()
            sampleTask(id = idx, dueAt = dueIso)
        }
        val farFutureTask = sampleTask(
            id = 999L,
            dueAt = Instant.ofEpochMilli(now + 30L * 24L * 3_600_000L).toString()
        )

        val planned = CrmReminderPlanner.planAlarms(
            tasks = withinHorizonTasks + farFutureTask,
            meetings = emptyList(),
            leadsById = leads,
            currentUserId = userA,
            settings = CrmNotificationSettings(leadTimeMinutes = 15),
            nowMillis = now
        )

        assertEquals(CrmReminderPlanner.MAX_SCHEDULED_ALARMS, planned.size)
        assertFalse(planned.any { it.key.entityId == 999L })
        // Nearest alarms are prioritized first
        assertTrue(planned.zipWithNext().all { (a, b) -> a.triggerAtMillis <= b.triggerAtMillis })
        assertEquals(1L, planned.first().key.entityId)
    }

    @Test
    fun planAlarms_respectsDisabledSettingsAndCustomLeadTime() {
        val now = Instant.parse("2026-12-15T09:00:00Z").toEpochMilli()
        val leads = mapOf(100L to sampleLead(id = 100L, salesOwner = userA))

        val planned = CrmReminderPlanner.planAlarms(
            tasks = listOf(sampleTask(id = 10L, dueAt = "2026-12-15T10:00:00Z")),
            meetings = listOf(sampleMeeting(id = 20L, scheduledAt = "2026-12-15T11:00:00Z")),
            leadsById = leads,
            currentUserId = userA,
            settings = CrmNotificationSettings(
                meetingRemindersEnabled = true,
                taskRemindersEnabled = false,
                leadTimeMinutes = 30
            ),
            nowMillis = now
        )

        assertEquals(2, planned.size)
        assertTrue(planned.all { it.key.type == CrmReminderType.MEETING })
        assertEquals(Instant.parse("2026-12-15T10:30:00Z").toEpochMilli(), planned[0].triggerAtMillis)
        assertEquals(Instant.parse("2026-12-15T11:00:00Z").toEpochMilli(), planned[1].triggerAtMillis)
    }

    @Test
    fun computeNewAssignmentDiff_isolatesTaskAndMeetingBaselinesAcrossPartialSyncFailures() {
        val leads = mapOf(100L to sampleLead(id = 100L, salesOwner = userA))
        val task1 = sampleTask(id = 10L, isLocalOnly = false)
        val task2 = sampleTask(id = 11L, isLocalOnly = false)
        val localDraftTask = sampleTask(id = -500L, isLocalOnly = true)
        val meeting1 = sampleMeeting(id = 20L, isLocalOnly = false)
        val meeting2 = sampleMeeting(id = 21L, isLocalOnly = false)

        // Sync #1: Meetings succeed, Tasks FAIL transiently -> only meetings baseline should initialize
        val partialFirstSync = CrmReminderPlanner.computeNewAssignmentDiff(
            tasks = listOf(localDraftTask),
            meetings = listOf(meeting1),
            leadsById = leads,
            currentUserId = userA,
            tasksBaselineInitialized = false,
            meetingsBaselineInitialized = false,
            seenTaskIds = emptySet(),
            seenMeetingIds = emptySet(),
            tasksSyncSucceeded = false,
            meetingsSyncSucceeded = true
        )
        assertFalse(partialFirstSync.shouldRecordTasksBaseline)
        assertTrue(partialFirstSync.shouldRecordMeetingsBaseline)
        assertTrue(partialFirstSync.initializeMeetingsBaselineOnly)
        assertTrue(partialFirstSync.newTasks.isEmpty())
        assertTrue(partialFirstSync.newMeetings.isEmpty())

        // Sync #2: Now Tasks succeed for the first time (downloading task1), while meeting2 arrives remotely ->
        // Tasks silently initialize baseline (NO flood for task1), while meeting2 alerts!
        val secondSync = CrmReminderPlanner.computeNewAssignmentDiff(
            tasks = listOf(task1, localDraftTask),
            meetings = listOf(meeting1, meeting2),
            leadsById = leads,
            currentUserId = userA,
            tasksBaselineInitialized = false,
            meetingsBaselineInitialized = true,
            seenTaskIds = emptySet(),
            seenMeetingIds = partialFirstSync.eligibleRemoteMeetingIds,
            tasksSyncSucceeded = true,
            meetingsSyncSucceeded = true
        )
        assertTrue(secondSync.shouldRecordTasksBaseline)
        assertTrue(secondSync.initializeTasksBaselineOnly)
        assertTrue(secondSync.newTasks.isEmpty())
        assertEquals(setOf(10L), secondSync.eligibleRemoteTaskIds)
        assertEquals(listOf(meeting2), secondSync.newMeetings)

        // Sync #3: task2 arrives remotely -> now alerts cleanly
        val thirdSync = CrmReminderPlanner.computeNewAssignmentDiff(
            tasks = listOf(task1, task2),
            meetings = listOf(meeting1, meeting2),
            leadsById = leads,
            currentUserId = userA,
            tasksBaselineInitialized = true,
            meetingsBaselineInitialized = true,
            seenTaskIds = secondSync.eligibleRemoteTaskIds,
            seenMeetingIds = secondSync.eligibleRemoteMeetingIds,
            tasksSyncSucceeded = true,
            meetingsSyncSucceeded = true
        )
        assertFalse(thirdSync.initializeTasksBaselineOnly)
        assertEquals(listOf(task2), thirdSync.newTasks)
        assertTrue(thirdSync.newMeetings.isEmpty())
    }

    @Test
    fun sanitizeDialPhone_allowsValidPhonesAndBlocksUssdOrFragmentInjection() {
        assertEquals("+919876543210", CrmReminderPlanner.sanitizeDialPhone("+91 98765-43210"))
        assertEquals("9876543210", CrmReminderPlanner.sanitizeDialPhone("(987) 654-3210"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("*#06#"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("+919876543210#123"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("9876543210,1234"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("9876543210;999"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("12"))
        assertNull(CrmReminderPlanner.sanitizeDialPhone("   "))
        assertNull(CrmReminderPlanner.sanitizeDialPhone(null))
    }

    @Test
    fun dynamicReminderTitles_reflectActualRemainingAndOverdueTimeForDelayedAlarms() {
        val eventMillis = Instant.parse("2026-12-15T11:00:00Z").toEpochMilli()

        // Fired on time 15m before
        assertEquals(
            "Meeting in 15m • Aarav",
            CrmReminderPlanner.formatMeetingReminderTitle("Aarav", CrmReminderSlot.PRE_ALERT, eventMillis, eventMillis - 15 * 60_000L)
        )
        // Doze-delayed PRE_ALERT firing 3m before start -> does NOT say "15m"!
        assertEquals(
            "Meeting in 3m • Aarav",
            CrmReminderPlanner.formatMeetingReminderTitle("Aarav", CrmReminderSlot.PRE_ALERT, eventMillis, eventMillis - 3 * 60_000L)
        )
        // At start time (within +/- 60s)
        assertEquals(
            "Meeting Starting Now • Aarav",
            CrmReminderPlanner.formatMeetingReminderTitle("Aarav", CrmReminderSlot.AT_TIME, eventMillis, eventMillis + 20_000L)
        )
        // Doze-delayed past start time
        assertEquals(
            "Meeting Started 4m ago • Aarav",
            CrmReminderPlanner.formatMeetingReminderTitle("Aarav", CrmReminderSlot.AT_TIME, eventMillis, eventMillis + 4 * 60_000L + 10_000L)
        )
        // Snooze title
        assertEquals(
            "Meeting Reminder • Aarav",
            CrmReminderPlanner.formatMeetingReminderTitle("Aarav", CrmReminderSlot.SNOOZE, eventMillis, eventMillis + 10 * 60_000L)
        )

        // Task titles
        assertEquals(
            "Call due in 5m",
            CrmReminderPlanner.formatTaskReminderTitle("Call", CrmReminderSlot.PRE_ALERT, eventMillis, eventMillis - 5 * 60_000L)
        )
        assertEquals(
            "Call due now",
            CrmReminderPlanner.formatTaskReminderTitle("Call", CrmReminderSlot.AT_TIME, eventMillis, eventMillis)
        )
        assertEquals(
            "Call overdue by 7m",
            CrmReminderPlanner.formatTaskReminderTitle("Call", CrmReminderSlot.AT_TIME, eventMillis, eventMillis + 7 * 60_000L)
        )
    }

    @Test
    fun notificationIds_arePartitionedAndCollisionFreeAcrossTypesAndIds() {
        val meetingIds = (1L..1000L).map { CrmReminderNotificationManager.notificationIdFor(CrmReminderType.MEETING, it) }.toSet()
        val taskIds = (1L..1000L).map { CrmReminderNotificationManager.notificationIdFor(CrmReminderType.TASK, it) }.toSet()
        val newMeetingIds = (1L..1000L).map { CrmReminderNotificationManager.newAssignmentNotificationId(CrmReminderType.MEETING, it) }.toSet()
        val newTaskIds = (1L..1000L).map { CrmReminderNotificationManager.newAssignmentNotificationId(CrmReminderType.TASK, it) }.toSet()

        assertEquals(1000, meetingIds.size)
        assertEquals(1000, taskIds.size)
        assertEquals(1000, newMeetingIds.size)
        assertEquals(1000, newTaskIds.size)

        // All four domains are completely disjoint
        val combined = meetingIds + taskIds + newMeetingIds + newTaskIds
        assertEquals(4000, combined.size)
        assertTrue(combined.all { it >= 0x1000_0000 })
    }

    @Test
    fun computeStaleKeys_cancelsCompletedAndPreservesActiveSnooze() {
        val activeSnooze = CrmAlarmKey(CrmReminderType.TASK, 10L, CrmReminderSlot.SNOOZE)
        val completedTaskSnooze = CrmAlarmKey(CrmReminderType.TASK, 99L, CrmReminderSlot.SNOOZE)
        val oldMeetingPre = CrmAlarmKey(CrmReminderType.MEETING, 20L, CrmReminderSlot.PRE_ALERT)
        val activeTaskAt = CrmAlarmKey(CrmReminderType.TASK, 10L, CrmReminderSlot.AT_TIME)

        val stale = CrmReminderPlanner.computeStaleKeys(
            previouslyScheduledKeys = setOf(activeSnooze, completedTaskSnooze, oldMeetingPre, activeTaskAt),
            desiredKeys = setOf(activeTaskAt),
            eligibleTaskIds = setOf(10L),
            eligibleMeetingIds = emptySet(),
            settings = CrmNotificationSettings(meetingRemindersEnabled = true, taskRemindersEnabled = true)
        )

        assertFalse(activeSnooze in stale)
        assertFalse(activeTaskAt in stale)
        assertTrue(completedTaskSnooze in stale)
        assertTrue(oldMeetingPre in stale)
    }

    @Test
    fun alarmKey_roundTripsStorageKeyAndGeneratesDistinctPositiveRequestCodes() {
        val key1 = CrmAlarmKey(CrmReminderType.MEETING, 42L, CrmReminderSlot.PRE_ALERT)
        val key2 = CrmAlarmKey(CrmReminderType.MEETING, 42L, CrmReminderSlot.AT_TIME)
        val key3 = CrmAlarmKey(CrmReminderType.TASK, -987654321L, CrmReminderSlot.SNOOZE)

        assertEquals(key1, CrmAlarmKey.parse(key1.storageKey))
        assertEquals(key3, CrmAlarmKey.parse(key3.storageKey))
        assertNull(CrmAlarmKey.parse("INVALID:KEY"))

        assertTrue(key1.requestCode() >= 50_000)
        assertTrue(key3.requestCode() >= 50_000)
        assertNotEquals(key1.requestCode(), key2.requestCode())
        assertNotNull(key1.uniqueDataUriString)
    }
}
