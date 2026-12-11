package com.example.callog.lead

import com.example.callog.data.local.entity.LeadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadTaskVisibilityAndTypeTest {

    private val userA = "11111111-1111-1111-1111-111111111111"
    private val userB = "22222222-2222-2222-2222-222222222222"

    private fun sampleTask(
        id: Long = 1L,
        taskType: String = "call",
        title: String = "",
        fkAssignee: String? = userA
    ) = LeadTaskEntity(
        id = id,
        leadId = 100L,
        taskType = taskType,
        title = title,
        fkAssignee = fkAssignee,
        dueAt = "2026-12-12T10:00:00.000Z"
    )

    @Test
    fun formatTaskTypeLabel_formatsStandardAndCustomTypesCleanly() {
        assertEquals("Call", LeadTaskEntity.formatTaskTypeLabel("call"))
        assertEquals("WhatsApp", LeadTaskEntity.formatTaskTypeLabel("whatsapp"))
        assertEquals("WhatsApp", LeadTaskEntity.formatTaskTypeLabel("WA"))
        assertEquals("Site Visit", LeadTaskEntity.formatTaskTypeLabel("visit"))
        assertEquals("Site Visit", LeadTaskEntity.formatTaskTypeLabel("site_visit"))
        assertEquals("Follow-up", LeadTaskEntity.formatTaskTypeLabel("followup"))
        assertEquals("Follow-up", LeadTaskEntity.formatTaskTypeLabel("follow_up"))
        assertEquals("First Call", LeadTaskEntity.formatTaskTypeLabel("first_call"))
        assertEquals("Property Shortlist", LeadTaskEntity.formatTaskTypeLabel("property_shortlist"))
        assertEquals("Task", LeadTaskEntity.formatTaskTypeLabel("   "))
    }

    @Test
    fun secondaryTitle_omitsRedundantOrBlankTitles() {
        assertNull(sampleTask(taskType = "call", title = "").secondaryTitle())
        assertNull(sampleTask(taskType = "call", title = "   ").secondaryTitle())
        assertNull(sampleTask(taskType = "call", title = "Call").secondaryTitle())
        assertNull(sampleTask(taskType = "site_visit", title = "Site Visit").secondaryTitle())
        assertNull(sampleTask(taskType = "site_visit", title = "site_visit").secondaryTitle())
        assertEquals(
            "Discuss 3BHK shortlist",
            sampleTask(taskType = "call", title = "  Discuss 3BHK shortlist  ").secondaryTitle()
        )
    }

    @Test
    fun isAssignedTo_strictlyMatchesFkAssigneeOnly() {
        val ownedTask = sampleTask(id = 1L, fkAssignee = userA)
        val upperCaseOwnedTask = sampleTask(id = 2L, fkAssignee = userA.uppercase())
        val otherUserTask = sampleTask(id = 3L, fkAssignee = userB)
        val unassignedTask = sampleTask(id = 4L, fkAssignee = null)
        val blankAssigneeTask = sampleTask(id = 5L, fkAssignee = "   ")

        assertTrue(ownedTask.isAssignedTo(userA))
        assertTrue(upperCaseOwnedTask.isAssignedTo(userA))
        assertFalse("Task assigned to another user must not match", otherUserTask.isAssignedTo(userA))
        assertFalse("Unassigned task must not match", unassignedTask.isAssignedTo(userA))
        assertFalse("Blank assignee task must not match", blankAssigneeTask.isAssignedTo(userA))
        assertFalse("Null current user must never match any task", ownedTask.isAssignedTo(null))
        assertFalse("Blank current user must never match any task", ownedTask.isAssignedTo("  "))
    }
}
