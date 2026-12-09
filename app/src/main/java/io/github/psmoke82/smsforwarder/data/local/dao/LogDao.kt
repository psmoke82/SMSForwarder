package io.github.psmoke82.smsforwarder.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.psmoke82.smsforwarder.data.local.entity.LogEntity
import kotlinx.coroutines.flow.Flow

import androidx.room.Transaction

data class LogCountResult(val total: Int, val successCount: Int)

@Dao
interface LogDao {
    @Query("SELECT * FROM forward_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<LogEntity>>

    /**
     * Aggregate count for the count widget: [filterName] null means "전체" (all filters),
     * [sinceTimestamp] 0L means "전체 기간" — both handled by the caller, not branched in SQL.
     */
    @Query("""
        SELECT COUNT(*) AS total,
               COALESCE(SUM(CASE WHEN isSuccess = 1 THEN 1 ELSE 0 END), 0) AS successCount
        FROM forward_logs
        WHERE timestamp >= :sinceTimestamp
          AND isDuplicate = 0
          AND isHeld = 0
          AND (:filterName IS NULL OR filterName = :filterName)
    """)
    suspend fun getLogCounts(filterName: String?, sinceTimestamp: Long): LogCountResult

    /**
     * Logs whose amount was added to the monthly total of a filter in [startInclusive, endExclusive).
     * [filterNames] holds every name the filter has used, because logs keep the name they were saved under.
     */
    @Query("""
        SELECT * FROM forward_logs
        WHERE filterName IN (:filterNames)
          AND isSummationEnabled = 1
          AND extractedAmountKRW != 0
          AND timestamp >= :startInclusive
          AND timestamp < :endExclusive
        ORDER BY timestamp DESC
    """)
    suspend fun getSummedLogsInRange(filterNames: List<String>, startInclusive: Long, endExclusive: Long): List<LogEntity>

    /**
     * True when this filter already logged a message with the same post time and text — the same
     * notification delivered again (card apps re-post, or the listener replays active notifications),
     * possibly hours later.
     */
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM forward_logs
            WHERE (filterId = :filterId OR filterName = :filterName)
              AND timestamp = :timestamp
              AND rawBody = :rawBody
              AND isDuplicate = 0
        )
    """)
    suspend fun hasSameMessage(filterId: Long, filterName: String, timestamp: Long, rawBody: String): Boolean

    /** Messages kept back while forwarding was off, oldest first. */
    @Query("SELECT * FROM forward_logs WHERE isHeld = 1 ORDER BY timestamp ASC, id ASC")
    suspend fun getHeldLogs(): List<LogEntity>

    @Query("SELECT * FROM forward_logs WHERE isHeld = 1 ORDER BY timestamp ASC, id ASC")
    fun observeHeldLogs(): Flow<List<LogEntity>>

    @Query("SELECT COUNT(*) FROM forward_logs WHERE isHeld = 1")
    suspend fun countHeld(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM forward_logs WHERE id = :id AND isHeld = 1)")
    suspend fun isStillHeld(id: Long): Boolean

    /** Settles a held message: sent (success/failure) or dropped. No-op if it is no longer held. */
    @Query("UPDATE forward_logs SET isHeld = 0, isSuccess = :isSuccess, errorMessage = :errorMessage WHERE id = :id AND isHeld = 1")
    suspend fun markHeldResult(id: Long, isSuccess: Boolean, errorMessage: String?)

    @Query("SELECT * FROM forward_logs WHERE id = :id")
    suspend fun getLogById(id: Long): LogEntity?

    @Query("UPDATE forward_logs SET isExcludedFromSum = :excluded WHERE id = :id")
    suspend fun setExcludedFromSum(id: Long, excluded: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRawLog(log: LogEntity): Long

    @Query("""
        DELETE FROM forward_logs 
        WHERE isHeld = 0
          AND id NOT IN (
            SELECT id FROM forward_logs 
            ORDER BY timestamp DESC 
            LIMIT 20000
        )
    """)
    suspend fun pruneOldLogs()

    @Transaction
    suspend fun insertLog(log: LogEntity): Long {
        val id = insertRawLog(log)
        pruneOldLogs()
        return id
    }

    @Query("DELETE FROM forward_logs")
    suspend fun clearLogs()
}
