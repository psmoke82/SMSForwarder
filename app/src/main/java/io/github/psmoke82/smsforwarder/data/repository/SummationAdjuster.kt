package io.github.psmoke82.smsforwarder.data.repository

import androidx.room.withTransaction
import io.github.psmoke82.smsforwarder.data.local.AppDatabase
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Moves one log's amount out of (or back into) the totals it belongs to, together with the
 * log's "excluded from sum" flag, in a single transaction.
 *
 * The month is the filter's billing cycle that contains the log's time: the running
 * monthlyTotal when that is the current cycle, otherwise the settled summary row.
 * The running yearlyTotal changes only when the log falls in the current year; earlier years
 * are derived from the summary rows, which the monthly change already covers.
 */
class SummationAdjuster(private val database: AppDatabase) {

    sealed interface Result {
        data object Changed : Result
        data object Unchanged : Result
        data class Failed(val reason: String) : Result
    }

    /**
     * Sets one month's total to [newTotal]: the running monthlyTotal for the current cycle,
     * otherwise that month's settled summary row (created if the month had none).
     * The difference is applied to the running yearlyTotal as well when the month is in the current year.
     */
    suspend fun setMonthTotal(filterId: Long, periodLabel: String, periodStartTimestamp: Long, newTotal: Long): Result =
        database.withTransaction {
            val filterDao = database.filterDao()
            val summaryDao = database.filterMonthlySummaryDao()
            val filter = filterDao.getFilterById(filterId)?.toDomain()
                ?: return@withTransaction Result.Failed("필터를 찾을 수 없습니다.")

            val isCurrentCycle = periodStartTimestamp >= SummationPeriodEngine.getMonthlyPeriodStart(filter)
            val oldTotal = if (isCurrentCycle) {
                filter.monthlyTotal
            } else {
                summaryDao.getSummary(filterId, periodLabel)?.totalAmount ?: 0L
            }
            val delta = newTotal - oldTotal
            if (delta == 0L) return@withTransaction Result.Unchanged

            if (isCurrentCycle) {
                filterDao.adjustMonthlyTotal(filterId, delta)
            } else {
                summaryDao.incrementAmount(filterId, filter.name, periodLabel, periodStartTimestamp, delta)
            }
            if (SummationPeriodEngine.getYearlyCycleStartTimestamp(periodStartTimestamp) >= SummationPeriodEngine.getYearlyPeriodStart(filter)) {
                filterDao.adjustYearlyTotal(filterId, delta)
            }
            Result.Changed
        }

    suspend fun setExcluded(logId: Long, excluded: Boolean): Result = database.withTransaction {
        val logDao = database.logDao()
        val filterDao = database.filterDao()
        val log = logDao.getLogById(logId) ?: return@withTransaction Result.Failed("기록을 찾을 수 없습니다.")
        if (log.isExcludedFromSum == excluded) return@withTransaction Result.Unchanged

        // Amount 0 or summation off: nothing was ever summed, so only the flag changes.
        if (!log.isSummationEnabled || log.extractedAmountKRW == 0L) {
            logDao.setExcludedFromSum(logId, excluded)
            return@withTransaction Result.Changed
        }

        val filterEntity = (if (log.filterId > 0) filterDao.getFilterById(log.filterId) else null)
            ?: filterDao.getFilterByName(log.filterName)
            ?: return@withTransaction Result.Failed("필터 '${log.filterName}'를 찾을 수 없어 합계를 고칠 수 없습니다.")
        val filter = filterEntity.toDomain()
        val delta = if (excluded) -log.extractedAmountKRW else log.extractedAmountKRW

        val eventDay = Calendar.getInstance().apply {
            timeInMillis = log.timestamp
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val logCycleStart = SummationPeriodEngine.getMonthlyCycleStartTimestamp(eventDay, filter)
        if (logCycleStart >= SummationPeriodEngine.getMonthlyPeriodStart(filter)) {
            filterDao.adjustMonthlyTotal(filter.id, delta)
        } else {
            database.filterMonthlySummaryDao().incrementAmount(
                filterId = filter.id,
                filterName = filter.name,
                periodLabel = SimpleDateFormat("yy.MM", Locale.KOREA).format(Date(logCycleStart)),
                periodStartTimestamp = logCycleStart,
                amountDelta = delta
            )
        }

        if (SummationPeriodEngine.getYearlyCycleStartTimestamp(log.timestamp) >= SummationPeriodEngine.getYearlyPeriodStart(filter)) {
            filterDao.adjustYearlyTotal(filter.id, delta)
        }

        logDao.setExcludedFromSum(logId, excluded)
        Result.Changed
    }
}
