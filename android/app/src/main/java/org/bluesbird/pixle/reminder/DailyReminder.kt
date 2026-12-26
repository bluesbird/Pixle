package org.bluesbird.pixle.reminder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bluesbird.pixle.ACTION_OPEN_DAILY
import org.bluesbird.pixle.MainActivity
import org.bluesbird.pixle.PixleApp
import org.bluesbird.pixle.R
import org.bluesbird.pixle.ReminderSetting
import org.bluesbird.pixle.Settings
import org.bluesbird.pixle.game.FinishedDailyGameStorage

private const val WORK_NAME = "daily_reminder"
private const val CHANNEL_ID = "daily_reminder"
private const val NOTIFICATION_ID = 1

/** Schedules and shows the daily reminder. */
class DailyReminder(
    private val context: Context,
    private val settings: Settings,
    private val finishedDailyGame: FinishedDailyGameStorage,
) {
    private val notificationManager = context.getSystemService(NotificationManager::class.java)

    /** Whether Pixle may send notifications. The player can change it in the system settings at any time. */
    val isAllowed get() = notificationManager.areNotificationsEnabled()

    /** Saves the setting and schedules by it. Leaving the Account tab in between does not stop it halfway. */
    suspend fun change(setting: ReminderSetting) = withContext(NonCancellable) {
        settings.setReminder(setting)
        schedule()
    }

    /** Schedules the next daily reminder, or none while it is off, whatever was scheduled before. */
    suspend fun schedule() {
        val setting = settings.reminder.first()
        val workManager = WorkManager.getInstance(context)
        if (!setting.isOn) {
            workManager.cancelUniqueWork(WORK_NAME).await()
            return
        }
        val next = nextReminder(ZonedDateTime.now(), setting.time)
        val work = PeriodicWorkRequestBuilder<DailyReminderWorker>(Duration.ofDays(1))
            .setNextScheduleTimeOverride(next.toInstant().toEpochMilli())
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, work).await()
    }

    /** Shows the daily reminder unless today's daily game is finished, and schedules the next one. */
    suspend fun remind() {
        if (settings.reminder.first().isOn && !finishedDailyGame.isTodayFinished(Instant.now())) show()
        // Last, because a crash in between then repeats the daily reminder instead of losing it.
        schedule()
    }

    private fun show() {
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT),
        )
        // With these flags a running app stays as the player left it and gets the intent in `onNewIntent`.
        val openDaily = Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_DAILY)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_daily)
            .setContentTitle("Today's daily puzzle is ready")
            .setContentText("Can you name the famous face?")
            .setContentIntent(PendingIntent.getActivity(context, 0, openDaily, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NOTIFICATION_ID, notification)
    }
}

/** Runs when a daily reminder is due. */
class DailyReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        (applicationContext as PixleApp).dailyReminder.remind()
        return Result.success()
    }
}

/** Schedules the daily reminder again when the phone's time zone changes, because its time is a local one. */
class TimeZoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                (context.applicationContext as PixleApp).dailyReminder.schedule()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
