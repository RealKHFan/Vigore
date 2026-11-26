package io.github.realkhfan.vigore

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.realkhfan.vigore.data.Reminder
import java.text.NumberFormat
import java.util.Locale

/** Vigore's two notification channels: quiet step count, and reminders. Texts never contain logged data. */
object Notices {
    private const val STEPS = "steps"
    private const val REMINDERS = "reminders"
    private const val WORKOUT = "workout"
    private const val REST = "rest"
    const val STEP_ID = 1
    const val WORKOUT_ID = 2
    private const val REST_ID = 3

    /** Android 13 and later ask before an app may show notifications. */
    fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(STEPS, "Step counter", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(WORKOUT, "Workout in progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(
            NotificationChannel(REST, "Rest over", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
                vibrationPattern = REST_BUZZ
                setShowBadge(false)
            },
        )
    }

    private val REST_BUZZ = longArrayOf(0, 300, 150, 300, 150, 300)

    /** The ongoing workout notification: time since [start], or the rest left counting down. */
    fun workout(context: Context, start: Long, rest: io.github.realkhfan.vigore.RestTimer.Rest?): Notification {
        channels(context)
        val b = NotificationCompat.Builder(context, WORKOUT)
            .setSmallIcon(R.drawable.ic_stat_vigore)
            .setContentIntent(open(context))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setUsesChronometer(true)
        if (rest == null) return b.setContentTitle("Workout").setWhen(start).build()
        val left = rest.endsAt - android.os.SystemClock.elapsedRealtime()
        return b.setContentTitle("Rest").setWhen(System.currentTimeMillis() + left).setChronometerCountDown(true).build()
    }

    /** The signal when a rest is over: a notification with sound and vibration, or just a vibration without notifications. */
    fun restOver(context: Context) {
        if (allowed(context)) {
            channels(context)
            val n = NotificationCompat.Builder(context, REST)
                .setSmallIcon(R.drawable.ic_stat_vigore)
                .setContentTitle("Rest over")
                .setContentText("Time for the next set.")
                .setContentIntent(open(context))
                .setAutoCancel(true)
                .setTimeoutAfter(15_000)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .build()
            context.getSystemService(NotificationManager::class.java).notify(REST_ID, n)
        } else {
            val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(android.os.VibratorManager::class.java).defaultVibrator
            else @Suppress("DEPRECATION") context.getSystemService(android.os.Vibrator::class.java)
            v?.vibrate(android.os.VibrationEffect.createWaveform(REST_BUZZ, -1))
        }
    }

    private fun open(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE,
    )

    /** The step counter's ongoing notification, with today's steps once known. */
    fun steps(context: Context, today: Int?): Notification {
        channels(context)
        return NotificationCompat.Builder(context, STEPS)
            .setSmallIcon(R.drawable.ic_stat_vigore)
            .setContentTitle(today?.let { "${NumberFormat.getIntegerInstance(Locale.ENGLISH).format(it)} steps today" } ?: "Counting steps")
            .setContentIntent(open(context))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    fun remind(context: Context, r: Reminder) {
        if (!allowed(context)) return
        channels(context)
        val n = NotificationCompat.Builder(context, REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_vigore)
            .setContentTitle(r.title)
            .setContentText(r.text)
            .setContentIntent(open(context))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(10 + r.ordinal, n)
    }
}
