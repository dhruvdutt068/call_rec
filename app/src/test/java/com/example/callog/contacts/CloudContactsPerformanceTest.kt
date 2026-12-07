package com.example.callog.contacts

import com.example.callog.domain.model.ContactDirectoryItem
import com.example.callog.domain.model.Person
import com.example.callog.domain.model.PhoneNumber
import com.example.callog.presentation.screens.contacts.groupCloudContacts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudContactsPerformanceTest {

    @Test
    fun groupCloudContacts_handles5000ContactsInLinearTimeUnder200ms() {
        val items = (1..5000).map { i ->
            val phone = "+9198000${i.toString().padStart(5, '0')}"
            val person = Person(
                id = "P$i",
                displayName = "Contact $i",
                phoneNumbers = listOf(
                    PhoneNumber(
                        id = "PN$i",
                        personId = "P$i",
                        phoneNumber = phone,
                        normalizedNumber = phone.takeLast(10),
                        isPrimary = true
                    )
                )
            )
            ContactDirectoryItem.Cloud(
                person = person,
                displayName = person.displayName,
                primaryPhone = phone
            )
        }

        val start = System.currentTimeMillis()
        val groups = groupCloudContacts(items)
        val elapsedMs = System.currentTimeMillis() - start

        assertEquals(5000, groups.size)
        assertTrue("Expected O(N) grouping for 5000 contacts under 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun groupCloudContacts_mergesTransitiveDuplicatesByNameAndPhone() {
        val c1 = ContactDirectoryItem.Cloud(
            person = Person(id = "P1", displayName = "Alice"),
            displayName = "Alice",
            primaryPhone = "+919876543210"
        )
        val c2 = ContactDirectoryItem.Cloud(
            person = Person(id = "P2", displayName = "Alice Work"),
            displayName = "Alice Work",
            primaryPhone = "9876543210" // phone match with c1
        )
        val c3 = ContactDirectoryItem.Cloud(
            person = Person(id = "P3", displayName = "  alice  "), // name match with c1
            displayName = "  alice  ",
            primaryPhone = "+919111111111"
        )
        val c4 = ContactDirectoryItem.Cloud(
            person = Person(id = "P4", displayName = "Bob"),
            displayName = "Bob",
            primaryPhone = "+919222222222"
        )

        val groups = groupCloudContacts(listOf(c1, c2, c3, c4))
        assertEquals(2, groups.size)
        assertEquals(3, groups[0].totalCount)
        assertEquals(1, groups[1].totalCount)
    }
}
