package io.github.realkhfan.vigore.data

import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.text.Normalizer
import kotlin.math.floor
import kotlin.math.roundToInt

/** An exercise from the library (free-exercise-db) or one of your own. Muscles use the library's names. */
data class Exercise(
    val ref: String,
    val name: String,
    val equipment: String,
    val primary: List<String>,
    val secondary: List<String> = emptyList(),
    val instructions: List<String> = emptyList(),
    val mine: Boolean = false,
)

/** Muscle groups for filtering the library, from the library's muscle names. */
enum class MuscleGroup(val label: String, val muscles: Set<String>) {
    CHEST("Chest", setOf("chest")),
    BACK("Back", setOf("lats", "middle back", "lower back", "traps")),
    SHOULDERS("Shoulders", setOf("shoulders", "neck")),
    ARMS("Arms", setOf("biceps", "triceps", "forearms")),
    LEGS("Legs", setOf("quadriceps", "hamstrings", "glutes", "calves", "adductors", "abductors")),
    CORE("Core", setOf("abdominals")),
}

object Exercises {
    const val LIBRARY = "fed:"
    val MUSCLES = MuscleGroup.entries.flatMap { it.muscles }.sorted()
    val EQUIPMENT = listOf("barbell", "dumbbell", "cable", "machine", "kettlebells", "body only", "bands", "e-z curl bar", "other")

    /** The library asset built by tools/build_exercises.py. */
    fun read(input: InputStream): List<Exercise> {
        val a = JSONArray(input.bufferedReader().readText())
        return List(a.length()) { i ->
            val o = a.getJSONObject(i)
            fun list(key: String) = o.getJSONArray(key).let { l -> List(l.length()) { l.getString(it) } }
            Exercise(LIBRARY + o.getString("id"), o.getString("name"), o.getString("equipment"), list("primary"), list("secondary"), list("instructions"))
        }
    }

    fun of(c: CustomExercise) = Exercise(c.ref, c.name, c.equipment, listOf(c.muscle), mine = true)

    private fun norm(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

    /**
     * Exercises whose name has every word of [query] (any order), in [group] if given: the ones you did most first,
     * then names starting with the query, then the rest by name.
     */
    fun search(all: List<Exercise>, query: String, group: MuscleGroup?, uses: Map<String, Int>): List<Exercise> {
        val words = norm(query).split(' ').filter { it.isNotEmpty() }
        val q = norm(query)
        return all.filter { e ->
            (group == null || e.primary.any { it in group.muscles }) && norm(e.name).let { n -> words.all { it in n } }
        }.sortedWith(compareByDescending<Exercise> { uses[it.ref] ?: 0 }.thenBy { if (q.isNotEmpty() && norm(it.name).startsWith(q)) 0 else 1 }.thenBy { it.name.lowercase() })
    }
}

/**
 * What the gym has and how long you rest: [bar] and the plate sizes you can load (any number of each, in pairs),
 * the default [rest] in seconds and your own rest per exercise, the load steps for dumbbells and machines, and the
 * workout [plan]. Kept with the coach's data, so it's in the backup.
 */
data class TrainingSettings(
    val bar: Double = 20.0,
    val plates: List<Double> = PLATES,
    val rest: Int = 120,
    val restBy: Map<String, Int> = emptyMap(),
    val dumbbellStep: Double = 2.0,
    val machineStep: Double = 5.0,
    val plan: Plan? = null,
    /** Fixed dumbbells you have (kg, lightest first); empty: adjustable ones in [dumbbellStep]s. */
    val dumbbells: List<Double> = emptyList(),
) {
    fun restFor(exercise: String, warmup: Boolean) = if (warmup) minOf(60, rest) else restBy[exercise] ?: rest

    /** The smallest jump in weight the plates allow: a pair of the smallest plate. */
    val step get() = (plates.minOrNull() ?: 1.25) * 2

    fun toJson(): JSONObject = JSONObject().put("bar", bar).put("plates", JSONArray(plates)).put("rest", rest)
        .put("restBy", JSONObject(restBy as Map<*, *>)).put("dumbbellStep", dumbbellStep).put("machineStep", machineStep)
        .put("dumbbells", JSONArray(dumbbells)).apply { plan?.let { put("plan", it.toJson()) } }

    companion object {
        val PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
        val ALL_PLATES = listOf(50.0, 25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 2.0, 1.25, 1.0, 0.5, 0.25)
        val RESTS = 15..900
        val STEPS = 0.25..20.0
        val DUMBBELL = 0.5..100.0
        const val DUMBBELLS = 20

        fun from(o: JSONObject): TrainingSettings {
            val plates = o.getJSONArray("plates").let { a -> List(a.length()) { a.getDouble(it) } }
            val by = o.getJSONObject("restBy").let { r -> r.keys().asSequence().associateWith { r.getInt(it) } }
            // Steps and the plan came in 0.9, your dumbbells in 1.2.
            return TrainingSettings(
                o.getDouble("bar"), plates, o.getInt("rest"), by, o.optDouble("dumbbellStep", 2.0), o.optDouble("machineStep", 5.0),
                o.optJSONObject("plan")?.let(Plan::from),
                o.optJSONArray("dumbbells")?.let { a -> List(a.length()) { a.getDouble(it) } }.orEmpty(),
            ).also { t ->
                require(t.bar in 0.0..50.0 && t.plates.all { it in 0.1..50.0 } && t.rest in RESTS && t.restBy.values.all { it in RESTS })
                require(t.dumbbellStep in STEPS && t.machineStep in STEPS)
                require(t.dumbbells.size <= DUMBBELLS && t.dumbbells.all { it in DUMBBELL } && t.dumbbells == t.dumbbells.distinct().sorted())
            }
        }
    }
}

object Plates {
    /**
     * Plates for one side to load [target] on [bar], largest first, from the [sizes] you have; [leftover] is what
     * the plates can't make (0 when they can).
     */
    data class Load(val perSide: List<Double>, val leftover: Double)

    fun load(target: Double, bar: Double, sizes: List<Double>): Load {
        var side = (target - bar) / 2
        if (side <= 1e-9) return Load(emptyList(), 0.0) // the bar alone, or less
        val out = mutableListOf<Double>()
        for (p in sizes.sortedDescending()) {
            while (side >= p - 1e-9) {
                out += p
                side -= p
            }
        }
        return Load(out, if (side < 1e-9) 0.0 else side * 2)
    }
}

object WarmUps {
    /** Planned warm-ups: share of the working weight and reps (RKF, 2026-11-20). */
    val PLAN = listOf(0.4 to 8, 0.6 to 5, 0.8 to 3)

    /**
     * Warm-up sets for a working weight, rounded down to what the plates allow (or to the [owned] dumbbells, leaving
     * out a share none fits) and never below the empty bar for a barbell exercise; repeats are dropped (a light
     * working weight needs fewer).
     */
    fun sets(working: Double, step: Double, minimum: Double, owned: List<Double> = emptyList()): List<Pair<Double, Int>> =
        PLAN.mapNotNull { (share, reps) ->
            val kg = if (owned.isEmpty()) maxOf(minimum, floor(working * share / step) * step) else owned.filter { it <= working * share + 1e-9 }.maxOrNull()
            kg?.let { it to reps }
        }
            .filter { it.first < working }
            .distinctBy { it.first }
}

/** Estimated one-rep max (Epley, reps in reserve count as reps), for history. */
fun epley(kg: Double, reps: Int, rir: Int?): Double = if (reps <= 0) 0.0 else kg * (1 + (reps + (rir ?: 0)) / 30.0)

/** "80" or "82.5". */
fun weightText(kg: Double): String = if (kg == kg.roundToInt().toDouble()) "${kg.roundToInt()}" else "%.2f".format(java.util.Locale.ENGLISH, kg).trimEnd('0').trimEnd('.')

/** "80 × 8" or "80 × 8 @2". */
fun setText(s: WorkoutSet): String = buildString {
    append(s.kg?.let(::weightText) ?: "–")
    append(" × ")
    append(s.reps?.toString() ?: "–")
    s.rir?.let { append(" @$it") }
}

/**
 * Workouts on top of the log: starting, adding exercises (with last time's sets as the start), sets and warm-ups,
 * finishing. Call from a coroutine; the work runs on [io].
 */
class WorkoutLog(private val log: Log, private val io: kotlinx.coroutines.CoroutineDispatcher) {
    /** The workout going on, or a new one for [day] started [now]. */
    // One at a time: a double tap on Start would otherwise make two workouts going on at once.
    private val starting = kotlinx.coroutines.sync.Mutex()

    suspend fun start(day: Int, now: Long): Long = kotlinx.coroutines.withContext(io) {
        starting.withLock { log.activeWorkout()?.id ?: log.insert(Workout(day = day, start = now)) }
    }

    /**
     * Starts [plan]'s exercises with the progression's weight and reps per set (empty the first time); [equipment]
     * by exercise for the load step. The workout going on is resumed instead.
     */
    suspend fun startPlanned(day: Int, now: Long, plan: PlanDay, settings: TrainingSettings, equipment: Map<String, String?>): Long = kotlinx.coroutines.withContext(io) {
        starting.withLock {
            log.activeWorkout()?.let { return@withLock it.id }
            val w = log.insert(Workout(day = day, start = now, planDay = plan.id))
            plan.exercises.forEachIndexed { pos, p ->
                val s = suggestion(p, settings, equipment[p.ref], w)
                log.insertSets(List(p.sets) { n -> WorkoutSet(workout = w, exercise = p.ref, name = p.name, pos = pos, n = n, kg = s?.kg, reps = s?.reps?.get(n)) })
            }
            w
        }
    }

    /** The progression's suggestion for [p] from the finished workouts other than [workout]. */
    suspend fun suggestion(p: PlanExercise, settings: TrainingSettings, equipment: String?, workout: Long): Suggestion? = kotlinx.coroutines.withContext(io) {
        val sessions = log.historyOf(p.ref).filter { !it.warmup && it.workout != workout }.groupBy { it.workout }.values.toList()
        Progression.suggest(p, sessions, equipment, settings)
    }

    /** Adds [e] at the end: last time's working sets as they were (not done), or three empty sets. */
    suspend fun add(workout: Long, e: Exercise) = kotlinx.coroutines.withContext(io) {
        val pos = (log.setsOf(workout).maxOfOrNull { it.pos } ?: -1) + 1
        val last = log.lastTime(e.ref, workout).filter { !it.warmup }
        val sets = if (last.isNotEmpty()) last.mapIndexed { i, s -> WorkoutSet(workout = workout, exercise = e.ref, name = e.name, pos = pos, n = i, kg = s.kg, reps = s.reps, rir = s.rir) }
        else List(3) { WorkoutSet(workout = workout, exercise = e.ref, name = e.name, pos = pos, n = it) }
        log.insertSets(sets)
    }

    /** Another set like the exercise's last one. */
    suspend fun addSet(workout: Long, pos: Int) = kotlinx.coroutines.withContext(io) {
        val mine = log.setsOf(workout).filter { it.pos == pos }
        val last = mine.lastOrNull() ?: return@withContext
        log.insert(last.copy(id = 0, n = last.n + 1, done = false, warmup = false))
    }

    /** Warm-ups before the exercise's first working set, from its weight. False if there's no weight to go by. */
    suspend fun addWarmUps(workout: Long, pos: Int, step: Double, minimum: Double, owned: List<Double> = emptyList()): Boolean = kotlinx.coroutines.withContext(io) {
        val mine = log.setsOf(workout).filter { it.pos == pos }
        val working = mine.firstOrNull { !it.warmup }?.kg ?: return@withContext false
        val plan = WarmUps.sets(working, step, minimum, owned)
        if (plan.isEmpty()) return@withContext false
        val first = mine.first()
        val warm = plan.mapIndexed { i, (kg, reps) -> first.copy(id = 0, n = i, kg = kg, reps = reps, rir = null, warmup = true, done = false) }
        // The exercise's sets are numbered again: the warm-ups first, then the rest as they were.
        log.updateSets(mine.mapIndexed { i, s -> s.copy(n = warm.size + i) })
        log.insertSets(warm)
        true
    }

    suspend fun removeExercise(workout: Long, pos: Int) = kotlinx.coroutines.withContext(io) {
        log.setsOf(workout).filter { it.pos == pos }.forEach { log.delete(it) }
    }

    suspend fun finish(workout: Long, now: Long) = kotlinx.coroutines.withContext(io) {
        log.workout(workout)?.let { log.update(it.copy(end = it.end ?: now)) }
    }

    suspend fun delete(workout: Long) = kotlinx.coroutines.withContext(io) { log.deleteWorkout(workout) }
}
