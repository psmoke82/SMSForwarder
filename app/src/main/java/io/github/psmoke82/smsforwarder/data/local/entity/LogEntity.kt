package io.github.psmoke82.smsforwarder.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.psmoke82.smsforwarder.domain.model.ForwardLog

@Entity(tableName = "forward_logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val timestamp: Long,
    val filterName: String,
    val appName: String,
    val packageName: String,
    val rawTitle: String,
    val rawBody: String,
    val parsedMessage: String,
    val recipientNumber: String,
    val isSuccess: Boolean,
    val errorMessage: String? = null,
    val isSummationEnabled: Boolean = false,
    val extractedAmountKRW: Long = 0L,
    val originalCurrencyCode: String? = null,
    val originalForeignAmount: Double? = null,
    val appliedExchangeRate: Double? = null,
    @ColumnInfo(defaultValue = "0") val filterId: Long = 0L,
    @ColumnInfo(defaultValue = "0") val isDuplicate: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isExcludedFromSum: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isHeld: Boolean = false
) {
    fun toDomain(): ForwardLog {
        return ForwardLog(
            id = id,
            timestamp = timestamp,
            filterName = filterName,
            appName = appName,
            packageName = packageName,
            rawTitle = rawTitle,
            rawBody = rawBody,
            parsedMessage = parsedMessage,
            recipientNumber = recipientNumber,
            isSuccess = isSuccess,
            errorMessage = errorMessage,
            isSummationEnabled = isSummationEnabled,
            extractedAmountKRW = extractedAmountKRW,
            originalCurrencyCode = originalCurrencyCode,
            originalForeignAmount = originalForeignAmount,
            appliedExchangeRate = appliedExchangeRate,
            filterId = filterId,
            isDuplicate = isDuplicate,
            isExcludedFromSum = isExcludedFromSum,
            isHeld = isHeld
        )
    }

    companion object {
        fun fromDomain(log: ForwardLog): LogEntity {
            return LogEntity(
                id = log.id,
                timestamp = log.timestamp,
                filterName = log.filterName,
                appName = log.appName,
                packageName = log.packageName,
                rawTitle = log.rawTitle,
                rawBody = log.rawBody,
                parsedMessage = log.parsedMessage,
                recipientNumber = log.recipientNumber,
                isSuccess = log.isSuccess,
                errorMessage = log.errorMessage,
                isSummationEnabled = log.isSummationEnabled,
                extractedAmountKRW = log.extractedAmountKRW,
                originalCurrencyCode = log.originalCurrencyCode,
                originalForeignAmount = log.originalForeignAmount,
                appliedExchangeRate = log.appliedExchangeRate,
                filterId = log.filterId,
                isDuplicate = log.isDuplicate,
                isExcludedFromSum = log.isExcludedFromSum,
                isHeld = log.isHeld
            )
        }
    }
}
