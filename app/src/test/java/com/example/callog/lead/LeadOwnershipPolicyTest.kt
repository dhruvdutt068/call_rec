package com.example.callog.lead

import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.domain.model.AuthSessionState
import com.example.callog.domain.model.LeadAccessScope
import com.example.callog.domain.model.LeadMasterSummary
import com.example.callog.domain.model.LeadOwnershipPolicy
import com.example.callog.domain.model.LeadOwnershipTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeadOwnershipPolicyTest {

    private val repAId = "11111111-1111-1111-1111-111111111111"
    private val repBId = "22222222-2222-2222-2222-222222222222"

    private val salesLeadA = LeadMasterEntity(id = 1L, leadName = "Sales Lead A", fkSalesOwner = repAId, fkPresalesOwner = null)
    private val presalesLeadA = LeadMasterEntity(id = 2L, leadName = "Presales Lead A", fkSalesOwner = null, fkPresalesOwner = repAId)
    private val dualLeadA = LeadMasterEntity(id = 3L, leadName = "Dual Lead A", fkSalesOwner = repAId, fkPresalesOwner = repAId)
    private val otherRepLead = LeadMasterEntity(id = 4L, leadName = "Rep B Lead", fkSalesOwner = repBId, fkPresalesOwner = repBId)
    private val unassignedLead = LeadMasterEntity(id = 5L, leadName = "Unassigned Lead", fkSalesOwner = null, fkPresalesOwner = null)

    @Test
    fun fullAccessRoles_resolveToAllScope_andSeeAllLeadsIncludingUnassigned() {
        val rolesList = listOf("admin", "manager", "tech", "superadmin", " ADMIN ", "Manager", "TECH")
        for (role in rolesList) {
            val auth = AuthSessionState.Authenticated(
                userId = repAId,
                email = "$role@allset.in",
                roles = listOf(role),
                isActive = true
            )
            val scope = LeadOwnershipPolicy.resolveScope(auth)
            assertEquals("Expected All scope for role '$role'", LeadAccessScope.All, scope)
            assertTrue(LeadOwnershipPolicy.isLeadVisible(salesLeadA, scope))
            assertTrue(LeadOwnershipPolicy.isLeadVisible(presalesLeadA, scope))
            assertTrue(LeadOwnershipPolicy.isLeadVisible(otherRepLead, scope))
            assertTrue(LeadOwnershipPolicy.isLeadVisible(unassignedLead, scope))
        }
    }

    @Test
    fun regularRep_resolvesToOwnedBy_andHidesNullAndOtherRepLeads() {
        val auth = AuthSessionState.Authenticated(
            userId = repAId,
            email = "rep@allset.in",
            roles = listOf("sales"),
            isActive = true
        )
        val scope = LeadOwnershipPolicy.resolveScope(auth)
        assertEquals(LeadAccessScope.OwnedBy(repAId), scope)

        assertTrue(LeadOwnershipPolicy.isLeadVisible(salesLeadA, scope))
        assertTrue(LeadOwnershipPolicy.isLeadVisible(presalesLeadA, scope))
        assertTrue(LeadOwnershipPolicy.isLeadVisible(dualLeadA, scope))
        assertFalse("Other rep's lead must be hidden", LeadOwnershipPolicy.isLeadVisible(otherRepLead, scope))
        assertFalse("Unassigned NULL lead must be hidden from regular reps", LeadOwnershipPolicy.isLeadVisible(unassignedLead, scope))
    }

    @Test
    fun uuidComparison_isCaseInsensitiveAndTrimmed() {
        val upperCaseLead = LeadMasterEntity(
            id = 99L,
            leadName = "Upper UUID Lead",
            fkSalesOwner = " ${repAId.uppercase()} ",
            fkPresalesOwner = null
        )
        val scope = LeadAccessScope.OwnedBy(repAId.lowercase())
        assertTrue(LeadOwnershipPolicy.isLeadVisible(upperCaseLead, scope))
        assertTrue(LeadOwnershipPolicy.isSalesOwner(upperCaseLead, repAId.lowercase()))
    }

    @Test
    fun unauthenticatedLoadingOrInactive_resolvesToNone_andShowsZeroLeads() {
        val inactive = AuthSessionState.Authenticated(
            userId = repAId,
            email = "inactive@allset.in",
            roles = listOf("admin"),
            isActive = false
        )
        val blankId = AuthSessionState.Authenticated(
            userId = "  ",
            email = "blank@allset.in",
            roles = listOf("sales"),
            isActive = true
        )

        for (state in listOf(AuthSessionState.Loading, AuthSessionState.Unauthenticated, inactive, blankId)) {
            val scope = LeadOwnershipPolicy.resolveScope(state)
            assertEquals(LeadAccessScope.None, scope)
            assertFalse(LeadOwnershipPolicy.isLeadVisible(salesLeadA, scope))
            assertFalse(LeadOwnershipPolicy.isLeadVisible(unassignedLead, scope))
        }
    }

    @Test
    fun filterByOwnershipTab_splitsSalesAndPresalesLeadsAccurately() {
        val summaries = listOf(salesLeadA, presalesLeadA, dualLeadA, otherRepLead, unassignedLead)
            .map { LeadMasterSummary(lead = it) }

        val allTab = LeadOwnershipPolicy.filterByOwnershipTab(summaries, LeadOwnershipTab.ALL, repAId)
        assertEquals(5, allTab.size)

        val salesTab = LeadOwnershipPolicy.filterByOwnershipTab(summaries, LeadOwnershipTab.SALES, repAId)
        assertEquals(listOf(1L, 3L), salesTab.map { it.lead.id })

        val presalesTab = LeadOwnershipPolicy.filterByOwnershipTab(summaries, LeadOwnershipTab.PRESALES, repAId)
        assertEquals(listOf(2L, 3L), presalesTab.map { it.lead.id })
    }

    @Test
    fun defaultOwnersForNewLead_assignsBasedOnRoleAndPreservesExplicitOwners() {
        val salesAuth = AuthSessionState.Authenticated(userId = repAId, email = "s@allset.in", roles = listOf("sales"))
        val presalesAuth = AuthSessionState.Authenticated(userId = repAId, email = "p@allset.in", roles = listOf("presales"))
        val bothAuth = AuthSessionState.Authenticated(userId = repAId, email = "b@allset.in", roles = listOf("sales", "presales"))

        assertEquals(repAId to null, LeadOwnershipPolicy.defaultOwnersForNewLead(salesAuth, null, null))
        assertEquals(null to repAId, LeadOwnershipPolicy.defaultOwnersForNewLead(presalesAuth, null, null))
        assertEquals(repAId to null, LeadOwnershipPolicy.defaultOwnersForNewLead(bothAuth, null, null))

        // Explicit selections are never overwritten
        assertEquals(repBId to null, LeadOwnershipPolicy.defaultOwnersForNewLead(salesAuth, repBId, null))
        assertEquals(null to repBId, LeadOwnershipPolicy.defaultOwnersForNewLead(salesAuth, null, repBId))
        assertEquals(repAId to repBId, LeadOwnershipPolicy.defaultOwnersForNewLead(presalesAuth, repAId, repBId))
    }
}
