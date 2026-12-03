package io.github.psmoke82.smsforwarder.domain.parser

/**
 * Best-effort guess of the merchant name in a card payment message, for one-line lists.
 *
 * Card messages differ by issuer, but the merchant is almost always the last line that is
 * not an amount, a running total, a card/approval header, a masked name, a link or a label.
 * When no line is left (single-line messages), the text after the last amount is used,
 * and as a last resort the whole message collapsed to one line.
 */
object MerchantExtractor {

    private val WEB_SENDER = Regex("""\[Web발신]""")
    private val DROP_LINE = listOf(
        Regex("""누적"""),
        Regex("""님"""),
        // Masked holder name such as 홍*동; a bare '*' is kept because merchants use it (GOOGLE*YOUTUBE).
        Regex("""[가-힣]\*|\*[가-힣]"""),
        // Label-only lines in Samsung post-paid transit messages.
        Regex("""^사용합계$"""),
        Regex("""^\([^()]*\)$"""),
        Regex("""https?://"""),
        Regex("""승인|취소|환급"""),
        Regex("""\d[\d,]*\s*원"""),
        Regex("""^[A-Z]{3}\s*-?[\d,.]+$""")
    )
    private val DATE_TIME = Regex("""\d{4}\.\d{1,2}\.\d{1,2}|\d{1,2}/\d{1,2}|\d{1,2}:\d{2}""")
    private val PAY_TYPE = Regex("""일시불|할부(\s*\d+\s*개월)?""")
    private val AMOUNT = Regex("""-?\d[\d,]*\s*원""")
    private val URL = Regex("""https?://\S+""")
    private val WHITESPACE = Regex("""\s+""")
    private const val TRIM_CHARS = " ,/·-"

    fun extract(body: String): String {
        val candidates = body.split('\n', '\r').mapNotNull { rawLine ->
            val line = rawLine.replace(WEB_SENDER, "").trim()
            if (line.isEmpty() || DROP_LINE.any { it.containsMatchIn(line) }) return@mapNotNull null
            line.replace(DATE_TIME, "")
                .replace(PAY_TYPE, "")
                .replace(WHITESPACE, " ")
                .trim { it in TRIM_CHARS }
                .takeIf { it.isNotEmpty() }
        }
        return candidates.lastOrNull()
            ?: textAfterLastAmount(body)
            ?: body.replace(WEB_SENDER, "").replace(WHITESPACE, " ").trim()
    }

    private fun textAfterLastAmount(body: String): String? {
        val last = AMOUNT.findAll(body).lastOrNull() ?: return null
        return body.substring(last.range.last + 1)
            .replace(URL, "")
            .replace(WHITESPACE, " ")
            .trim { it in TRIM_CHARS }
            .takeIf { it.isNotEmpty() }
    }
}
