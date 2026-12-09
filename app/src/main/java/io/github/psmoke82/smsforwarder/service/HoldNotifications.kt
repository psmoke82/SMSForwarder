package io.github.psmoke82.smsforwarder.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.psmoke82.smsforwarder.MainActivity

/** System notifications around roaming and held messages. Silently skipped without notification permission. */
object HoldNotifications {

    const val EXTRA_OPEN_HELD = "open_held"

    private const val CHANNEL_ID = "held_notice_channel"
    private const val ID_ROAMING_STARTED = 2001
    private const val ID_RETURNED = 2002
    private const val ID_HELD = 2003

    fun showRoamingStarted(context: Context) {
        notify(context, ID_ROAMING_STARTED, build(
            context,
            title = "해외 로밍 감지",
            text = "문자 전송을 멈추고 보류함에 쌓습니다. 귀국하면 다시 보냅니다.",
            ongoing = false
        ))
        cancel(context, ID_RETURNED)
    }

    fun showReturnedEmpty(context: Context) {
        notify(context, ID_RETURNED, build(
            context,
            title = "귀국 감지",
            text = "문자 전송을 다시 시작합니다.",
            ongoing = false
        ))
        cancel(context, ID_ROAMING_STARTED)
    }

    /** Shows (or updates) the ongoing held-messages notice when [show], otherwise removes it. */
    fun syncHeld(context: Context, heldCount: Int, show: Boolean) {
        if (!show) {
            cancel(context, ID_HELD)
            return
        }
        cancel(context, ID_ROAMING_STARTED)
        notify(context, ID_HELD, build(
            context,
            title = "보류된 문자 ${heldCount}건이 있습니다",
            text = "눌러서 확인하고 보내세요.",
            ongoing = true,
            openHeld = true
        ))
    }

    private fun build(context: Context, title: String, text: String, ongoing: Boolean, openHeld: Boolean = false) =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(context, openHeld))
            .setAutoCancel(!ongoing)
            .setOngoing(ongoing)
            // The held notice is re-posted on every network change; sound only the first time.
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

    /** Opens the app; only the held notice also opens the held list (others have nothing to pick). */
    private fun openAppIntent(context: Context, openHeld: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            if (openHeld) putExtra(EXTRA_OPEN_HELD, true)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context, if (openHeld) 2000 else 2001, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun notify(context: Context, id: Int, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(context)
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // Permission revoked between the check and the call; nothing to show.
        }
    }

    private fun cancel(context: Context, id: Int) {
        NotificationManagerCompat.from(context).cancel(id)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "보류 문자 안내", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "해외 로밍 감지, 귀국, 보류된 문자 알림"
            }
        )
    }
}
