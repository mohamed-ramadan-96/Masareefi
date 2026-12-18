package com.mohamedramadan.masareefi.backup

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

/** How often the automatic Drive backup runs. Daily is the default. */
enum class BackupFrequency(val days: Long) {
    DAILY(1),
    WEEKLY(7);

    companion object {
        fun fromDays(days: Long): BackupFrequency =
            entries.firstOrNull { it.days == days } ?: DAILY
    }
}

object DriveBackupScheduler {
    const val PREFS = "drive_backup_settings"
    const val KEY_ENABLED = "automatic_enabled"
    const val KEY_FREQUENCY_DAYS = "automatic_frequency_days"
    const val KEY_LAST_BACKUP = "last_backup"
    const val KEY_LAST_ERROR = "last_error"
    const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val UNIQUE_WORK = "masareefi_drive_backup"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun frequency(context: Context): BackupFrequency =
        BackupFrequency.fromDays(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_FREQUENCY_DAYS, BackupFrequency.DAILY.days)
        )

    /** Saves the frequency and reschedules the worker if it is enabled. */
    fun setFrequency(context: Context, frequency: BackupFrequency) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_FREQUENCY_DAYS, frequency.days).apply()
        if (isEnabled(context)) configure(context, enabled = true, frequency)
    }

    /** Automatic backup to Google Drive (needs a network connection). */
    fun configure(
        context: Context,
        enabled: Boolean,
        frequency: BackupFrequency = frequency(context)
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putLong(KEY_FREQUENCY_DAYS, frequency.days)
            .apply()
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request =
            PeriodicWorkRequestBuilder<DriveBackupWorker>(frequency.days, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        manager.enqueueUniquePeriodicWork(
            UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

class DriveBackupWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext
            .getSharedPreferences(DriveBackupScheduler.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(DriveBackupScheduler.KEY_ENABLED, false)) {
            return Result.success()
        }
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DriveBackupScheduler.DRIVE_SCOPE)))
                .build()
            val authorization = Tasks.await(
                Identity.getAuthorizationClient(applicationContext).authorize(request)
            )
            if (authorization.hasResolution()) {
                // Needs the user to reconnect from inside the app.
                prefs.edit()
                    .putString(
                        DriveBackupScheduler.KEY_LAST_ERROR,
                        "افتح التطبيق واربط Google Drive من الإعدادات."
                    )
                    .apply()
                return Result.retry()
            }
            val token = authorization.accessToken ?: return Result.retry()
            val file = BackupEngine.createLocalBackup(applicationContext)
            try {
                BackupEngine.uploadAndRetain(applicationContext, token, file)
                prefs.edit()
                    .putLong(DriveBackupScheduler.KEY_LAST_BACKUP, System.currentTimeMillis())
                    .remove(DriveBackupScheduler.KEY_LAST_ERROR)
                    .apply()
            } finally {
                file.delete()
            }
            Result.success()
        } catch (error: Exception) {
            prefs.edit()
                .putString(
                    DriveBackupScheduler.KEY_LAST_ERROR,
                    error.localizedMessage ?: "النسخ الاحتياطي فشل."
                )
                .apply()
            Result.retry()
        }
    }
}
