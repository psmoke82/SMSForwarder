package io.github.psmoke82.smsforwarder.service

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.psmoke82.smsforwarder.data.local.AppDatabase
import io.github.psmoke82.smsforwarder.data.repository.UserPreferencesRepository
import io.github.psmoke82.smsforwarder.domain.held.ForwardHoldPolicy
import io.github.psmoke82.smsforwarder.domain.held.RoamingNotice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Roaming state of the SIM that sends SMS, plus a service-state watcher so the roaming-start and
 * return notices appear the moment the network changes rather than at the next incoming message.
 * The watcher lives in SmsNotificationListenerService, which the system keeps bound in both
 * foreground and background modes.
 */
object RoamingMonitor {

    private const val TAG = "RoamingMonitor"
    private val evaluateMutex = Mutex()

    private var callback: Any? = null
    private var watchedManager: TelephonyManager? = null

    /** True if the default SMS SIM is roaming. Any failure counts as not roaming: stopping SMS at home is worse. */
    fun isRoaming(context: Context): Boolean = try {
        smsTelephonyManager(context)?.isNetworkRoaming ?: false
    } catch (e: Exception) {
        Log.w(TAG, "로밍 상태 조회 실패, 로밍 아님으로 처리", e)
        false
    }

    private fun smsTelephonyManager(context: Context): TelephonyManager? {
        val base = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return null
        val subId = SmsManager.getDefaultSmsSubscriptionId()
        return if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) base.createForSubscriptionId(subId) else base
    }

    fun start(context: Context) {
        val appContext = context.applicationContext
        stop()
        val manager = smsTelephonyManager(appContext) ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = ServiceStateCallback(appContext)
                manager.registerTelephonyCallback(appContext.mainExecutor, cb)
                callback = cb
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onServiceStateChanged(serviceState: ServiceState?) {
                        onChanged(appContext)
                    }
                }
                @Suppress("DEPRECATION")
                manager.listen(listener, PhoneStateListener.LISTEN_SERVICE_STATE)
                callback = listener
            }
            watchedManager = manager
            Log.i(TAG, "[로밍 감시 시작]")
        } catch (e: Exception) {
            Log.w(TAG, "로밍 감시 등록 실패", e)
        }
        // Process may start while already abroad (or already home): settle the current state now.
        onChanged(appContext)
    }

    fun stop() {
        val manager = watchedManager ?: return
        try {
            val cb = callback
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && cb is TelephonyCallback) {
                manager.unregisterTelephonyCallback(cb)
            } else if (cb is PhoneStateListener) {
                @Suppress("DEPRECATION")
                manager.listen(cb, PhoneStateListener.LISTEN_NONE)
            }
        } catch (e: Exception) {
            Log.w(TAG, "로밍 감시 해제 실패", e)
        }
        callback = null
        watchedManager = null
    }

    private fun onChanged(context: Context) {
        ForwardingPipeline.launch { evaluate(context) }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class ServiceStateCallback(private val context: Context) :
        TelephonyCallback(), TelephonyCallback.ServiceStateListener {
        override fun onServiceStateChanged(serviceState: ServiceState) {
            onChanged(context)
        }
    }

    /** Applies the current roaming state: trip flag, one-time notices, and the held notice. */
    suspend fun evaluate(context: Context) = evaluateMutex.withLock {
        val prefs = UserPreferencesRepository(context)
        val roaming = isRoaming(context)
        val autoHold = prefs.holdWhileRoaming.first()
        val enabled = prefs.forwardingEnabled.first()
        val held = AppDatabase.getInstance(context).logDao().countHeld()
        val decision = ForwardHoldPolicy.onRoamingState(
            isRoaming = roaming,
            noticeShown = prefs.roamingNoticeShown.first(),
            holdWhileRoaming = autoHold,
            forwardingEnabled = enabled,
            heldCount = held
        )
        prefs.setRoamingNoticeShown(decision.noticeShown)
        when (decision.notice) {
            RoamingNotice.ROAMING_STARTED -> {
                Log.i(TAG, "[해외 로밍 감지] 전송을 보류합니다")
                HoldNotifications.showRoamingStarted(context)
            }
            RoamingNotice.RETURNED_EMPTY -> {
                Log.i(TAG, "[귀국 감지] 보류 문자 없음, 전송 재개")
                HoldNotifications.showReturnedEmpty(context)
            }
            RoamingNotice.NONE -> Unit
        }
        HoldNotifications.syncHeld(context, held, ForwardHoldPolicy.showHeldNotice(held, roaming, autoHold, enabled))
    }

    /** Refreshes only the held notice (after a message is held or held messages are settled). */
    suspend fun syncHeldNotice(context: Context) {
        val prefs = UserPreferencesRepository(context)
        val held = AppDatabase.getInstance(context).logDao().countHeld()
        val show = ForwardHoldPolicy.showHeldNotice(
            held, isRoaming(context), prefs.holdWhileRoaming.first(), prefs.forwardingEnabled.first()
        )
        HoldNotifications.syncHeld(context, held, show)
    }
}
