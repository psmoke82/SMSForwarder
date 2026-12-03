package io.github.psmoke82.smsforwarder.data.backup

import android.app.backup.BackupManager
import android.content.Context

/**
 * User opt-in for including the app database in Android's Google-account Auto Backup.
 *
 * Plain SharedPreferences rather than DataStore: AutoBackupAgent reads this synchronously
 * inside onFullBackup, in a process the system starts in restricted mode just for the backup.
 * The file itself is backed up too, so the choice survives a reinstall or a new phone.
 */
object AutoBackupSettings {

    private const val PREFS_NAME = "auto_backup_settings"
    private const val KEY_ENABLED = "google_auto_backup_enabled"
    private const val KEY_LAST_DB_BACKUP_AT = "last_db_backup_at"

    /** Off by default: the database holds raw message bodies, recipients and amounts. */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        // Hint to the backup scheduler that this app's data changed. Auto Backup still runs on
        // the system's own daily schedule; this only makes sure the app is considered.
        BackupManager(context).dataChanged()
    }

    /**
     * When the system last ran a backup that included the database, or 0 if never.
     * Written by AutoBackupAgent as the backup starts; the agent is not told whether the
     * upload itself then succeeded, so this marks the run, not a confirmed upload.
     */
    fun lastDbBackupAt(context: Context): Long =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_LAST_DB_BACKUP_AT, 0L)

    internal fun markDbBackup(context: Context, timestamp: Long) {
        // commit(): the agent's process can be torn down right after the backup finishes.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_DB_BACKUP_AT, timestamp)
            .commit()
    }
}
