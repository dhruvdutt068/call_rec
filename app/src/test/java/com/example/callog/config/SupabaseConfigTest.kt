package com.example.callog.config

import com.example.callog.core.config.SupabaseDefaults
import com.example.callog.data.remote.SupabaseService
import com.example.callog.di.NetworkModule
import com.example.callog.domain.model.SupabaseConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseConfigTest {

    private val expectedUrl = "https://nmhgdhehsfcootlqwumw.supabase.co"
    private val expectedKey =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Im5taGdkaGVoc2Zjb290bHF3dW13Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODgzMjc1OTEsImV4cCI6MjEwMzkwMzU5MX0.ThJvtEr2kmmaPQIPFBy-bCJIliHVqv2m_2SS-ZR2Gm0"

    @Test
    fun supabaseDefaults_matchesSingleCentralizedProject() {
        assertEquals(expectedUrl, SupabaseDefaults.URL)
        assertEquals(expectedUrl, SupabaseDefaults.DEFAULT_URL)
        assertEquals(expectedKey, SupabaseDefaults.ANON_KEY)
        assertEquals(expectedKey, SupabaseDefaults.DEFAULT_ANON_KEY)
        assertFalse(SupabaseDefaults.URL.contains("qizrtmvgcwxuycbpkeua"))
        assertFalse(SupabaseDefaults.URL.contains("vxineppqpqslqjqvnlzv"))
    }

    @Test
    fun supabaseDefaults_containsAllCentralizedTablesAndRpcs() {
        assertEquals("people", SupabaseDefaults.TABLE_PEOPLE)
        assertEquals("phone_numbers", SupabaseDefaults.TABLE_PHONE_NUMBERS)
        assertEquals("contact_aliases", SupabaseDefaults.TABLE_CONTACT_ALIASES)
        assertEquals("devices", SupabaseDefaults.TABLE_DEVICES)
        assertEquals("leads", SupabaseDefaults.TABLE_LEADS)
        assertEquals("sales_calls", SupabaseDefaults.TABLE_SALES_CALLS)
        assertEquals("leads_master", SupabaseDefaults.TABLE_LEADS_MASTER)
        assertEquals("lead_stages", SupabaseDefaults.TABLE_LEAD_STAGES)
        assertEquals("lead_statuses", SupabaseDefaults.TABLE_LEAD_STATUSES)
        assertEquals("lead_tasks", SupabaseDefaults.TABLE_LEAD_TASKS)
        assertEquals("lead_notes", SupabaseDefaults.TABLE_LEAD_NOTES)
        assertEquals("calls_log", SupabaseDefaults.TABLE_CALLS_LOG)
        assertEquals("lead_communications", SupabaseDefaults.TABLE_LEAD_COMMUNICATIONS)
        assertEquals("resolve_and_attach_contact", SupabaseDefaults.RPC_RESOLVE_AND_ATTACH_CONTACT)
        assertEquals("allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET)
        assertEquals("gs://allset-244ab.firebasestorage.app", SupabaseDefaults.STORAGE_BUCKET_URL)
    }

    @Test
    fun supabaseConfig_defaultsAndValidation() {
        val config = SupabaseConfig()
        assertEquals(expectedUrl, config.url)
        assertEquals(expectedKey, config.apiKey)
        assertEquals(expectedKey, config.anonKey)
        assertTrue(config.isValid())

        assertFalse(SupabaseConfig(url = "", apiKey = expectedKey).isValid())
        assertFalse(SupabaseConfig(url = expectedUrl, apiKey = "").isValid())
        assertFalse(SupabaseConfig(url = "http://invalid-url.com", apiKey = expectedKey).isValid())
    }

    @Test
    fun networkModule_providesCentralizedSupabaseConfig() {
        val config = NetworkModule.provideSupabaseConfig()
        assertEquals(expectedUrl, config.url)
        assertEquals(expectedKey, config.apiKey)
        assertTrue(config.isValid())
    }

    @Test
    fun supabaseService_usesSingleSharedClientWithCentralizedConfig() {
        val config = NetworkModule.provideSupabaseConfig()
        val service = SupabaseService(config)

        assertEquals(config, service.getActiveConfig())
        val client1 = service.getClient()
        val client2 = service.getClient()
        assertSame("SupabaseService must reuse a single shared SupabaseClient instance", client1, client2)
        assertTrue(client1.supabaseUrl.contains("nmhgdhehsfcootlqwumw.supabase.co"))
        assertTrue("Auth plugin must be installed on SupabaseClient", service.getAuth() != null)
    }
}
