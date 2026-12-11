package com.example.callog.viewmodel

import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.domain.model.DeviceContact
import com.example.callog.domain.model.DevicePhoneNumber
import com.example.callog.domain.model.Lead
import com.example.callog.domain.model.LeadMasterSummary
import com.example.callog.domain.model.LeadStatus
import com.example.callog.presentation.viewmodel.RingtoneContactMerger
import com.example.callog.presentation.viewmodel.RingtoneLeadFilter
import org.junit.Assert.*
import org.junit.Test

class CustomContactRingtonesFilterTest {

    private val statuses = listOf(
        LeadStatusEntity(id = 1L, name = "Hot", sortOrder = 1, isActive = true),
        LeadStatusEntity(id = 2L, name = "Warm", sortOrder = 2, isActive = true),
        LeadStatusEntity(id = 3L, name = "Cold", sortOrder = 3, isActive = true),
        LeadStatusEntity(id = 4L, name = "Archived", sortOrder = 4, isActive = false)
    )

    private val deviceContacts = listOf(
        DeviceContact(
            androidContactId = "10",
            displayName = "Aarav Mehta",
            phoneNumbers = listOf(DevicePhoneNumber("+91 98765 00001", "9876500001"))
        ),
        DeviceContact(
            androidContactId = "11",
            displayName = "Bhavna Patel",
            phoneNumbers = listOf(DevicePhoneNumber("+91 98765 00002", "9876500002"))
        ),
        DeviceContact(
            androidContactId = "12",
            displayName = "Charlie Local",
            phoneNumbers = listOf(DevicePhoneNumber("+91 98765 00003", "9876500003"))
        )
    )

    private val leadSummaries = listOf(
        LeadMasterSummary(
            lead = LeadMasterEntity(
                id = 101L,
                leadName = "Aarav Mehta",
                leadMobile = 919876500001.0,
                fkLeadStatus = 1L
            ),
            stageName = "Site Visit",
            statusName = "Hot"
        ),
        LeadMasterSummary(
            lead = LeadMasterEntity(
                id = 102L,
                leadName = "Deepak CRM Only",
                leadMobile = 919876500004.0,
                fkLeadStatus = 2L
            ),
            stageName = "Negotiation",
            statusName = "Warm"
        )
    )

    private val localLeads = listOf(
        Lead(id = "L1", personId = "P2", status = LeadStatus.COLD) to listOf("+91 98765 00002")
    )

    @Test
    fun mergeContactsCombinesDeviceAndCrmLeadsWithoutDuplicates() {
        val merged = RingtoneContactMerger.mergeContacts(
            deviceContacts = deviceContacts,
            leadSummaries = leadSummaries,
            localLeadsWithPhones = localLeads,
            contactRingtones = mapOf("10" to ("content://media/1" to "VIP Chime"))
        )

        assertEquals(4, merged.size)

        // Aarav matched device + CRM lead and has a custom ringtone (sorted first)
        val aarav = merged.first()
        assertEquals("Aarav Mehta", aarav.displayName)
        assertEquals("10", aarav.androidContactId)
        assertEquals(101L, aarav.leadMasterId)
        assertEquals("Hot", aarav.leadStatusName)
        assertTrue(aarav.hasCustomRingtone)
        assertEquals("VIP Chime", aarav.ringtoneTitle)

        // Bhavna enriched with local Lead status
        val bhavna = merged.first { it.displayName == "Bhavna Patel" }
        assertEquals("Cold", bhavna.leadStatusName)
        assertEquals("P2", bhavna.personId)

        // Charlie has no lead status
        val charlie = merged.first { it.displayName == "Charlie Local" }
        assertNull(charlie.leadStatusName)
        assertNull(charlie.leadMasterId)

        // Deepak is CRM-only (not yet in device contacts)
        val deepak = merged.first { it.displayName == "Deepak CRM Only" }
        assertNull(deepak.androidContactId)
        assertEquals(102L, deepak.leadMasterId)
        assertEquals("Warm", deepak.leadStatusName)
        assertEquals("LM_102", deepak.profileNavigationId)
    }

    @Test
    fun statusFilterOptionsAndFilteringRespectLeadStatusAndSearch() {
        val merged = RingtoneContactMerger.mergeContacts(
            deviceContacts = deviceContacts,
            leadSummaries = leadSummaries,
            localLeadsWithPhones = localLeads,
            contactRingtones = mapOf("10" to ("content://media/1" to "VIP Chime"))
        )

        val options = RingtoneContactMerger.buildStatusFilterOptions(merged, statuses)
        // Inactive status ("Archived") is omitted
        assertEquals(listOf("Hot", "Warm", "Cold"), options.map { it.statusName })
        assertEquals(listOf(1, 1, 1), options.map { it.count })

        // Filter by Hot status
        val hotOnly = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Status(1L, "Hot"),
            searchQuery = ""
        )
        assertEquals(listOf("Aarav Mehta"), hotOnly.map { it.displayName })

        // Filter by Warm status includes CRM-only leads
        val warmOnly = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Status(2L, "Warm"),
            searchQuery = ""
        )
        assertEquals(listOf("Deepak CRM Only"), warmOnly.map { it.displayName })

        // Filter by Cold status matches local-lead fallback by name
        val coldOnly = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Status(3L, "Cold"),
            searchQuery = ""
        )
        assertEquals(listOf("Bhavna Patel"), coldOnly.map { it.displayName })

        // Filter by HasCustomRingtone
        val customOnly = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.HasCustomRingtone,
            searchQuery = ""
        )
        assertEquals(listOf("Aarav Mehta"), customOnly.map { it.displayName })

        // Filter by Unlinked (Non-CRM)
        val unlinkedOnly = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Unlinked,
            searchQuery = ""
        )
        assertEquals(listOf("Charlie Local"), unlinkedOnly.map { it.displayName })

        // Combined Lead Status filter + search query
        val warmSearchHit = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Status(2L, "Warm"),
            searchQuery = "00004"
        )
        assertEquals(listOf("Deepak CRM Only"), warmSearchHit.map { it.displayName })

        val warmSearchMiss = RingtoneContactMerger.filterItems(
            allItems = merged,
            selectedFilter = RingtoneLeadFilter.Status(2L, "Warm"),
            searchQuery = "Aarav"
        )
        assertTrue(warmSearchMiss.isEmpty())
    }
}
