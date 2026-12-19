package io.github.psmoke82.smsforwarder.domain.parser

import io.github.psmoke82.smsforwarder.domain.model.Filter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class SummationResetResult(
    val updatedFilter: Filter,
    val monthlyWasReset: Boolean,
    val yearlyWasReset: Boolean
)

object SummationPeriodEngine {

    /**
     * Summation periods follow Korean card billing, so every period boundary and label is
     * computed in Korean time. Using the phone's time zone moved the boundaries abroad: in
     * China (UTC+8) the year seemed to start at Jan 1 01:00 KST, later than the stored
     * Jan 1 00:00 KST, and the next payment wiped the yearly and monthly totals.
     */
    val PERIOD_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    /** A calendar in Korean time set to [timestamp]. */
    fun calendarAt(timestamp: Long = System.currentTimeMillis()): Calendar =
        Calendar.getInstance(PERIOD_TIME_ZONE, Locale.KOREA).apply { timeInMillis = timestamp }

    /** Midnight (Korean time) of the day that contains [timestamp]. */
    fun dayStartCalendar(timestamp: Long = System.currentTimeMillis()): Calendar =
        calendarAt(timestamp).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

    /** Formats [timestamp] in Korean time, e.g. "yy.MM" for a period label. */
    fun formatPeriod(pattern: String, timestamp: Long): String =
        SimpleDateFormat(pattern, Locale.KOREA).apply { timeZone = PERIOD_TIME_ZONE }.format(Date(timestamp))

    /**
     * Checks if a monthly or yearly reset is required for the given filter at currentTimestamp.
     * Returns updated filter with totals reset if a new period has started.
     */
    fun evaluateAndReset(filter: Filter, currentTimestamp: Long = System.currentTimeMillis()): SummationResetResult {
        if (!filter.isSummationEnabled) {
            return SummationResetResult(filter, monthlyWasReset = false, yearlyWasReset = false)
        }

        val eventCal = dayStartCalendar(currentTimestamp)

        // 1. Calculate the Monthly Period Start Timestamp for current event
        val currentMonthlyCycleStart = getMonthlyCycleStartTimestamp(eventCal, filter)

        val monthlyResetNeeded = filter.lastMonthlyResetTime < currentMonthlyCycleStart

        // 2. Calculate the Yearly Period Start Timestamp for current event (Jan 1 00:00:00 of current year)
        val currentYearlyCycleStart = getYearlyCycleStartTimestamp(currentTimestamp)

        val yearlyResetNeeded = filter.lastYearlyResetTime < currentYearlyCycleStart

        var newMonthlyTotal = filter.monthlyTotal
        var newYearlyTotal = filter.yearlyTotal
        var newLastMonthlyResetTime = filter.lastMonthlyResetTime
        var newLastYearlyResetTime = filter.lastYearlyResetTime

        if (monthlyResetNeeded) {
            newMonthlyTotal = 0L
            newLastMonthlyResetTime = currentMonthlyCycleStart
        }

        if (yearlyResetNeeded) {
            newYearlyTotal = 0L
            newLastYearlyResetTime = currentYearlyCycleStart
        }

        val updatedFilter = filter.copy(
            monthlyTotal = newMonthlyTotal,
            yearlyTotal = newYearlyTotal,
            lastMonthlyResetTime = newLastMonthlyResetTime,
            lastYearlyResetTime = newLastYearlyResetTime
        )

        return SummationResetResult(
            updatedFilter = updatedFilter,
            monthlyWasReset = monthlyResetNeeded,
            yearlyWasReset = yearlyResetNeeded
        )
    }

    /**
     * Calculates the timestamp of Jan 1, 00:00:00 of the year containing currentTimestamp.
     */
    fun getYearlyCycleStartTimestamp(currentTimestamp: Long): Long {
        return calendarAt(currentTimestamp).apply {
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /**
     * Calculates the timestamp of the start of the monthly period containing eventCal.
     */
    fun getMonthlyCycleStartTimestamp(eventCal: Calendar, filter: Filter): Long {
        // Read the instant in Korean time whatever zone the caller's calendar is in.
        val cal = calendarAt(eventCal.timeInMillis)

        val targetDay = when (filter.startDayType) {
            "MONTH_START" -> 1
            "MONTH_END" -> getClampedDay(cal, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            else -> getClampedDay(cal, filter.startDayValue)
        }

        // If today is before the target day of current month, cycle start is in previous month.
        // This alone is sufficient to derive the correct cycle for any start-day setting — a
        // separate 전월/당월 month offset used to be layered on top of this and double-shifted
        // the result (e.g. specific-day 14 would resolve two months back instead of one), so it
        // has been removed; the start day is now the only input that determines the cycle.
        if (cal.get(Calendar.DAY_OF_MONTH) < targetDay) {
            cal.add(Calendar.MONTH, -1)
        }

        val finalDay = when (filter.startDayType) {
            "MONTH_START" -> 1
            "MONTH_END" -> cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            else -> getClampedDay(cal, filter.startDayValue)
        }

        cal.set(Calendar.DAY_OF_MONTH, finalDay)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        return cal.timeInMillis
    }

    /**
     * Start of the monthly period that follows the one starting at [periodStart] — the exclusive
     * end of that period. Resolved from the last day of the next calendar month so a MONTH_END
     * cycle (e.g. Feb 28 -> Mar 31) and a specific-day cycle (e.g. Nov 14 -> Dec 14) both land right.
     */
    fun getNextMonthlyCycleStart(periodStart: Long, filter: Filter): Long {
        val cal = calendarAt(periodStart).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, 1)
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }
        return getMonthlyCycleStartTimestamp(cal, filter)
    }

    /**
     * Clamps day value to the actual maximum day of the target month in calendar (e.g. 28/29 for Feb, 30 for Apr).
     */
    fun getClampedDay(cal: Calendar, targetDay: Int): Int {
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        return targetDay.coerceIn(1, maxDay)
    }

    /**
     * Human-readable label for the filter's current monthly period, e.g. "26.08" —
     * derived from lastMonthlyResetTime (the start of the currently-accumulating period),
     * falling back to "now"'s cycle start when a reset hasn't happened yet (lastMonthlyResetTime == 0).
     */
    fun getMonthlyPeriodLabel(filter: Filter, referenceTimestamp: Long = System.currentTimeMillis()): String {
        return formatPeriod("yy.MM", getMonthlyPeriodStart(filter, referenceTimestamp))
    }

    /**
     * Start of the filter's currently-accumulating monthly period — the timestamp
     * getMonthlyPeriodLabel labels. Exposed so callers that need to record the period
     * itself (e.g. writing the in-progress total into a backup) stay in step with the label.
     */
    fun getMonthlyPeriodStart(filter: Filter, referenceTimestamp: Long = System.currentTimeMillis()): Long {
        if (filter.lastMonthlyResetTime > 0) return filter.lastMonthlyResetTime
        val eventCal = dayStartCalendar(referenceTimestamp)
        return getMonthlyCycleStartTimestamp(eventCal, filter)
    }

    /**
     * "MM.dd ~ MM.dd" range label for the filter's currently-accumulating monthly period —
     * used where a compact "yy.MM" label isn't enough (e.g. widget UI) to show a custom
     * (non-1st-of-month) cycle's actual start/end dates. Derived from the same cycle-start
     * timestamp as getMonthlyPeriodLabel, one cycle forward minus a day for the end.
     */
    fun getMonthlyPeriodRangeLabel(filter: Filter, referenceTimestamp: Long = System.currentTimeMillis()): String {
        val startMillis = getMonthlyPeriodStart(filter, referenceTimestamp)
        val startCal = calendarAt(startMillis)
        val endCal = (startCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            add(Calendar.DAY_OF_MONTH, -1)
        }
        return "${formatPeriod("MM.dd", startCal.timeInMillis)} ~ ${formatPeriod("MM.dd", endCal.timeInMillis)}"
    }

    /**
     * Human-readable label for the filter's current yearly period, e.g. "26" —
     * derived from lastYearlyResetTime, falling back to "now"'s year when unset.
     */
    fun getYearlyPeriodLabel(filter: Filter, referenceTimestamp: Long = System.currentTimeMillis()): String {
        val periodStart = if (filter.lastYearlyResetTime > 0) {
            filter.lastYearlyResetTime
        } else {
            referenceTimestamp
        }
        return formatPeriod("yy", periodStart)
    }

    /**
     * Start of the filter's currently-accumulating yearly period, the counterpart to
     * getMonthlyPeriodStart. Unlike getYearlyPeriodLabel's fallback — which only needs a
     * timestamp somewhere inside the year to format it — this normalizes to Jan 1, so a
     * restore can write it straight into lastYearlyResetTime.
     */
    fun getYearlyPeriodStart(filter: Filter, referenceTimestamp: Long = System.currentTimeMillis()): Long {
        if (filter.lastYearlyResetTime > 0) return filter.lastYearlyResetTime
        return getYearlyCycleStartTimestamp(referenceTimestamp)
    }
}
