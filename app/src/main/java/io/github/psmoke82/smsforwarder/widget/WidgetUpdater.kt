package io.github.psmoke82.smsforwarder.widget

import android.content.Context
import android.util.Log
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import io.github.psmoke82.smsforwarder.data.local.AppDatabase

/**
 * Single push-refresh entry point called from the SMS ingestion pipelines
 * (SmsReceiver, SmsNotificationListenerService) right after a log row is inserted.
 * Centralizes which widget instances need recomputing so both call sites stay one line.
 */
object WidgetUpdater {

    /**
     * Forces a widget instance to reload its data. A bare update() is not enough: while a
     * Glance session is alive it only recomposes, and the widgets reload from the DB only
     * when their prefs state changes. Bumping KEY_LAST_UPDATED is that change.
     */
    suspend fun refresh(context: Context, widget: GlanceAppWidget, id: GlanceId) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, id) { current ->
            current.toMutablePreferences().apply {
                val previous = current[WidgetPreferenceKeys.KEY_LAST_UPDATED] ?: 0L
                // Strictly increasing even if two refreshes land in the same millisecond.
                this[WidgetPreferenceKeys.KEY_LAST_UPDATED] = maxOf(System.currentTimeMillis(), previous + 1)
            }
        }
        widget.update(context, id)
    }

    /**
     * Refreshes every instance of both widgets. Called from in-app edits (filter save/delete,
     * amount reset, summary deletion, backup restore, log clear) — rare, user-driven events
     * where recomputing a handful of widgets is cheaper than working out which ones changed.
     *
     * Also re-syncs each instance's cached KEY_FILTER_NAME from the DB by KEY_FILTER_ID: a
     * filter rename would otherwise leave notifyLogInserted matching (and the count widget
     * querying logs) on the old name, so the widget would silently stop updating.
     */
    suspend fun refreshAll(context: Context) {
        try {
            val manager = GlanceAppWidgetManager(context)
            val dao = AppDatabase.getInstance(context).filterDao()
            val widgets: List<Pair<Class<out GlanceAppWidget>, () -> GlanceAppWidget>> = listOf(
                ForwardCountWidget::class.java to { ForwardCountWidget() },
                AmountSummaryWidget::class.java to { AmountSummaryWidget() }
            )
            for ((type, create) in widgets) {
                for (id in manager.getGlanceIds(type)) {
                    val filterId = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[WidgetPreferenceKeys.KEY_FILTER_ID] ?: 0L
                    val currentName = if (filterId > 0) dao.getFilterById(filterId)?.name else null
                    if (currentName != null) {
                        updateAppWidgetState(context, PreferencesGlanceStateDefinition, id) { prefs ->
                            prefs.toMutablePreferences().apply { this[WidgetPreferenceKeys.KEY_FILTER_NAME] = currentName }
                        }
                    }
                    refresh(context, create(), id)
                }
            }
        } catch (e: Exception) {
            Log.e("WidgetUpdater", "위젯 전체 갱신 중 오류 발생", e)
        }
    }

    suspend fun notifyLogInserted(context: Context, filterName: String) {
        try {
            val manager = GlanceAppWidgetManager(context)

            // Count widgets: every instance's aggregate window potentially includes "now",
            // so refresh all of them unconditionally — the aggregate query is cheap and
            // widget instance counts are small, making per-instance filtering not worth it.
            for (id in manager.getGlanceIds(ForwardCountWidget::class.java)) {
                refresh(context, ForwardCountWidget(), id)
            }

            // Amount widgets: only the instance(s) configured for this exact filter are
            // affected (their monthlyTotal is untouched by other filters' events), so only
            // those get recomputed.
            for (id in manager.getGlanceIds(AmountSummaryWidget::class.java)) {
                val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)
                if (prefs[WidgetPreferenceKeys.KEY_FILTER_NAME] == filterName) {
                    refresh(context, AmountSummaryWidget(), id)
                }
            }
        } catch (e: Exception) {
            // Widgets are a best-effort UI surface — never let a widget refresh failure
            // interrupt the SMS forwarding pipeline that called this.
            Log.e("WidgetUpdater", "위젯 갱신 중 오류 발생", e)
        }
    }
}
