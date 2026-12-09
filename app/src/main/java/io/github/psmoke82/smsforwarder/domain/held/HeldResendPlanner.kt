package io.github.psmoke82.smsforwarder.domain.held

import io.github.psmoke82.smsforwarder.domain.model.ForwardLog

/** Log error text for a held message the user chose not to send. */
const val HELD_DISCARDED_MESSAGE = "보류 후 전송하지 않음"

/** One held message to send, exactly as it was built when it arrived. */
data class HeldSendItem(val logId: Long, val recipientNumber: String, val message: String)

data class HeldResendPlan(val toSend: List<HeldSendItem>, val toDiscard: List<Long>)

/**
 * Splits held messages into the ones to send (oldest first) and the ones to drop.
 * Uses the stored text and recipient, never the current filter: the totals in the text must stay
 * as they were when the payment arrived, and a filter edited or deleted meanwhile must not matter.
 */
object HeldResendPlanner {
    fun plan(held: List<ForwardLog>, selectedIds: Set<Long>): HeldResendPlan {
        val (selected, unselected) = held
            .sortedWith(compareBy<ForwardLog>({ it.timestamp }, { it.id }))
            .partition { it.id in selectedIds }
        return HeldResendPlan(
            toSend = selected.map { HeldSendItem(it.id, it.recipientNumber, it.parsedMessage) },
            toDiscard = unselected.map { it.id }
        )
    }
}
