package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class DailyTest {
    @Test fun stepsBetweenReadings() {
        assertEquals(0L, StepMath.delta(null, StepReading(3, 5200))) // the first reading only sets the start
        assertEquals(350L, StepMath.delta(StepReading(3, 5200), StepReading(3, 5550)))
        assertEquals(0L, StepMath.delta(StepReading(3, 5550), StepReading(3, 5550)))
        assertEquals(120L, StepMath.delta(StepReading(3, 5550), StepReading(4, 120))) // restarted: all since the start is new
        assertEquals(80L, StepMath.delta(StepReading(0, 5550), StepReading(0, 80))) // no boot count: a smaller count means a restart
        assertEquals(0L, StepMath.delta(StepReading(3, 10), StepReading(3, 500_000))) // a glitch, not a walk
    }

    private val wednesday = LocalDateTime.of(2026, 11, 25, 18, 30)

    @Test fun nextReminderTime() {
        val all = (1..7).toSet()
        assertEquals(LocalDateTime.of(2026, 11, 25, 20, 0), ReminderTimes.next(wednesday, 20 * 60, all))
        assertEquals(LocalDateTime.of(2026, 11, 26, 7, 30), ReminderTimes.next(wednesday, 7 * 60 + 30, all))
        assertEquals(LocalDateTime.of(2026, 11, 26, 18, 30), ReminderTimes.next(wednesday, 18 * 60 + 30, all)) // not now again
        assertEquals(LocalDateTime.of(2026, 11, 30, 7, 0), ReminderTimes.next(wednesday, 7 * 60, setOf(1))) // next Monday
        assertEquals(LocalDateTime.of(2026, 12, 2, 9, 0), ReminderTimes.next(wednesday, 9 * 60, setOf(3))) // Wednesday, 9:00 has passed
        assertNull(ReminderTimes.next(wednesday, 9 * 60, emptySet()))
    }

    @Test fun planFollowsTheSettings() {
        val profile = Profile(Sex.MALE, 2003, 182.0, 81.4, 18.0, Activity.MODERATE, Goal.LOSE, 0.5, 81.4, DietStyle.BALANCED, ProteinLevel.MODERATE, checkInDay = 7)
        val off = ReminderTimes.plan(wednesday, CoachData(profile = profile))
        assertEquals(setOf<LocalDateTime?>(null), off.values.toSet())
        val on = ReminderTimes.plan(wednesday, CoachData(profile = profile, reminders = Reminders(food = 20 * 60, weigh = 7 * 60, weighDays = setOf(1, 4), checkIn = 9 * 60)))
        assertEquals(LocalDateTime.of(2026, 11, 25, 20, 0), on[Reminder.FOOD])
        assertEquals(LocalDateTime.of(2026, 11, 26, 7, 0), on[Reminder.WEIGH]) // Thursday
        assertEquals(LocalDateTime.of(2026, 11, 29, 9, 0), on[Reminder.CHECK_IN]) // Sunday, the check-in day
        assertNull(ReminderTimes.plan(wednesday, CoachData(reminders = Reminders(checkIn = 9 * 60)))[Reminder.CHECK_IN]) // no goal yet
    }
}
