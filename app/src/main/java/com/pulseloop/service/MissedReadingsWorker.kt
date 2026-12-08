package com.pulseloop.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pulseloop.MainActivity
import com.pulseloop.data.PulseLoopDatabase
import com.pulseloop.ring.MeasurementKind
import com.pulseloop.util.TimeUtil
import java.util.concurrent.TimeUnit

/**
 * How many automatic heart-rate readings the ring stored today against how many its interval
 * should have produced. A Trinity 5363 set to every 30 min stored 3 in a morning: these rings
 * drop a scheduled reading when the finger moves or the sensor sits badly, and nothing told the
 * user. Counted from `history` rows (the ring's own log), one per distinct minute.
 */
data class ReadingsTally(val received: Int, val expected: Int) {
    /** Worth a nudge: enough of the day has passed and fewer than half the readings arrived. */
    val isLow: Boolean get() = expected >= MIN_EXPECTED && received * 2 < expected

    companion object {
        const val MIN_EXPECTED = 6
        /** Readings reach the phone only at the next sync, so the last half hour isn't counted. */
        private const val SYNC_LAG_MS = 30 * 60_000L

        fun compute(nowMs: Long, dayStartMs: Long, intervalMinutes: Int, readingTimestamps: List<Long>): ReadingsTally {
            val interval = intervalMinutes.coerceAtLeast(5) * 60_000L
            val expected = ((nowMs - dayStartMs - SYNC_LAG_MS) / interval).toInt().coerceAtLeast(0)
            val received = readingTimestamps.filter { it in dayStartMs..nowMs }.map { it / 60_000L }.distinct().size
            return ReadingsTally(received = received, expected = expected)
        }

        suspend fun today(db: PulseLoopDatabase, nowMs: Long = System.currentTimeMillis()): ReadingsTally? {
            val settings = loadPersistedMeasurementSettings(db) ?: return null
            if (!settings.hrEnabled) return null
            val dayStart = TimeUtil.startOfDayLocal(nowMs)
            val stamps = db.measurementDao().timestampsBySource(MeasurementKind.HEART_RATE.name, "history", dayStart)
            return compute(nowMs, dayStart, settings.hrIntervalMinutes, stamps)
        }
    }
}

class MissedReadingsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!isEnabled(ctx)) return Result.success()
        val db = PulseLoopDatabase.getInstance(ctx)
        if (db.deviceDao().currentReal() == null) return Result.success()
        val now = System.currentTimeMillis()
        if (java.time.LocalTime.now().hour < 12) return Result.success()
        val tally = ReadingsTally.today(db, now) ?: return Result.success()
        if (!tally.isLow) return Result.success()

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = TimeUtil.startOfDayLocal(now)
        if (prefs.getLong(KEY_LAST_ALERT_DAY, 0L) == today) return Result.success()
        if (notify(ctx, tally)) prefs.edit().putLong(KEY_LAST_ALERT_DAY, today).apply()
        return Result.success()
    }

    private fun notify(context: Context, tally: ReadingsTally): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val system = context.getSystemService(NotificationManager::class.java)
            if (system.getNotificationChannel(CHANNEL_ID) == null) {
                system.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Avisos del anillo", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
        }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = "Hoy el anillo solo ha guardado ${tally.received} de ${tally.expected} mediciones automáticas. " +
            "Ajústalo con el sensor hacia la palma y evita que gire."
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("El anillo se está saltando mediciones")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        private const val WORK_NAME = "missed_readings_check"
        private const val CHANNEL_ID = "ring_alerts"
        private const val NOTIFICATION_ID = 4712
        private const val PREFS = "missed_readings"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_LAST_ALERT_DAY = "last_alert_day"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
        }

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<MissedReadingsWorker>(2, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
