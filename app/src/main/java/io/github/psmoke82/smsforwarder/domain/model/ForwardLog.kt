package io.github.psmoke82.smsforwarder.domain.model

data class ForwardLog(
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
    val filterId: Long = 0L,
    /** Same notification seen again (same post time and text); not forwarded and not summed. */
    val isDuplicate: Boolean = false,
    /** Amount left out of the monthly/yearly totals, automatically (duplicate) or by the user. */
    val isExcludedFromSum: Boolean = false,
    /** Not sent because forwarding was switched off; waiting to be resent or dropped by the user. */
    val isHeld: Boolean = false
)
