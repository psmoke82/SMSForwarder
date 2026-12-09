package io.github.psmoke82.smsforwarder.service

import android.content.Context
import android.util.Log
import io.github.psmoke82.smsforwarder.data.local.AppDatabase
import io.github.psmoke82.smsforwarder.data.local.entity.FilterMonthlySummaryEntity
import io.github.psmoke82.smsforwarder.data.local.entity.LogEntity
import io.github.psmoke82.smsforwarder.data.repository.ExchangeRateRepositoryImpl
import io.github.psmoke82.smsforwarder.data.repository.UserPreferencesRepository
import io.github.psmoke82.smsforwarder.domain.held.ForwardHoldPolicy
import io.github.psmoke82.smsforwarder.domain.held.HELD_DISCARDED_MESSAGE
import io.github.psmoke82.smsforwarder.domain.held.HeldResendPlanner
import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.parser.AmountExtractionResult
import io.github.psmoke82.smsforwarder.domain.parser.AmountExtractor
import io.github.psmoke82.smsforwarder.domain.parser.FilterEvaluator
import io.github.psmoke82.smsforwarder.domain.parser.MessageDeduplicator
import io.github.psmoke82.smsforwarder.domain.parser.NotificationMeta
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import io.github.psmoke82.smsforwarder.domain.parser.TemplateParser
import io.github.psmoke82.smsforwarder.utils.SensitiveLog
import io.github.psmoke82.smsforwarder.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class HeldResendResult(val sent: Int, val failed: Int, val discarded: Int)

/** One incoming message, normalized from either an SMS broadcast or a posted notification. */
data class IncomingMessage(
    val packageName: String,
    val appName: String,
    val title: String,
    val body: String,
    val subText: String,
    val timestamp: Long
)

/**
 * Shared match → accumulate → template → send → log pipeline for SmsReceiver and
 * SmsNotificationListenerService. Both used to carry their own copy of this logic, so every
 * fix had to be made twice and the copies had started to drift.
 */
object ForwardingPipeline {

    private const val TAG = "ForwardingPipeline"

    /**
     * Process-wide scope. Work outlives the receiver/service instance that started it: a new
     * SmsReceiver object is created per broadcast, and the listener service can be unbound
     * and recreated by the system at any time, so per-instance scopes either leaked or tied
     * in-flight forwarding to an object that was already gone.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val filterEvaluator = FilterEvaluator()
    private val templateParser = TemplateParser()

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "[메시지 처리 중 오류 발생]", e)
        }
    }

    private val resendMutex = Mutex()

    /**
     * Sends the user's chosen held messages oldest first, exactly as stored, and settles the rest
     * as not sent. Rows are updated in place, never re-inserted, so nothing is summed twice.
     * The mutex plus the per-row [LogDao.isStillHeld] check keep a double tap from sending twice.
     */
    suspend fun resendHeld(context: Context, selectedIds: Set<Long>): HeldResendResult = resendMutex.withLock {
        val appContext = context.applicationContext
        val logDao = AppDatabase.getInstance(appContext).logDao()
        val plan = HeldResendPlanner.plan(logDao.getHeldLogs().map { it.toDomain() }, selectedIds)
        val smsSender = SmsSender(appContext)
        var sent = 0
        var failed = 0
        var discarded = 0

        withContext(NonCancellable) {
            for (item in plan.toSend) {
                if (!logDao.isStillHeld(item.logId)) continue
                val result = smsSender.sendSms(item.recipientNumber, item.message)
                logDao.markHeldResult(item.logId, result.isSuccess, result.exceptionOrNull()?.localizedMessage)
                if (result.isSuccess) sent++ else failed++
            }
            for (id in plan.toDiscard) {
                if (!logDao.isStillHeld(id)) continue
                logDao.markHeldResult(id, false, HELD_DISCARDED_MESSAGE)
                discarded++
            }
        }
        WidgetUpdater.refreshAll(appContext)
        RoamingMonitor.syncHeldNotice(appContext)
        Log.i(TAG, "[보류 문자 처리] 전송 $sent, 실패 $failed, 보내지 않음 $discarded")
        HeldResendResult(sent, failed, discarded)
    }

    suspend fun process(context: Context, message: IncomingMessage) {
        val appContext = context.applicationContext
        val database = AppDatabase.getInstance(appContext)
        val activeFilters = database.filterDao().getActiveFilters().map { it.toDomain() }

        Log.d(TAG, "[2단계: 필터 매칭 시작] 활성 필터 ${activeFilters.size}개 (수신 앱: ${message.packageName})")
        if (activeFilters.isEmpty()) {
            Log.w(TAG, "[필터 매칭 종료] 등록되어 활성화된 필터가 없습니다.")
            return
        }

        val amountExtractor = AmountExtractor(ExchangeRateRepositoryImpl(appContext))
        val smsSender = SmsSender(appContext)
        var matchedCount = 0

        for (filter in activeFilters) {
            if (!filterEvaluator.isMatch(filter, message.packageName, message.title, message.body)) continue

            // The same physical SMS usually reaches us twice: as the SMS broadcast and as the
            // messaging app's notification. Keying on (filter, body) blocks the second arrival
            // whichever path comes first, but only when both would forward through the same
            // filter — a path that matched nothing never blocks the other one.
            val crossPathKey = MessageDeduplicator.createKey("RAW", filter.id.toString(), message.body)
            if (MessageDeduplicator.isDuplicate(crossPathKey)) {
                Log.w(TAG, "[SMS-알림 중복 차단] 필터 '${filter.name}'로 이미 처리된 메시지입니다.")
                continue
            }

            matchedCount++
            Log.i(TAG, "[필터 매칭 성공] 필터 '${filter.name}' ➔ 수신자 ${SensitiveLog.phone(filter.recipientPhoneNumber)}")
            forwardWithFilter(appContext, database, amountExtractor, smsSender, filter, message)
        }

        if (matchedCount == 0) {
            Log.i(TAG, "[필터 매칭 종료] 조건에 부합하는 필터가 존재하지 않습니다.")
        }
    }

    private suspend fun forwardWithFilter(
        context: Context,
        database: AppDatabase,
        amountExtractor: AmountExtractor,
        smsSender: SmsSender,
        initialFilter: Filter,
        message: IncomingMessage
    ) {
        val extraction = if (initialFilter.isSummationEnabled) {
            amountExtractor.extractDetailed(message.body)
        } else {
            AmountExtractionResult(amountKRW = 0L)
        }

        // The same notification can come back much later (card apps re-post it, or the listener
        // replays active notifications on reconnect) with its original post time intact, which the
        // short in-memory window above cannot catch. Record it as a duplicate instead of sending
        // and summing it again; the user can still count it from the log or the monthly popup.
        if (database.logDao().hasSameMessage(initialFilter.id, initialFilter.name, message.timestamp, message.body)) {
            Log.w(TAG, "[중복 알림 차단] 필터 '${initialFilter.name}'로 이미 처리된 알림(같은 시각·내용)이 다시 들어왔습니다.")
            database.logDao().insertLog(
                LogEntity(
                    timestamp = message.timestamp,
                    filterName = initialFilter.name,
                    appName = message.appName,
                    packageName = message.packageName,
                    rawTitle = message.title,
                    rawBody = message.body,
                    parsedMessage = "",
                    recipientNumber = initialFilter.recipientPhoneNumber,
                    isSuccess = false,
                    errorMessage = "이미 처리된 알림이 다시 들어와 전송과 합산을 하지 않았습니다.",
                    isSummationEnabled = initialFilter.isSummationEnabled,
                    extractedAmountKRW = extraction.amountKRW,
                    originalCurrencyCode = extraction.currencyCode,
                    originalForeignAmount = extraction.foreignAmount,
                    appliedExchangeRate = extraction.exchangeRate,
                    filterId = initialFilter.id,
                    isDuplicate = true,
                    isExcludedFromSum = true
                )
            )
            return
        }

        // From here on the amount is committed to the totals, so the send and the log row must
        // follow even if the surrounding coroutine is cancelled — otherwise a total could grow
        // with no matching log entry or forwarded message.
        withContext(NonCancellable) {
            val currentFilter = if (initialFilter.isSummationEnabled) {
                accumulate(database, initialFilter, extraction, message.timestamp)
            } else {
                initialFilter
            }

            val meta = NotificationMeta(
                filterName = currentFilter.name,
                appName = message.appName,
                title = message.title,
                body = message.body,
                subText = message.subText,
                timestamp = message.timestamp,
                monthlyTotal = currentFilter.monthlyTotal,
                yearlyTotal = currentFilter.yearlyTotal,
                monthlyPeriodLabel = SummationPeriodEngine.getMonthlyPeriodLabel(currentFilter, message.timestamp),
                yearlyPeriodLabel = SummationPeriodEngine.getYearlyPeriodLabel(currentFilter, message.timestamp)
            )
            val parsedMessage = templateParser.parse(currentFilter.messageTemplate, meta)
            Log.d(TAG, "[3단계: 템플릿 가공 완료] 최종 전달 문자: ${SensitiveLog.text(parsedMessage)}")

            val prefs = UserPreferencesRepository(context)
            val forwardingEnabled = prefs.forwardingEnabled.first()
            val roaming = RoamingMonitor.isRoaming(context)
            if (ForwardHoldPolicy.shouldHold(forwardingEnabled, prefs.holdWhileRoaming.first(), roaming)) {
                database.logDao().insertLog(
                    LogEntity(
                        timestamp = message.timestamp,
                        filterName = currentFilter.name,
                        appName = message.appName,
                        packageName = message.packageName,
                        rawTitle = message.title,
                        rawBody = message.body,
                        parsedMessage = parsedMessage,
                        recipientNumber = currentFilter.recipientPhoneNumber,
                        isSuccess = false,
                        errorMessage = null,
                        isSummationEnabled = currentFilter.isSummationEnabled,
                        extractedAmountKRW = extraction.amountKRW,
                        originalCurrencyCode = extraction.currencyCode,
                        originalForeignAmount = extraction.foreignAmount,
                        appliedExchangeRate = extraction.exchangeRate,
                        filterId = currentFilter.id,
                        isHeld = true
                    )
                )
                WidgetUpdater.notifyLogInserted(context, currentFilter.name)
                val reason = if (!forwardingEnabled) "포워딩 꺼짐" else "해외 로밍 중"
                Log.i(TAG, "[$reason] 필터 '${currentFilter.name}' 문자를 보내지 않고 보류함에 저장")
                RoamingMonitor.syncHeldNotice(context)
                return@withContext
            }

            val sendResult = smsSender.sendSms(currentFilter.recipientPhoneNumber, parsedMessage)

            database.logDao().insertLog(
                LogEntity(
                    timestamp = message.timestamp,
                    filterName = currentFilter.name,
                    appName = message.appName,
                    packageName = message.packageName,
                    rawTitle = message.title,
                    rawBody = message.body,
                    parsedMessage = parsedMessage,
                    recipientNumber = currentFilter.recipientPhoneNumber,
                    isSuccess = sendResult.isSuccess,
                    errorMessage = sendResult.exceptionOrNull()?.localizedMessage,
                    isSummationEnabled = currentFilter.isSummationEnabled,
                    extractedAmountKRW = extraction.amountKRW,
                    originalCurrencyCode = extraction.currencyCode,
                    originalForeignAmount = extraction.foreignAmount,
                    appliedExchangeRate = extraction.exchangeRate,
                    filterId = currentFilter.id
                )
            )
            WidgetUpdater.notifyLogInserted(context, currentFilter.name)
            Log.i(TAG, "[4단계: 포워딩 처리 완료] 필터 '${currentFilter.name}' 전송 결과: ${if (sendResult.isSuccess) "성공" else "실패"}")
        }
    }

    /** Applies the extracted amount to the filter's running totals and returns the updated filter. */
    private suspend fun accumulate(
        database: AppDatabase,
        initialFilter: Filter,
        extraction: AmountExtractionResult,
        timestamp: Long
    ): Filter {
        val eventDay = Calendar.getInstance().apply {
            timeInMillis = timestamp
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val currentMonthlyCycleStart = SummationPeriodEngine.getMonthlyCycleStartTimestamp(eventDay, initialFilter)
        val currentYearlyCycleStart = SummationPeriodEngine.getYearlyCycleStartTimestamp(timestamp)
        val summaryDao = database.filterMonthlySummaryDao()

        // A new period has started: settle the finished period's total as a summary row first.
        if (initialFilter.lastMonthlyResetTime > 0 &&
            initialFilter.lastMonthlyResetTime < currentMonthlyCycleStart &&
            initialFilter.monthlyTotal > 0
        ) {
            summaryDao.restoreSummaries(
                listOf(
                    FilterMonthlySummaryEntity(
                        filterId = initialFilter.id,
                        filterName = initialFilter.name,
                        periodLabel = periodLabel(initialFilter.lastMonthlyResetTime),
                        periodStartTimestamp = initialFilter.lastMonthlyResetTime,
                        totalAmount = initialFilter.monthlyTotal
                    )
                )
            )
        }

        // Atomic DB-side reset-check + increment — avoids the lost-update race that a separate
        // read/compute/write would have if two matching messages arrive at nearly the same time.
        database.filterDao().applySummationDelta(
            filterId = initialFilter.id,
            amountDelta = extraction.amountKRW,
            currentMonthlyCycleStart = currentMonthlyCycleStart,
            currentYearlyCycleStart = currentYearlyCycleStart
        )
        val currentFilter = database.filterDao().getFilterById(initialFilter.id)?.toDomain() ?: initialFilter

        if (extraction.amountKRW != 0L) {
            Log.i(TAG, "[금액 합산 적용] 필터 '${currentFilter.name}' | 결제액 ${extraction.amountKRW}원 | 당월 합계 ${currentFilter.monthlyTotal}원")
            summaryDao.incrementAmount(
                filterId = initialFilter.id,
                filterName = currentFilter.name,
                periodLabel = periodLabel(currentMonthlyCycleStart),
                periodStartTimestamp = currentMonthlyCycleStart,
                amountDelta = extraction.amountKRW
            )
        }
        return currentFilter
    }

    private fun periodLabel(timestamp: Long): String =
        SimpleDateFormat("yy.MM", Locale.KOREA).format(Date(timestamp))
}
