package io.github.psmoke82.smsforwarder.domain.held

/** One-time notice to post after a roaming state change. Held messages have their own notice. */
enum class RoamingNotice { NONE, ROAMING_STARTED, RETURNED_EMPTY }

/** [noticeShown] is the new value of the persisted "roaming notice already shown this trip" flag. */
data class RoamingDecision(val notice: RoamingNotice, val noticeShown: Boolean)

/** Pure decisions for holding messages and for the roaming/return notices (#7 follow-up). */
object ForwardHoldPolicy {

    /** Hold instead of sending: the user switched forwarding off, or the SMS SIM is roaming with auto-hold on. */
    fun shouldHold(forwardingEnabled: Boolean, holdWhileRoaming: Boolean, isRoaming: Boolean): Boolean =
        !forwardingEnabled || (holdWhileRoaming && isRoaming)

    /**
     * Roaming start notice is shown once per trip; the flag survives process restarts and is
     * cleared on return so the next trip notifies again. On return, an empty hold box gets a
     * one-time "sending again" notice; a non-empty one is covered by the ongoing held notice.
     * A switch the user turned off by hand means a deliberate pause, so no return notice.
     */
    fun onRoamingState(
        isRoaming: Boolean,
        noticeShown: Boolean,
        holdWhileRoaming: Boolean,
        forwardingEnabled: Boolean,
        heldCount: Int
    ): RoamingDecision {
        if (!holdWhileRoaming) return RoamingDecision(RoamingNotice.NONE, false)
        if (isRoaming) {
            return if (noticeShown) RoamingDecision(RoamingNotice.NONE, true)
            else RoamingDecision(RoamingNotice.ROAMING_STARTED, true)
        }
        if (!noticeShown) return RoamingDecision(RoamingNotice.NONE, false)
        val notice = if (forwardingEnabled && heldCount == 0) RoamingNotice.RETURNED_EMPTY else RoamingNotice.NONE
        return RoamingDecision(notice, false)
    }

    /** Ongoing "held messages waiting" notice: only when sending would actually happen right now. */
    fun showHeldNotice(heldCount: Int, isRoaming: Boolean, holdWhileRoaming: Boolean, forwardingEnabled: Boolean): Boolean =
        heldCount > 0 && !shouldHold(forwardingEnabled, holdWhileRoaming, isRoaming)
}
