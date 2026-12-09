package io.github.psmoke82.smsforwarder.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ExecutionMode {
    FOREGROUND,
    BACKGROUND
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

class UserPreferencesRepository(private val context: Context) {

    private val EXECUTION_MODE_KEY = stringPreferencesKey("execution_mode")
    private val FORWARDING_ENABLED_KEY = booleanPreferencesKey("forwarding_enabled")
    private val ROAMING_AUTO_HOLD_KEY = booleanPreferencesKey("roaming_auto_hold")
    private val ROAMING_NOTICE_SHOWN_KEY = booleanPreferencesKey("roaming_notice_shown")

    /** Hold instead of sending while the SMS SIM is roaming. On by default; not backed up. */
    val holdWhileRoaming: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[ROAMING_AUTO_HOLD_KEY] ?: true
    }

    suspend fun setHoldWhileRoaming(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[ROAMING_AUTO_HOLD_KEY] = enabled }
    }

    /** The roaming-start notice was already shown for the current trip (cleared on return). */
    val roamingNoticeShown: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[ROAMING_NOTICE_SHOWN_KEY] ?: false
    }

    suspend fun setRoamingNoticeShown(shown: Boolean) {
        context.dataStore.edit { prefs -> prefs[ROAMING_NOTICE_SHOWN_KEY] = shown }
    }

    /**
     * Master switch for sending (#7). Off: messages are still matched, summed and built, but kept
     * as held logs instead of being sent. Deliberately not part of backups, so a restore can never
     * leave forwarding silently off.
     */
    val forwardingEnabled: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[FORWARDING_ENABLED_KEY] ?: true
    }

    suspend fun setForwardingEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[FORWARDING_ENABLED_KEY] = enabled
        }
    }

    val executionMode: Flow<ExecutionMode> = context.dataStore.data.map { prefs ->
        val modeStr = prefs[EXECUTION_MODE_KEY] ?: ExecutionMode.FOREGROUND.name
        runCatching { ExecutionMode.valueOf(modeStr) }.getOrDefault(ExecutionMode.FOREGROUND)
    }

    suspend fun setExecutionMode(mode: ExecutionMode) {
        context.dataStore.edit { prefs ->
            prefs[EXECUTION_MODE_KEY] = mode.name
        }
    }
}
