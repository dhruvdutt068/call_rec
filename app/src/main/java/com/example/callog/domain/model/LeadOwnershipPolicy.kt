package com.example.callog.domain.model

import com.example.callog.data.local.entity.LeadMasterEntity

sealed interface LeadAccessScope {
    data object None : LeadAccessScope
    data object All : LeadAccessScope
    data class OwnedBy(val userId: String) : LeadAccessScope
}

enum class LeadOwnershipTab {
    ALL,
    SALES,
    PRESALES
}

object LeadOwnershipPolicy {
    private val FULL_ACCESS_ROLES = setOf("admin", "manager", "tech", "superadmin")
    private val PRESALES_ROLES = setOf("presales", "pre_sales", "pre-sales")
    private val SALES_ROLES = setOf("sales", "sales_rep", "salesperson")

    fun hasFullLeadAccess(roles: List<String>): Boolean {
        return roles.any { it.trim().lowercase() in FULL_ACCESS_ROLES }
    }

    fun isPresalesOnly(roles: List<String>): Boolean {
        val normalized = roles.map { it.trim().lowercase() }.toSet()
        val hasPresales = normalized.any { it in PRESALES_ROLES }
        val hasSales = normalized.any { it in SALES_ROLES }
        return hasPresales && !hasSales
    }

    fun resolveScope(authState: AuthSessionState): LeadAccessScope {
        if (authState !is AuthSessionState.Authenticated) return LeadAccessScope.None
        if (!authState.isActive) return LeadAccessScope.None
        val uid = authState.userId.trim()
        if (uid.isBlank()) return LeadAccessScope.None
        return if (hasFullLeadAccess(authState.roles)) {
            LeadAccessScope.All
        } else {
            LeadAccessScope.OwnedBy(uid)
        }
    }

    fun isSalesOwner(lead: LeadMasterEntity, userId: String): Boolean {
        val uid = userId.trim()
        return uid.isNotBlank() && lead.fkSalesOwner?.trim().equals(uid, ignoreCase = true)
    }

    fun isPresalesOwner(lead: LeadMasterEntity, userId: String): Boolean {
        val uid = userId.trim()
        return uid.isNotBlank() && lead.fkPresalesOwner?.trim().equals(uid, ignoreCase = true)
    }

    fun isLeadVisible(lead: LeadMasterEntity, scope: LeadAccessScope): Boolean {
        return when (scope) {
            LeadAccessScope.None -> false
            LeadAccessScope.All -> true
            is LeadAccessScope.OwnedBy -> {
                isSalesOwner(lead, scope.userId) || isPresalesOwner(lead, scope.userId)
            }
        }
    }

    fun filterByOwnershipTab(
        leads: List<LeadMasterSummary>,
        tab: LeadOwnershipTab,
        userId: String
    ): List<LeadMasterSummary> {
        return when (tab) {
            LeadOwnershipTab.ALL -> leads
            LeadOwnershipTab.SALES -> leads.filter { isSalesOwner(it.lead, userId) }
            LeadOwnershipTab.PRESALES -> leads.filter { isPresalesOwner(it.lead, userId) }
        }
    }

    /**
     * When a rep creates a lead without explicitly selecting an owner, default to the
     * signed-in user so the newly created lead remains visible in their scoped pipeline.
     */
    fun defaultOwnersForNewLead(
        authState: AuthSessionState,
        explicitSalesOwnerId: String?,
        explicitPresalesOwnerId: String?
    ): Pair<String?, String?> {
        val cleanSales = explicitSalesOwnerId?.trim()?.ifBlank { null }
        val cleanPresales = explicitPresalesOwnerId?.trim()?.ifBlank { null }
        if (cleanSales != null || cleanPresales != null) {
            return cleanSales to cleanPresales
        }
        val authed = authState as? AuthSessionState.Authenticated ?: return null to null
        val uid = authed.userId.trim().ifBlank { return null to null }
        return if (isPresalesOnly(authed.roles)) {
            null to uid
        } else {
            uid to null
        }
    }
}
