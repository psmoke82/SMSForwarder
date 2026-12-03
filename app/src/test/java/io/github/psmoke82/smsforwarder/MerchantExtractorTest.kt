package io.github.psmoke82.smsforwarder

import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.parser.MerchantExtractor
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class MerchantExtractorTest {

    @Test
    fun hyundai_merchantLineAfterApprovalHeader() {
        val body = "홍길동 님, 현대 지마켓스마일승인 30,290원 일시불, 12/1 13:08 \n G마켓_스마일카드 \n 누적376,860원"
        assertEquals("G마켓_스마일카드", MerchantExtractor.extract(body))
    }

    @Test
    fun samsung_merchantSharesLineWithDateTime() {
        val body = "[Web발신] 삼성1234승인 홍*동\n6,100원 일시불\n11/30 11:28 삼성전자(주)\n누적270,502원"
        assertEquals("삼성전자(주)", MerchantExtractor.extract(body))
    }

    @Test
    fun woori_merchantOnLastLine() {
        val body = "[일시불.승인(1234)]11/26 15:34\n18,200원\n누적:519,740원\n아폴로치과의원"
        assertEquals("아폴로치과의원", MerchantExtractor.extract(body))
    }

    @Test
    fun samsungCancel_merchantKept() {
        val body = "[Web발신] 삼성1234취소 홍*동\n-125,100원 일시불\n11/01 16:05 신세계사우스시티\n누적1,270,102원"
        assertEquals("신세계사우스시티", MerchantExtractor.extract(body))
    }

    @Test
    fun bc_cardHeaderLineIgnoredInFavourOfLastLine() {
        val body = "[Web발신] 광주BC 신용1234\n홍길*님\n10/14 14:01 \n일시불 36,900원\n누적 350,670원\n엘지전자"
        assertEquals("엘지전자", MerchantExtractor.extract(body))
    }

    @Test
    fun hyundaiCancel_payTypeAndDateOnlyLineDropped() {
        val body = "현대카드\n\n홍길동 님, 현대 지마켓스마일 승인취소 30,988원\n\n일시불, 9/5 18:46\n\nSSG_COM"
        assertEquals("SSG_COM", MerchantExtractor.extract(body))
    }

    @Test
    fun foreignCurrency_currencyLineDropped() {
        val body = "[Web발신]\n삼성1234해외승인 홍*동\nUSD -1.00\n09/04 10:01 ALIBABACLOUD"
        assertEquals("ALIBABACLOUD", MerchantExtractor.extract(body))
    }

    @Test
    fun foreignMerchantWithAsterisk_kept() {
        val body = "[Web발신] 카드12\r\n삼성1234해외승인 홍*동\r\nJPY 2,280\r\n07/15 20:54 GOOGLE*YOUTUBEPREMIUM"
        assertEquals("GOOGLE*YOUTUBEPREMIUM", MerchantExtractor.extract(body))
    }

    @Test
    fun samsungPostPaidTransit_usesServiceLine() {
        assertEquals(
            "08월접수 후불하이패스",
            MerchantExtractor.extract("[Web발신] [삼성카드]1234\r\n08월접수 후불하이패스\r\n사용합계\r\n9,700원")
        )
        assertEquals(
            "09월접수 후불교통",
            MerchantExtractor.extract("[Web발신] [삼성카드]1234\r\n09월접수 후불교통\r\n(버스+지하철+통행료)\r\n합계 8,800원")
        )
    }

    @Test
    fun singleLine_usesTextAfterLastAmount() {
        val body = "[Web발신] [광주카드](카드12)홍길*님 04/22 07:52 일시불 취소 60,490원누적 221,680원(주)와이즐리컴퍼"
        assertEquals("(주)와이즐리컴퍼", MerchantExtractor.extract(body))
    }

    @Test
    fun nothingRecognisable_fallsBackToWholeMessageOnOneLine() {
        val body = "[Web발신] 결제 안내\n홍*동 12,000원"
        assertEquals("결제 안내", MerchantExtractor.extract(body))
        assertEquals("홍길동 님 승인", MerchantExtractor.extract("홍길동 님\n승인"))
    }

    @Test
    fun nextMonthlyCycleStart_specificDayAndMonthEnd() {
        fun ts(year: Int, month: Int, day: Int) = Calendar.getInstance().apply {
            clear()
            set(year, month, day, 0, 0, 0)
        }.timeInMillis

        val specificDay = Filter(
            name = "f", recipientPhoneNumber = "01012345678", messageTemplate = "%mb%",
            isSummationEnabled = true, startDayType = "SPECIFIC_DAY", startDayValue = 14
        )
        assertEquals(
            ts(2026, Calendar.DECEMBER, 14),
            SummationPeriodEngine.getNextMonthlyCycleStart(ts(2026, Calendar.NOVEMBER, 14), specificDay)
        )

        val monthEnd = specificDay.copy(startDayType = "MONTH_END")
        assertEquals(
            ts(2026, Calendar.MARCH, 31),
            SummationPeriodEngine.getNextMonthlyCycleStart(ts(2026, Calendar.FEBRUARY, 28), monthEnd)
        )

        val monthStart = specificDay.copy(startDayType = "MONTH_START")
        assertEquals(
            ts(2027, Calendar.JANUARY, 1),
            SummationPeriodEngine.getNextMonthlyCycleStart(ts(2026, Calendar.DECEMBER, 1), monthStart)
        )
    }
}
