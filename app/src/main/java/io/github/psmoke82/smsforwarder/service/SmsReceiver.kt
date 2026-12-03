package io.github.psmoke82.smsforwarder.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import io.github.psmoke82.smsforwarder.domain.parser.FilterEvaluator
import io.github.psmoke82.smsforwarder.domain.parser.MessageDeduplicator
import io.github.psmoke82.smsforwarder.utils.SensitiveLog

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) {
            Log.w(TAG, "[수신 실패] Intent에서 PDU 메시지를 파싱할 수 없습니다.")
            return
        }

        val sender = messages[0].originatingAddress ?: "알 수 없음"
        val body = messages.joinToString("") { it.messageBody ?: "" }
        val timestamp = messages[0].timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()

        Log.i(TAG, "[1단계: SMS 수신 감지] 발신자 ${SensitiveLog.phone(sender)} | 본문 ${SensitiveLog.text(body)}")

        // Same SMS broadcast delivered twice (some OEM builds do this) — drop the repeat.
        if (MessageDeduplicator.isDuplicate(MessageDeduplicator.createKey("SMS", sender, body))) {
            Log.w(TAG, "[SMS 수신 중복 차단] 5초 이내 동일 SMS 감지됨")
            return
        }

        val pendingResult = goAsync()
        ForwardingPipeline.launch {
            try {
                val smsPackage = Telephony.Sms.getDefaultSmsPackage(context)
                ForwardingPipeline.process(
                    context,
                    IncomingMessage(
                        packageName = smsPackage ?: FilterEvaluator.NATIVE_SMS_PACKAGE,
                        appName = resolveAppName(context, smsPackage),
                        title = sender,
                        body = body,
                        subText = "SMS 수신",
                        timestamp = timestamp
                    )
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun resolveAppName(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return DEFAULT_APP_NAME
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (e: Exception) {
            DEFAULT_APP_NAME
        }
    }

    private companion object {
        const val TAG = "SmsReceiver"
        const val DEFAULT_APP_NAME = "메시지"
    }
}
