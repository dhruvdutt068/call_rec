package com.example.callog.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Active organization membership for a signed-in user.
 */
@Immutable
data class OrganizationMembership(
    val tenantId: String,
    val name: String,
    val slug: String = "",
    val status: String = "active",
    val roles: List<String> = emptyList(),
    val isActive: Boolean = false
)

/**
 * Serializable representation of a row returned by `public.list_my_organizations()`
 * or `public.set_active_tenant(uuid)`.
 */
@Serializable
data class SupabaseOrganizationMembershipDto(
    @SerialName("tenant_id")
    val tenantId: String,
    @SerialName("name")
    val name: String = "",
    @SerialName("slug")
    val slug: String = "",
    @SerialName("status")
    val status: String = "active",
    @SerialName("roles")
    val roles: List<String> = emptyList(),
    @SerialName("is_active")
    val isActive: Boolean = false
) {
    fun toDomain(): OrganizationMembership = OrganizationMembership(
        tenantId = tenantId,
        name = name.ifBlank { slug.ifBlank { tenantId.take(8) } },
        slug = slug,
        status = status,
        roles = roles,
        isActive = isActive
    )
}

/**
 * Represents the current Supabase authentication session state across the app.
 */
@Immutable
sealed interface AuthSessionState {
    data object Loading : AuthSessionState
    data object Unauthenticated : AuthSessionState
    data class Authenticated(
        val userId: String,
        val email: String,
        val fullName: String = "",
        val phone: String = "",
        val roles: List<String> = emptyList(),
        val isActive: Boolean = true,
        val activeTenantId: String? = null,
        val activeTenantName: String? = null,
        val activeTenantSlug: String? = null,
        val organizations: List<OrganizationMembership> = emptyList()
    ) : AuthSessionState
}

/**
 * Serializable representation of a row in `public.user_profiles`.
 */
@Serializable
data class UserProfileDto(
    @SerialName("user_id")
    val userId: String,
    @SerialName("email")
    val email: String = "",
    @SerialName("full_name")
    val fullName: String = "",
    @SerialName("roles")
    val roles: List<String> = emptyList(),
    @SerialName("phone")
    val phone: String = "",
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("default_tenant_id")
    val defaultTenantId: String? = null
)
