package io.github.psmoke82.smsforwarder.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.psmoke82.smsforwarder.data.local.entity.FilterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FilterDao {
    @Query("SELECT * FROM filters ORDER BY displayOrder ASC, id DESC")
    fun getAllFilters(): Flow<List<FilterEntity>>

    @Query("SELECT * FROM filters WHERE isActive = 1 ORDER BY displayOrder ASC, id DESC")
    suspend fun getActiveFilters(): List<FilterEntity>

    @Query("SELECT * FROM filters WHERE id = :id")
    suspend fun getFilterById(id: Long): FilterEntity?

    @Query("SELECT * FROM filters WHERE name = :name LIMIT 1")
    suspend fun getFilterByName(name: String): FilterEntity?

    @Query("UPDATE filters SET displayOrder = :displayOrder WHERE id = :filterId")
    suspend fun updateDisplayOrder(filterId: Long, displayOrder: Int)

    @Transaction
    suspend fun updateFilterOrders(orderList: List<Pair<Long, Int>>) {
        for ((id, order) in orderList) updateDisplayOrder(id, order)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFilter(filter: FilterEntity): Long

    @Update
    suspend fun updateFilter(filter: FilterEntity)

    @Query("DELETE FROM filters WHERE id = :filterId")
    suspend fun deleteFilterById(filterId: Long)

    @Query("DELETE FROM filters WHERE name = :name")
    suspend fun deleteFilterByName(name: String)

    /** Deletes by primary key; legacy rows without an id (0) fall back to the name. */
    suspend fun deleteFilter(filter: FilterEntity) {
        if (filter.id > 0) deleteFilterById(filter.id) else deleteFilterByName(filter.name)
    }

    /**
     * Updates only the isActive column, leaving monthlyTotal/yearlyTotal untouched —
     * used by the filter-list toggle switch so it can never clobber a total that a
     * background message just accumulated via applySummationDelta.
     */
    @Query("UPDATE filters SET isActive = :isActive WHERE id = :filterId")
    suspend fun updateActiveStatus(filterId: Long, isActive: Boolean)

    @Query("UPDATE filters SET monthlyTotal = monthlyTotal + :amountDelta WHERE id = :filterId")
    suspend fun adjustMonthlyTotal(filterId: Long, amountDelta: Long)

    @Query("UPDATE filters SET yearlyTotal = yearlyTotal + :amountDelta WHERE id = :filterId")
    suspend fun adjustYearlyTotal(filterId: Long, amountDelta: Long)

    /**
     * Atomically applies a period-reset check and an amount delta to a filter's
     * monthly/yearly totals in a single SQL statement, avoiding the read-modify-write
     * race that two near-simultaneous messages (e.g. SMS + notification for the same
     * payment) could otherwise hit.
     */
    @Query(
        """
        UPDATE filters SET
            monthlyTotal = CASE WHEN lastMonthlyResetTime < :currentMonthlyCycleStart THEN :amountDelta ELSE monthlyTotal + :amountDelta END,
            yearlyTotal = CASE WHEN lastYearlyResetTime < :currentYearlyCycleStart THEN :amountDelta ELSE yearlyTotal + :amountDelta END,
            lastMonthlyResetTime = CASE WHEN lastMonthlyResetTime < :currentMonthlyCycleStart THEN :currentMonthlyCycleStart ELSE lastMonthlyResetTime END,
            lastYearlyResetTime = CASE WHEN lastYearlyResetTime < :currentYearlyCycleStart THEN :currentYearlyCycleStart ELSE lastYearlyResetTime END
        WHERE id = :filterId
        """
    )
    suspend fun applySummationDelta(
        filterId: Long,
        amountDelta: Long,
        currentMonthlyCycleStart: Long,
        currentYearlyCycleStart: Long
    )
}
