package com.example.callog.crm

import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadStageEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.data.local.entity.NextActionEntity
import com.example.callog.data.local.entity.TeamMemberEntity
import com.example.callog.domain.model.CrmLookups
import com.example.callog.domain.model.Lead
import com.example.callog.domain.model.LeadMasterProfile
import com.example.callog.domain.model.LeadPriority
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.components.CrmFieldChange
import com.example.callog.presentation.components.LeadMasterDraft
import com.example.callog.presentation.components.LocalLeadDraft
import com.example.callog.presentation.components.buildLeadMasterDraftChanges
import com.example.callog.presentation.components.buildLocalLeadDraftChanges
import com.example.callog.presentation.components.buildOwnerChanges
import com.example.callog.presentation.components.buildRequirementChanges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrmUpdateConfirmationDraftTest {

    private val sampleLookups = CrmLookups(
        stages = listOf(
            LeadStageEntity(id = 1L, name = "Initial Contact"),
            LeadStageEntity(id = 2L, name = "Qualified"),
            LeadStageEntity(id = 3L, name = "Site Visit")
        ),
        statuses = listOf(
            LeadStatusEntity(id = 10L, name = "Open"),
            LeadStatusEntity(id = 20L, name = "Hot")
        ),
        teamMembers = listOf(
            TeamMemberEntity(id = "tm_1", name = "Aarav"),
            TeamMemberEntity(id = "tm_2", name = "Priya")
        ),
        nextActions = listOf(
            NextActionEntity(id = 100L, name = "Call Back"),
            NextActionEntity(id = 200L, name = "Share Brochure")
        )
    )

    private val baseLead = LeadMasterEntity(
        id = 42L,
        leadName = "Jagdish Patel",
        fkLeadStage = 1L,
        fkLeadStatus = 10L,
        fkPresalesOwner = "tm_1",
        fkSalesOwner = null,
        fkNextAction = 100L,
        requirementCaptured = false,
        optionsShared = false,
        visitStatus = false
    )

    private val baseProfile = LeadMasterProfile(
        lead = baseLead,
        stageName = "Initial Contact",
        statusName = "Open",
        presalesOwnerName = "Aarav",
        salesOwnerName = null,
        nextActionName = "Call Back"
    )

    @Test
    fun leadMasterDraft_unchanged_returnsEmptyChanges() {
        val draft = LeadMasterDraft.fromLead(baseLead)
        val changes = buildLeadMasterDraftChanges(baseProfile, draft, sampleLookups)
        assertTrue(changes.isEmpty())
    }

    @Test
    fun leadMasterDraft_revertedChange_returnsEmptyChanges() {
        val edited = LeadMasterDraft.fromLead(baseLead).copy(stageId = 2L, requirementCaptured = true)
        assertEquals(2, buildLeadMasterDraftChanges(baseProfile, edited, sampleLookups).size)

        val reverted = edited.copy(stageId = 1L, requirementCaptured = false)
        assertTrue(buildLeadMasterDraftChanges(baseProfile, reverted, sampleLookups).isEmpty())
    }

    @Test
    fun leadMasterDraft_multiFieldChanges_producesExactFieldDiffs() {
        val draft = LeadMasterDraft.fromLead(baseLead).copy(
            stageId = 2L,
            statusId = 20L,
            requirementCaptured = true,
            optionsShared = true,
            visitStatus = true,
            nextActionId = null
        )

        val changes = buildLeadMasterDraftChanges(baseProfile, draft, sampleLookups)

        assertEquals(
            listOf(
                CrmFieldChange("Pipeline Stage", "Initial Contact", "Qualified"),
                CrmFieldChange("CRM Status", "Open", "Hot"),
                CrmFieldChange("Req Captured", "No", "Yes"),
                CrmFieldChange("Options Shared", "No", "Yes"),
                CrmFieldChange("Site Visit Done", "No", "Yes"),
                CrmFieldChange("Next Action", "Call Back", "None")
            ),
            changes
        )
    }

    @Test
    fun localLeadDraft_detectsStatusAndPriorityChanges() {
        val lead = Lead(id = "l1", personId = "p1", status = LeadStatus.NEW, priority = LeadPriority.MEDIUM)
        val unchanged = LocalLeadDraft.fromLead(lead)
        assertTrue(buildLocalLeadDraftChanges(lead, unchanged).isEmpty())

        val updated = unchanged.copy(status = LeadStatus.HOT, priority = LeadPriority.URGENT)
        assertEquals(
            listOf(
                CrmFieldChange("Local Status", "New", "Hot"),
                CrmFieldChange("Priority", "Medium", "Urgent")
            ),
            buildLocalLeadDraftChanges(lead, updated)
        )
    }

    @Test
    fun ownerChanges_detectsAssignmentAndUnassignment() {
        assertTrue(buildOwnerChanges(baseProfile, "tm_1", null, sampleLookups).isEmpty())

        val changes = buildOwnerChanges(baseProfile, null, "tm_2", sampleLookups)
        assertEquals(
            listOf(
                CrmFieldChange("Presales Owner", "Aarav", "Unassigned"),
                CrmFieldChange("Sales Owner", "Unassigned", "Priya")
            ),
            changes
        )
    }

    @Test
    fun requirementChanges_detectsNewAndEditedRequirementsOnlyWhenModified() {
        val existing = LeadRequirementEntity(
            id = 5L,
            leadId = 42L,
            localityText = "Science City",
            bhkText = "3 BHK",
            budgetMinLakhs = 80.0,
            budgetMaxLakhs = 120.0,
            possession = "Ready to Move",
            notes = "Corner unit"
        )

        assertTrue(
            buildRequirementChanges(
                existing = existing,
                locality = "Science City",
                bhk = "3 BHK",
                minLakhs = 80.0,
                maxLakhs = 120.0,
                possession = "Ready to Move",
                notes = "Corner unit"
            ).isEmpty()
        )

        val editedChanges = buildRequirementChanges(
            existing = existing,
            locality = "Science City, Sindhu Bhavan",
            bhk = "4 BHK",
            minLakhs = 100.0,
            maxLakhs = 150.0,
            possession = "Ready to Move",
            notes = "East facing"
        )

        assertEquals(
            listOf(
                CrmFieldChange("BHK", "3 BHK", "4 BHK"),
                CrmFieldChange("Locality", "Science City", "Science City, Sindhu Bhavan"),
                CrmFieldChange("Budget", "₹80L – ₹1.2 Cr", "₹1 Cr – ₹1.5 Cr"),
                CrmFieldChange("Notes", "Corner unit", "East facing")
            ),
            editedChanges
        )
    }
}
