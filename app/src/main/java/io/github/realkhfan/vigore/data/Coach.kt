package io.github.realkhfan.vigore.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

enum class Sex(val label: String) { MALE("Male"), FEMALE("Female") }

enum class Activity(val label: String, val description: String, val factor: Double) {
    SEDENTARY("Mostly sitting", "Desk job, little exercise", 1.2),
    LIGHT("Lightly active", "On your feet now and then, or 1–3 workouts a week", 1.375),
    MODERATE("Moderately active", "Active job, or 3–5 workouts a week", 1.55),
    VERY("Very active", "Physical job, or hard training most days", 1.725),
}

enum class Goal(val label: String, val rates: ClosedFloatingPointRange<Double>, val defaultRate: Double) {
    LOSE("Lose", 0.25..1.0, 0.5), MAINTAIN("Maintain", 0.0..0.0, 0.0), GAIN("Gain", 0.1..0.5, 0.25),
}

enum class DietStyle(val label: String, val description: String) {
    BALANCED("Balanced", "Carbs and fat share the calories left after protein equally"),
    LOW_FAT("Low fat", "Fat 20 % of calories, the rest from carbs"),
    LOW_CARB("Low carb", "Carbs 20 % of calories, at most 129 g"),
    KETO("Keto", "30 g carbs a day"),
    NO_CARB("No carb", "At most 10 g carbs a day"),
}

/** Grams of protein per kg of lean (fat-free) mass, MacroFactor's current table. */
enum class ProteinLevel(val label: String, val bulk: Double, val cut: Double) {
    LOW("Low", 1.75, 2.0), MODERATE("Moderate", 2.35, 2.5), HIGH("High", 2.75, 3.0), EXTRA("Extra", 3.1, 3.5),
}

enum class Program(val label: String, val description: String) {
    COACHED("Coached", "Vigore sets calories and macros from your diet style and updates them at each check-in"),
    COLLABORATIVE("Collaborative", "Vigore sets the week's calories; you choose protein, the carb–fat split and how the week is spread"),
}

/**
 * What the setup asks. [rate] is % of body weight per week (positive); [goalWeight] is used when maintaining.
 * [checkInDay] is 1 (Monday) to 7. Coached: [floor] kcal no day goes below (0 = none) and [highDays] that get more.
 * Collaborative: [proteinGrams], [carbShare] (% of the calories after protein that come from carbs) and [split],
 * each day's relative share of the week, Monday first. [targetWeight] (0 = none) is where losing or gaining should
 * end, for the forecast only: it doesn't change the targets.
 */
data class Profile(
    val sex: Sex,
    val birthYear: Int,
    val heightCm: Double,
    val weightKg: Double,
    val bodyFat: Double,
    val activity: Activity,
    val goal: Goal,
    val rate: Double,
    val goalWeight: Double,
    val style: DietStyle,
    val protein: ProteinLevel,
    val program: Program = Program.COACHED,
    val checkInDay: Int = 1,
    val floor: Int = 0,
    val highDays: Set<Int> = emptySet(),
    val proteinGrams: Int = 0,
    val carbShare: Int = 50,
    val split: List<Double> = EVEN,
    val targetWeight: Double = 0.0,
    /** Coached higher-calorie days follow the workout plan's training days. */
    val trainingDays: Boolean = false,
) {
    fun toMap(): Map<String, String> = mapOf(
        "sex" to sex.name, "birthYear" to "$birthYear", "heightCm" to "$heightCm", "weightKg" to "$weightKg",
        "bodyFat" to "$bodyFat", "activity" to activity.name, "goal" to goal.name, "rate" to "$rate",
        "goalWeight" to "$goalWeight", "style" to style.name, "protein" to protein.name, "program" to program.name,
        "checkInDay" to "$checkInDay", "floor" to "$floor", "highDays" to highDays.sorted().joinToString(""),
        "proteinGrams" to "$proteinGrams", "carbShare" to "$carbShare", "split" to split.joinToString(","),
        "targetWeight" to "$targetWeight", "trainingDays" to "$trainingDays",
    )

    /** Null if a value is outside what the setup allows. */
    fun checked(year: Int): Profile? = takeIf {
        birthYear in (year - 100)..(year - 14) && heightCm in 100.0..250.0 && weightKg in 30.0..300.0 &&
            bodyFat in 3.0..60.0 && goalWeight in 30.0..300.0 && (rate in goal.rates) && checkInDay in 1..7 && floor in 0..FLOOR_MAX &&
            highDays.all { it in 1..7 } && proteinGrams in 0..PROTEIN_MAX && carbShare in 0..100 && split.size == 7 && split.all { it in SPLIT } &&
            targetOk(targetWeight)
    }

    companion object {
        val EVEN = List(7) { 1.0 }
        const val FLOOR_MAX = 5000
        const val PROTEIN_MAX = 600
        /** How far one day may be from an even share of the week. */
        val SPLIT = 0.25..3.0

        private fun targetOk(kg: Double) = kg == 0.0 || kg in 30.0..300.0

        /** Keys added in 0.4, 0.5 and 0.9 may be missing (older backups): they take their defaults. */
        fun from(m: Map<String, String>): Profile? = try {
            Profile(
                Sex.valueOf(m.getValue("sex")), m.getValue("birthYear").toInt(), m.getValue("heightCm").toDouble(),
                m.getValue("weightKg").toDouble(), m.getValue("bodyFat").toDouble(), Activity.valueOf(m.getValue("activity")),
                Goal.valueOf(m.getValue("goal")), m.getValue("rate").toDouble(), m.getValue("goalWeight").toDouble(),
                DietStyle.valueOf(m.getValue("style")), ProteinLevel.valueOf(m.getValue("protein")),
                m["program"]?.let { Program.valueOf(it) } ?: Program.COACHED,
                m["checkInDay"]?.toInt() ?: 1,
                m["floor"]?.toInt() ?: 0,
                m["highDays"]?.map { it.digitToInt() }?.toSet() ?: emptySet(),
                m["proteinGrams"]?.toInt() ?: 0,
                m["carbShare"]?.toInt() ?: 50,
                m["split"]?.split(',')?.map { it.toDouble() } ?: EVEN,
                m["targetWeight"]?.toDouble() ?: 0.0,
                m["trainingDays"]?.toBooleanStrict() ?: false,
            ).takeIf {
                it.checkInDay in 1..7 && it.split.size == 7 && it.split.all { v -> v in SPLIT } && it.highDays.all { d -> d in 1..7 } &&
                    it.floor in 0..FLOOR_MAX && it.proteinGrams in 0..PROTEIN_MAX && it.carbShare in 0..100 && targetOk(it.targetWeight)
            }
        } catch (e: Exception) { // missing key, bad number or unknown name: no profile
            null
        }
    }
}

/** One day's targets. [expenditure] is the estimate they were made from. */
data class Targets(val expenditure: Int, val kcal: Int, val protein: Int, val fat: Int, val carbs: Int) {
    val macros get() = Macros(kcal.toDouble(), protein.toDouble(), fat.toDouble(), carbs.toDouble())

    fun toMap() = mapOf("expenditure" to "$expenditure", "kcal" to "$kcal", "protein" to "$protein", "fat" to "$fat", "carbs" to "$carbs")

    companion object {
        fun from(m: Map<String, String>): Targets? {
            val v = listOf("expenditure", "kcal", "protein", "fat", "carbs").map { m[it]?.toIntOrNull()?.takeIf { n -> n in 0..20_000 } ?: return null }
            return Targets(v[0], v[1], v[2], v[3], v[4])
        }
    }
}

/** A goal and when it started; a new one starts with every change of goal, rate or goal weight. */
data class Phase(val start: Int, val goal: Goal, val rate: Double, val goalWeight: Double)

/** A weekly check-in: what was estimated, the average daily target it proposed, and whether it was taken. */
data class CheckIn(val day: Int, val expenditure: Int, val trend: Double?, val kcal: Int, val accepted: Boolean)

/** Reminder times in minutes after midnight, null when off; weigh-in [weighDays] are 1 (Monday) to 7. */
data class Reminders(val food: Int? = null, val weigh: Int? = null, val weighDays: Set<Int> = (1..7).toSet(), val checkIn: Int? = null) {
    val any get() = food != null || weigh != null || checkIn != null

    fun toJson(): JSONObject = JSONObject().put("food", food ?: JSONObject.NULL).put("weigh", weigh ?: JSONObject.NULL)
        .put("weighDays", JSONArray(weighDays.sorted())).put("checkIn", checkIn ?: JSONObject.NULL)

    companion object {
        private val MINUTES = 0 until 24 * 60

        fun from(o: JSONObject): Reminders {
            fun time(key: String) = if (o.isNull(key)) null else o.getInt(key).also { require(it in MINUTES) }
            val days = o.getJSONArray("weighDays").let { a -> List(a.length()) { a.getInt(it) } }.toSet()
            require(days.all { it in 1..7 })
            return Reminders(time("food"), time("weigh"), days, time("checkIn"))
        }
    }
}

/**
 * Everything the coach keeps: the profile, this week's targets (Monday first), the start estimate the expenditure
 * filter begins from, the day the current goal or program was set (check-ins count from it), phases and check-ins.
 * Also the other settings, so they're in the backup: nutrients [pinned] to the dashboard, the body [measures] tracked,
 * the daily [waterGoal] in ml, the [reminders] and the gym's plates, rest times and workout plan ([training]).
 * [trend] is the trend weight the week was made from, so it can be spread over other days without a check-in.
 */
data class CoachData(
    val profile: Profile? = null,
    val week: List<Targets>? = null,
    val start: Int? = null,
    val since: Int? = null,
    val phases: List<Phase> = emptyList(),
    val checkIns: List<CheckIn> = emptyList(),
    val pinned: Set<Nutrient> = PINNED,
    val measures: Set<Measure> = MEASURES,
    val waterGoal: Int = WATER_GOAL,
    val reminders: Reminders = Reminders(),
    val training: TrainingSettings = TrainingSettings(),
    val trend: Double? = null,
    /** What meal ideas leave out. */
    val leaveOut: Set<LeaveOut> = emptySet(),
) {
    companion object {
        /** The DGE's guide for drinks a day; you change it with the water dialog. */
        const val WATER_GOAL = 1500
        val WATER_GOALS = 250..10_000

        // Proposed defaults: the nutrients people most often miss or overdo, and the usual tape measurements.
        val PINNED = setOf(Nutrient.FIBRE, Nutrient.SATURATED, Nutrient.SODIUM, Nutrient.POTASSIUM, Nutrient.CALCIUM, Nutrient.IRON)
        val MEASURES = setOf(Measure.BODY_FAT, Measure.WAIST, Measure.HIPS, Measure.CHEST, Measure.ARM, Measure.THIGH)
    }

    /** The targets for [day] (an epoch day). */
    fun targetsFor(day: Int): Targets? = week?.get(weekday(day) - 1)

    /** The latest earlier goal that differs from the current one, to reopen. */
    fun previousGoal(): Phase? = profile?.let { p ->
        phases.dropLast(1).lastOrNull { it.goal != p.goal || it.rate != p.rate || it.goalWeight != p.goalWeight }
    }

    /** The first check-in day after the goal was set and after the last check-in; null (due now) for data from 0.3. */
    fun nextCheckIn(): Int? {
        val p = profile ?: return null
        val from = listOfNotNull(since, checkIns.maxOfOrNull { it.day }).maxOrNull() ?: return null
        return (from + 1..from + 7).first { weekday(it) == p.checkInDay }
    }
}

/** 1 (Monday) to 7 (Sunday). */
fun weekday(day: Int) = LocalDate.ofEpochDay(day.toLong()).dayOfWeek.value

/** Targets from the expenditure estimate, as MacroFactor's coached and collaborative programs make them. */
object Coach {
    /** Energy in one kg of body weight change, for gain and loss alike. */
    const val KCAL_PER_KG = 7700.0
    const val FAT_MIN_PER_KG = 0.6

    /** Maintaining within this many kg of the goal weight, targets follow expenditure (MacroFactor's dynamic maintenance). */
    const val MAINTAIN_BAND = 0.7
    /** Outside it, a nudge back worth 0.1 % of body weight a week. */
    const val NUDGE = 0.001

    /** kcal a week moved onto high days in a coached program, as much as MacroFactor moved in both known examples (proposed). */
    const val SHIFT = 230.0

    /** Mifflin–St Jeor resting energy, kcal/day. */
    fun bmr(p: Profile, year: Int): Double {
        val base = 10 * p.weightKg + 6.25 * p.heightCm - 5 * (year - p.birthYear)
        return if (p.sex == Sex.MALE) base + 5 else base - 161
    }

    /** Weekly change as a fraction of body weight: negative when losing. */
    fun weeklyFraction(goal: Goal, rate: Double) = when (goal) {
        Goal.LOSE -> -rate / 100
        Goal.MAINTAIN -> 0.0
        Goal.GAIN -> rate / 100
    }

    fun weeklyFraction(p: Profile) = weeklyFraction(p.goal, p.rate)

    /** Resting energy × activity, corrected for the goal (MacroFactor: × (1 + 4 × weekly fraction)). */
    fun startExpenditure(p: Profile, year: Int) = bmr(p, year) * p.activity.factor * (1 + 4 * weeklyFraction(p))

    /**
     * The average day's calories: expenditure plus the planned change at the [trend] weight. Maintaining, they follow
     * expenditure within [MAINTAIN_BAND] of the goal weight and nudge back towards it outside.
     */
    fun average(p: Profile, expenditure: Double, trend: Double): Double = when (p.goal) {
        Goal.MAINTAIN -> (p.goalWeight - trend).let { gap -> if (abs(gap) <= MAINTAIN_BAND) expenditure else expenditure + sign(gap) * NUDGE * trend * KCAL_PER_KG / 7 }
        else -> expenditure + weeklyFraction(p) * trend * KCAL_PER_KG / 7
    }

    /**
     * Monday to Sunday. Coached: high days get [SHIFT] kcal of the week from the others, no day goes below the floor, and
     * macros follow the diet style each day with protein the same. Collaborative: the week's calories spread by the
     * split, the protein chosen, and the rest split between carbs and fat by the carb share.
     */
    fun week(p: Profile, expenditure: Double, trend: Double): List<Targets> {
        val avg = average(p, expenditure, trend)
        val lean = p.copy(weightKg = trend)
        return (1..7).map { d ->
            val kcal = when (p.program) {
                Program.COACHED -> {
                    val high = p.highDays.size
                    val shift = when {
                        high == 0 || high == 7 -> 0.0
                        d in p.highDays -> SHIFT / high
                        else -> -SHIFT / (7 - high)
                    }
                    max(avg + shift, p.floor.toDouble())
                }
                Program.COLLABORATIVE -> 7 * avg * p.split[d - 1] / p.split.sum()
            }
            val (protein, fat, carbs) = when (p.program) {
                Program.COACHED -> macros(kcal, lean)
                Program.COLLABORATIVE -> {
                    val rest = max(0.0, kcal - 4 * p.proteinGrams)
                    Triple(p.proteinGrams.toDouble(), rest * (100 - p.carbShare) / 100 / 9, rest * p.carbShare / 100 / 4)
                }
            }
            Targets(expenditure.roundToInt(), kcal.roundToInt(), protein.roundToInt(), fat.roundToInt(), carbs.roundToInt())
        }
    }

    /** The first week, from the start estimate. */
    fun targets(p: Profile, year: Int) = week(p, startExpenditure(p, year), p.weightKg)

    /** Coached protein at [weight]: lean mass × the level's grams, higher while losing. */
    fun protein(p: Profile, weight: Double = p.weightKg) = weight * (1 - p.bodyFat / 100) * if (p.goal == Goal.LOSE) p.protein.cut else p.protein.bulk

    /**
     * Protein from lean mass, then carbs and fat from the diet style. Fat never goes below 0.6 g per kg; when it
     * would, carbs give way (down to 0). If protein plus the fat minimum alone exceed [kcal], the day runs over.
     */
    fun macros(kcal: Double, p: Profile): Triple<Double, Double, Double> {
        val protein = protein(p)
        val rest = max(0.0, kcal - 4 * protein)
        var (fat, carbs) = when (p.style) {
            DietStyle.BALANCED -> rest / 2 / 9 to rest / 2 / 4
            DietStyle.LOW_FAT -> (0.2 * kcal / 9).let { f -> f to max(0.0, rest - 9 * f) / 4 }
            DietStyle.LOW_CARB -> min(0.2 * kcal / 4, 129.0).let { c -> max(0.0, rest - 4 * c) / 9 to c }
            DietStyle.KETO -> max(0.0, rest - 4 * 30) / 9 to 30.0
            DietStyle.NO_CARB -> max(0.0, rest - 4 * 10) / 9 to 10.0
        }
        val fatMin = FAT_MIN_PER_KG * p.weightKg
        if (fat < fatMin) {
            fat = fatMin
            carbs = min(carbs, max(0.0, (rest - 9 * fat) / 4))
        }
        return Triple(protein, fat, carbs)
    }
}

/** The coach's data as JSON, for the phone's settings and the backup file. */
object CoachFormat {
    fun encode(c: CoachData): JSONObject = JSONObject()
        .put("profile", c.profile?.let { JSONObject(it.toMap()) })
        .put("week", c.week?.let { w -> JSONArray(w.map { JSONObject(it.toMap()) }) })
        .put("start", c.start)
        .put("since", c.since)
        .put("phases", JSONArray(c.phases.map { JSONArray(listOf(it.start, it.goal.name, it.rate, it.goalWeight)) }))
        .put("checkIns", JSONArray(c.checkIns.map { JSONArray(listOf(it.day, it.expenditure, it.trend ?: JSONObject.NULL, it.kcal, it.accepted)) }))
        .put("pinned", JSONArray(c.pinned.map { it.name }))
        .put("measures", JSONArray(c.measures.map { it.name }))
        .put("waterGoal", c.waterGoal)
        .put("reminders", c.reminders.toJson())
        .put("training", c.training.toJson())
        .put("trend", c.trend)
        .put("leaveOut", JSONArray(c.leaveOut.map { it.name }))

    /** Throws if anything is missing or out of range. */
    fun decode(o: JSONObject, days: IntRange): CoachData {
        fun strings(j: JSONObject) = j.keys().asSequence().associateWith { j.getString(it) }
        val profile = o.optJSONObject("profile")?.let { requireNotNull(Profile.from(strings(it))) }
        val week = o.optJSONArray("week")?.let { a -> List(a.length()) { requireNotNull(Targets.from(strings(a.getJSONObject(it)))) }.also { require(it.size == 7) } }
        fun int(key: String) = if (o.has(key) && !o.isNull(key)) o.getInt(key) else null
        val phases = o.getJSONArray("phases").let { a ->
            List(a.length()) { a.getJSONArray(it).let { r -> Phase(r.getInt(0), Goal.valueOf(r.getString(1)), r.getDouble(2), r.getDouble(3)) } }
        }
        val checkIns = o.getJSONArray("checkIns").let { a ->
            List(a.length()) { a.getJSONArray(it).let { r -> CheckIn(r.getInt(0), r.getInt(1), if (r.isNull(2)) null else r.getDouble(2), r.getInt(3), r.getBoolean(4)) } }
        }
        require(phases.all { it.start in days && it.rate in it.goal.rates && it.goalWeight in 30.0..300.0 } && phases.distinctBy { it.start }.size == phases.size)
        require(checkIns.all { it.day in days && it.expenditure in 0..20_000 && it.kcal in 0..20_000 && (it.trend ?: 100.0) in 20.0..400.0 } && checkIns.distinctBy { it.day }.size == checkIns.size)
        // Added in 0.5; a name this version doesn't know is skipped.
        fun names(key: String) = o.optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } }
        val pinned = names("pinned")?.mapNotNull { n -> Nutrient.entries.find { it.name == n } }?.toSet() ?: CoachData.PINNED
        val measures = names("measures")?.mapNotNull { n -> Measure.entries.find { it.name == n } }?.toSet() ?: CoachData.MEASURES
        return CoachData(
            profile, week, int("start")?.also { require(it in 0..20_000) }, int("since")?.also { require(it in days) },
            phases.sortedBy { it.start }, checkIns.sortedBy { it.day }, pinned, measures,
            // Added in 0.6.
            int("waterGoal")?.also { require(it in CoachData.WATER_GOALS) } ?: CoachData.WATER_GOAL,
            o.optJSONObject("reminders")?.let { Reminders.from(it) } ?: Reminders(),
            o.optJSONObject("training")?.let { TrainingSettings.from(it) } ?: TrainingSettings(), // added in 0.8
            if (o.has("trend") && !o.isNull("trend")) o.getDouble("trend").also { require(it in 20.0..400.0) } else null, // added in 0.9
            names("leaveOut")?.mapNotNull { n -> LeaveOut.entries.find { it.name == n } }?.toSet() ?: emptySet(), // added in 1.1
        )
    }

    /** 0.1–0.3 kept a profile and one day's targets; their targets came from the start estimate. */
    fun fromOld(profile: Profile?, targets: Targets?) = CoachData(profile, targets?.let { t -> List(7) { t } }, targets?.expenditure)
}

/** The coach's data, kept in SharedPreferences; null prefs keep it in memory (tests). */
class CoachStore(private val prefs: SharedPreferences?) {
    var data by mutableStateOf(load())
        private set

    val profile get() = data.profile

    /** Called after every change, e.g. to update the backup. */
    var onChange: (() -> Unit)? = null

    fun save(d: CoachData) {
        data = d
        prefs?.edit {
            clear()
            putString(KEY, CoachFormat.encode(d).toString())
        }
        onChange?.invoke()
    }

    private fun load(): CoachData {
        val p = prefs ?: return CoachData()
        p.getString(KEY, null)?.let { text ->
            return try { CoachFormat.decode(JSONObject(text), Int.MIN_VALUE..Int.MAX_VALUE) } catch (e: Exception) { CoachData() } // only Vigore writes it
        }
        // 0.1–0.3 kept "profile.*" and "targets.*" keys.
        fun strings(prefix: String) = p.all.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }.mapValues { it.value.toString() }
        return CoachFormat.fromOld(Profile.from(strings("profile.")), Targets.from(strings("targets.")))
    }

    private companion object {
        const val KEY = "coach"
    }
}
