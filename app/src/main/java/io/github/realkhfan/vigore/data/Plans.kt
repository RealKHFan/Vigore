package io.github.realkhfan.vigore.data

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor

/** One exercise of a planned workout: [sets] working sets of [low]–[high] reps with [rir] reps in reserve as the target. */
data class PlanExercise(val ref: String, val name: String, val sets: Int, val low: Int, val high: Int, val rir: Int) {
    val text get() = "$sets × $low–$high · RIR $rir"
}

/** One workout of the plan. [id] stays when the plan is edited, so finished workouts keep pointing at it. */
data class PlanDay(val id: Int, val name: String, val exercises: List<PlanExercise>)

/** The workout plan: its days done in turn, on the [weekdays] you train (1 = Monday). */
data class Plan(val name: String, val weekdays: Set<Int>, val days: List<PlanDay>) {
    fun day(id: Int?): PlanDay? = days.firstOrNull { it.id == id }

    /** The day after the last planned workout you did, or the first: a missed weekday doesn't skip a workout. */
    fun next(lastDone: Int?): PlanDay = days[(days.indexOfFirst { it.id == lastDone } + 1) % days.size]

    val nextId get() = (days.maxOfOrNull { it.id } ?: 0) + 1

    fun change(dayId: Int, f: (PlanDay) -> PlanDay) = copy(days = days.map { if (it.id == dayId) f(it) else it })

    /** Adds [e] to the day (3 × 8–12 at RIR 2 to start), or swaps it in at [index] keeping sets and reps. */
    fun put(dayId: Int, index: Int?, e: Exercise) = change(dayId) { d ->
        d.copy(
            exercises = if (index == null) (d.exercises + PlanExercise(e.ref, e.name, 3, 8, 12, 2)).take(EXERCISES)
            else d.exercises.mapIndexed { i, x -> if (i == index) x.copy(ref = e.ref, name = e.name) else x },
        )
    }

    /** Moves the day by [by] places. */
    fun move(dayId: Int, by: Int): Plan {
        val i = days.indexOfFirst { it.id == dayId }
        val j = (i + by).coerceIn(0, days.lastIndex)
        return copy(days = days.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun toJson(): JSONObject = JSONObject().put("name", name).put("weekdays", JSONArray(weekdays.sorted())).put(
        "days",
        JSONArray(
            days.map { d ->
                JSONObject().put("id", d.id).put("name", d.name).put(
                    "exercises",
                    JSONArray(d.exercises.map { JSONArray(listOf(it.ref, it.name, it.sets, it.low, it.high, it.rir)) }),
                )
            },
        ),
    )

    companion object {
        const val NAME = 80
        const val EXERCISES = 20
        val SETS = 1..10
        val REPS = 1..100
        val RIR = 0..5

        fun from(o: JSONObject): Plan {
            val weekdays = o.getJSONArray("weekdays").let { a -> List(a.length()) { a.getInt(it) } }.toSet()
            val days = o.getJSONArray("days").let { a ->
                List(a.length()) { i ->
                    val d = a.getJSONObject(i)
                    val ex = d.getJSONArray("exercises").let { e ->
                        List(e.length()) { j ->
                            val r = e.getJSONArray(j)
                            PlanExercise(r.getString(0), r.getString(1).take(NAME), r.getInt(2), r.getInt(3), r.getInt(4), r.getInt(5))
                        }
                    }
                    PlanDay(d.getInt("id"), d.getString("name").take(NAME), ex)
                }
            }
            return Plan(o.getString("name").take(NAME), weekdays, days).also { p ->
                require(p.weekdays.all { it in 1..7 } && p.days.size in 1..7 && p.days.distinctBy { it.id }.size == p.days.size)
                require(p.days.all { d -> d.exercises.size <= EXERCISES && d.exercises.all { it.sets in SETS && it.low in REPS && it.high in it.low..REPS.last && it.rir in RIR } })
            }
        }
    }
}

/** The ready-made splits: full body for 2–3 days, upper/lower for 4, push/pull/legs for 3 or 6. */
enum class Split(val label: String, val days: Int) {
    FULL_BODY_2("Full body", 2),
    FULL_BODY_3("Full body", 3),
    UPPER_LOWER("Upper/Lower", 4),
    PUSH_PULL_LEGS_3("Push/Pull/Legs", 3),
    PUSH_PULL_LEGS_6("Push/Pull/Legs", 6),
}

enum class Gear(val label: String) { GYM("Gym"), DUMBBELLS("Dumbbells and a bench") }

/**
 * Plans made from days a week and equipment, about 10 hard sets per muscle a week (primary muscle 1, secondary 0.5;
 * approved 2026-11-20). Compound lifts 6–10 reps (dumbbell versions 8–12) at 2 in reserve, isolation 10–15 or
 * 12–20 at 1. My own templates, editable like any plan.
 */
object Programs {
    private class Slot(val gym: String, val dumbbells: String?, val low: Int, val high: Int, val rir: Int, val dbLow: Int = low, val dbHigh: Int = high)

    private val SQUAT = Slot("Barbell_Squat", "Goblet_Squat", 6, 10, 2, 8, 12)
    private val HINGE = Slot("Romanian_Deadlift", "Stiff-Legged_Dumbbell_Deadlift", 6, 10, 2, 8, 12)
    private val BENCH = Slot("Barbell_Bench_Press_-_Medium_Grip", "Dumbbell_Bench_Press", 6, 10, 2, 8, 12)
    private val INCLINE = Slot("Incline_Dumbbell_Press", "Incline_Dumbbell_Press", 8, 12, 2)
    private val ROW = Slot("Bent_Over_Barbell_Row", "One-Arm_Dumbbell_Row", 6, 10, 2, 8, 12)
    private val CABLE_ROW = Slot("Seated_Cable_Rows", "Bent_Over_Two-Dumbbell_Row", 8, 12, 2)
    private val PULLDOWN = Slot("Wide-Grip_Lat_Pulldown", "Dumbbell_Incline_Row", 8, 12, 2)
    private val PRESS = Slot("Standing_Military_Press", "Seated_Dumbbell_Press", 6, 10, 2, 8, 12)
    private val LEG_PRESS = Slot("Leg_Press", "Split_Squat_with_Dumbbells", 8, 12, 2)
    private val LEG_CURL = Slot("Lying_Leg_Curls", null, 10, 15, 1)
    private val LEG_EXTENSION = Slot("Leg_Extensions", "Dumbbell_Rear_Lunge", 10, 15, 1)
    private val LATERAL = Slot("Side_Lateral_Raise", "Side_Lateral_Raise", 12, 20, 1)
    private val CURL = Slot("Barbell_Curl", "Dumbbell_Bicep_Curl", 8, 12, 1)
    private val HAMMER = Slot("Hammer_Curls", "Hammer_Curls", 10, 15, 1)
    private val PUSHDOWN = Slot("Triceps_Pushdown", "Standing_Dumbbell_Triceps_Extension", 10, 15, 1)
    private val SKULL = Slot("EZ-Bar_Skullcrusher", "Standing_Dumbbell_Triceps_Extension", 8, 12, 1, 10, 15)
    private val CALF = Slot("Standing_Calf_Raises", "Standing_Dumbbell_Calf_Raise", 10, 15, 1)
    private val FLY = Slot("Cable_Crossover", "Dumbbell_Flyes", 12, 15, 1)
    private val REAR = Slot("Face_Pull", "Reverse_Flyes", 12, 20, 1)

    private val TEMPLATES: Map<Split, List<Pair<String, List<Pair<Slot, Int>>>>> = mapOf(
        Split.FULL_BODY_2 to listOf(
            "Full body A" to listOf(SQUAT to 3, BENCH to 3, ROW to 3, LEG_CURL to 2, INCLINE to 2, LATERAL to 2, CURL to 2),
            "Full body B" to listOf(HINGE to 3, INCLINE to 3, PULLDOWN to 3, PRESS to 2, LEG_PRESS to 3, CABLE_ROW to 2, PUSHDOWN to 2),
        ),
        Split.FULL_BODY_3 to listOf(
            "Full body A" to listOf(SQUAT to 3, BENCH to 3, ROW to 3, LEG_CURL to 2, LATERAL to 2, CURL to 2),
            "Full body B" to listOf(HINGE to 3, INCLINE to 3, PULLDOWN to 3, PRESS to 2, LEG_EXTENSION to 2, PUSHDOWN to 2),
            "Full body C" to listOf(LEG_PRESS to 3, BENCH to 3, CABLE_ROW to 3, LATERAL to 2, CALF to 3, HAMMER to 2),
        ),
        Split.UPPER_LOWER to listOf(
            "Upper A" to listOf(BENCH to 3, ROW to 3, PRESS to 2, PULLDOWN to 2, CURL to 2, PUSHDOWN to 2),
            "Lower A" to listOf(SQUAT to 3, HINGE to 3, LEG_EXTENSION to 2, CALF to 3),
            "Upper B" to listOf(INCLINE to 3, PULLDOWN to 3, FLY to 2, CABLE_ROW to 2, LATERAL to 3, SKULL to 2),
            "Lower B" to listOf(HINGE to 3, LEG_PRESS to 3, LEG_CURL to 2, CALF to 3),
        ),
        Split.PUSH_PULL_LEGS_3 to listOf(
            "Push" to listOf(BENCH to 4, INCLINE to 3, PRESS to 3, LATERAL to 3, FLY to 2, PUSHDOWN to 3),
            "Pull" to listOf(ROW to 4, PULLDOWN to 3, CABLE_ROW to 3, REAR to 3, CURL to 3),
            "Legs" to listOf(SQUAT to 4, HINGE to 3, LEG_PRESS to 3, LEG_CURL to 3, CALF to 3),
        ),
        Split.PUSH_PULL_LEGS_6 to listOf(
            "Push A" to listOf(BENCH to 3, PRESS to 2, FLY to 2, LATERAL to 2, PUSHDOWN to 2),
            "Pull A" to listOf(ROW to 3, PULLDOWN to 3, REAR to 2, CURL to 2),
            "Legs A" to listOf(SQUAT to 3, HINGE to 2, LEG_CURL to 2, CALF to 3),
            "Push B" to listOf(INCLINE to 3, BENCH to 2, LATERAL to 2, SKULL to 2),
            "Pull B" to listOf(PULLDOWN to 2, CABLE_ROW to 3, REAR to 2, HAMMER to 2),
            "Legs B" to listOf(HINGE to 3, LEG_PRESS to 3, LEG_EXTENSION to 2, CALF to 3),
        ),
    )

    /** Training days to start from: spread over the week. */
    fun weekdays(days: Int): Set<Int> = when (days) {
        2 -> setOf(1, 4)
        3 -> setOf(1, 3, 5)
        4 -> setOf(1, 2, 4, 5)
        else -> (1..days.coerceIn(1, 7)).toSet()
    }

    /** Day ids start at [firstId], so workouts from an earlier plan don't point at the new one's days. */
    fun make(split: Split, gear: Gear, weekdays: Set<Int>, library: List<Exercise>, firstId: Int = 1): Plan {
        val byRef = library.associateBy { it.ref }
        val days = TEMPLATES.getValue(split).mapIndexed { i, (name, slots) ->
            PlanDay(
                firstId + i, name,
                slots.mapNotNull { (s, sets) ->
                    val id = if (gear == Gear.GYM) s.gym else s.dumbbells ?: return@mapNotNull null
                    val e = byRef[Exercises.LIBRARY + id] ?: return@mapNotNull null
                    if (gear == Gear.GYM) PlanExercise(e.ref, e.name, sets, s.low, s.high, s.rir) else PlanExercise(e.ref, e.name, sets, s.dbLow, s.dbHigh, s.rir)
                },
            )
        }
        return Plan("${split.label}, ${split.days} days", weekdays, days)
    }
}

/** What to do next time: the weight, reps per set, and why. */
data class Suggestion(val kg: Double?, val reps: List<Int>, val why: String)

/**
 * Double progression with reps in reserve (my rules; MacroFactor's aren't public): every working set at the top of
 * the range with the target reps in reserve or more → the next load step; the sets falling short of the range on
 * average two workouts in a row → 10 % lighter; otherwise the same weight and one more rep. A set without RIR counts
 * as on target.
 */
object Progression {
    const val DROP = 0.9

    /** The smallest load step for the equipment: a pair of the smallest plate for barbells, your steps for the rest. */
    fun step(equipment: String?, t: TrainingSettings): Double = when (equipment) {
        "dumbbell", "kettlebells" -> t.dumbbellStep
        "cable", "machine" -> t.machineStep
        else -> t.step
    }

    /** [sessions]: the ticked working sets of each earlier workout with the exercise, newest first. */
    fun suggest(p: PlanExercise, sessions: List<List<WorkoutSet>>, step: Double): Suggestion? {
        val last = sessions.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val kg = last.mapNotNull { it.kg }.maxOrNull()
        fun short(s: List<WorkoutSet>?) = !s.isNullOrEmpty() && s.map { it.reps ?: 0 }.average() < p.low
        return when {
            last.all { (it.reps ?: 0) >= p.high && (it.rir ?: p.rir) >= p.rir } ->
                Suggestion((kg ?: 0.0) + step, List(p.sets) { p.low }, "Every set reached ${p.high} reps last time: +${weightText(step)} kg.")
            kg != null && short(last) && short(sessions.getOrNull(1)) ->
                Suggestion(maxOf(step, floor(kg * DROP / step) * step), List(p.sets) { p.low }, "Under ${p.low} reps two workouts in a row: about 10 % lighter.")
            else -> Suggestion(
                kg, List(p.sets) { i -> ((last.getOrNull(i) ?: last.last()).reps ?: (p.low - 1)).plus(1).coerceIn(p.low, p.high) },
                "Same weight as last time, one more rep.",
            )
        }
    }
}

/** Records and hard sets from ticked working sets. */
object Strength {
    data class Records(val heaviest: WorkoutSet?, val best: WorkoutSet?, val e1rm: Double, val repsAt: List<Pair<Double, Int>>)

    fun e1rm(s: WorkoutSet) = epley(s.kg ?: 0.0, s.reps ?: 0, s.rir)

    /** Heaviest set, the set with the best estimated one-rep max, and the most reps at each weight (heaviest first). */
    fun records(sets: List<WorkoutSet>): Records {
        val loaded = sets.filter { (it.kg ?: 0.0) > 0 && (it.reps ?: 0) > 0 }
        val best = loaded.maxByOrNull(::e1rm)
        return Records(
            loaded.maxWithOrNull(compareBy<WorkoutSet> { it.kg }.thenBy { it.reps }), best, best?.let(::e1rm) ?: 0.0,
            loaded.groupBy { it.kg!! }.map { (kg, s) -> kg to s.maxOf { it.reps!! } }.sortedByDescending { it.first },
        )
    }

    /** Hard sets per muscle: each ticked working set counts 1 for its exercise's primary muscles and 0.5 for secondary ones. */
    fun setsPerMuscle(sets: List<WorkoutSet>, exercise: (String) -> Exercise?): Map<String, Double> {
        val out = mutableMapOf<String, Double>()
        sets.filter { it.done && !it.warmup }.forEach { s ->
            val e = exercise(s.exercise) ?: return@forEach
            e.primary.forEach { out[it] = (out[it] ?: 0.0) + 1 }
            e.secondary.forEach { out[it] = (out[it] ?: 0.0) + 0.5 }
        }
        return out
    }
}
