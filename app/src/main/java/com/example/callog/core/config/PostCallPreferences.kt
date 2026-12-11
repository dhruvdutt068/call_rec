package com.example.callog.core.config

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists user preferences for the Post-Call CRM Summary & Activity Hub.
 */
@Singleton
class PostCallPreferences @Inject constructor(
    @param:ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _isEnabledFlow = MutableStateFlow(prefs.getBoolean(KEY_POST_CALL_CRM_ENABLED, true))
    val isEnabledFlow: StateFlow<Boolean> = _isEnabledFlow.asStateFlow()

    fun isPostCallCrmEnabled(): Boolean = prefs.getBoolean(KEY_POST_CALL_CRM_ENABLED, true)

    fun setPostCallCrmEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_POST_CALL_CRM_ENABLED, enabled).apply()
        _isEnabledFlow.value = enabled
    }

    companion object {
        private const val PREFS_NAME = "app_prefs"
        private const val KEY_POST_CALL_CRM_ENABLED = "post_call_crm_enabled"
    }
}
