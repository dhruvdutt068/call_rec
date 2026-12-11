package com.example.callog.call

import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadStageEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.data.local.entity.NextActionEntity
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.service.PostCallTriggerGate
import com.example.callog.presentation.call.CallOutcome
import com.example.callog.presentation.call.PostCallWrapUpRequest
import com.example.callog.presentation.call.buildPostCallWrapUpChanges
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.LeadMasterDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PostCallCrmFlowTest {

    @Test
    fun triggerGate_deduplicatesSameCallWithinWindow() {
        val gate = PostCallTriggerGate(dedupWindowMs = 8_000L)
        gate.markCallActivity(1_000L)

        assertTrue(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 2_000L,
                requireRecentCallActivity = false
            )
        )
        // Duplicate native IDLE signal 1s later for same caller must be suppressed
        assertFalse(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 3_000L,
                requireRecentCallActivity = true
            )
        )
        // New call with same caller after dedup window should trigger again
        assertTrue(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 11_000L,
                requireRecentCallActivity = true
            )
        )
    }

    @Test
    fun triggerGate_suppressesWhenDisabledOrNoRecentCallActivity() {
        val gate = PostCallTriggerGate()

        // Spurious IDLE without preceding call activity
        assertFalse(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 5_000L,
                requireRecentCallActivity = true
            )
        )

        gate.markCallActivity(4_000L)
        // Disabled in Settings
        assertFalse(
            gate.shouldTrigger(
                enabled = false,
                normalizedPhone = "9876543210",
                nowMs = 5_000L,
                requireRecentCallActivity = true
            )
        )
    }

    @Test
    fun triggerGate_deduplicatesByCallLogId() {
        val gate = PostCallTriggerGate(dedupWindowMs = 8_000L)
        gate.markCallActivity(1_000L)

        assertTrue(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 2_000L,
                requireRecentCallActivity = true,
                callLogId = 777L
            )
        )
        // Even after dedup window expires, same system CallLog ID must not re-trigger
        assertFalse(
            gate.shouldTrigger(
                enabled = true,
                normalizedPhone = "9876543210",
                nowMs = 20_000L,
                requireRecentCallActivity = true,
                callLogId = 777L
            )
        )
    }

    @Test
    fun buildPostCallWrapUpChanges_combinesOutcomeNotesLeadDiffsAndFollowUpTask() {
        val lookups = CrmLookups(
            stages = listOf(
                LeadStageEntity(id = 1L, name = "Initial Contact"),
                LeadStageEntity(id = 2L, name = "Qualified")
            ),
            statuses = listOf(
                LeadStatusEntity(id = 10L, name = "Open"),
                LeadStatusEntity(id = 20L, name = "Hot")
            ),
            nextActions = listOf(
                NextActionEntity(id = 100L, name = "Schedule Site Visit")
            )
        )
        val lead = LeadMasterEntity(
            id = 55L,
            leadName = "Rohan Shah",
            fkLeadStage = 1L,
            fkLeadStatus = 10L,
            fkNextAction = null,
            requirementCaptured = false,
            optionsShared = false,
            visitStatus = false
        )
        val profile = LeadMasterProfile(
            lead = lead,
            stageName = "Initial Contact",
            statusName = "Open"
        )
        val draft = LeadMasterDraft.fromLead(lead).copy(
            stageId = 2L,
            statusId = 20L,
            requirementCaptured = true,
            nextActionId = 100L
        )
        val request = PostCallWrapUpRequest(
            outcome = CallOutcome.FOLLOW_UP,
            notes = "Interested in 3 BHK Science City",
            followUpDays = 3,
            followUpTaskTitle = "Send brochure & confirm visit",
            leadMasterDraft = draft
        )

        val changes = buildPostCallWrapUpChanges(
            request = request,
            profile = profile,
            legacyLead = null,
            lookups = lookups
        )

        assertEquals(
            listOf(
                CrmFieldChange("Call Outcome", newValue = "Follow-up Required"),
                CrmFieldChange("Interaction / CRM Note", newValue = "Interested in 3 BHK Science City"),
                CrmFieldChange("Pipeline Stage", "Initial Contact", "Qualified"),
                CrmFieldChange("CRM Status", "Open", "Hot"),
                CrmFieldChange("Req Captured", "No", "Yes"),
                CrmFieldChange("Next Action", "None", "Schedule Site Visit"),
                CrmFieldChange("Follow-Up Task", newValue = "In 3 Days — Send brochure & confirm visit")
            ),
            changes
        )
    }
}
