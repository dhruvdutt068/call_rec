package com.example.callog.domain.model

import com.example.callog.core.config.SupabaseDefaults

data class SupabaseConfig(
    val url: String = SupabaseDefaults.URL,
    val apiKey: String = SupabaseDefaults.ANON_KEY
) {
    val anonKey: String get() = apiKey

    fun isValid(): Boolean {
        return url.startsWith("https://") && url.contains(".supabase.co") && apiKey.isNotBlank()
    }
}

