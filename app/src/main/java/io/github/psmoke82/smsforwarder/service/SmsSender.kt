package io.github.psmoke82.smsforwarder.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import io.github.psmoke82.smsforwarder.utils.SensitiveLog

class SmsSender(private val context: Context) {

    fun sendSms(destinationNumber: String, message: String): Result<Unit> {
        val tag = "SmsSender"
        val cleanedNumber = destinationNumber.replace(Regex("[^0-9+]"), "")

        if (cleanedNumber.isBlank()) {
            val errorMsg = "수신 전화번호가 올바르지 않습니다: '$destinationNumber'"
            Log.e(tag, "[SMS 전송 실패] 수신 전화번호가 올바르지 않습니다: '${SensitiveLog.phone(destinationNumber)}'")
            return Result.failure(IllegalArgumentException(errorMsg))
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            val errorMsg = "SEND_SMS 런타임 권한이 승인되지 않았습니다."
            Log.e(tag, "[SMS 전송 실패] $errorMsg")
            return Result.failure(SecurityException(errorMsg))
        }

        return try {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }

            Log.d(tag, "[SMS 전송 시도] 수신자: ${SensitiveLog.phone(cleanedNumber)} | 메시지 길이: ${message.length}자")

            val parts = divideMessageSafely(smsManager, message)
            if (parts.size > 1) {
                Log.d(tag, "[SMS 전송] 분할 전송 (${parts.size}개 조각)")
                smsManager.sendMultipartTextMessage(
                    cleanedNumber,
                    null,
                    parts,
                    null,
                    null
                )
            } else {
                Log.d(tag, "[SMS 전송] 단문 전송")
                smsManager.sendTextMessage(
                    cleanedNumber,
                    null,
                    message,
                    null,
                    null
                )
            }
            Log.d(tag, "[SMS 전송 성공] ${SensitiveLog.phone(cleanedNumber)} 전송 완료")
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(tag, "[SMS 전송 실패] ${SensitiveLog.phone(cleanedNumber)} 전송 오류: ${e.localizedMessage}", e)
            // 실행 기록에는 localizedMessage만 남으므로 예외 타입을 함께 담아 원인을 식별할 수 있게 한다.
            Result.failure(Exception("${e.javaClass.simpleName}: ${e.localizedMessage}", e))
        }
    }

    /**
     * Android 17(One UI 9.0)부터 divideMessage()가 내부에서 getGroupIdLevel1()을 호출해
     * READ_PHONE_STATE가 없으면 SecurityException을 던진다. 권한이 거부된 경우에도 전송이
     * 끊기지 않도록, UCS-2 분할 전송 1조각 한도(67자)로 직접 나눠 보낸다.
     */
    private fun divideMessageSafely(smsManager: SmsManager, message: String): ArrayList<String> {
        return try {
            smsManager.divideMessage(message)
        } catch (e: SecurityException) {
            Log.w("SmsSender", "[SMS 분할] divideMessage 권한 오류, 67자 단위 수동 분할로 대체: ${e.localizedMessage}")
            if (message.length <= UCS2_SINGLE_PART_LIMIT) {
                arrayListOf(message)
            } else {
                ArrayList(message.chunked(UCS2_MULTI_PART_LIMIT))
            }
        }
    }

    private companion object {
        const val UCS2_SINGLE_PART_LIMIT = 70
        const val UCS2_MULTI_PART_LIMIT = 67
    }
}
