package io.github.psmoke82.smsforwarder.data.repository

import io.github.psmoke82.smsforwarder.data.local.dao.FilterDao
import io.github.psmoke82.smsforwarder.data.local.dao.FilterMonthlySummaryDao
import io.github.psmoke82.smsforwarder.data.local.dao.LogCountResult
import io.github.psmoke82.smsforwarder.data.local.dao.LogDao
import io.github.psmoke82.smsforwarder.data.local.entity.FilterEntity
import io.github.psmoke82.smsforwarder.data.local.entity.FilterMonthlySummaryEntity
import io.github.psmoke82.smsforwarder.data.local.entity.LogEntity
import io.github.psmoke82.smsforwarder.domain.model.Filter
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog
import io.github.psmoke82.smsforwarder.domain.model.MonthlySummaryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface ForwarderRepository {
    fun getAllFilters(): Flow<List<Filter>>
    suspend fun getActiveFilters(): List<Filter>
    suspend fun getFilterById(id: Long): Filter?
    suspend fun saveFilter(filter: Filter): Long
    suspend fun setFilterActive(filterId: Long, isActive: Boolean)
    suspend fun updateFilterOrders(orderList: List<Pair<Long, Int>>)
    suspend fun deleteFilter(filter: Filter)

    fun getAllLogs(): Flow<List<ForwardLog>>
    fun observeHeldLogs(): Flow<List<ForwardLog>>
    suspend fun addLog(log: ForwardLog): Long
    suspend fun clearLogs()
    suspend fun getLogCounts(filterName: String?, sinceTimestamp: Long): LogCountResult
    suspend fun getSummedLogsInRange(filterNames: List<String>, startInclusive: Long, endExclusive: Long): List<ForwardLog>

    fun getMonthlySummaries(): Flow<List<MonthlySummaryEntry>>
    suspend fun restoreMonthlySummaries(entries: List<MonthlySummaryEntry>)
    suspend fun deleteMonthlySummary(filterId: Long, periodLabel: String, summaryId: Long = 0L)
    suspend fun deleteAllMonthlySummariesForFilter(filterId: Long)
}

class ForwarderRepositoryImpl(
    private val filterDao: FilterDao,
    private val logDao: LogDao,
    private val filterMonthlySummaryDao: FilterMonthlySummaryDao
) : ForwarderRepository {

    override fun getAllFilters(): Flow<List<Filter>> {
        return filterDao.getAllFilters().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun getActiveFilters(): List<Filter> {
        return filterDao.getActiveFilters().map { it.toDomain() }
    }

    override suspend fun getFilterById(id: Long): Filter? {
        return filterDao.getFilterById(id)?.toDomain()
    }

    override suspend fun saveFilter(filter: Filter): Long {
        var targetFilter = filter
        if (targetFilter.id > 0) {
            val existingById = filterDao.getFilterById(targetFilter.id)
            if (existingById != null) {
                targetFilter = targetFilter.copy(id = existingById.id)
            }
        } else {
            val existingByName = filterDao.getFilterByName(targetFilter.name)
            if (existingByName != null) {
                targetFilter = targetFilter.copy(id = existingByName.id)
            }
        }
        val entity = FilterEntity.fromDomain(targetFilter)
        return filterDao.insertFilter(entity)
    }

    override suspend fun setFilterActive(filterId: Long, isActive: Boolean) {
        filterDao.updateActiveStatus(filterId, isActive)
    }

    override suspend fun updateFilterOrders(orderList: List<Pair<Long, Int>>) {
        filterDao.updateFilterOrders(orderList)
    }

    override suspend fun deleteFilter(filter: Filter) {
        if (filter.id > 0) {
            val entity = FilterEntity.fromDomain(filter)
            filterDao.deleteFilter(entity)
        } else {
            val existing = filterDao.getFilterByName(filter.name)
            if (existing != null) {
                filterDao.deleteFilter(existing)
            } else {
                val entity = FilterEntity.fromDomain(filter)
                filterDao.deleteFilter(entity)
            }
        }
    }

    override fun getAllLogs(): Flow<List<ForwardLog>> {
        return logDao.getAllLogs().map { list ->
            list.map { it.toDomain() }
        }
    }

    override fun observeHeldLogs(): Flow<List<ForwardLog>> =
        logDao.observeHeldLogs().map { list -> list.map { it.toDomain() } }

    override suspend fun addLog(log: ForwardLog): Long {
        val entity = LogEntity.fromDomain(log)
        return logDao.insertLog(entity)
    }

    override suspend fun clearLogs() {
        logDao.clearLogs()
    }

    override suspend fun getLogCounts(filterName: String?, sinceTimestamp: Long): LogCountResult {
        return logDao.getLogCounts(filterName, sinceTimestamp)
    }

    override suspend fun getSummedLogsInRange(filterNames: List<String>, startInclusive: Long, endExclusive: Long): List<ForwardLog> {
        return logDao.getSummedLogsInRange(filterNames, startInclusive, endExclusive).map { it.toDomain() }
    }

    override fun getMonthlySummaries(): Flow<List<MonthlySummaryEntry>> {
        return filterMonthlySummaryDao.getAllSummaries().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun restoreMonthlySummaries(entries: List<MonthlySummaryEntry>) {
        val entities = entries.map {
            FilterMonthlySummaryEntity(
                filterId = it.filterId,
                filterName = it.filterName,
                periodLabel = it.periodLabel,
                periodStartTimestamp = it.periodStartTimestamp,
                totalAmount = it.totalAmount
            )
        }
        filterMonthlySummaryDao.restoreSummaries(entities)
    }

    override suspend fun deleteMonthlySummary(filterId: Long, periodLabel: String, summaryId: Long) {
        if (summaryId > 0) {
            filterMonthlySummaryDao.deleteSummaryById(summaryId)
        } else {
            filterMonthlySummaryDao.deleteSummaryByFilterAndPeriod(filterId, periodLabel)
        }
    }

    override suspend fun deleteAllMonthlySummariesForFilter(filterId: Long) {
        filterMonthlySummaryDao.deleteSummariesByFilterId(filterId)
    }
}
