package io.github.psmoke82.smsforwarder.service

import android.app.Notification
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.psmoke82.smsforwarder.domain.parser.MessageDeduplicator
import io.github.psmoke82.smsforwarder.utils.SensitiveLog

class SmsNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "[알림 접근 서비스 연결 성공] StatusBarNotification 감시 시작됨")
        RoamingMonitor.start(this)
    }

    override fun onDestroy() {
        RoamingMonitor.stop()
        super.onDestroy()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "[알림 접근 서비스 연결 해제됨]")
        RoamingMonitor.stop()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn == null) return

        val packageName = sbn.packageName
        if (packageName == applicationContext.packageName) {
            // Ignore own notifications to prevent infinite loop
            return
        }

        val notification = sbn.notification ?: return
        val extras: Bundle = notification.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""

        val body = if (bigText.isNotBlank()) bigText else text
        if (title.isBlank() && body.isBlank()) return

        val appName = getAppName(packageName)
        val timestamp = if (sbn.postTime > 0) sbn.postTime else System.currentTimeMillis()

        // Same notification re-posted (updates, re-sorts) — drop the repeat. The cross-path
        // SMS/notification duplicate is handled per filter inside ForwardingPipeline.
        val dedupKey = MessageDeduplicator.createKey("NOTIF", "$packageName:$title", body)
        if (MessageDeduplicator.isDuplicate(dedupKey)) {
            Log.w(TAG, "[중복 알림 차단] 5초 이내 동일 알림 감지됨 (앱: $appName)")
            return
        }

        Log.i(TAG, "[1단계: 알림 감지] 앱: $appName ($packageName) | 제목 ${SensitiveLog.text(title)} | 본문 ${SensitiveLog.text(body)}")

        ForwardingPipeline.launch {
            ForwardingPipeline.process(
                applicationContext,
                IncomingMessage(
                    packageName = packageName,
                    appName = appName,
                    title = title,
                    body = body,
                    subText = subText,
                    timestamp = timestamp
                )
            )
        }
    }

    private fun getAppName(packageName: String): String {
        return try {
            val pm = packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    private companion object {
        const val TAG = "SmsNotificationListener"
    }
}
