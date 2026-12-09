package io.github.psmoke82.smsforwarder.domain.parser

import io.github.psmoke82.smsforwarder.data.repository.ExchangeRateRepository
import kotlin.math.roundToLong

data class AmountExtractionResult(
    val amountKRW: Long,
    val currencyCode: String? = null,
    val foreignAmount: Double? = null,
    val exchangeRate: Double? = null
)

class AmountExtractor(
    private val exchangeRateRepository: ExchangeRateRepository? = null
) {

    // Indicators for cumulative usage, remaining balance, or limit, which must be ignored
    private val ignoreKeywords = listOf(
        "누적", "잔액", "한도", "포인트", "잔여", "누적금액", "이용금액", "누계", "총액"
    )

    // Indicators that the matched amount is a cancellation/refund and must be subtracted
    // from the running total, even when the SMS itself doesn't include a literal minus sign.
    private val cancellationKeywords = listOf("취소", "환불")

    // ISO 4217 codes recognized as currencies. Kept as a whitelist (rather than any [A-Z]{3}) so
    // incidental abbreviations in SMS text ("ATM", "PIN", "URL", ...) never get misread as a
    // currency. Matched upper-case only: card SMS print codes in capitals, and case-insensitive
    // matching turned ordinary words ("try" -> TRY) into currencies. "RMB" is not ISO but is how
    // many issuers print the yuan.
    private val knownCurrencyCodes = setOf(
        "USD", "EUR", "JPY", "CNY", "GBP", "THB", "VND", "PHP", "IDR", "MYR", "SGD",
        "HKD", "TWD", "AUD", "CAD", "CHF", "NZD", "INR", "AED", "SAR", "RUB", "TRY",
        "MXN", "BRL", "ZAR", "DKK", "SEK", "NOK", "PLN", "CZK", "HUF", "ILS", "KWD",
        "QAR", "BHD", "OMR", "EGP", "PKR", "BDT", "LKR", "NPR", "KHR", "LAK", "MMK",
        "MOP", "BND", "FJD", "RMB"
    )

    /**
     * A currency marker. Symbols and codes can sit on either side of the amount ("USD 12.34",
     * "12.34USD", "$12"), but Korean/CJK unit words only ever follow it ("58위안", "3,200円"):
     * allowing a number after them would turn "이번엔 15,400원" into yen.
     * Prefixed dollars come first so "HK$" is not read as a bare "$".
     */
    private val currencyTokenPattern = Regex(
        """(?<symbol>US\$|HK\$|NT\$|NZ\$|S\$|A\$|C\$|CN¥|JP¥|[$€¥￥£])""" +
            """|(?<word>엔화|달러|유로|엔|위안|파운드|바트|円|元)""" +
            """|(?<code>(?<![A-Za-z])[A-Z]{3}(?![A-Za-z]))"""
    )

    // An amount: digits with optional thousands commas and up to 3 decimals (KWD/BHD/OMR use 3),
    // optionally negative for printed cancellations.
    private val amountAfterToken = Regex("""^[ \t]*(-?[0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,3})?)""")
    private val amountBeforeToken = Regex("""(-?[0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,3})?)[ \t]*$""")

    // KRW amount patterns (amount may carry a leading '-' for cancellations)
    private val krwAmountPatternWithWon = Regex("""(-?[0-9]{1,3}(?:,[0-9]{3})+|-?[0-9]+)\s*원""")
    private val krwAmountPatternWithContext = Regex("""(-?[0-9]{1,3}(?:,[0-9]{3})+|-?[0-9]+)\s*(?:일시불|승인|결제)""")

    suspend fun extractAmountInKRW(text: String): Long {
        return extractDetailed(text).amountKRW
    }

    suspend fun extractDetailed(text: String): AmountExtractionResult {
        if (text.isBlank()) return AmountExtractionResult(amountKRW = 0L)

        // 1. Check for Foreign Currency payment first
        val foreignResult = tryExtractForeignCurrency(text)
        if (foreignResult != null) {
            val (amount, code) = foreignResult
            val rate = exchangeRateRepository?.getRateToKRW(code) ?: getFallbackRate(code)
            val krw = (amount * rate).roundToLong()
            return AmountExtractionResult(
                amountKRW = krw,
                currencyCode = code,
                foreignAmount = amount,
                exchangeRate = rate
            )
        }

        // 2. Check for KRW payment
        return AmountExtractionResult(amountKRW = extractKRWAmount(text))
    }

    /**
     * Finds the first currency marker, line by line, whose amount sits right next to it on the
     * same line. The number after a marker is preferred; the number before is used only when
     * nothing follows. Numbers that belong to a time or date ("21:20", "12/09", "2026.12.09")
     * are never amounts. Matching only within a line and preferring the following number keeps a
     * time on the line above ("21:20\nCNY 58.00"), or a card/approval number in front
     * ("1234 USD 12.34"), from being read as the amount.
     */
    private fun tryExtractForeignCurrency(text: String): Pair<Double, String>? {
        var lineStart = 0
        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let { if (it == -1) text.length else it }
            for (token in currencyTokenPattern.findAll(text.substring(lineStart, lineEnd))) {
                val tokenStart = lineStart + token.range.first
                val tokenEnd = lineStart + token.range.last + 1
                val raw = token.value
                val isCode = token.groups["code"] != null
                val isWord = token.groups["word"] != null
                if (isCode && raw !in knownCurrencyCodes) continue

                val candidate = (if (isWord) null else amountAfter(text, tokenEnd, lineEnd))
                    ?: amountBefore(text, lineStart, tokenStart)
                    ?: continue
                val (amountStr, amountStart, amountEnd) = candidate
                val matchStart = minOf(tokenStart, amountStart)
                val matchEnd = maxOf(tokenEnd, amountEnd)
                if (isSurroundedByIgnoreKeyword(text, matchStart, matchEnd)) continue

                var amount = amountStr.replace(",", "").toDoubleOrNull() ?: continue
                if (amount == 0.0) continue
                if (amount > 0 && isSurroundedByCancellationKeyword(text, matchStart, matchEnd)) {
                    amount = -amount
                }
                return Pair(amount, normalizeCurrencyCode(raw))
            }
            lineStart = lineEnd + 1
        }
        return null
    }

    /** Amount directly after a marker on the same line, or null if none or it is part of a time/date. */
    private fun amountAfter(text: String, from: Int, lineEnd: Int): Triple<String, Int, Int>? {
        val m = amountAfterToken.find(text.substring(from, lineEnd)) ?: return null
        val group = m.groups[1]!!
        val start = from + group.range.first
        val end = from + group.range.last + 1
        if (isTimeOrDatePart(text, start, end)) return null
        return Triple(group.value, start, end)
    }

    /** Amount directly before a marker on the same line, or null if none or it is part of a time/date. */
    private fun amountBefore(text: String, lineStart: Int, until: Int): Triple<String, Int, Int>? {
        val m = amountBeforeToken.find(text.substring(lineStart, until)) ?: return null
        val group = m.groups[1]!!
        val start = lineStart + group.range.first
        val end = lineStart + group.range.last + 1
        if (isTimeOrDatePart(text, start, end)) return null
        return Triple(group.value, start, end)
    }

    /**
     * True when the number at [start, end) is glued to more digits or to time/date separators —
     * "21:20", "12/09", "2026.12.09" — rather than standing alone as an amount.
     */
    private fun isTimeOrDatePart(text: String, start: Int, end: Int): Boolean {
        val before = text.getOrNull(start - 1)
        val after = text.getOrNull(end)
        val afterNext = text.getOrNull(end + 1)
        if (before != null && (before.isDigit() || before == ':' || before == '/' || before == '.' || before == ',')) return true
        if (after != null && (after.isDigit() || after == ':' || after == '/')) return true
        // "2026.12.09": the amount pattern stops at "2026.12", leaving ".09" behind.
        if (after == '.' && afterNext != null && afterNext.isDigit()) return true
        return false
    }

    private fun extractKRWAmount(text: String): Long {
        // Match pattern 1: "15,400원"
        for (match in krwAmountPatternWithWon.findAll(text)) {
            if (!isSurroundedByIgnoreKeyword(text, match.range.first, match.range.last)) {
                val amountStr = match.groupValues[1].replace(",", "")
                var amount = amountStr.toLongOrNull()
                if (amount != null && amount != 0L) {
                    if (amount > 0 && isSurroundedByCancellationKeyword(text, match.range.first, match.range.last)) {
                        amount = -amount
                    }
                    return amount
                }
            }
        }

        // Match pattern 2: "15,400 일시불" or "15,400 승인"
        for (match in krwAmountPatternWithContext.findAll(text)) {
            if (!isSurroundedByIgnoreKeyword(text, match.range.first, match.range.last)) {
                val amountStr = match.groupValues[1].replace(",", "")
                var amount = amountStr.toLongOrNull()
                if (amount != null && amount != 0L) {
                    if (amount > 0 && isSurroundedByCancellationKeyword(text, match.range.first, match.range.last)) {
                        amount = -amount
                    }
                    return amount
                }
            }
        }

        return 0L
    }

    private fun isSurroundedByIgnoreKeyword(text: String, startIdx: Int, endIdx: Int): Boolean {
        // Only look within the same line as the match — payment SMS commonly puts
        // "누적/잔액" totals on their own line, which must not disqualify the actual
        // payment amount on a preceding/following line.
        val lineStart = (text.lastIndexOf('\n', (startIdx - 1).coerceAtLeast(0)) + 1).coerceAtLeast(0)

        // Prefix-only: every ignoreKeyword (누적/잔액/한도/...) grammatically labels the
        // number that FOLLOWS it in Korean SMS ("누적 300원", "잔액 125,000원"), never the
        // number before it. A suffix check was tried previously but broke compact formats
        // like "6,500원누적 100,052원" (no separator): the trailing "누적" there is the label
        // for the *next* amount, not a descriptor of this one, yet a suffix window would
        // wrongly disqualify this match too — silently dropping real transaction/cancellation
        // amounts. Checking only the prefix still correctly excludes the cumulative-total
        // number itself, since the label always precedes that number.
        val prefixStart = (startIdx - 20).coerceAtLeast(lineStart)
        val prefix = text.substring(prefixStart, startIdx)

        return ignoreKeywords.any { prefix.contains(it) }
    }

    private fun isSurroundedByCancellationKeyword(text: String, startIdx: Int, endIdx: Int): Boolean {
        // Same-line window check, mirroring isSurroundedByIgnoreKeyword, but used to flip
        // an otherwise-positive amount to negative (e.g. "15,400원 승인취소").
        val lineStart = (text.lastIndexOf('\n', (startIdx - 1).coerceAtLeast(0)) + 1).coerceAtLeast(0)
        val lineEndCandidate = text.indexOf('\n', endIdx)
        val lineEnd = if (lineEndCandidate == -1) text.length else lineEndCandidate

        val prefixStart = (startIdx - 20).coerceAtLeast(lineStart)
        val prefix = text.substring(prefixStart, startIdx)

        val suffixEnd = (endIdx + 15).coerceAtMost(lineEnd)
        val suffix = text.substring(endIdx, suffixEnd)

        for (keyword in cancellationKeywords) {
            if (prefix.contains(keyword) || suffix.contains(keyword)) {
                return true
            }
        }
        return false
    }

    private fun normalizeCurrencyCode(symbolOrCode: String): String {
        return when (symbolOrCode) {
            "$", "US$", "달러" -> "USD"
            "HK$" -> "HKD"
            "NT$" -> "TWD"
            "NZ$" -> "NZD"
            "S$" -> "SGD"
            "A$" -> "AUD"
            "C$" -> "CAD"
            "€", "유로" -> "EUR"
            "¥", "￥", "円", "JP¥", "엔", "엔화" -> "JPY"
            "元", "CN¥", "위안", "RMB" -> "CNY"
            "£", "파운드" -> "GBP"
            "바트" -> "THB"
            else -> symbolOrCode.uppercase()
        }
    }

    private fun getFallbackRate(code: String): Double {
        // Only used when no ExchangeRateRepository is supplied (e.g. unit tests) —
        // production code always goes through ExchangeRateRepositoryImpl's live-rate lookup.
        return fallbackRatesKRW[code.uppercase()] ?: 1350.0
    }

    companion object {
        // Rough KRW-per-unit reference rates, used purely as a last-resort fallback.
        val fallbackRatesKRW = mapOf(
            "USD" to 1420.0, "EUR" to 1638.0, "JPY" to 8.92, "CNY" to 210.6, "GBP" to 1916.0,
            "THB" to 39.0, "VND" to 0.056, "PHP" to 24.0, "IDR" to 0.088, "MYR" to 300.0,
            "SGD" to 1050.0, "HKD" to 182.0, "TWD" to 44.0, "AUD" to 930.0, "CAD" to 1030.0,
            "CHF" to 1650.0, "NZD" to 850.0, "INR" to 17.0, "AED" to 387.0, "SAR" to 379.0,
            "RUB" to 14.0, "TRY" to 40.0, "MXN" to 70.0, "BRL" to 260.0, "ZAR" to 75.0,
            "DKK" to 205.0, "SEK" to 135.0, "NOK" to 130.0, "PLN" to 355.0, "CZK" to 60.0,
            "HUF" to 3.8, "ILS" to 385.0, "KWD" to 4600.0, "QAR" to 390.0, "BHD" to 3770.0,
            "OMR" to 3690.0, "EGP" to 28.0, "PKR" to 5.0, "BDT" to 12.0, "LKR" to 4.6,
            "NPR" to 10.5, "KHR" to 0.35, "LAK" to 0.065, "MMK" to 0.65, "MOP" to 177.0,
            "BND" to 1050.0, "FJD" to 630.0
        )
    }
}
