package io.github.psmoke82.smsforwarder.utils

import io.github.psmoke82.smsforwarder.BuildConfig

/**
 * Masks message content and phone numbers in logcat for release builds.
 *
 * Forwarded messages are mostly card-payment alerts: bodies carry amounts, merchants and
 * card digits, and numbers identify people. logcat is readable over adb and ends up in bug
 * reports, so release builds log only shapes (length, last digits). Debug builds keep the
 * full text because the device development loop depends on reading it.
 */
object SensitiveLog {

    /** Full text in debug builds; only its length in release builds. */
    fun text(value: String): String =
        if (BuildConfig.DEBUG) value else "<${value.length}자>"

    /** Full number in debug builds; only the last 4 digits in release builds. */
    fun phone(value: String): String {
        if (BuildConfig.DEBUG) return value
        val digits = value.filter { it.isDigit() }
        return if (digits.length <= 4) "****" else "***${digits.takeLast(4)}"
    }
}
