package io.github.realkhfan.vigore

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.Reminder
import io.github.realkhfan.vigore.data.ReminderTimes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Reminders as inexact alarms (a 10-minute window, no exact-alarm permission). Each alarm sets the next one; a
 * restart, an update or a clock change sets them again.
 */
object Alarms {
    private const val WINDOW = 10 * 60_000L

    private fun intent(context: Context, r: Reminder) = PendingIntent.getBroadcast(
        context, r.ordinal, Intent(context, ReminderReceiver::class.java).putExtra("reminder", r.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(context: Context, data: CoachData) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        ReminderTimes.plan(LocalDateTime.now(), data).forEach { (r, time) ->
            val pi = intent(context, r)
            if (time == null) alarms.cancel(pi)
            else alarms.setWindow(AlarmManager.RTC_WAKEUP, time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), WINDOW, pi)
        }
    }
}

/** Shows a reminder only when it still applies: no food logged today, no weigh-in today, a check-in due. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val r = Reminder.entries.find { it.name == intent.getStringExtra("reminder") } ?: return
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val store = Stores.get(context)
                val today = LocalDate.now().toEpochDay().toInt()
                val applies = when (r) {
                    Reminder.FOOD -> store.log.countOn(today) == 0
                    Reminder.WEIGH -> store.log.weighInOn(today) == null
                    Reminder.CHECK_IN -> store.coach.data.nextCheckIn()?.let { it <= today } == true
                }
                if (applies) Notices.remind(context, r)
                Alarms.schedule(context, store.coach.data)
            } finally {
                done.finish()
            }
        }
    }
}

/** After a restart or an update: reminders again, and the step counter if it was on. After a clock change: reminders. */
class SystemEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) StepCounter.resume(context)
        val done = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Alarms.schedule(context, Stores.get(context).coach.data)
            } finally {
                done.finish()
            }
        }
    }
}
