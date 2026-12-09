package io.github.psmoke82.smsforwarder

import io.github.psmoke82.smsforwarder.domain.held.ForwardHoldPolicy
import io.github.psmoke82.smsforwarder.domain.held.RoamingDecision
import io.github.psmoke82.smsforwarder.domain.held.RoamingNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldPolicyTest {

    // --- shouldHold ---
    @Test fun sendsWhenOnAndHome() = assertFalse(ForwardHoldPolicy.shouldHold(true, true, false))
    @Test fun holdsWhenSwitchOff() = assertTrue(ForwardHoldPolicy.shouldHold(false, true, false))
    @Test fun holdsWhenRoamingAndAutoHoldOn() = assertTrue(ForwardHoldPolicy.shouldHold(true, true, true))
    @Test fun sendsWhenRoamingButAutoHoldOff() = assertFalse(ForwardHoldPolicy.shouldHold(true, false, true))

    // --- onRoamingState ---
    private fun decide(roaming: Boolean, shown: Boolean, auto: Boolean = true, on: Boolean = true, held: Int = 0) =
        ForwardHoldPolicy.onRoamingState(roaming, shown, auto, on, held)

    @Test fun roamingStartsNoticeOnce() =
        assertEquals(RoamingDecision(RoamingNotice.ROAMING_STARTED, true), decide(roaming = true, shown = false))

    @Test fun repeatedRoamingCallbackDoesNotRepeatNotice() =
        assertEquals(RoamingDecision(RoamingNotice.NONE, true), decide(roaming = true, shown = true))

    @Test fun returnWithNothingHeldGivesReturnNotice() =
        assertEquals(RoamingDecision(RoamingNotice.RETURNED_EMPTY, false), decide(roaming = false, shown = true, held = 0))

    @Test fun returnWithHeldLeavesItToHeldNotice() =
        assertEquals(RoamingDecision(RoamingNotice.NONE, false), decide(roaming = false, shown = true, held = 3))

    @Test fun returnWhileSwitchOffIsSilent() =
        assertEquals(RoamingDecision(RoamingNotice.NONE, false), decide(roaming = false, shown = true, on = false))

    @Test fun homeWithoutTripIsSilent() =
        assertEquals(RoamingDecision(RoamingNotice.NONE, false), decide(roaming = false, shown = false))

    @Test fun autoHoldOffMeansNoNotices() =
        assertEquals(RoamingDecision(RoamingNotice.NONE, false), decide(roaming = true, shown = false, auto = false))

    // --- showHeldNotice ---
    @Test fun heldNoticeAtHomeWithHeld() = assertTrue(ForwardHoldPolicy.showHeldNotice(2, false, true, true))
    @Test fun noHeldNoticeWhenEmpty() = assertFalse(ForwardHoldPolicy.showHeldNotice(0, false, true, true))
    @Test fun noHeldNoticeWhileStillRoaming() = assertFalse(ForwardHoldPolicy.showHeldNotice(2, true, true, true))
    @Test fun heldNoticeWhenRoamingButAutoHoldOff() = assertTrue(ForwardHoldPolicy.showHeldNotice(2, true, false, true))
    @Test fun noHeldNoticeWhenSwitchOff() = assertFalse(ForwardHoldPolicy.showHeldNotice(2, false, true, false))
}
