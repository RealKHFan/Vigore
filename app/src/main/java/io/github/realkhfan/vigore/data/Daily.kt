package io.github.realkhfan.vigore.data

import java.time.LocalDateTime

/** One reading of the step sensor: its count since the phone started, and which start that was. */
data class StepReading(val boot: Int, val count: Long)

object StepMath {
    /** More than this between two readings is a sensor glitch, not walking. */
    const val MAX_JUMP = 100_000L

    /**
     * Steps between two readings. The sensor counts from the phone's start, so after a restart (another boot, or a
     * count that went down) all it counted since is new. The first reading only sets the starting point.
     */
    fun delta(last: StepReading?, now: StepReading): Long {
        val d = when {
            last == null -> 0
            now.boot != last.boot || now.count < last.count -> now.count
            else -> now.count - last.count
        }
        return if (d > MAX_JUMP) 0 else d
    }
}

enum class Reminder(val title: String, val text: String) {
    FOOD("Log your food", "Nothing is logged for today yet."),
    WEIGH("Weigh in", "Time for today's weigh-in."),
    CHECK_IN("Weekly check-in", "Your check-in is ready in Strategy."),
}

object ReminderTimes {
    /** The first time after [now] at [minute] past midnight on one of [days] (1 = Monday); null with no days. */
    fun next(now: LocalDateTime, minute: Int, days: Set<Int>): LocalDateTime? = (0L..7L)
        .map { now.toLocalDate().plusDays(it) }
        .filter { it.dayOfWeek.value in days }
        .map { it.atTime(minute / 60, minute % 60) }
        .firstOrNull { it.isAfter(now) }

    /** When each reminder should next fire with these settings; the check-in one only on the check-in day. */
    fun plan(now: LocalDateTime, data: CoachData): Map<Reminder, LocalDateTime?> {
        val r = data.reminders
        return mapOf(
            Reminder.FOOD to r.food?.let { next(now, it, (1..7).toSet()) },
            Reminder.WEIGH to r.weigh?.let { next(now, it, r.weighDays) },
            Reminder.CHECK_IN to r.checkIn?.let { m -> data.profile?.let { next(now, m, setOf(it.checkInDay)) } },
        )
    }
}
