package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 0.9's data: the upgrade to version 7, starting planned workouts, the plan in the backup, training days and calories. */
@RunWith(RobolectricTestRunner::class)
class PlanDataTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private val library = context.assets.open("exercises.json").use(Exercises::read)
    private val store = Store(db, { error("no food search here") }, CoachStore(null), null, Photos(kotlin.io.path.createTempDirectory().toFile()), io = Dispatchers.Unconfined, library = { library })
    private val plan = Programs.make(Split.FULL_BODY_3, Gear.GYM, setOf(1, 3, 5), library)

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    @After fun close() = db.close()

    @Test fun dataFrom08SurvivesTheUpgrade() {
        val name = "upgrade7.db"
        migrations.createDatabase(name, 6).apply {
            execSQL("INSERT INTO Workout (id, day, start, `end`, notes) VALUES (3, 20416, 1000, 5000, 'Good')")
            close()
        }
        migrations.runMigrationsAndValidate(name, 7, true)
        val upgraded = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking { assertEquals(listOf(Workout(3, 20416, 1000, 5000, "Good", null)), upgraded.log().allWorkouts()) }
        upgraded.close()
    }

    @Test fun planDaysStartWithTheProgressionsSuggestions() = runBlocking {
        store.savePlan(plan)
        val a = plan.days[0]
        val first = store.startPlanned(20416, 1_000, a)
        assertEquals(a.id, log.workout(first)!!.planDay)
        assertEquals(a.exercises.sumOf { it.sets }, log.setsOf(first).size)
        assertTrue(log.setsOf(first).all { it.kg == null && it.reps == null }) // nothing to go by yet
        assertEquals(first, store.startPlanned(20416, 2_000, plan.days[1])) // the one going on is resumed
        // Squat: every set at the top of 6–10 with 2 in reserve.
        log.setsOf(first).forEach { s -> log.update(s.copy(kg = if (s.pos == 0) 100.0 else 50.0, reps = if (s.pos == 0) 10 else 7, rir = 2, done = true)) }
        store.training.finish(first, 3_000)
        assertEquals(a.id, log.lastPlanDay())
        assertEquals(plan.days[1], plan.next(log.lastPlanDay()))

        val again = store.startPlanned(20418, 4_000, a)
        val squat = log.setsOf(again).filter { it.pos == 0 }
        assertEquals(List(3) { 102.5 to 6 }, squat.map { it.kg to it.reps })
        val bench = log.setsOf(again).filter { it.pos == 1 }
        assertEquals(List(3) { 50.0 to 8 }, bench.map { it.kg to it.reps }) // one more rep
        val why = store.training.suggestion(a.exercises[0], store.coach.data.training, "barbell", again)!!.why
        assertEquals("Every set reached 10 reps last time: +2.5 kg.", why)
    }

    @Test fun thePlanIsInTheBackup() {
        val snapshot = Snapshot(
            workouts = listOf(Workout(1, 20416, 1_000, 2_000, "", planDay = 2)),
            coach = CoachData(training = TrainingSettings(plan = plan)),
        )
        val text = BackupFormat.encode(snapshot)
        assertEquals(snapshot, BackupFormat.decode(text.toByteArray()))
        val older = JSONObject(text).put("format", 6).apply { getJSONArray("workouts").getJSONArray(0).remove(5) }
        assertNull(BackupFormat.decode(older.toString().toByteArray())!!.workouts.single().planDay)
        val broken = JSONObject(text).apply { getJSONObject("coach").getJSONObject("training").getJSONObject("plan").put("weekdays", org.json.JSONArray(listOf(9))) }
        assertNull(BackupFormat.decode(broken.toString().toByteArray()))
    }

    private val profile = Profile(Sex.MALE, 1998, 180.0, 80.0, 18.0, Activity.MODERATE, Goal.MAINTAIN, 0.0, 80.0, DietStyle.BALANCED, ProteinLevel.MODERATE)

    @Test fun higherCalorieDaysFollowTheTrainingDays() {
        val p = profile.copy(highDays = setOf(1, 3, 5), trainingDays = true)
        store.coach.save(CoachData(p, Coach.week(p, 2600.0, 79.0), trend = 79.0))
        store.savePlan(plan.copy(weekdays = setOf(2, 4, 6)))
        val d = store.coach.data
        assertEquals(setOf(2, 4, 6), d.profile!!.highDays)
        assertEquals(Coach.week(p.copy(highDays = setOf(2, 4, 6)), 2600.0, 79.0), d.week)
        assertTrue(d.week!![1].kcal > d.week!![0].kcal)
        assertEquals(Coach.week(p, 2600.0, 79.0).sumOf { it.kcal }.toDouble(), d.week!!.sumOf { it.kcal }.toDouble(), 3.0) // same week, rounding aside

        // Without the switch the plan changes nothing.
        val q = profile.copy(highDays = setOf(1))
        store.coach.save(CoachData(q, Coach.week(q, 2600.0, 79.0), trend = 79.0))
        store.savePlan(plan)
        assertEquals(setOf(1), store.coach.data.profile!!.highDays)
        assertEquals(Coach.week(q, 2600.0, 79.0), store.coach.data.week)

        // The switch and the week's trend survive the backup; older data has neither.
        val c = CoachData(p, Coach.week(p, 2600.0, 79.0), trend = 79.0)
        val read = CoachFormat.decode(JSONObject(CoachFormat.encode(c).toString()), 0..100_000)
        assertEquals(c, read)
        val old = CoachFormat.encode(c).apply { remove("trend"); getJSONObject("profile").remove("trainingDays") }
        val r = CoachFormat.decode(JSONObject(old.toString()), 0..100_000)
        assertEquals(false, r.profile!!.trainingDays)
        assertNull(r.trend)
    }
}
