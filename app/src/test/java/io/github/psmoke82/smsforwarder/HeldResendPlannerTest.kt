package io.github.psmoke82.smsforwarder

import io.github.psmoke82.smsforwarder.domain.held.HeldResendPlanner
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog
import org.junit.Assert.assertEquals
import org.junit.Test

class HeldResendPlannerTest {
    private fun log(id: Long, ts: Long, msg: String, to: String = "01011112222") = ForwardLog(
        id = id, timestamp = ts, filterName = "카드", appName = "a", packageName = "p",
        rawTitle = "", rawBody = "b$id", parsedMessage = msg, recipientNumber = to,
        isSuccess = false, isHeld = true
    )

    @Test fun sends_selected_in_timestamp_order_with_stored_text() {
        val held = listOf(log(3, 300, "3만원, 합산 16만원"), log(1, 100, "1만원, 합산 11만원"), log(2, 200, "2만원, 합산 13만원"))
        val plan = HeldResendPlanner.plan(held, setOf(1, 2, 3))
        assertEquals(listOf("1만원, 합산 11만원", "2만원, 합산 13만원", "3만원, 합산 16만원"), plan.toSend.map { it.message })
        assertEquals(emptyList<Long>(), plan.toDiscard)
    }

    @Test fun unselected_go_to_discard_and_keep_others_text_unchanged() {
        val held = listOf(log(1, 100, "1만원, 합산 11만원"), log(2, 200, "2만원, 합산 13만원"), log(3, 300, "3만원, 합산 16만원"))
        val plan = HeldResendPlanner.plan(held, setOf(1, 3))
        assertEquals(listOf(1L, 3L), plan.toSend.map { it.logId })
        assertEquals("3만원, 합산 16만원", plan.toSend[1].message)
        assertEquals(listOf(2L), plan.toDiscard)
    }

    @Test fun uses_stored_recipient_not_current_filter() {
        val plan = HeldResendPlanner.plan(listOf(log(1, 100, "m", to = "01099998888")), setOf(1))
        assertEquals("01099998888", plan.toSend.single().recipientNumber)
    }

    @Test fun same_timestamp_ordered_by_id() {
        val plan = HeldResendPlanner.plan(listOf(log(5, 100, "b"), log(4, 100, "a")), setOf(4, 5))
        assertEquals(listOf(4L, 5L), plan.toSend.map { it.logId })
    }

    @Test fun unknown_selected_ids_ignored() {
        val plan = HeldResendPlanner.plan(listOf(log(1, 100, "m")), setOf(1, 99))
        assertEquals(listOf(1L), plan.toSend.map { it.logId })
    }
}
