package com.example.callog.presentation

import androidx.compose.ui.graphics.Color
import com.example.callog.presentation.audio.formatPlaybackTime
import com.example.callog.presentation.audio.nextPlaybackSpeed
import com.example.callog.presentation.navigation3.CrmBottomTab
import com.example.callog.presentation.navigation3.Nav3Key
import com.example.callog.presentation.navigation3.Nav3MultiBackStackState
import com.example.callog.presentation.theme.AllSetAmber
import com.example.callog.presentation.theme.AllSetBlue
import com.example.callog.presentation.theme.AllSetCrimson
import com.example.callog.presentation.theme.AllSetDarkBg
import com.example.callog.presentation.theme.AllSetEmerald
import com.example.callog.presentation.theme.AllSetExtendedColors
import com.example.callog.presentation.theme.AllSetIndigoDark
import com.example.callog.presentation.theme.DarkExtendedColors
import com.example.callog.presentation.theme.LightExtendedColors
import com.example.callog.presentation.theme.SemanticPair
import com.example.callog.presentation.theme.callTypePair
import com.example.callog.presentation.theme.leadStatusPair
import com.example.callog.presentation.theme.syncStatusPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class DesignSystemAndPlaybackTest {

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun assertAllExtendedPairsMeetWcagAA(paletteName: String, colors: AllSetExtendedColors) {
        val pairs: List<Pair<String, SemanticPair>> = listOf(
            "callIncoming" to colors.callIncoming,
            "callOutgoing" to colors.callOutgoing,
            "callMissed" to colors.callMissed,
            "callRejected" to colors.callRejected,
            "leadHot" to colors.leadHot,
            "leadWarm" to colors.leadWarm,
            "leadCold" to colors.leadCold,
            "leadFollowUp" to colors.leadFollowUp,
            "leadCustomer" to colors.leadCustomer,
            "leadVip" to colors.leadVip,
            "leadNew" to colors.leadNew,
            "syncSuccess" to colors.syncSuccess,
            "syncInProgress" to colors.syncInProgress,
            "syncFailed" to colors.syncFailed,
            "syncPending" to colors.syncPending,
            "recordingActive" to colors.recordingActive,
            "recordingSaved" to colors.recordingSaved,
            "recordingUnmatched" to colors.recordingUnmatched
        )

        pairs.forEach { (name, pair) ->
            val ratio = contrastRatio(pair.content, pair.container)
            assertTrue(
                "$paletteName.$name contrast ratio $ratio must be >= 4.5:1",
                ratio >= 4.5
            )
        }

        val statusButtons = listOf(
            "success/onSuccess" to (colors.onSuccess to colors.success),
            "warning/onWarning" to (colors.onWarning to colors.warning),
            "danger/onDanger" to (colors.onDanger to colors.danger)
        )
        statusButtons.forEach { (name, fgBg) ->
            val ratio = contrastRatio(fgBg.first, fgBg.second)
            assertTrue(
                "$paletteName.$name contrast ratio $ratio must be >= 4.5:1",
                ratio >= 4.5
            )
        }
    }

    @Test
    fun lightAndDarkExtendedPalettes_allMeetWcagAA() {
        assertAllExtendedPairsMeetWcagAA("LightExtendedColors", LightExtendedColors)
        assertAllExtendedPairsMeetWcagAA("DarkExtendedColors", DarkExtendedColors)

        assertTrue(contrastRatio(AllSetBlue, Color.White) >= 4.5)
        assertTrue(contrastRatio(AllSetEmerald, Color.White) >= 4.5)
        assertTrue(contrastRatio(AllSetAmber, Color.White) >= 4.5)
        assertTrue(contrastRatio(AllSetCrimson, Color.White) >= 4.5)
        assertTrue(contrastRatio(AllSetIndigoDark, AllSetDarkBg) >= 4.5)
    }

    @Test
    fun semanticResolvers_handleCaseWhitespaceAndNullGracefully() {
        assertEquals(LightExtendedColors.leadHot, LightExtendedColors.leadStatusPair(" hot "))
        assertEquals(LightExtendedColors.leadFollowUp, LightExtendedColors.leadStatusPair("follow_up"))
        assertEquals(LightExtendedColors.leadNew, LightExtendedColors.leadStatusPair(null))
        assertEquals(LightExtendedColors.leadNew, LightExtendedColors.leadStatusPair("UNKNOWN"))

        assertEquals(DarkExtendedColors.callIncoming, DarkExtendedColors.callTypePair("incoming"))
        assertEquals(DarkExtendedColors.callMissed, DarkExtendedColors.callTypePair("MISSED"))
        assertEquals(DarkExtendedColors.syncPending, DarkExtendedColors.callTypePair(null))

        assertEquals(LightExtendedColors.syncSuccess, LightExtendedColors.syncStatusPair("synced"))
        assertEquals(LightExtendedColors.syncFailed, LightExtendedColors.syncStatusPair("ERROR"))
        assertEquals(LightExtendedColors.syncPending, LightExtendedColors.syncStatusPair(""))
    }

    @Test
    fun formatPlaybackTime_handlesBoundariesAndNegativeValues() {
        assertEquals("00:00", formatPlaybackTime(-5_000L))
        assertEquals("00:00", formatPlaybackTime(0L))
        assertEquals("00:00", formatPlaybackTime(999L))
        assertEquals("00:59", formatPlaybackTime(59_000L))
        assertEquals("01:00", formatPlaybackTime(60_000L))
        assertEquals("65:05", formatPlaybackTime((65 * 60 + 5) * 1000L))
    }

    @Test
    fun nextPlaybackSpeed_cyclesDeterministically() {
        assertEquals(1.25f, nextPlaybackSpeed(1.0f))
        assertEquals(1.5f, nextPlaybackSpeed(1.25f))
        assertEquals(2.0f, nextPlaybackSpeed(1.5f))
        assertEquals(1.0f, nextPlaybackSpeed(2.0f))
        assertEquals(1.0f, nextPlaybackSpeed(0.75f))
    }

    @Test
    fun quickActionCrossTabReset_returnsTargetTabToRootEvenWhenChildWasPushed() {
        val tabRoots = mapOf<CrmBottomTab, Nav3Key>(
            CrmBottomTab.CRM to Nav3Key.CrmTab.Dashboard,
            CrmBottomTab.DIALER to Nav3Key.CrmTab.Dialer,
            CrmBottomTab.CONTACTS to Nav3Key.Contacts.ContactList,
            CrmBottomTab.RECORDINGS to Nav3Key.CrmTab.Recordings
        )
        val multiStack = Nav3MultiBackStackState(
            initialTab = CrmBottomTab.CRM,
            tabRoots = tabRoots
        )

        // User opens ContactDetails inside Contacts tab, then returns to CRM tab
        multiStack.selectTab(CrmBottomTab.CONTACTS)
        multiStack.navigate(Nav3Key.Contacts.ContactDetails(contactId = "person-42"))
        assertEquals(Nav3Key.Contacts.ContactDetails(contactId = "person-42"), multiStack.currentKey)

        multiStack.selectTab(CrmBottomTab.CRM)
        assertEquals(Nav3Key.CrmTab.Dashboard, multiStack.currentKey)

        // Quick Action "Add Contact" switches to CONTACTS and resets its stack to ContactList
        multiStack.selectTab(CrmBottomTab.CONTACTS)
        tabRoots[CrmBottomTab.CONTACTS]?.let { multiStack.currentStack.resetToRoot(it) }

        assertEquals(CrmBottomTab.CONTACTS, multiStack.selectedTab)
        assertEquals(Nav3Key.Contacts.ContactList, multiStack.currentKey)
        assertEquals(false, multiStack.currentStack.canPop)
    }
}
