package io.github.psmoke82.smsforwarder.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.github.psmoke82.smsforwarder.data.local.entity.FilterMonthlySummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FilterMonthlySummaryDao {
    @Query("SELECT * FROM filter_monthly_summaries ORDER BY periodStartTimestamp DESC")
    fun getAllSummaries(): Flow<List<FilterMonthlySummaryEntity>>

    @Query(
        """
        UPDATE filter_monthly_summaries SET totalAmount = totalAmount + :amountDelta, filterName = :filterName
        WHERE filterId = :filterId AND periodLabel = :periodLabel
        """
    )
    suspend fun addToExisting(filterId: Long, filterName: String, periodLabel: String, amountDelta: Long): Int

    @Query("SELECT * FROM filter_monthly_summaries WHERE filterId = :filterId AND periodLabel = :periodLabel LIMIT 1")
    suspend fun getSummary(filterId: Long, periodLabel: String): FilterMonthlySummaryEntity?

    @Insert
    suspend fun insertSummary(entry: FilterMonthlySummaryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplaceSummaries(entries: List<FilterMonthlySummaryEntity>)

    /**
     * Atomically upserts: increments totalAmount if a row already exists for
     * (filterId, periodLabel), otherwise inserts a new row with amountDelta as the
     * starting total. Also keeps filterName in sync with the filter's current name.
     */
    @Transaction
    suspend fun incrementAmount(
        filterId: Long,
        filterName: String,
        periodLabel: String,
        periodStartTimestamp: Long,
        amountDelta: Long
    ) {
        if (addToExisting(filterId, filterName, periodLabel, amountDelta) == 0) {
            insertSummary(
                FilterMonthlySummaryEntity(
                    filterId = filterId,
                    filterName = filterName,
                    periodLabel = periodLabel,
                    periodStartTimestamp = periodStartTimestamp,
                    totalAmount = amountDelta
                )
            )
        }
    }

    /**
     * Restores summary rows from a backup, replacing any existing row for the same
     * (filterId, periodLabel) — matches the "overwrite with the backup snapshot" semantics
     * already used for restoring filters, rather than merging/adding into local data.
     * Incoming ids are dropped so the unique (filterId, periodLabel) index alone decides
     * which row gets replaced, never a colliding primary key from another device.
     */
    suspend fun restoreSummaries(entries: List<FilterMonthlySummaryEntity>) {
        if (entries.isEmpty()) return
        insertOrReplaceSummaries(entries.map { it.copy(id = 0) })
    }

    @Query("DELETE FROM filter_monthly_summaries WHERE id = :id")
    suspend fun deleteSummaryById(id: Long)

    @Query("DELETE FROM filter_monthly_summaries WHERE filterId = :filterId AND periodLabel = :periodLabel")
    suspend fun deleteSummaryByFilterAndPeriod(filterId: Long, periodLabel: String)

    @Query("DELETE FROM filter_monthly_summaries WHERE filterId = :filterId")
    suspend fun deleteSummariesByFilterId(filterId: Long)
}
