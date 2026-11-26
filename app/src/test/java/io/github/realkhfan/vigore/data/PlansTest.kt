package io.github.realkhfan.vigore.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** 0.9's plans, progression and strength numbers (Robolectric for org.json). */
@RunWith(RobolectricTestRunner::class)
class PlansTest {
    private val library = File("src/main/assets/exercises.json").inputStream().use(Exercises::read)
    private val byRef = library.associateBy { it.ref }

    @Test fun everyReadyMadePlanHasAbout10SetsPerMuscle() {
        for (split in Split.entries) for (gear in Gear.entries) {
            val plan = Programs.make(split, gear, Programs.weekdays(split.days), library)
            assertEquals(split.days, plan.days.size)
            assertEquals(split.days, plan.weekdays.size)
            val week = plan.days.flatMap { d -> d.exercises.flatMap { e -> List(e.sets) { WorkoutSet(workout = 1, exercise = e.ref, name = e.name, pos = 0, n = 0, done = true) } } }
            val perMuscle = Strength.setsPerMuscle(week) { byRef[it] }
            val back = (perMuscle["lats"] ?: 0.0) + (perMuscle["middle back"] ?: 0.0)
            for ((muscle, sets) in listOf("chest" to perMuscle["chest"], "back" to back, "shoulders" to perMuscle["shoulders"], "quadriceps" to perMuscle["quadriceps"], "hamstrings" to perMuscle["hamstrings"])) {
                assertTrue("$split $gear $muscle: $sets", (sets ?: 0.0) in 6.0..21.0)
            }
            assertTrue("$split $gear", plan.days.all { d -> d.exercises.sumOf { it.sets } in 8..18 && d.exercises.all { it.ref in byRef && it.low < it.high } })
        }
    }

    private val plan = Programs.make(Split.UPPER_LOWER, Gear.GYM, setOf(1, 2, 4, 5), library, firstId = 5)

    @Test fun plansTakeTurnsAndKeepTheirShapeInJson() {
        assertEquals(listOf(5, 6, 7, 8), plan.days.map { it.id })
        assertEquals("Upper A", plan.next(null).name)
        assertEquals("Lower A", plan.next(5).name)
        assertEquals("Upper A", plan.next(8).name) // round again
        assertEquals("Upper A", plan.next(2).name) // a day of an older plan
        assertEquals(plan, Plan.from(JSONObject(plan.toJson().toString())))

        val squat = byRef.getValue("fed:Barbell_Squat")
        val edited = plan.put(6, null, squat).put(5, 0, squat).move(8, -3)
        assertEquals("Barbell Squat", edited.day(5)!!.exercises[0].name)
        assertEquals(3, edited.day(5)!!.exercises[0].sets) // swapping keeps sets and reps
        assertEquals(PlanExercise(squat.ref, squat.name, 3, 8, 12, 2), edited.day(6)!!.exercises.last())
        assertEquals(listOf(8, 5, 6, 7), edited.days.map { it.id })
        assertEquals(9, edited.nextId)

        fun broken(change: JSONObject.() -> Unit) = assertNull(runCatching { Plan.from(JSONObject(plan.toJson().toString()).apply(change)) }.getOrNull())
        broken { getJSONArray("days").getJSONObject(0).getJSONArray("exercises").getJSONArray(0).put(2, 50) } // 50 sets
        broken { getJSONArray("days").getJSONObject(0).getJSONArray("exercises").getJSONArray(0).put(4, 3) } // to below from
        broken { getJSONArray("days").getJSONObject(1).put("id", 5) } // an id twice
        broken { put("weekdays", org.json.JSONArray(listOf(0))) }
    }

    private val bench = PlanExercise("fed:Bench", "Bench", 3, 6, 10, 2)
    private fun sets(kg: Double?, vararg reps: Int, rir: Int? = 2) = reps.map { WorkoutSet(workout = 1, exercise = "fed:Bench", name = "Bench", pos = 0, n = 0, kg = kg, reps = it, rir = rir, done = true) }

    @Test fun doubleProgression() {
        assertNull(Progression.suggest(bench, emptyList(), 2.5))
        // All at the top with RIR on target: the next step, from the bottom of the range.
        assertEquals(Suggestion(82.5, listOf(6, 6, 6), "Every set reached 10 reps last time: +2.5 kg."), Progression.suggest(bench, listOf(sets(80.0, 10, 10, 11)), 2.5))
        assertEquals(82.5, Progression.suggest(bench, listOf(sets(80.0, 10, 10, 10, rir = null)), 2.5)!!.kg!!, 0.0) // no RIR counts as on target
        // At the top but at failure: same weight.
        assertEquals(Suggestion(80.0, listOf(10, 10, 10), "Same weight as last time, one more rep."), Progression.suggest(bench, listOf(sets(80.0, 10, 10, 10, rir = 0)), 2.5))
        // In the range: one more rep per set, never past the top or under the bottom.
        assertEquals(listOf(9, 8, 6), Progression.suggest(bench, listOf(sets(80.0, 8, 7, 4)), 2.5)!!.reps)
        // Short twice in a row: about 10 % lighter, on the plate grid.
        val drop = Progression.suggest(bench, listOf(sets(80.0, 5, 4, 4), sets(80.0, 6, 5, 4)), 2.5)!!
        assertEquals(70.0, drop.kg!!, 0.0) // 72 rounded down to 2.5 kg steps
        assertEquals(listOf(6, 6, 6), drop.reps)
        // Short once: same weight.
        assertEquals(80.0, Progression.suggest(bench, listOf(sets(80.0, 5, 4, 4), sets(80.0, 8, 8, 7)), 2.5)!!.kg!!, 0.0)
        // Body weight at the top: add the step as weight.
        assertEquals(2.5, Progression.suggest(bench, listOf(sets(null, 10, 10, 10)), 2.5)!!.kg!!, 0.0)

        val t = TrainingSettings()
        assertEquals(2.5, Progression.step("barbell", t), 0.0)
        assertEquals(2.0, Progression.step("dumbbell", t), 0.0)
        assertEquals(5.0, Progression.step("machine", t), 0.0)
    }

    @Test fun records() {
        val s = sets(100.0, 5, rir = 2) + sets(90.0, 8, rir = 0) + sets(100.0, 6, rir = 0) + sets(null, 12)
        val r = Strength.records(s)
        assertEquals(100.0, r.heaviest!!.kg!!, 0.0)
        assertEquals(6, r.heaviest!!.reps)
        assertEquals(epley(100.0, 5, 2), r.e1rm, 1e-9) // 5 reps + 2 in reserve beat 6 at failure
        assertEquals(listOf(100.0 to 6, 90.0 to 8), r.repsAt)
    }

    @Test fun settingsKeepThePlanAndReadOlderOnes() {
        val t = TrainingSettings(dumbbellStep = 2.5, machineStep = 4.5, plan = plan)
        assertEquals(t, TrainingSettings.from(JSONObject(t.toJson().toString())))
        val old = JSONObject(t.toJson().toString()).apply { remove("plan"); remove("dumbbellStep"); remove("machineStep") }
        assertEquals(TrainingSettings(), TrainingSettings.from(old))
    }
}
