package io.github.psmoke82.smsforwarder

import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Periods are Korean billing periods: they must not move when the phone's time zone
 * changes abroad. A payment in China (UTC+8) used to see the year start at
 * Jan 1 01:00 KST, which is later than the stored Jan 1 00:00 KST, and wiped the yearly total.
 */
class SummationTimeZoneTest {

    private val kst = TimeZone.getTimeZone("Asia/Seoul")
    private lateinit var originalDefault: TimeZone

    @Before
    fun setUp() {
        originalDefault = TimeZone.getDefault()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalDefault)
    }

    private fun kstMillis(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        Calendar.getInstance(kst).apply {
            clear()
            set(year, month - 1, day, hour, minute)
        }.timeInMillis

    private fun filter(startDay: Int, monthlyStart: Long, yearlyStart: Long) = Filter(
        name = "카드",
        recipientPhoneNumber = "01012345678",
        messageTemplate = "%mb%",
        isSummationEnabled = true,
        startMonthOffset = 0,
        startDayType = "SPECIFIC_DAY",
        startDayValue = startDay,
        monthlyTotal = 100_000L,
        yearlyTotal = 4_000_000L,
        lastMonthlyResetTime = monthlyStart,
        lastYearlyResetTime = yearlyStart
    )

    @Test
    fun periodStartsStayKoreanWhenPhoneIsInChina() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
        val payment = kstMillis(2026, 12, 15, 15, 29)

        assertEquals(kstMillis(2026, 1, 1), SummationPeriodEngine.getYearlyCycleStartTimestamp(payment))
        val f = filter(13, kstMillis(2026, 12, 13), kstMillis(2026, 1, 1))
        assertEquals(
            kstMillis(2026, 12, 13),
            SummationPeriodEngine.getMonthlyCycleStartTimestamp(SummationPeriodEngine.dayStartCalendar(payment), f)
        )
    }

    @Test
    fun noResetAbroadWithinSamePeriod() {
        listOf("Asia/Shanghai", "Australia/Sydney", "America/Los_Angeles", "Europe/Paris").forEach { zone ->
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            val f = filter(13, kstMillis(2026, 12, 13), kstMillis(2026, 1, 1))
            val result = SummationPeriodEngine.evaluateAndReset(f, kstMillis(2026, 12, 15, 15, 29))
            assertFalse("monthly reset in $zone", result.monthlyWasReset)
            assertFalse("yearly reset in $zone", result.yearlyWasReset)
        }
    }

    @Test
    fun labelsUseKoreanDatesAbroad() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
        // Dec 1 00:00 KST is still Nov 30 in China.
        val f = filter(1, kstMillis(2026, 12, 1), kstMillis(2026, 1, 1))
        assertEquals("26.12", SummationPeriodEngine.getMonthlyPeriodLabel(f))
        assertEquals("26", SummationPeriodEngine.getYearlyPeriodLabel(f))
        assertEquals("26.12", SummationPeriodEngine.formatPeriod("yy.MM", kstMillis(2026, 12, 1)))
    }

    @Test
    fun nextCycleStartIsKoreanAbroad() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        val f = filter(13, kstMillis(2026, 11, 13), kstMillis(2026, 1, 1))
        assertEquals(kstMillis(2026, 12, 13), SummationPeriodEngine.getNextMonthlyCycleStart(kstMillis(2026, 11, 13), f))
    }

    /** Every time zone the JVM knows, at both edges of a year and a billing month. */
    @Test
    fun noFalseResetAndCorrectResetInEveryTimeZone() {
        val f = filter(13, kstMillis(2026, 12, 13), kstMillis(2026, 1, 1))
        TimeZone.getAvailableIDs().forEach { zone ->
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            listOf(kstMillis(2026, 12, 13, 0, 0), kstMillis(2026, 12, 31, 23, 59), kstMillis(2027, 1, 12, 23, 59)).forEach { t ->
                val r = SummationPeriodEngine.evaluateAndReset(f, t)
                assertEquals("monthly at $t in $zone", t >= kstMillis(2027, 1, 13), r.monthlyWasReset)
                assertEquals("yearly at $t in $zone", t >= kstMillis(2027, 1, 1), r.yearlyWasReset)
            }
            val newYear = SummationPeriodEngine.evaluateAndReset(f, kstMillis(2027, 1, 13, 0, 0))
            assertEquals("new month in $zone", true, newYear.monthlyWasReset)
            assertEquals("new year in $zone", true, newYear.yearlyWasReset)
            assertEquals("label in $zone", "27.01", SummationPeriodEngine.getMonthlyPeriodLabel(newYear.updatedFilter))
            assertEquals("year label in $zone", "27", SummationPeriodEngine.getYearlyPeriodLabel(newYear.updatedFilter))
        }
    }
}
