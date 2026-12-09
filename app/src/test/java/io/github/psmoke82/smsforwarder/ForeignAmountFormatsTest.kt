package io.github.psmoke82.smsforwarder

import io.github.psmoke82.smsforwarder.domain.parser.AmountExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Overseas approval SMS layouts. The number next to a currency must be the amount, never a
 * time, date, card number or approval number elsewhere on the line or on the line above.
 */
class ForeignAmountFormatsTest {

    private val extractor = AmountExtractor(null)

    private fun check(message: String, code: String, amount: Double) = runBlocking {
        val r = extractor.extractDetailed(message)
        assertEquals("currency for: $message", code, r.currencyCode)
        assertEquals("amount for: $message", amount, r.foreignAmount!!, 0.0001)
    }

    // --- Neighbouring numbers that are not the amount ---
    @Test fun timeOnLineAbove() = check("[카드12] 홍길동님 해외승인\n12/09 21:20\nCNY 58.00 (일시불)\nSTARBUCKS SHANGHAI\n누적 1,234,000원", "CNY", 58.0)
    @Test fun timeOnLineAboveJpy() = check("[카드12] 홍길동님 해외승인\n12/09 21:20\nJPY 3,200 (일시불)\nFAMILYMART TOKYO\n누적 1,234,000원", "JPY", 3200.0)
    @Test fun timeBeforeCodeSameLine() = check("[신한카드] 해외승인 홍*동 12/09 21:20 USD 12.34 AMAZON", "USD", 12.34)
    @Test fun dateBeforeCodeSameLine() = check("[현대카드] 해외승인 12/09 USD 10.50 Amazon", "USD", 10.50)
    @Test fun cardLast4BeforeCode() = check("[카드] 1234 USD 12.34 해외승인 AMAZON", "USD", 12.34)
    @Test fun approvalNumberBeforeCode() = check("[카드] 해외승인 승인번호 12345678 USD 12.34", "USD", 12.34)
    @Test fun amountBeforeCodeDateAfter() = check("[하나카드] 해외승인 1,000.00 THB 08/04 Bangkok", "THB", 1000.0)
    @Test fun dateThenAmountBeforeCode() = check("[하나카드] 해외승인 12/09 1,000.00 THB Bangkok", "THB", 1000.0)
    @Test fun codeAmountThenDottedDate() = check("[카드] 해외승인 홍*동 JPY 3,200 2026.12.09 21:20 LAWSON", "JPY", 3200.0)
    @Test fun amountLineThenTime() = check("[카드] 해외승인\nCNY 58.00\n12/09 21:20", "CNY", 58.0)
    @Test fun lowercaseWordIsNotCurrency() = check("[카드] 해외승인 홍*동 USD 5.00 12/09 21:20 2 try shop", "USD", 5.0)

    // --- Layouts that already worked, kept from regressing ---
    @Test fun codeGluedToAmount() = check("[롯데카드] 해외승인 홍*동 USD12.34(일시불) 12/09 21:20 AMAZON", "USD", 12.34)
    @Test fun amountGluedToCode() = check("[NH카드] 해외승인 홍*동 12.34USD 12/09 21:20 AMAZON 누적 500,000원", "USD", 12.34)
    @Test fun amountCodeOwnLine() = check("하나1*2*승인\n홍*동\n12.34 USD\n12/09 21:20\nAMAZON", "USD", 12.34)
    @Test fun dollarWord() = check("[삼성카드] 해외승인 홍*동\n12.34달러\n12/09 21:20 AMAZON", "USD", 12.34)
    @Test fun dollarWordWithMihwa() = check("[우리카드] 해외승인 홍*동 12/09 21:20 미화12.34달러 AMAZON", "USD", 12.34)
    @Test fun yenWord() = check("[카드] 해외승인 홍*동 3,200엔 12/09 21:20 FAMILYMART", "JPY", 3200.0)
    @Test fun usDollarPrefix() = check("[카드] 해외승인 홍*동 US$ 12.34 12/09 21:20 AMAZON", "USD", 12.34)
    @Test fun vndLarge() = check("[카드] 해외승인 홍*동 VND 1,250,000 12/09 21:20 HANOI", "VND", 1250000.0)
    @Test fun cancellationNegates() = check("[카드] 해외승인취소 홍*동 USD 12.34 12/09 21:20 AMAZON", "USD", -12.34)

    // --- Currency spellings that used to be missed or misread ---
    @Test fun yuanWord() = check("[카드] 해외승인 홍*동 58.00위안 12/09 21:20 STARBUCKS", "CNY", 58.0)
    @Test fun rmbCode() = check("[카드] 해외승인 홍*동 RMB 58.00 12/09 21:20 STARBUCKS", "CNY", 58.0)
    @Test fun yuanSign() = check("[카드] 해외승인 홍*동 58.00元 12/09 21:20 STARBUCKS", "CNY", 58.0)
    @Test fun fullwidthYen() = check("[카드] 해외승인 홍*동 ￥3,200 12/09 21:20 FAMILYMART", "JPY", 3200.0)
    @Test fun yenSign() = check("[카드] 해외승인 홍*동 3,200円 12/09 21:20 FAMILYMART", "JPY", 3200.0)
    @Test fun yenhwaWord() = check("[카드] 해외승인 홍*동 3,200엔화 12/09 21:20 FAMILYMART", "JPY", 3200.0)
    @Test fun hongKongDollar() = check("[카드] 해외승인 홍*동 HK$ 100.00 12/09 21:20 7-ELEVEN", "HKD", 100.0)
    @Test fun singaporeDollar() = check("[카드] 해외승인 홍*동 S$12.50 12/09 21:20 CHANGI", "SGD", 12.5)
    @Test fun taiwanDollar() = check("[카드] 해외승인 홍*동 NT$ 350 12/09 21:20 TAIPEI", "TWD", 350.0)
    @Test fun poundWord() = check("[카드] 해외승인 홍*동 12.50파운드 12/09 21:20 LONDON", "GBP", 12.5)
    @Test fun bahtWord() = check("[카드] 해외승인 홍*동 1,000바트 12/09 21:20 BANGKOK", "THB", 1000.0)
    @Test fun threeDecimalCurrency() = check("[카드] 해외승인 홍*동 KWD 1.250 12/09 21:20 AVENUES", "KWD", 1.25)

    // --- Korean words containing a currency word must not become a currency ---
    @Test fun koreanWordEndingInYenIsNotYen() = runBlocking {
        val r = extractor.extractDetailed("[카드] 홍*동 승인 이번엔 15,400원 일시불")
        assertNull(r.currencyCode)
        assertEquals(15400L, r.amountKRW)
    }
}
