package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 0.8's data: workouts in the database and backup, the upgrade to version 6, the library asset. */
@RunWith(RobolectricTestRunner::class)
class TrainingDataTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private val training = WorkoutLog(log, Dispatchers.Unconfined)
    private val squat = Exercise("fed:Barbell_Squat", "Barbell Squat", "barbell", listOf("quadriceps"))

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    @After fun close() = db.close()

    @Test fun dataFrom07SurvivesTheUpgrade() {
        val name = "upgrade6.db"
        migrations.createDatabase(name, 5).apply {
            execSQL("INSERT INTO WeighIn (day, kg) VALUES (20416, 81.4)")
            close()
        }
        migrations.runMigrationsAndValidate(name, 6, true)
        val upgraded = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking {
            assertEquals(listOf(WeighIn(20416, 81.4)), upgraded.log().allWeighIns())
            assertNull(upgraded.log().activeWorkout())
        }
        upgraded.close()
    }

    private suspend fun tick(workout: Long, kg: Double, reps: Int) =
        log.setsOf(workout).filter { !it.done }.first().let { log.update(it.copy(kg = kg, reps = reps, done = true)) }

    @Test fun aWorkoutStartsFromLastTime() = runBlocking {
        val first = training.start(20416, 1_000)
        assertEquals(first, training.start(20416, 2_000)) // the one going on is resumed
        training.add(first, squat)
        assertEquals(listOf(0, 1, 2), log.setsOf(first).map { it.n }) // three empty sets the first time
        tick(first, 100.0, 5)
        tick(first, 100.0, 5)
        training.addWarmUps(first, 0, 2.5, 20.0)
        assertEquals(listOf(true, true, true, false, false, false), log.setsOf(first).map { it.warmup })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), log.setsOf(first).map { it.n })
        assertEquals(listOf(40.0, 60.0, 80.0, 100.0, 100.0, null), log.setsOf(first).map { it.kg })
        assertEquals(emptyList<WorkoutSet>(), log.history(squat.ref).first()) // not finished yet
        training.finish(first, 3_000)
        assertNull(log.activeWorkout())
        assertEquals(listOf(100.0, 100.0), log.history(squat.ref).first().map { it.kg }) // only ticked sets count

        val second = training.start(20418, 4_000)
        assertTrue(second != first)
        training.add(second, squat)
        // Last time's ticked working sets, not ticked yet; the warm-ups and the empty third set stay behind.
        assertEquals(listOf(100.0 to 5, 100.0 to 5), log.setsOf(second).map { it.kg to it.reps })
        assertTrue(log.setsOf(second).none { it.done || it.warmup })
        training.addSet(second, 0)
        assertEquals(listOf(0, 1, 2), log.setsOf(second).map { it.n })
        assertEquals(100.0, log.setsOf(second).last().kg)
        assertEquals(mapOf(squat.ref to 2), log.exerciseUses().associate { it.food to it.n })

        training.removeExercise(second, 0)
        assertEquals(emptyList<WorkoutSet>(), log.setsOf(second))
        training.delete(first)
        assertEquals(listOf(second), log.allWorkouts().map { it.id })
        assertEquals(emptyList<WorkoutSet>(), log.history(squat.ref).first())
    }

    @Test fun aDoubleTapStartsOneWorkout() = runBlocking {
        val parallel = WorkoutLog(log, Dispatchers.IO)
        val ids = List(8) { async(Dispatchers.IO) { parallel.start(20416, 1_000L + it) } }.map { it.await() }
        assertEquals(1, ids.toSet().size)
        assertEquals(1, log.allWorkouts().size)
    }

    @Test fun warmUpsNeedAWeight() = runBlocking {
        val w = training.start(20416, 1_000)
        training.add(w, squat)
        assertFalse(training.addWarmUps(w, 0, 2.5, 20.0))
        assertEquals(3, log.setsOf(w).size)
    }

    private val sample = Snapshot(
        workouts = listOf(Workout(1, 20416, 1_000, 4_000, "Felt strong"), Workout(2, 20418, 5_000)),
        sets = listOf(
            WorkoutSet(1, 1, "fed:Barbell_Squat", "Barbell Squat", 0, 0, 40.0, 8, null, warmup = true, done = true),
            WorkoutSet(2, 1, "fed:Barbell_Squat", "Barbell Squat", 0, 1, 100.0, 5, 2, done = true),
            WorkoutSet(3, 2, "custom-exercise:1", "Hip thrust machine", 0, 0),
        ),
        customExercises = listOf(CustomExercise(1, "Hip thrust machine", "machine", "glutes")),
        coach = CoachData(training = TrainingSettings(bar = 15.0, plates = listOf(20.0, 10.0, 2.5), rest = 150, restBy = mapOf("fed:Barbell_Squat" to 240))),
    )

    @Test fun workoutsAreInTheBackup() = runBlocking {
        val text = BackupFormat.encode(sample)
        assertEquals(sample, BackupFormat.decode(text.toByteArray()))
        fun broken(change: JSONObject.() -> Unit) = assertNull(BackupFormat.decode(JSONObject(text).apply(change).toString().toByteArray()))
        broken { getJSONArray("sets").getJSONArray(1).put(1, 9) } // a set of a workout that isn't there
        broken { getJSONArray("sets").getJSONArray(1).put(6, 5000) } // 5 t
        broken { getJSONArray("sets").getJSONArray(1).put(7, -1) }
        broken { getJSONArray("workouts").getJSONArray(0).put(3, 10) } // ends before it starts
        broken { getJSONArray("workouts").put(JSONArray(listOf(1, 20420, 1, JSONObject.NULL, ""))) } // an id twice
        broken { getJSONArray("customExercises").getJSONArray(0).put(3, "wings") }
        broken { getJSONObject("coach").getJSONObject("training").put("rest", 5) }
        broken { remove("sets") }

        log.replaceAll(sample)
        assertEquals(sample.workouts, log.allWorkouts())
        assertEquals(sample.sets, log.allSets())
        assertEquals(sample.customExercises, log.allCustomExercises())
    }

    @Test fun olderBackupsHaveNoWorkouts() {
        val old = JSONObject(BackupFormat.encode(sample)).put("format", 5).apply {
            remove("workouts"); remove("sets"); remove("customExercises")
            getJSONObject("coach").remove("training")
        }
        val read = BackupFormat.decode(old.toString().toByteArray())!!
        assertEquals(emptyList<Workout>(), read.workouts)
        assertEquals(emptyList<WorkoutSet>(), read.sets)
        assertEquals(TrainingSettings(), read.coach.training)
    }

    @Test fun theLibraryAssetReads() {
        val all = context.assets.open("exercises.json").use(Exercises::read)
        assertTrue(all.size > 500)
        assertEquals(all.size, all.map { it.ref }.toSet().size)
        assertTrue(all.all { it.ref.startsWith(Exercises.LIBRARY) && it.name.isNotBlank() && it.primary.isNotEmpty() })
        assertTrue(all.flatMap { it.primary }.all { it in Exercises.MUSCLES })
        assertEquals("Barbell Squat", Exercises.search(all, "barbell squat", MuscleGroup.LEGS, emptyMap()).first().name)
        val bench = Exercises.search(all, "bench press", MuscleGroup.CHEST, emptyMap()).map { it.name }
        assertTrue(bench.first().startsWith("Bench Press") && "Barbell Bench Press - Medium Grip" in bench)
    }
}
