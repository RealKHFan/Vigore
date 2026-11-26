package io.github.realkhfan.vigore.data

import android.content.Context
import androidx.core.content.edit
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.math.roundToInt

/** 0.4: the coach over the real log: the estimate's input, setting up, goal changes, check-ins and the upgrade from 0.3. */
@RunWith(RobolectricTestRunner::class)
class CoachFlowTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private val photos = Photos(context.filesDir.resolve("photos"))
    private val store = Store(db, { Foods.open(context) }, CoachStore(null), null, photos, lookup = { Lookup.Failed })
    private val today = 20_500
    private val man = Profile(Sex.MALE, 1996, 180.0, 80.0, 20.0, Activity.MODERATE, Goal.LOSE, 0.5, 80.0, DietStyle.BALANCED, ProteinLevel.MODERATE)

    @After fun close() = db.close()

    private fun quick(day: Int, kcal: Double) = Entry.quick(day, 720, "Day", Macros(kcal, 0.0, 0.0, 0.0))

    @Test fun firstSetupStartsFromTheFormulaAndAPhase() = runBlocking {
        store.setUp(man, today, store.coachState(today))
        val d = store.coach.data
        val start = Coach.startExpenditure(man, 2026)
        assertEquals(start.roundToInt(), d.start)
        assertEquals(today, d.since)
        assertEquals(listOf(Phase(today, Goal.LOSE, 0.5, 80.0)), d.phases)
        assertEquals(Coach.week(man, start, 80.0), d.week)
    }

    @Test fun theEstimateSkipsTodayAndIncompleteDays() = runBlocking {
        store.setUp(man, today - 20, store.coachState(today - 20))
        for (d in today - 20..today) log.save(WeighIn(d, 80.0))
        log.insertEntries((today - 20..today).map { quick(it, 2000.0) } + quick(today - 3, 500.0))
        log.save(IncompleteDay(today - 2))
        val s = store.coachState(today)
        assertEquals(21, s.estimates.size)
        assertEquals(today, s.today!!.day)
        // 7 days before today: today − 2 is incomplete, today − 3 had 2,500 kcal.
        assertEquals(6, s.logged)
        assertEquals((5 * 2000 + 2500) / 6.0, s.intake!!, 1e-9)
        // Eating 2,000 and not losing: the expenditure falls from the start towards 2,000.
        assertTrue(s.expenditure < store.coach.data.start!!)
    }

    @Test fun aNewGoalAddsAPhaseAndNudgesTheEstimate() = runBlocking {
        store.setUp(man, today - 30, store.coachState(today - 30))
        for (d in today - 30..today - 20) log.save(WeighIn(d, 80.0))
        log.insertEntries((today - 30..today).map { quick(it, 2400.0) })
        val before = store.coachState(today).expenditure
        val gain = man.copy(goal = Goal.GAIN, rate = 0.25)
        store.setUp(gain, today - 14, store.coachState(today - 14))
        assertEquals(2, store.coach.data.phases.size)
        // −0.5 % → +0.25 %: 4 × 0.75 % = +3 % over two weeks; no weigh-ins since, so nothing else moves it.
        assertEquals(1.03, store.coachState(today).expenditure / before, 0.002)
    }

    @Test fun thePreviousGoalCanBeReopened() = runBlocking {
        store.setUp(man, today - 30, store.coachState(today - 30))
        assertNull(store.coach.data.previousGoal())
        store.setUp(man.copy(goal = Goal.MAINTAIN, rate = 0.0, goalWeight = 78.0), today - 10, store.coachState(today - 10))
        assertEquals(Phase(today - 30, Goal.LOSE, 0.5, 80.0), store.coach.data.previousGoal())
        store.reopenGoal(today, store.coachState(today))
        val d = store.coach.data
        assertEquals(Goal.LOSE, d.profile!!.goal)
        assertEquals(0.5, d.profile!!.rate, 0.0)
        assertEquals(listOf(today - 30, today - 10, today), d.phases.map { it.start })
        assertEquals(today, d.since)
        // Now the maintenance goal is the previous one.
        assertEquals(Goal.MAINTAIN, d.previousGoal()!!.goal)
    }

    @Test fun aCheckInRecordsItselfAndOnlyAcceptChangesTheTargets() = runBlocking {
        store.setUp(man, today - 7, store.coachState(today - 7))
        for (d in today - 7..today) log.save(WeighIn(d, 80.0 - (d - today + 7) * 0.05))
        log.insertEntries((today - 7..today).map { quick(it, 2100.0) })
        val old = store.coach.data.week
        val s = store.coachState(today)
        store.checkIn(today, s, accept = false)
        assertEquals(old, store.coach.data.week)
        assertEquals(false, store.coach.data.checkIns.single().accepted)
        store.checkIn(today, s, accept = true)
        assertEquals(Coach.week(man, s.expenditure, s.trend!!), store.coach.data.week)
        assertEquals(listOf(true), store.coach.data.checkIns.map { it.accepted }) // the same day's check-in is replaced
        assertEquals(today + 7, store.coach.data.nextCheckIn())
    }

    @Test fun settingsFrom03StillRead() {
        val prefs = context.getSharedPreferences("coach-test", Context.MODE_PRIVATE)
        val t = Targets(2600, 2160, 160, 70, 220)
        prefs.edit {
            man.toMap().filterKeys { it !in setOf("program", "checkInDay", "floor", "highDays", "proteinGrams", "carbShare", "split") }.forEach { (k, v) -> putString("profile.$k", v) }
            t.toMap().forEach { (k, v) -> putString("targets.$k", v) }
        }
        val d = CoachStore(prefs).data
        assertEquals(man, d.profile)
        assertEquals(List(7) { t }, d.week)
        assertEquals(2600, d.start)
        assertNull(d.since)
        assertNull(d.nextCheckIn()) // until the next setup or a check-in day is set
    }

    @Test fun coachDataSurvivesItsTextFormAndOldSettingsStillRead() {
        val d = CoachData(
            man.copy(highDays = setOf(6, 7), floor = 1800, checkInDay = 7), Coach.targets(man, 2026), 2600, 20_450,
            listOf(Phase(20_400, Goal.LOSE, 0.5, 80.0)), listOf(CheckIn(20_457, 2550, 79.4, 2100, true)),
        )
        assertEquals(d, CoachFormat.decode(org.json.JSONObject(CoachFormat.encode(d).toString()), 0..100_000))
        // A 0.3 profile has none of the new keys: it reads with the defaults.
        val old = man.toMap().filterKeys { it in setOf("sex", "birthYear", "heightCm", "weightKg", "bodyFat", "activity", "goal", "rate", "goalWeight", "style", "protein") }
        assertEquals(man, Profile.from(old))
        assertNull(Profile.from(man.toMap() + ("split" to "1,1,1")))
    }
}
