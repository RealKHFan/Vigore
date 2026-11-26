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

    private fun suggest(vararg sessions: List<WorkoutSet>, p: PlanExercise = bench, equipment: String = "barbell", t: TrainingSettings = TrainingSettings()) =
        Progression.suggest(p, sessions.toList(), equipment, t)

    @Test fun doubleProgression() {
        assertNull(suggest())
        // All at the top with RIR on target: the next step, from the bottom of the range.
        assertEquals(Suggestion(82.5, listOf(6, 6, 6), "Every set reached 10 reps last time: +2.5 kg."), suggest(sets(80.0, 10, 10, 11)))
        assertEquals(82.5, suggest(sets(80.0, 10, 10, 10, rir = null))!!.kg!!, 0.0) // no RIR counts as on target
        // At the top but at failure: same weight.
        assertEquals(Suggestion(80.0, listOf(10, 10, 10), "Same weight as last time, one more rep."), suggest(sets(80.0, 10, 10, 10, rir = 0)))
        // In the range: one more rep per set, never past the top or under the bottom.
        assertEquals(listOf(9, 8, 6), suggest(sets(80.0, 8, 7, 4))!!.reps)
        // Short twice in a row: about 10 % lighter, on the plate grid.
        val drop = suggest(sets(80.0, 5, 4, 4), sets(80.0, 6, 5, 4))!!
        assertEquals(70.0, drop.kg!!, 0.0) // 72 rounded down to 2.5 kg steps
        assertEquals(listOf(6, 6, 6), drop.reps)
        // Short once: same weight.
        assertEquals(80.0, suggest(sets(80.0, 5, 4, 4), sets(80.0, 8, 8, 7))!!.kg!!, 0.0)
        // Body weight at the top: made harder, not a made-up weight.
        val harder = suggest(sets(null, 10, 10, 10), equipment = "body only")!!
        assertNull(harder.kg)
        assertEquals(listOf(6, 6, 6), harder.reps)
        assertTrue(harder.why, harder.why.startsWith("Every set reached 10 reps last time: make it harder (take 3 seconds on the way down, hold a dumbbell"))
        // Body weight short twice: made easier; with added weight: lighter.
        assertTrue(suggest(sets(null, 3, 2, 2), sets(null, 4, 3, 2), equipment = "other")!!.why.contains("make it easier"))
        assertEquals(7.5, suggest(sets(10.0, 3, 2, 2), sets(10.0, 4, 3, 2), equipment = "body only")!!.kg!!, 0.0)

        val t = TrainingSettings()
        assertEquals(2.5, Progression.step("barbell", t), 0.0)
        assertEquals(2.0, Progression.step("dumbbell", t), 0.0)
        assertEquals(5.0, Progression.step("machine", t), 0.0)
    }

    @Test fun fixedDumbbellsOnlyGetWeightsYouHave() {
        val home = TrainingSettings(dumbbells = listOf(2.0, 7.5))
        val curl = PlanExercise("fed:Curl", "Curl", 3, 10, 20, 1)
        fun curl(vararg s: List<WorkoutSet>, t: TrainingSettings = home) = suggest(*s, p = curl, equipment = "dumbbell", t = t)
        // Adjustable dumbbells: one step up.
        assertEquals(9.5, curl(sets(7.5, 20, 20, 20), t = TrainingSettings())!!.kg!!, 0.0)
        // Your heaviest: same weight, made harder, reps from the bottom.
        val top = curl(sets(7.5, 20, 20, 20))!!
        assertEquals(Suggestion(7.5, listOf(10, 10, 10), "Every set reached 20 reps last time with your heaviest weight: make it harder (take 3 seconds on the way down and pause for a second at the bottom) and start again at 10."), top)
        // 2 → 7.5 kg is far more than half again: try it or make it harder.
        val jump = curl(sets(2.0, 20, 20, 20))!!
        assertEquals(2.0, jump.kg!!, 0.0)
        assertTrue(jump.why, jump.why.contains("7.5 kg is a big jump"))
        assertEquals(10.0, curl(sets(7.5, 20, 20, 20), t = TrainingSettings(dumbbells = listOf(7.5, 10.0)))!!.kg!!, 0.0)
        // Short twice: no much lighter dumbbell, so the same one and one more rep.
        assertEquals(Suggestion(7.5, listOf(10, 10, 10), "Same weight as last time, one more rep."), curl(sets(7.5, 9, 8, 8), sets(7.5, 9, 8, 7)))
        assertEquals(6.0, curl(sets(7.5, 9, 8, 8), sets(7.5, 9, 8, 7), t = TrainingSettings(dumbbells = listOf(2.0, 6.0, 7.5)))!!.kg!!, 0.0)
        // Holding a dumbbell for dips: the next one you have, none past the heaviest.
        val dips = PlanExercise("fed:Dips", "Dips", 3, 6, 12, 2)
        val heaviest = suggest(sets(7.5, 12, 12, 12), p = dips, equipment = "other", t = home)!!
        assertEquals(7.5, heaviest.kg!!, 0.0)
        assertTrue(heaviest.why, heaviest.why.contains("with your heaviest weight"))
        assertEquals(7.5, suggest(sets(5.0, 12, 12, 12), p = dips, equipment = "other", t = TrainingSettings(dumbbells = listOf(2.0, 5.0, 7.5)))!!.kg!!, 0.0)
        // Barbells and machines ignore your dumbbells.
        assertEquals(82.5, suggest(sets(80.0, 10, 10, 10), t = home)!!.kg!!, 0.0)
        assertEquals(emptyList<Double>(), Progression.owned("machine", home))
    }

    @Test fun theHomePlanNeedsNoBenchBarbellOrMachine() {
        val allowed = setOf("dumbbell", "kettlebells", "body only", "other")
        for (split in Split.entries) {
            val plan = Programs.make(split, Gear.HOME, Programs.weekdays(split.days), library)
            for (e in plan.days.flatMap { it.exercises }) {
                val x = byRef.getValue(e.ref)
                assertTrue("${e.name}: ${x.equipment}", x.equipment in allowed && "bench" !in x.name.lowercase())
            }
            // Not the same dip twice on one day.
            assertTrue(plan.days.all { d -> d.exercises.count { "Dip" in it.name } <= 1 })
        }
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
        val t = TrainingSettings(dumbbellStep = 2.5, machineStep = 4.5, plan = plan, dumbbells = listOf(2.0, 7.5))
        assertEquals(t, TrainingSettings.from(JSONObject(t.toJson().toString())))
        val old = JSONObject(t.toJson().toString()).apply { remove("plan"); remove("dumbbellStep"); remove("machineStep"); remove("dumbbells") }
        assertEquals(TrainingSettings(), TrainingSettings.from(old))
        for (bad in listOf(listOf(7.5, 2.0), listOf(2.0, 2.0), listOf(0.0), listOf(500.0))) {
            assertNull(runCatching { TrainingSettings.from(JSONObject(t.toJson().toString()).put("dumbbells", org.json.JSONArray(bad))) }.getOrNull())
        }
    }
}
