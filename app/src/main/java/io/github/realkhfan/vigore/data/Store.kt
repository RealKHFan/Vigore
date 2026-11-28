package io.github.realkhfan.vigore.data

import android.content.Context
import androidx.room.InvalidationTracker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import java.time.LocalDate

/** A food waiting in the add screen's tray, with its amount and the unit it was entered in. */
data class TrayItem(val item: FoodItem, val grams: Double, val portion: Portion? = null) {
    companion object {
        /** The tray as text, so it survives Android stopping the app in the background. */
        fun encode(tray: List<TrayItem>): String = JSONArray(tray.map {
            JSONArray(listOf(it.item.ref, it.item.name, it.item.source.name, it.item.per100.encode(), it.item.unit, it.item.serving ?: NULL, it.grams, it.portion?.name ?: NULL, it.portion?.grams ?: NULL))
        }).toString()

        fun decode(text: String): List<TrayItem> = try {
            val a = JSONArray(text)
            List(a.length()) { i ->
                val r = a.getJSONArray(i)
                val item = FoodItem(r.getString(0), r.getString(1), Source.valueOf(r.getString(2)), Nutrients.decode(r.getString(3))!!, r.getString(4), if (r.isNull(5)) null else r.getDouble(5))
                TrayItem(item, r.getDouble(6), if (r.isNull(7)) null else Portion(item.ref, r.getString(7), r.getDouble(8)))
            }
        } catch (e: Exception) { // only Vigore writes this; start with an empty tray if it doesn't read
            emptyList()
        }

        private val NULL = JSONObject.NULL
    }
}

/** What a scanned barcode led to. */
sealed interface Scan {
    data class Found(val item: FoodItem) : Scan

    /** Not known, or known without its numbers: make it your own food from the label. [name] is Open Food Facts' name, if any. */
    data class Unknown(val code: String, val name: String?) : Scan
    data class Offline(val code: String) : Scan
}

/**
 * What the coach knows on a morning: the estimates from the first weigh-in to today (empty before any), today's
 * expenditure (the start estimate before any weigh-in), and the 7 days before today: kcal eaten on average on the
 * [logged] days with a complete log. [eaten] has the kcal of every complete day before today, at least 90 days back.
 */
data class CoachState(val estimates: List<Estimate>, val expenditure: Double, val intake: Double?, val logged: Int, val eaten: Map<Int, Double> = emptyMap()) {
    val today get() = estimates.lastOrNull()
    val trend get() = today?.trend
    /** The estimate a week before the last one, if the data goes back that far. */
    val weekAgo get() = estimates.getOrNull(estimates.size - 8)
}

/** What the search tab offers before you type: starred foods, foods you usually eat around now, and the latest ones. */
data class Suggestions(val favourites: List<TrayItem> = emptyList(), val picks: List<TrayItem> = emptyList(), val latest: List<TrayItem> = emptyList())

/**
 * All of Vigore's data: the log database, the bundled foods, the profile and targets, and the backup folder.
 * Every change to the log or the targets is copied to the backup folder shortly after.
 */
class Store(
    val db: VigoreDb,
    private val foodsOpener: () -> Foods,
    val coach: CoachStore,
    val backup: Backup?,
    val photos: Photos,
    private val lookup: (String) -> Lookup = { OpenFoodFacts.fetch(it) },
    private val searcher: (String) -> List<Hit>? = { OpenFoodFacts.search(it) },
    private val io: CoroutineDispatcher = Dispatchers.IO, // screenshot tests run it in place, so results can't arrive late
    bridge: BridgeSettings = BridgeSettings(null),
    library: () -> List<Exercise> = { emptyList() },
    val usda: UsdaSettings = UsdaSettings(null),
    private val usdaSearch: (String, String) -> UsdaSearch = Usda::search,
) {
    val log = db.log()

    /** The exercise library, read when first needed. */
    val library by lazy(library)

    val training = WorkoutLog(log, io)

    /** Your own exercises first, then the library's. */
    suspend fun exercises(): List<Exercise> = withContext(io) { log.allCustomExercises().map(Exercises::of) + library }

    suspend fun exercise(ref: String): Exercise? = exercises().find { it.ref == ref }

    /** Starts [day] of the plan with the progression's suggestions. */
    suspend fun startPlanned(today: Int, now: Long, day: PlanDay): Long {
        val all = exercises().associateBy { it.ref }
        return training.startPlanned(today, now, day, coach.data.training, day.exercises.associate { it.ref to all[it.ref]?.equipment })
    }

    /**
     * Saves the workout [plan] (null removes it). With higher-calorie days on training days, the week's targets are
     * spread again over the plan's days: same expenditure and weekly total, no new check-in.
     */
    fun savePlan(plan: Plan?) {
        val d = coach.data
        val p = d.profile
        val week = d.week
        val training = d.training.copy(plan = plan)
        if (p == null || week == null || !p.trainingDays || p.program != Program.COACHED) return coach.save(d.copy(training = training))
        val days = plan?.weekdays ?: emptySet()
        val moved = p.copy(highDays = days)
        coach.save(d.copy(profile = moved, training = training, week = Coach.week(moved, week.first().expenditure.toDouble(), d.trend ?: p.weightKg)))
    }

    /** Food photos for the AI, kept beside the progress photos. */
    val ai = AiQueue(log, java.io.File(photos.dir.parentFile, "ai"), bridge, io)
    private val foods by lazy(foodsOpener)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dirty = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var pending = false
    @Volatile private var photosPending = true // checked once after each start

    init {
        // Product is a cache and not in the backup; StepDay changes every minute while walking, see addSteps.
        val tables = arrayOf(
            "Entry", "CustomFood", "WeighIn", "Favourite", "Portion", "Recipe", "Ingredient", "IncompleteDay", "Measurement", "WaterDay",
            "Workout", "WorkoutSet", "CustomExercise",
        )
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(tables) {
            override fun onInvalidated(tables: Set<String>) = changed()
        })
        coach.onChange = ::changed
        photos.onSaved = { photosPending = true; changed() }
        photos.onDeleted = { name -> scope.launch { backup?.deletePhoto(name) } }
        // A burst of changes (a restore, several adds in a row) becomes one or two writes.
        scope.launch { for (u in dirty) { delay(1500); copyNow() } }
    }

    private fun changed() {
        pending = true
        dirty.trySend(Unit)
    }

    /** Runs the expenditure filter over the whole log up to [today] morning. */
    suspend fun coachState(today: Int): CoachState = withContext(io) {
        val d = coach.data
        val start = (d.start ?: d.week?.first()?.expenditure)?.toDouble() ?: d.profile?.let { Coach.startExpenditure(it, LocalDate.ofEpochDay(today.toLong()).year) } ?: 0.0
        val weights = log.allWeighIns().filter { it.day <= today }.associate { it.day to it.kg }
        val first = weights.keys.minOrNull()
        val since = minOf(first ?: today, today - 90)
        val kcal = log.eatenSince(since).groupBy { it.day }.mapValues { (_, es) -> es.sumOf { it.macros.kcal } }
        val incomplete = log.allIncompleteDays().map { it.day }.toSet()
        // Today is still being logged; an incomplete day counts as not logged.
        fun eaten(day: Int) = kcal[day]?.takeIf { day < today && day !in incomplete }
        val lastWeek = (today - 7 until today).mapNotNull(::eaten)
        val complete = kcal.keys.filter { eaten(it) != null }.associateWith { kcal.getValue(it) }
        if (first == null) return@withContext CoachState(emptyList(), start, lastWeek.average().takeIf { lastWeek.isNotEmpty() }, lastWeek.size, complete)
        // Each change of goal nudges the expenditure (predictive goal adjustment); the first goal is in the start estimate.
        val changes = d.phases.zipWithNext { a, b -> b.start to Coach.weeklyFraction(b.goal, b.rate) - Coach.weeklyFraction(a.goal, a.rate) }.toMap()
        // Today's steps are still being counted, so only finished days inform the estimate.
        val steps = log.stepsSince(first).filter { it.day < today }.associate { it.day to it.steps }
        val estimates = Expenditure.run(first, (first..today).map { DayIn(eaten(it), weights[it], steps[it]) }, start, changes)
        CoachState(estimates, estimates.last().expenditure, lastWeek.average().takeIf { lastWeek.isNotEmpty() }, lastWeek.size, complete)
    }

    /**
     * Saves a new or changed profile with targets made now: from today's expenditure estimate, or from the start
     * estimate before the first weigh-in. A changed goal, rate or goal weight starts a new phase.
     */
    fun setUp(p: Profile, today: Int, state: CoachState) {
        val d = coach.data
        val noData = state.estimates.isEmpty()
        val expenditure = if (noData) Coach.startExpenditure(p, LocalDate.ofEpochDay(today.toLong()).year) else state.expenditure
        val old = d.profile
        val newGoal = old == null || old.goal != p.goal || old.rate != p.rate || old.goalWeight != p.goalWeight
        coach.save(
            d.copy(
                profile = p, week = Coach.week(p, expenditure, state.trend ?: p.weightKg), since = today, trend = state.trend,
                start = if (noData || d.start == null) expenditure.roundToInt() else d.start,
                phases = if (!newGoal) d.phases else {
                    // 0.3 kept no phases: its goal stands in from yesterday, so this change still gets its nudge.
                    val before = if (d.phases.isEmpty() && old != null) listOf(Phase(today - 1, old.goal, old.rate, old.goalWeight)) else d.phases
                    before.filter { it.start != today } + Phase(today, p.goal, p.rate, p.goalWeight)
                },
            ),
        )
    }

    /** Goes back to the goal before the current one: a new phase, with targets from today's estimate as when saving the goal. */
    fun reopenGoal(today: Int, state: CoachState) {
        val d = coach.data
        val p = d.profile ?: return
        val g = d.previousGoal() ?: return
        setUp(p.copy(goal = g.goal, rate = g.rate, goalWeight = g.goalWeight), today, state)
    }

    /** The weekly check-in: [accept] takes the targets made from [state], otherwise the current ones stay. Either way it's recorded. */
    fun checkIn(today: Int, state: CoachState, accept: Boolean) {
        val d = coach.data
        val p = d.profile ?: return
        val week = Coach.week(p, state.expenditure, state.trend ?: p.weightKg)
        val record = CheckIn(today, state.expenditure.roundToInt(), state.trend, week.map { it.kcal }.average().roundToInt(), accept)
        coach.save(d.copy(week = if (accept) week else d.week, trend = if (accept) state.trend else d.trend, checkIns = d.checkIns.filter { it.day != today } + record))
    }

    @Volatile private var stepDay = -1

    /**
     * Adds counted steps without a backup write each time: the backup catches up with the next other change, when
     * the app goes to the background, and when a new day's steps start.
     */
    suspend fun addSteps(day: Int, n: Int) {
        log.addSteps(day, n)
        pending = true
        if (day != stepDay) {
            if (stepDay != -1) flush()
            stepDay = day
        }
    }

    /** Writes the backup now if a change hasn't been copied yet, e.g. when the app goes to the background. */
    fun flush() {
        if (pending) scope.launch { copyNow() }
    }

    suspend fun copyNow() {
        val b = backup ?: return
        if (b.folder == null) return
        pending = false
        b.write(BackupFormat.encode(snapshot()))
        if (photosPending && !b.failing) {
            photosPending = false
            if (!withContext(io) { b.copyPhotos(photos.all.map { photos.file(it) }) }) photosPending = true
        }
    }

    suspend fun snapshot() = withContext(io) {
        Snapshot(
            log.allEntries(), log.allFoods(), log.allWeighIns(), coach.data,
            log.allFavourites(), log.allPortions(), log.allRecipes(), log.allIngredients(), log.allIncompleteDays(), log.allMeasurements(),
            log.allWater(), log.allSteps(), log.allWorkouts(), log.allSets(), log.allCustomExercises(),
        )
    }

    /**
     * Replaces everything on the phone with [s], and adds the backup folder's progress photos the phone doesn't have
     * (its own stay). Call from the main thread.
     */
    suspend fun restore(s: Snapshot) {
        withContext(io) {
            log.replaceAll(s)
            backup?.restorePhotos(photos.dir)
        }
        photos.reload()
        coach.save(s.coach)
    }

    /** Your recipes as foods to log, newest values each time a recipe or an ingredient changes. */
    val recipeItems = combine(log.recipes(), log.ingredients()) { recipes, ingredients ->
        val byRecipe = ingredients.groupBy { it.recipe }
        recipes.map { it to Recipes.item(it, byRecipe[it.id].orEmpty()) }
    }

    /** Built-in foods by reference, for meal ideas. */
    suspend fun builtIn(refs: Set<String>): Map<String, FoodItem> = withContext(io) { refs.mapNotNull { r -> foods.get(r)?.let { r to it } }.toMap() }

    suspend fun recipe(id: Long): Pair<Recipe, List<Ingredient>>? = withContext(io) {
        log.recipe(id)?.let { it to log.ingredients(id) }
    }

    /** Saves [foods] as a recipe and gives it back as one tray item: a serving if it has [servings], else the whole dish. */
    suspend fun saveRecipe(name: String, servings: Double?, foods: List<TrayItem>): TrayItem = withContext(io) {
        val id = log.saveRecipe(Recipe(0, name, servings, null, ""), foods.map { Recipes.ingredient(it.item.name, it.item.ref, it.grams, it.item.unit, it.item.per100, it.portion) })
        val ingredients = log.ingredients(id)
        val item = Recipes.item(log.recipe(id)!!, ingredients)
        TrayItem(item, item.serving ?: Recipes.weight(log.recipe(id)!!, ingredients), item.serving?.let { Portion(item.ref, "serving", it) })
    }

    /** Open Food Facts products named like [query]; null if it can't be reached. Only when asked: searches are rate-limited. */
    suspend fun searchOnline(query: String): List<Hit>? = withContext(io) { searcher(query) }

    /** The online USDA search with your key; [UsdaSearch.BadKey] without one. */
    suspend fun searchUsda(query: String): UsdaSearch = withContext(io) { usda.key?.let { usdaSearch(query, it) } ?: UsdaSearch.BadKey }

    /** Keeps a food from the online USDA search that you opened, so it's found again on the phone. */
    suspend fun keep(item: FoodItem) = withContext(io) {
        val id = item.ref.removePrefix("usda:").toLongOrNull()
        if (item.source == Source.USDA && id != null && foods.get(item.ref) == null) log.save(UsdaFood(id, item.name, item.unit, item.serving, item.per100))
    }

    /**
     * Foods for what the AI saw, best first: the German name with its preparation ("Reis gekocht"), the German name,
     * the English name, then the German name's last word. Each search puts your history and favourites first.
     */
    suspend fun match(item: AiItem): List<FoodItem> {
        val de = item.nameDe.trim()
        // "Rührei mit Schmand": the dish is what comes before "mit"; the last word is only the last resort.
        val head = de.substringBefore(" mit ").trim().takeIf { it != de }
        val queries = listOfNotNull(
            AiItem.PREPARED[item.preparation]?.let { "$de $it" }.takeIf { de.isNotEmpty() },
            de, head, item.nameEn, de.substringAfterLast(' ').takeIf { ' ' in de },
        ).filter { it.isNotBlank() }.distinct()
        // A cooked food comes in its cooked form first, also when found by its English name ("Broccoli stewed");
        // raw is the usual state, so it changes nothing. Within each search only, so a last-resort search can't jump ahead.
        val words = if (item.preparation == "raw" || item.preparation !in AiItem.PREPARED) emptyList() else listOfNotNull(AiItem.PREPARED[item.preparation], item.preparation, AiItem.ENGLISH[item.preparation]).map(Foods::norm)
        val found = LinkedHashMap<String, FoodItem>()
        for (q in queries) search(q).take(10).sortedBy { f -> if (words.any { it in Foods.norm(f.name) }) 0 else 1 }.forEach { found.putIfAbsent(it.ref, it) }
        return found.values.toList()
    }

    /** Foods matching [query]: favourites, your history, your own foods and recipes first. */
    suspend fun search(query: String): List<FoodItem> = withContext(io) {
        val words = Foods.words(query)
        val own = log.allFoods()
        // A product you fixed shows as your own food only.
        val fixed = own.mapNotNull { it.barcode }.toSet()
        val mine = own.map { Candidate(it.ref, null, it.name, Source.MINE, it.per100, it.unit, it.serving) } +
            log.allProducts().filter { it.code !in fixed }.map { Candidate(it.ref, null, it.name, Source.OFF, it.per100, it.unit, it.serving) } +
            log.allUsdaFoods().map { Candidate("usda:${it.id}", null, it.name, Source.USDA, it.per100, it.unit, it.serving) }
        // Only recipes whose name matches are worth adding up.
        val recipes = log.allRecipes().filter { r -> Foods.norm(r.name).let { n -> words.all { it in n } } }.map { r ->
            Recipes.item(r, log.ingredients(r.id)).let { Candidate(it.ref, null, it.name, Source.RECIPE, it.per100, it.unit, it.serving) }
        }
        val favourites = log.allFavourites().map { it.food }.toSet()
        Foods.rank(query, mine + recipes + foods.search(query), log.uses().associate { it.food to it.n }, favourites)
    }

    /**
     * Favourites, the foods you logged most often within 2 hours of [nowMinute] over the last 30 days ("Picks"),
     * and the latest foods, each with the amount you logged last time. Your own foods and recipes show their
     * current values; a deleted one keeps the values it was logged with.
     */
    suspend fun suggestions(today: Int, nowMinute: Int): Suggestions = withContext(io) {
        val recent = log.entriesSince(today - 30) // newest first
        val custom = log.allFoods().associateBy { it.ref }
        val recipes = log.allRecipes().associateBy { it.ref }
        suspend fun current(ref: String): FoodItem? = custom[ref]?.item() ?: recipes[ref]?.let { Recipes.item(it, log.ingredients(it.id)) }
            ?: ref.takeIf { it.startsWith("off:") }?.removePrefix("off:")?.let { code -> log.customByBarcode(code)?.item() ?: log.product(code)?.item() } // a fixed product as your copy
            ?: ref.takeIf { it.startsWith("usda:") }?.removePrefix("usda:")?.toLongOrNull()?.let { log.usdaFood(it)?.item() } // one from the online search
        suspend fun suggestion(e: Entry): TrayItem {
            val item = current(e.food) ?: FoodItem(e.food, e.name, sourceOf(e.food), e.per100, e.unit)
            return TrayItem(item, e.grams, e.portion?.let { Portion(e.food, it, e.portionGrams!!) })
        }
        // Imported ingredients share one reference, so they're told apart by name as well.
        fun key(e: Entry) = if (e.food == ShareFormat.IMPORTED) "${e.food}:${e.name}" else e.food
        val latestByFood = recent.distinctBy(::key)
        val near = recent.filter { e -> abs(e.minute - nowMinute).let { min(it, 1440 - it) } <= 120 }
        val picks = near.groupBy(::key).entries.sortedByDescending { it.value.size }.take(8).map { suggestion(it.value.first()) }
        val latest = latestByFood.take(15).map { suggestion(it) }
        val lastAmount = latestByFood.associateBy { it.food }
        val favourites = log.allFavourites().mapNotNull { f ->
            lastAmount[f.food]?.let { suggestion(it) } ?: (current(f.food) ?: foods.get(f.food))?.let { TrayItem(it, it.serving ?: 100.0, it.serving?.let { s -> Portion(it.ref, "serving", s) }) }
        }.sortedBy { it.item.name.lowercase() }
        // A fixed product and your copy of it are one food now; the lists show it once.
        fun same(t: TrayItem) = "${t.item.ref}:${t.item.name}"
        Suggestions(favourites.distinctBy(::same), picks.distinctBy(::same), latest.distinctBy(::same))
    }

    /**
     * What [code] is: your own food with that barcode, else a product kept on the phone, else Open Food Facts.
     * A kept product older than [PRODUCT_MAX_AGE_DAYS] is looked up again, and used as is when that fails.
     */
    suspend fun scan(scanned: String, now: Long = System.currentTimeMillis()): Scan = withContext(io) {
        val code = OpenFoodFacts.normalize(scanned)
        log.customByBarcode(code)?.let { return@withContext Scan.Found(it.item()) }
        val kept = log.product(code)
        if (kept != null && now - kept.fetchedAt < PRODUCT_MAX_AGE_DAYS * 86_400_000L) return@withContext Scan.Found(kept.item())
        when (val r = lookup(code)) {
            is Lookup.Found -> Scan.Found(r.product.also { log.save(it) }.item())
            is Lookup.Incomplete -> kept?.let { Scan.Found(it.item()) } ?: Scan.Unknown(code, r.name)
            Lookup.NotFound -> kept?.let { Scan.Found(it.item()) } ?: Scan.Unknown(code, null)
            Lookup.Failed -> kept?.let { Scan.Found(it.item()) } ?: Scan.Offline(code)
        }
    }

    /**
     * Logs the tray at [day] and [minute], named [meal] if given. A recipe keeps a copy of its ingredients, so it
     * can be split up later.
     */
    suspend fun log(items: List<TrayItem>, day: Int, minute: Int, meal: String? = null) = withContext(io) {
        log.insertEntries(items.map { t ->
            val parts = t.item.ref.takeIf { it.startsWith("recipe:") }?.removePrefix("recipe:")?.toLongOrNull()
                ?.let { id -> log.recipe(id)?.let { Recipes.parts(it, log.ingredients(id)) } }
            Entry(
                day = day, minute = minute, name = t.item.name, food = t.item.ref, grams = t.grams, unit = t.item.unit,
                per100 = t.item.per100, portion = t.portion?.name, portionGrams = t.portion?.grams, parts = parts, meal = meal,
            )
        })
    }

    /** Replaces a logged recipe with its ingredients, scaled to the amount eaten. False if it can't be split. */
    suspend fun explode(e: Entry): Boolean = withContext(io) {
        val parts = Recipes.explode(e) ?: return@withContext false
        log.replace(e, parts)
        true
    }

    /** Copies [entries] to each of [days], at the same times. */
    suspend fun copy(entries: List<Entry>, days: Collection<Int>) = withContext(io) {
        log.insertEntries(days.flatMap { d -> entries.map { it.copy(id = 0, day = d) } })
    }

    /** A custom food or recipe as a file for someone else. */
    suspend fun shared(ref: String): Shared? = withContext(io) {
        val id = ref.substringAfter(':').toLongOrNull() ?: return@withContext null
        when {
            ref.startsWith("custom:") -> log.allFoods().firstOrNull { it.id == id }?.let { Shared.Food(it, log.portionsOf(ref)) }
            ref.startsWith("recipe:") -> recipe(id)?.let { (r, i) -> Shared.Dish(r, i) }
            else -> null
        }
    }

    /** Saves a shared food or recipe as a new one of your own. */
    suspend fun import(s: Shared) = withContext(io) {
        when (s) {
            is Shared.Food -> {
                val id = log.save(s.food.copy(id = 0))
                s.portions.forEach { log.save(it.copy(food = "custom:$id")) }
            }
            is Shared.Dish -> log.saveRecipe(s.recipe.copy(id = 0), s.ingredients)
        }
    }

    companion object {
        fun open(context: Context) = Store(
            VigoreDb.open(context), { Foods.open(context) },
            CoachStore(context.getSharedPreferences("coach", Context.MODE_PRIVATE)),
            Backup(context, context.getSharedPreferences("backup", Context.MODE_PRIVATE)),
            Photos(java.io.File(context.filesDir, "photos")),
            bridge = BridgeSettings(context.getSharedPreferences("bridge", Context.MODE_PRIVATE)),
            library = { context.assets.open("exercises.json").use(Exercises::read) },
            usda = UsdaSettings(context.getSharedPreferences("usda", Context.MODE_PRIVATE)),
        )

        const val PRODUCT_MAX_AGE_DAYS = 30

        fun sourceOf(ref: String) = when {
            ref.startsWith("bls:") -> Source.BLS
            ref.startsWith("usda:") -> Source.USDA
            ref.startsWith("recipe:") -> Source.RECIPE
            ref.startsWith("off:") -> Source.OFF
            else -> Source.MINE
        }
    }
}
