package io.github.psmoke82.smsforwarder.ui

import android.app.Application
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.psmoke82.smsforwarder.data.backup.LocalBackupManager
import io.github.psmoke82.smsforwarder.data.local.AppDatabase
import io.github.psmoke82.smsforwarder.data.repository.ExecutionMode
import io.github.psmoke82.smsforwarder.data.repository.ForwarderRepository
import io.github.psmoke82.smsforwarder.data.repository.ForwarderRepositoryImpl
import io.github.psmoke82.smsforwarder.data.repository.SummationAdjuster
import io.github.psmoke82.smsforwarder.data.repository.UserPreferencesRepository
import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog
import io.github.psmoke82.smsforwarder.domain.model.MonthlySummaryEntry
import io.github.psmoke82.smsforwarder.domain.parser.SummationPeriodEngine
import io.github.psmoke82.smsforwarder.service.ForwarderForegroundService
import io.github.psmoke82.smsforwarder.service.ForwardingPipeline
import io.github.psmoke82.smsforwarder.service.HeldResendResult
import io.github.psmoke82.smsforwarder.service.RoamingMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import io.github.psmoke82.smsforwarder.widget.WidgetUpdater
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import io.github.psmoke82.smsforwarder.data.backup.BackupImportResult

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ForwarderRepository by lazy {
        val db = AppDatabase.getInstance(application)
        ForwarderRepositoryImpl(db.filterDao(), db.logDao(), db.filterMonthlySummaryDao())
    }

    private val preferencesRepository by lazy {
        UserPreferencesRepository(application)
    }

    private val localBackupManager by lazy {
        LocalBackupManager(application)
    }

    init {
        viewModelScope.launch {
            // Forwarding switch is combined in so a toggle restarts the service, which re-reads it
            // and swaps the ongoing notification text.
            combine(preferencesRepository.executionMode, preferencesRepository.forwardingEnabled) { mode, _ -> mode }
                .collect { mode ->
                val context = getApplication<Application>()
                if (mode == ExecutionMode.FOREGROUND) {
                    ForwarderForegroundService.start(context)
                } else {
                    ForwarderForegroundService.stop(context)
                }
            }
        }
    }

    val executionMode: StateFlow<ExecutionMode> by lazy {
        preferencesRepository.executionMode.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ExecutionMode.FOREGROUND
        )
    }

    val forwardingEnabled: StateFlow<Boolean> by lazy {
        preferencesRepository.forwardingEnabled.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )
    }

    val heldLogs: StateFlow<List<ForwardLog>> by lazy {
        repository.observeHeldLogs().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    fun setForwardingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setForwardingEnabled(enabled)
            RoamingMonitor.evaluate(getApplication())
        }
    }

    val holdWhileRoaming: StateFlow<Boolean> by lazy {
        preferencesRepository.holdWhileRoaming.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )
    }

    fun setHoldWhileRoaming(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setHoldWhileRoaming(enabled)
            RoamingMonitor.evaluate(getApplication())
            refreshRoaming()
        }
    }

    private val _isRoaming = MutableStateFlow(false)
    /** Roaming state of the SMS SIM, refreshed whenever the main screen resumes. */
    val isRoaming: StateFlow<Boolean> = _isRoaming

    fun refreshRoaming() {
        _isRoaming.value = RoamingMonitor.isRoaming(getApplication())
        viewModelScope.launch { RoamingMonitor.evaluate(getApplication()) }
    }

    private val _openHeldRequest = MutableStateFlow(false)
    /** Set when the app is opened from a held/roaming notification; the main screen opens the held list. */
    val openHeldRequest: StateFlow<Boolean> = _openHeldRequest

    fun requestOpenHeld() { _openHeldRequest.value = true }
    fun consumeOpenHeld() { _openHeldRequest.value = false }

    /** Runs in the process-wide pipeline scope so closing the screen does not stop a resend midway. */
    fun resendHeld(selectedIds: Set<Long>, onDone: (HeldResendResult) -> Unit) {
        val context = getApplication<Application>()
        ForwardingPipeline.launch {
            val result = ForwardingPipeline.resendHeld(context, selectedIds)
            withContext(Dispatchers.Main) { onDone(result) }
        }
    }

    val filters: StateFlow<List<Filter>> by lazy {
        repository.getAllFilters().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    val logs: StateFlow<List<ForwardLog>> by lazy {
        repository.getAllLogs().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    val monthlySummaries: StateFlow<List<MonthlySummaryEntry>> by lazy {
        repository.getMonthlySummaries().stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    fun hasSmsPermissions(): Boolean {
        val context = getApplication<Application>()
        val sendSms = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.SEND_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        val receiveSms = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECEIVE_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        return sendSms && receiveSms
    }

    fun setExecutionMode(mode: ExecutionMode) {
        viewModelScope.launch {
            preferencesRepository.setExecutionMode(mode)
            val context = getApplication<Application>()
            if (mode == ExecutionMode.FOREGROUND) {
                ForwarderForegroundService.start(context)
            } else {
                ForwarderForegroundService.stop(context)
            }
        }
    }

    /** Home-screen widgets cache nothing themselves but only reload on request; see WidgetUpdater.refreshAll. */
    private suspend fun refreshWidgets() {
        WidgetUpdater.refreshAll(getApplication())
    }

    suspend fun getFilterById(id: Long): Filter? {
        return try {
            repository.getFilterById(id)
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error fetching filter by id", e)
            null
        }
    }

    fun saveFilter(filter: Filter) {
        viewModelScope.launch {
            try {
                val savedId = repository.saveFilter(filter)
                Log.d("MainViewModel", "Filter saved with id: $savedId, name: ${filter.name}")
                refreshWidgets()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error saving filter", e)
            }
        }
    }

    suspend fun saveFilterSync(filter: Filter): Long {
        return try {
            val savedId = repository.saveFilter(filter)
            Log.d("MainViewModel", "Filter saved sync with id: $savedId, name: ${filter.name}")
            refreshWidgets()
            savedId
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error saving filter sync", e)
            0L
        }
    }

    fun toggleFilterActive(filter: Filter, isActive: Boolean = !filter.isActive) {
        viewModelScope.launch {
            try {
                repository.setFilterActive(filter.id, isActive)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error toggling filter active", e)
            }
        }
    }

    fun updateFilterOrders(orderedFilters: List<Filter>) {
        viewModelScope.launch {
            try {
                val orderPairs = orderedFilters.mapIndexed { index, filter -> Pair(filter.id, index) }
                repository.updateFilterOrders(orderPairs)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error updating filter orders", e)
            }
        }
    }

    fun deleteFilter(filter: Filter) {
        viewModelScope.launch {
            try {
                repository.deleteFilter(filter)
                refreshWidgets()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error deleting filter", e)
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            try {
                repository.clearLogs()
                refreshWidgets()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error clearing logs", e)
            }
        }
    }

    fun isNotificationListenerEnabled(): Boolean {
        return try {
            val context = getApplication<Application>()
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            flat != null && flat.contains(context.packageName)
        } catch (e: Exception) {
            false
        }
    }

    fun toggleForegroundService(enable: Boolean) {
        try {
            val mode = if (enable) ExecutionMode.FOREGROUND else ExecutionMode.BACKGROUND
            setExecutionMode(mode)
        } catch (e: Exception) {
            Log.e("MainViewModel", "Error toggling foreground service", e)
        }
    }

    /**
     * Reads filters and monthly-summary history straight from the repository instead of the
     * exposed StateFlows. Those are WhileSubscribed(5000), and nothing on the backup screen
     * collects `monthlySummaries`, so `.value` there would be the empty initial value — the
     * export would silently write no history at all.
     */
    private suspend fun snapshotForBackup(): Pair<List<Filter>, List<MonthlySummaryEntry>> {
        val currentFilters = repository.getAllFilters().first()
        val currentSummaries = repository.getMonthlySummaries().first()
        return currentFilters to currentSummaries
    }

    /**
     * Persists an imported filter list, then restores its monthly-summary history.
     *
     * Summary rows key off the filter's primary key, which is NOT stable across devices: a
     * restore inserts filters into a fresh table and they can come back with different ids.
     * saveFilter returns the id actually written, so the old-to-new mapping is built as the
     * filters land and every summary row is re-pointed through it before being stored —
     * without that, history would attach to the wrong filter or to none at all.
     *
     * Each entry is then routed by period. One whose label matches the period this device is
     * currently accumulating into is the backup's in-progress total: it goes back onto the
     * filter as monthlyTotal, which is what the summary screen reads and what the next
     * rollover snapshots. Any other label is a settled period and is stored as a row.
     * Yearly totals work the same way against the yearly label, except there is no history
     * table to fall back on, so a non-matching one is simply dropped.
     * An in-progress total from an earlier period matches nothing and is discarded either
     * way, so a restore performed months later never resurrects a stale running total.
     */
    private suspend fun applyImportResult(importResult: BackupImportResult): RestoreCounts {
        val savedFilterById = mutableMapOf<Long, Filter>()
        val savedFilterByName = mutableMapOf<String, Filter>()
        importResult.filters.forEach { filter ->
            val persistedId = repository.saveFilter(filter)
            if (persistedId > 0) {
                val persisted = filter.copy(id = persistedId)
                if (filter.id > 0) savedFilterById[filter.id] = persisted
                if (filter.name.isNotBlank()) savedFilterByName[filter.name] = persisted
            }
        }

        // Legacy backups can carry filters with id 0, leaving nothing to key on;
        // the entry's filterName is then the only link back to its filter.
        fun resolveTarget(filterId: Long, filterName: String): Filter? =
            savedFilterById[filterId] ?: savedFilterByName[filterName]

        // Monthly and yearly totals land on the same filter row, so they are collected here
        // and written once — saving per entry would have the second write overwrite the first.
        val amountPatches = mutableMapOf<Long, Filter>()
        val settledRows = mutableListOf<MonthlySummaryEntry>()
        var restoredInProgressCount = 0

        importResult.monthlySummaries.forEach { entry ->
            val target = resolveTarget(entry.filterId, entry.filterName) ?: return@forEach
            // Labels are always derived from `target`, the freshly saved filter whose amounts
            // and reset timestamps are cleared, so this resolves to the period THIS device is
            // in right now — never to a period a patch has already written back.
            if (entry.periodLabel != SummationPeriodEngine.getMonthlyPeriodLabel(target)) {
                settledRows.add(entry.copy(id = 0L, filterId = target.id))
                return@forEach
            }
            amountPatches[target.id] = (amountPatches[target.id] ?: target).copy(
                monthlyTotal = entry.totalAmount,
                lastMonthlyResetTime = entry.periodStartTimestamp.takeIf { it > 0 } ?: 0L
            )
            restoredInProgressCount++
        }

        importResult.yearlySummaries.forEach { entry ->
            val target = resolveTarget(entry.filterId, entry.filterName) ?: return@forEach
            // No yearly history table exists, so a total from a previous year has nowhere to
            // go and nothing to say about this one — it is simply dropped.
            if (entry.periodLabel != SummationPeriodEngine.getYearlyPeriodLabel(target)) return@forEach
            amountPatches[target.id] = (amountPatches[target.id] ?: target).copy(
                yearlyTotal = entry.totalAmount,
                lastYearlyResetTime = entry.periodStartTimestamp.takeIf { it > 0 } ?: 0L
            )
        }

        amountPatches.values.forEach { repository.saveFilter(it) }

        if (settledRows.isNotEmpty()) {
            repository.restoreMonthlySummaries(settledRows)
        }

        refreshWidgets()

        return RestoreCounts(
            filterCount = importResult.filters.size,
            summaryCount = settledRows.size + restoredInProgressCount
        )
    }

    data class RestoreCounts(val filterCount: Int, val summaryCount: Int) {
        /** "3개의 필터" / "3개의 필터와 12건의 금액합산 내역" */
        fun toMessage(): String {
            val body = if (summaryCount > 0) {
                "${filterCount}개의 필터와 ${summaryCount}건의 금액합산 내역"
            } else {
                "${filterCount}개의 필터"
            }
            return "${body}를 복원했습니다."
        }
    }

    // Local Backup & Restore
    fun exportLocalBackup(uri: Uri, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val (currentFilters, currentSummaries) = snapshotForBackup()
            val result = localBackupManager.exportToUri(uri, currentFilters, currentSummaries)
            if (result.isSuccess) {
                onResult(true, null)
            } else {
                onResult(false, result.exceptionOrNull()?.localizedMessage)
            }
        }
    }

    fun importLocalBackup(uri: Uri, onResult: (Boolean, String?) -> Unit) {
        viewModelScope.launch {
            val result = localBackupManager.importFromUri(uri)
            if (result.isSuccess) {
                val counts = applyImportResult(result.getOrThrow())
                onResult(true, counts.toMessage())
            } else {
                onResult(false, result.exceptionOrNull()?.localizedMessage)
            }
        }
    }

    /**
     * Payments summed into [month] of [filter]: logs from the period start up to the next period start.
     * Logs keep the filter name they were saved under, so both the current name and the name on the
     * summary row are matched.
     */
    suspend fun loadMonthTransactions(filter: Filter, month: MonthlySummaryEntry): List<ForwardLog> {
        val end = SummationPeriodEngine.getNextMonthlyCycleStart(month.periodStartTimestamp, filter)
        val names = listOf(filter.name, month.filterName).distinct()
        return repository.getSummedLogsInRange(names, month.periodStartTimestamp, end)
    }

    private val summationAdjuster by lazy {
        SummationAdjuster(AppDatabase.getInstance(getApplication()))
    }

    /**
     * Leaves a log's amount out of the monthly/yearly totals ([excluded] = true) or counts it again.
     * [onResult] gets a short message for a toast.
     */
    fun setLogExcludedFromSum(logId: Long, excluded: Boolean, onResult: (String) -> Unit = {}) {
        viewModelScope.launch {
            val message = when (val result = summationAdjuster.setExcluded(logId, excluded)) {
                SummationAdjuster.Result.Changed -> {
                    refreshWidgets()
                    if (excluded) "합산에서 제외했습니다." else "다시 합산에 포함했습니다."
                }
                SummationAdjuster.Result.Unchanged -> if (excluded) "이미 합산에서 제외된 기록입니다." else "이미 합산에 포함된 기록입니다."
                is SummationAdjuster.Result.Failed -> result.reason
            }
            onResult(message)
        }
    }

    /** Sets the total of one month row (current or past) and reports a short message for a toast. */
    fun setMonthTotal(month: MonthlySummaryEntry, newTotal: Long, onResult: (String) -> Unit = {}) {
        viewModelScope.launch {
            val message = when (val result = summationAdjuster.setMonthTotal(month.filterId, month.periodLabel, month.periodStartTimestamp, newTotal)) {
                SummationAdjuster.Result.Changed -> {
                    refreshWidgets()
                    "${month.periodLabel} 합계를 수정했습니다."
                }
                SummationAdjuster.Result.Unchanged -> "변경된 금액이 없습니다."
                is SummationAdjuster.Result.Failed -> result.reason
            }
            onResult(message)
        }
    }

    fun deleteMonthlySummary(filterId: Long, periodLabel: String, summaryId: Long = 0L) {
        viewModelScope.launch {
            repository.deleteMonthlySummary(filterId, periodLabel, summaryId)
            val targetFilter = repository.getFilterById(filterId)
            if (targetFilter != null && targetFilter.isSummationEnabled) {
                val currentPeriodLabel = SummationPeriodEngine.getMonthlyPeriodLabel(targetFilter)
                if (periodLabel == currentPeriodLabel) {
                    repository.saveFilter(targetFilter.copy(monthlyTotal = 0L))
                }
            }
            refreshWidgets()
        }
    }

    fun deleteAllMonthlySummariesForFilter(filterId: Long) {
        viewModelScope.launch {
            repository.deleteAllMonthlySummariesForFilter(filterId)
            val targetFilter = repository.getFilterById(filterId)
            if (targetFilter != null) {
                repository.saveFilter(targetFilter.copy(monthlyTotal = 0L, yearlyTotal = 0L))
            }
            refreshWidgets()
        }
    }
}

