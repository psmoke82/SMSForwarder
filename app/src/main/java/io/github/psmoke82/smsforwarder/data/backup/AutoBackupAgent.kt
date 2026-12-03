package io.github.psmoke82.smsforwarder.data.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Decides, per Auto Backup run, whether the app database goes into the Google-account backup.
 *
 * The database is included only when the user opted in (AutoBackupSettings) AND the backup
 * is end-to-end encrypted (Android 9+ with a screen lock) or is a direct device-to-device
 * transfer. Otherwise only the small settings files are backed up — the same content as
 * before this option existed — so message bodies, recipients and amounts never reach the
 * cloud unencrypted.
 *
 * Restore needs no code: the system restores the files when the app is installed (reinstall
 * or new-phone setup), and Room migrations bring an older database up to date on first open.
 *
 * Empty-state guard: Google keeps exactly one backup per app and every successful run
 * replaces it. If a reinstall did not get its data restored, the empty app would overwrite
 * the last good backup within a day — and since a fresh install starts with the option off,
 * it would do so through the settings-only path too. So while the app has no filters at
 * all, every run is failed on purpose; a failed run leaves the previous backup in place.
 * Backups resume as soon as the user creates a filter (a deliberate fresh start).
 */
class AutoBackupAgent : BackupAgent() {

    override fun onFullBackup(data: FullBackupDataOutput) {
        if (countFilters() == 0) {
            Log.w(TAG, "[자동 백업] 필터가 없어 백업 중단 (기존 클라우드 백업 보존)")
            throw IOException("No filters: refusing to replace the existing backup with an empty one")
        }

        val enabled = AutoBackupSettings.isEnabled(this)
        val secureTransport = isEndToEndEncrypted(data) || isDeviceTransfer(data)

        if (enabled && secureTransport) {
            checkpointDatabase()
            // Recorded before super.onFullBackup so the timestamp travels inside this backup.
            AutoBackupSettings.markDbBackup(this, System.currentTimeMillis())
            Log.i(TAG, "[자동 백업] DB 포함 백업")
            super.onFullBackup(data)
            return
        }

        Log.i(TAG, "[자동 백업] 설정 파일만 백업 (사용 설정=$enabled, 암호화/기기 전송=$secureTransport)")
        backupTree(File(dataDir, "shared_prefs"), data)
        backupTree(filesDir, data)
    }

    private fun isEndToEndEncrypted(data: FullBackupDataOutput): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            (data.transportFlags and FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED) != 0

    private fun isDeviceTransfer(data: FullBackupDataOutput): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            (data.transportFlags and FLAG_DEVICE_TO_DEVICE_TRANSFER) != 0

    /**
     * Folds the WAL into the main file so the backup is a single self-contained database.
     * Safe here: the system stops the app before a full backup, so nothing else is writing.
     */
    private fun checkpointDatabase() {
        val dbFile = getDatabasePath(DATABASE_NAME)
        if (!dbFile.exists()) return
        try {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            }
        } catch (e: Exception) {
            // The WAL file is backed up alongside the database anyway; SQLite replays it on open.
            Log.w(TAG, "[자동 백업] WAL 체크포인트 실패, WAL 파일과 함께 백업", e)
        }
    }

    /** Filter rows in the app database; 0 when the database or table does not exist yet. */
    private fun countFilters(): Int {
        val dbFile = getDatabasePath(DATABASE_NAME)
        if (!dbFile.exists()) return 0
        return try {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT COUNT(*) FROM filters", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "[자동 백업] 필터 개수 확인 실패", e)
            0
        }
    }

    private fun backupTree(root: File, data: FullBackupDataOutput) {
        if (!root.exists()) return
        root.walkTopDown().filter { it.isFile }.forEach { fullBackupFile(it, data) }
    }

    // Key/value backup is not used (fullBackupOnly="true"); these exist only to satisfy the API.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) {}

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) {}

    private companion object {
        const val TAG = "AutoBackupAgent"
        const val DATABASE_NAME = "sms_forwarder.db"
    }
}
