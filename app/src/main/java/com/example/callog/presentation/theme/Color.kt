package com.example.callog.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// =========================================================================
// AllSet UI System 2.0 — Modern Precision CRM Base Brand & Neutral Palette
// All foreground/background pairs verified >= 4.5:1 WCAG AA.
// =========================================================================

val AllSetBlue = Color(0xFF4A4FD8)           // Primary Brand Indigo (Light; 6.13:1 on white)
val AllSetIndigoDark = Color(0xFFA6ABFF)     // Primary Brand Indigo (Dark; 8.9:1 on #111216)
val AllSetLavender = Color(0xFFA6ABFF)       // Brand Lavender Accent (use on dark or tinted containers)
val AllSetEmerald = Color(0xFF0C805C)        // Accessible Emerald (Light; 4.95:1 with white)
val AllSetTeal = Color(0xFF0C805C)           // Accessible Emerald alias (Light-safe)
val AllSetTealBright = Color(0xFF45C79A)     // Bright Emerald (Dark; 8.5:1 on #111216)
val AllSetAmber = Color(0xFF9E5E00)          // Accessible Amber (Light; 5.10:1 on white)
val AllSetAmberBright = Color(0xFFF4B544)    // Bright Amber (Dark)
val AllSetCrimson = Color(0xFFC62828)        // Accessible Crimson (Light)
val AllSetCrimsonBright = Color(0xFFFF7B7B)  // Bright Crimson (Dark)

val AllSetLightBg = Color(0xFFF5F6FA)        // Crisp neutral light canvas
val AllSetDarkBg = Color(0xFF111216)         // Deep precision dark canvas
val AllSetBorder = Color(0xFFC5CADB)         // Crisp light outline

// =========================================================================
// Adaptive Semantic Color Pairs (Light & Dark WCAG AA/AAA)
// =========================================================================

@Immutable
data class SemanticPair(
    val container: Color,
    val content: Color,
    val border: Color = content.copy(alpha = 0.25f)
)

@Immutable
data class AllSetExtendedColors(
    val isDark: Boolean,
    val callIncoming: SemanticPair,
    val callOutgoing: SemanticPair,
    val callMissed: SemanticPair,
    val callRejected: SemanticPair,
    val leadHot: SemanticPair,
    val leadWarm: SemanticPair,
    val leadCold: SemanticPair,
    val leadFollowUp: SemanticPair,
    val leadCustomer: SemanticPair,
    val leadVip: SemanticPair,
    val leadNew: SemanticPair,
    val syncSuccess: SemanticPair,
    val syncInProgress: SemanticPair,
    val syncFailed: SemanticPair,
    val syncPending: SemanticPair,
    val recordingActive: SemanticPair,
    val recordingSaved: SemanticPair,
    val recordingUnmatched: SemanticPair,
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val danger: Color,
    val onDanger: Color
)

val LightExtendedColors = AllSetExtendedColors(
    isDark = false,
    callIncoming = SemanticPair(container = Color(0xFFD7F5E9), content = Color(0xFF075C41)),
    callOutgoing = SemanticPair(container = Color(0xFFE6E8FF), content = Color(0xFF2E33B5)),
    callMissed = SemanticPair(container = Color(0xFFFFE1DF), content = Color(0xFFB42318)),
    callRejected = SemanticPair(container = Color(0xFFEBEDF3), content = Color(0xFF4A4E61)),
    leadHot = SemanticPair(container = Color(0xFFFFE1DF), content = Color(0xFFB42318)),
    leadWarm = SemanticPair(container = Color(0xFFFFF1D6), content = Color(0xFF8F5400)),
    leadCold = SemanticPair(container = Color(0xFFE0F0FF), content = Color(0xFF0B5CAD)),
    leadFollowUp = SemanticPair(container = Color(0xFFD7F5E9), content = Color(0xFF075C41)),
    leadCustomer = SemanticPair(container = Color(0xFFF1E6FF), content = Color(0xFF6B28B5)),
    leadVip = SemanticPair(container = Color(0xFFFFE8D6), content = Color(0xFF9C4600)),
    leadNew = SemanticPair(container = Color(0xFFE6E8FF), content = Color(0xFF2E33B5)),
    syncSuccess = SemanticPair(container = Color(0xFFD7F5E9), content = Color(0xFF075C41)),
    syncInProgress = SemanticPair(container = Color(0xFFFFF1D6), content = Color(0xFF8F5400)),
    syncFailed = SemanticPair(container = Color(0xFFFFE1DF), content = Color(0xFFB42318)),
    syncPending = SemanticPair(container = Color(0xFFEBEDF3), content = Color(0xFF4A4E61)),
    recordingActive = SemanticPair(container = Color(0xFFFFE1DF), content = Color(0xFFB42318)),
    recordingSaved = SemanticPair(container = Color(0xFFD7F5E9), content = Color(0xFF075C41)),
    recordingUnmatched = SemanticPair(container = Color(0xFFFFF1D6), content = Color(0xFF8F5400)),
    success = Color(0xFF0C805C),
    onSuccess = Color.White,
    warning = Color(0xFF9E5E00),
    onWarning = Color.White,
    danger = Color(0xFFC62828),
    onDanger = Color.White
)

val DarkExtendedColors = AllSetExtendedColors(
    isDark = true,
    callIncoming = SemanticPair(container = Color(0xFF113B2E), content = Color(0xFF6EE2B8)),
    callOutgoing = SemanticPair(container = Color(0xFF252A6E), content = Color(0xFFB4B9FF)),
    callMissed = SemanticPair(container = Color(0xFF4D1A1A), content = Color(0xFFFF9692)),
    callRejected = SemanticPair(container = Color(0xFF2A2D38), content = Color(0xFFB8BDCB)),
    leadHot = SemanticPair(container = Color(0xFF4D1A1A), content = Color(0xFFFF9692)),
    leadWarm = SemanticPair(container = Color(0xFF47320E), content = Color(0xFFFFCC70)),
    leadCold = SemanticPair(container = Color(0xFF143354), content = Color(0xFF8BC4FF)),
    leadFollowUp = SemanticPair(container = Color(0xFF113B2E), content = Color(0xFF6EE2B8)),
    leadCustomer = SemanticPair(container = Color(0xFF392059), content = Color(0xFFD8B4FF)),
    leadVip = SemanticPair(container = Color(0xFF4A2B12), content = Color(0xFFFFB878)),
    leadNew = SemanticPair(container = Color(0xFF252A6E), content = Color(0xFFB4B9FF)),
    syncSuccess = SemanticPair(container = Color(0xFF113B2E), content = Color(0xFF6EE2B8)),
    syncInProgress = SemanticPair(container = Color(0xFF47320E), content = Color(0xFFFFCC70)),
    syncFailed = SemanticPair(container = Color(0xFF4D1A1A), content = Color(0xFFFF9692)),
    syncPending = SemanticPair(container = Color(0xFF2A2D38), content = Color(0xFFB8BDCB)),
    recordingActive = SemanticPair(container = Color(0xFF4D1A1A), content = Color(0xFFFF9692)),
    recordingSaved = SemanticPair(container = Color(0xFF113B2E), content = Color(0xFF6EE2B8)),
    recordingUnmatched = SemanticPair(container = Color(0xFF47320E), content = Color(0xFFFFCC70)),
    success = Color(0xFF45C79A),
    onSuccess = Color(0xFF04261B),
    warning = Color(0xFFF4B544),
    onWarning = Color(0xFF2B1A00),
    danger = Color(0xFFFF7B7B),
    onDanger = Color(0xFF420606)
)

val LocalAllSetColors = staticCompositionLocalOf { LightExtendedColors }

/**
 * Convenience resolver for lead status semantic pairs.
 */
fun AllSetExtendedColors.leadStatusPair(status: String?): SemanticPair {
    return when (status?.trim()?.uppercase()) {
        "HOT", "HIGH", "URGENT" -> leadHot
        "WARM", "MEDIUM", "QUALIFIED" -> leadWarm
        "COLD", "LOW" -> leadCold
        "FOLLOW_UP", "FOLLOWUP", "FOLLOW UP", "CALLBACK" -> leadFollowUp
        "CUSTOMER", "WON", "CONVERTED", "CLOSED_WON" -> leadCustomer
        "VIP" -> leadVip
        else -> leadNew
    }
}

/**
 * Convenience resolver for call direction semantic pairs.
 */
fun AllSetExtendedColors.callTypePair(callType: String?): SemanticPair {
    return when (callType?.trim()?.uppercase()) {
        "INCOMING", "ANSWERED" -> callIncoming
        "OUTGOING" -> callOutgoing
        "MISSED" -> callMissed
        "REJECTED", "BLOCKED" -> callRejected
        else -> syncPending
    }
}

/**
 * Convenience resolver for sync status semantic pairs.
 */
fun AllSetExtendedColors.syncStatusPair(syncStatus: String?): SemanticPair {
    return when (syncStatus?.trim()?.uppercase()) {
        "SYNCED", "SUCCESS", "COMPLETED" -> syncSuccess
        "UPLOADING", "SYNCING", "IN_PROGRESS" -> syncInProgress
        "FAILED", "ERROR" -> syncFailed
        else -> syncPending
    }
}

// =========================================================================
// Theme-aware isDarkTheme (replaces broken background == AllSetDarkBg check)
// =========================================================================

val isDarkTheme: Boolean
    @Composable
    get() = LocalAllSetColors.current.isDark

// =========================================================================
// Accessible Semantic Color Constants (backwards-compatible)
// =========================================================================

object CallogSemanticColors {
    val CallIncoming = Color(0xFF0C805C)
    val CallOutgoing = Color(0xFF4A4FD8)
    val CallMissed = Color(0xFFC62828)
    val CallRejected = Color(0xFF6B7082)
    val CallConnected = Color(0xFF0C805C)
    val CallEnded = Color(0xFF6B7082)
    val Incoming = CallIncoming
    val Outgoing = CallOutgoing
    val Missed = CallMissed
    val Rejected = CallRejected

    val LeadHot = Color(0xFFC62828)
    val LeadWarm = Color(0xFF9E5E00)
    val LeadCold = Color(0xFF1565C0)
    val LeadFollowUp = Color(0xFF0C805C)
    val LeadCustomer = Color(0xFF7B2CBF)
    val LeadVip = Color(0xFFA84C00)
    val LeadWon = Color(0xFF0C805C)

    val SyncSuccess = Color(0xFF0C805C)
    val SyncInProgress = Color(0xFF9E5E00)
    val SyncFailed = Color(0xFFC62828)
    val SyncPending = Color(0xFF6B7082)

    val RecordingActive = Color(0xFFC62828)
    val RecordingSaved = Color(0xFF0C805C)
    val RecordingPaused = Color(0xFF9E5E00)
    val RecordingMatched = Color(0xFF0C805C)
    val RecordingUnmatched = Color(0xFF9E5E00)
    val RecordingCorrupted = Color(0xFFC62828)

    object LeadColors {
        val Hot = LeadHot
        val Warm = LeadWarm
        val Cold = LeadCold
        val FollowUp = LeadFollowUp
        val Customer = LeadCustomer
        val Vip = LeadVip
        val Won = LeadWon
        val New = AllSetBlue
    }

    object SyncColors {
        val Synced = SyncSuccess
        val Success = SyncSuccess
        val Pending = SyncPending
        val InProgress = SyncInProgress
        val Failed = SyncFailed
    }

    object RecordingColors {
        val Active = RecordingActive
        val Recording = RecordingActive
        val Saved = RecordingSaved
        val Matched = RecordingMatched
        val Unmatched = RecordingUnmatched
        val Corrupted = RecordingCorrupted
        val Paused = RecordingPaused
    }

    object CallColors {
        val Incoming = CallIncoming
        val Outgoing = CallOutgoing
        val Missed = CallMissed
        val Rejected = CallRejected
    }
}

val LeadColors = CallogSemanticColors.LeadColors
val SyncColors = CallogSemanticColors.SyncColors
val RecordingColors = CallogSemanticColors.RecordingColors
val CallColors = CallogSemanticColors.CallColors
