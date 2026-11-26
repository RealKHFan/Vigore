package io.github.realkhfan.vigore.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One logged food. [day] is the local date (epoch day) and [minute] the local time of day, so entries stay on
 * their day when you travel. [per100] is a copy of the food's values when it was logged, so editing or deleting
 * the food later never changes past days. A quick add has [food] = [QUICK] and its values as eaten, with 100 g.
 * [portion] names the unit it was logged in ("egg", "serving") with [portionGrams] per unit. A recipe keeps a
 * copy of its ingredients in [parts], so it can be split up later exactly as it was logged.
 */
@Entity(indices = [Index("day")])
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Int,
    val minute: Int,
    val name: String,
    val food: String,
    val grams: Double,
    val unit: String,
    val per100: Nutrients,
    val portion: String? = null,
    val portionGrams: Double? = null,
    val parts: String? = null,
    /** The meal name given when logging ("Breakfast", or your own). */
    val meal: String? = null,
) {
    val isQuick get() = food == QUICK
    val eaten get() = per100.forAmount(grams)
    val macros get() = Macros.of(eaten)

    companion object {
        const val QUICK = "quick"

        fun quick(day: Int, minute: Int, name: String, m: Macros) = Entry(
            day = day, minute = minute, name = name, food = QUICK, grams = 100.0, unit = "g",
            per100 = Nutrients.of(Nutrient.ENERGY to m.kcal, Nutrient.PROTEIN to m.protein, Nutrient.FAT to m.fat, Nutrient.CARBS to m.carbs),
        )
    }
}

/** A food you made yourself, per 100 g or 100 ml, with an optional serving size in that unit and its barcode. */
@Entity(indices = [Index("barcode")])
data class CustomFood(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val unit: String,
    val serving: Double?,
    val per100: Nutrients,
    val barcode: String? = null,
) {
    val ref get() = "custom:$id"
    fun item() = FoodItem(ref, name, Source.MINE, per100, unit, serving)
}

/**
 * A product from Open Food Facts, kept on the phone once scanned so it works offline and shows up in search.
 * It's a cache: not in the backup, and refreshed when older than [Store.PRODUCT_MAX_AGE_DAYS].
 */
@Entity
data class Product(@PrimaryKey val code: String, val name: String, val unit: String, val serving: Double?, val per100: Nutrients, val fetchedAt: Long) {
    val ref get() = "off:$code"
    fun item() = FoodItem(ref, name, Source.OFF, per100, unit, serving)
}

/**
 * A food from the online USDA search that you opened, kept on the phone so search, favourites and picks find it
 * again; not in the backup, like [Product].
 */
@Entity
data class UsdaFood(@PrimaryKey val id: Long, val name: String, val unit: String, val serving: Double?, val per100: Nutrients) {
    fun item() = FoodItem("usda:$id", name, Source.USDA, per100, unit, serving)
}

/** One weigh-in per day; a second one the same day replaces it. */
@Entity
data class WeighIn(@PrimaryKey val day: Int, val kg: Double)

/** A starred food, by its reference ("bls:…", "usda:…", "custom:…", "recipe:…"). */
@Entity
data class Favourite(@PrimaryKey val food: String)

/** Your own unit for one food, e.g. "egg" = 60 g. */
@Entity(primaryKeys = ["food", "name"])
data class Portion(val food: String, val name: String, val grams: Double)

/** A bundle of foods eaten together. Its weight is [cookedGrams], or the ingredients' total when that's null. */
@Entity
data class Recipe(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val servings: Double?,
    val cookedGrams: Double?,
    val notes: String,
) {
    val ref get() = "recipe:$id"
}

/** One food in a recipe, with a copy of its values like a log entry. [pos] keeps the order. */
@Entity(primaryKeys = ["recipe", "pos"])
data class Ingredient(
    val recipe: Long,
    val pos: Int,
    val name: String,
    val food: String,
    val grams: Double,
    val unit: String,
    val per100: Nutrients,
    val portion: String? = null,
    val portionGrams: Double? = null,
)

/** A day you marked as not fully logged; the coach (0.4) won't trust its intake. */
@Entity
data class IncompleteDay(@PrimaryKey val day: Int)

data class Uses(val food: String, val n: Int)

/** Body measurements Vigore offers; you choose which to track. Circumferences in cm. */
enum class Measure(val label: String, val unit: String) {
    BODY_FAT("Body fat", "%"), NECK("Neck", "cm"), SHOULDERS("Shoulders", "cm"), CHEST("Chest", "cm"), WAIST("Waist", "cm"),
    HIPS("Hips", "cm"), ARM("Upper arm", "cm"), FOREARM("Forearm", "cm"), THIGH("Thigh", "cm"), CALF("Calf", "cm");

    /** A plausible value, so a typo like 800 cm is caught. */
    val range get() = if (this == BODY_FAT) 2.0..70.0 else 10.0..250.0
}

/** One measurement on one day; [kind] is a [Measure] name. */
@Entity(primaryKeys = ["day", "kind"])
data class Measurement(val day: Int, val kind: String, val value: Double)

/** Water drunk on one day, in ml. */
@Entity
data class WaterDay(@PrimaryKey val day: Int, val ml: Int)

/** Steps counted by the phone's step sensor on one day. */
@Entity
data class StepDay(@PrimaryKey val day: Int, val steps: Int)

/** An exercise of your own; its reference is "custom-exercise:<id>". */
@Entity
data class CustomExercise(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val equipment: String, val muscle: String) {
    val ref get() = "$REF$id"

    companion object {
        const val REF = "custom-exercise:"
    }
}

/** A workout; [end] is null while it's going on. Times are epoch milliseconds. [planDay] is the plan's day it was started from. */
@Entity
data class Workout(@PrimaryKey(autoGenerate = true) val id: Long = 0, val day: Int, val start: Long, val end: Long? = null, val notes: String = "", val planDay: Int? = null)

/**
 * One set: [exercise] is a reference ("fed:<id>" from the library or "custom-exercise:<id>") with its [name] kept, so
 * history reads the same if the exercise changes. [pos] orders the exercises in the workout, [n] the sets within
 * one; warm-ups come first. Weight and reps stay empty until you enter them.
 */
@Entity(indices = [Index("workout"), Index("exercise")])
data class WorkoutSet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workout: Long,
    val exercise: String,
    val name: String,
    val pos: Int,
    val n: Int,
    val kg: Double? = null,
    val reps: Int? = null,
    val rir: Int? = null,
    val warmup: Boolean = false,
    val done: Boolean = false,
)

/**
 * A food photo in the AI queue (the JPEG is a file named by [id]), for [day] at [minute]. [items] holds the AI's
 * answer once it came; [failed] means it was turned down and waits for "Try again"; [problem] says why it waits.
 * Not in the backup: the queue is short-lived.
 */
@Entity
data class AiPhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val day: Int,
    val minute: Int,
    val note: String,
    val created: Long,
    val items: String? = null,
    val problem: String? = null,
    val failed: Boolean = false,
)

@Dao
interface Log {
    @Query("SELECT * FROM Entry WHERE day BETWEEN :from AND :to ORDER BY day, minute, id")
    fun entries(from: Int, to: Int): Flow<List<Entry>>

    @Query("SELECT * FROM Entry WHERE day >= :from AND food != 'quick' ORDER BY day DESC, minute DESC, id DESC")
    suspend fun entriesSince(from: Int): List<Entry>

    /** Everything eaten from [from] on, quick adds included: the coach's intake. */
    @Query("SELECT * FROM Entry WHERE day >= :from") suspend fun eatenSince(from: Int): List<Entry>

    @Upsert suspend fun save(entry: Entry): Long
    @Insert suspend fun insertEntries(entries: List<Entry>)
    @Delete suspend fun delete(entry: Entry)
    @Delete suspend fun deleteEntries(entries: List<Entry>)

    /** Takes a logged recipe apart: [parts] replace [entry], all or nothing. */
    @Transaction
    suspend fun replace(entry: Entry, parts: List<Entry>) {
        delete(entry)
        insertEntries(parts)
    }

    @Query("SELECT food, COUNT(*) AS n FROM Entry GROUP BY food")
    suspend fun uses(): List<Uses>

    @Query("SELECT * FROM CustomFood ORDER BY name COLLATE NOCASE")
    fun customFoods(): Flow<List<CustomFood>>

    @Upsert suspend fun save(food: CustomFood): Long
    @Delete suspend fun delete(food: CustomFood)

    @Query("SELECT * FROM CustomFood WHERE barcode = :code LIMIT 1") suspend fun customByBarcode(code: String): CustomFood?
    @Query("SELECT * FROM Product WHERE code = :code") suspend fun product(code: String): Product?
    @Query("SELECT * FROM Product") suspend fun allProducts(): List<Product>
    @Upsert suspend fun save(product: Product)
    @Query("SELECT * FROM UsdaFood WHERE id = :id") suspend fun usdaFood(id: Long): UsdaFood?
    @Query("SELECT * FROM UsdaFood") suspend fun allUsdaFoods(): List<UsdaFood>
    @Upsert suspend fun save(food: UsdaFood)

    @Query("SELECT * FROM WeighIn ORDER BY day")
    fun weighIns(): Flow<List<WeighIn>>

    @Upsert suspend fun save(weighIn: WeighIn)
    @Delete suspend fun delete(weighIn: WeighIn)

    @Query("SELECT * FROM Favourite") fun favourites(): Flow<List<Favourite>>
    @Upsert suspend fun save(favourite: Favourite)
    @Delete suspend fun delete(favourite: Favourite)

    @Query("SELECT * FROM Portion WHERE food = :food ORDER BY name COLLATE NOCASE") fun portions(food: String): Flow<List<Portion>>
    @Query("SELECT * FROM Portion WHERE food = :food ORDER BY name COLLATE NOCASE") suspend fun portionsOf(food: String): List<Portion>
    @Upsert suspend fun save(portion: Portion)
    @Delete suspend fun delete(portion: Portion)

    @Query("SELECT * FROM Recipe ORDER BY name COLLATE NOCASE") fun recipes(): Flow<List<Recipe>>
    @Query("SELECT * FROM Recipe WHERE id = :id") suspend fun recipe(id: Long): Recipe?
    @Query("SELECT * FROM Ingredient WHERE recipe = :id ORDER BY pos") suspend fun ingredients(id: Long): List<Ingredient>
    @Query("SELECT * FROM Ingredient ORDER BY recipe, pos") fun ingredients(): Flow<List<Ingredient>>
    @Insert suspend fun insert(recipe: Recipe): Long
    @Update suspend fun update(recipe: Recipe)
    @Insert suspend fun insertIngredients(ingredients: List<Ingredient>)
    @Query("DELETE FROM Ingredient WHERE recipe = :id") suspend fun clearIngredients(id: Long)
    @Query("DELETE FROM Recipe WHERE id = :id") suspend fun deleteRecipeRow(id: Long)

    /** Saves [recipe] (new when its id is 0) with exactly [ingredients], numbered in order. Returns its id. */
    @Transaction
    suspend fun saveRecipe(recipe: Recipe, ingredients: List<Ingredient>): Long {
        val id = if (recipe.id == 0L) insert(recipe) else recipe.id.also { update(recipe) }
        clearIngredients(id)
        insertIngredients(ingredients.mapIndexed { i, it -> it.copy(recipe = id, pos = i) })
        return id
    }

    @Transaction
    suspend fun deleteRecipe(id: Long) {
        clearIngredients(id)
        deleteRecipeRow(id)
    }

    @Query("SELECT * FROM IncompleteDay") fun incompleteDays(): Flow<List<IncompleteDay>>
    @Query("SELECT DISTINCT day FROM Entry WHERE day BETWEEN :from AND :to") fun loggedDays(from: Int, to: Int): Flow<List<Int>>
    @Upsert suspend fun save(day: IncompleteDay)
    @Delete suspend fun delete(day: IncompleteDay)

    @Query("SELECT * FROM Entry ORDER BY id") suspend fun allEntries(): List<Entry>
    @Query("SELECT * FROM CustomFood ORDER BY id") suspend fun allFoods(): List<CustomFood>
    @Query("SELECT * FROM WeighIn ORDER BY day") suspend fun allWeighIns(): List<WeighIn>
    @Query("SELECT * FROM Favourite ORDER BY food") suspend fun allFavourites(): List<Favourite>
    @Query("SELECT * FROM Portion ORDER BY food, name") suspend fun allPortions(): List<Portion>
    @Query("SELECT * FROM Recipe ORDER BY id") suspend fun allRecipes(): List<Recipe>
    @Query("SELECT * FROM Ingredient ORDER BY recipe, pos") suspend fun allIngredients(): List<Ingredient>
    @Query("SELECT * FROM IncompleteDay ORDER BY day") suspend fun allIncompleteDays(): List<IncompleteDay>
    @Query("SELECT * FROM Measurement ORDER BY day, kind") suspend fun allMeasurements(): List<Measurement>
    @Query("SELECT * FROM WaterDay ORDER BY day") suspend fun allWater(): List<WaterDay>
    @Query("SELECT * FROM StepDay ORDER BY day") suspend fun allSteps(): List<StepDay>
    @Query("SELECT * FROM Workout ORDER BY id") suspend fun allWorkouts(): List<Workout>
    @Query("SELECT * FROM WorkoutSet ORDER BY id") suspend fun allSets(): List<WorkoutSet>
    @Query("SELECT * FROM CustomExercise ORDER BY id") suspend fun allCustomExercises(): List<CustomExercise>

    @Query("SELECT * FROM Measurement ORDER BY day, kind") fun measurements(): Flow<List<Measurement>>
    @Upsert suspend fun save(m: Measurement)
    @Delete suspend fun delete(m: Measurement)

    @Query("SELECT COUNT(*) FROM Entry WHERE day = :day") suspend fun countOn(day: Int): Int
    @Query("SELECT kg FROM WeighIn WHERE day = :day") suspend fun weighInOn(day: Int): Double?

    @Query("SELECT * FROM WaterDay") fun water(): Flow<List<WaterDay>>
    @Query("SELECT ml FROM WaterDay WHERE day = :day") suspend fun waterOn(day: Int): Int?
    @Upsert suspend fun save(w: WaterDay)

    /** Adds [ml] (may be negative) to a day's water, never below 0. */
    @Transaction
    suspend fun addWater(day: Int, ml: Int) = save(WaterDay(day, maxOf(0, (waterOn(day) ?: 0) + ml)))

    @Query("SELECT * FROM AiPhoto ORDER BY created") fun aiQueue(): Flow<List<AiPhoto>>
    @Query("SELECT * FROM AiPhoto ORDER BY created") suspend fun aiPhotos(): List<AiPhoto>
    @Query("SELECT * FROM AiPhoto WHERE id = :id") suspend fun aiPhoto(id: Long): AiPhoto?
    @Insert suspend fun insert(photo: AiPhoto): Long
    @Update suspend fun update(photo: AiPhoto)
    @Query("DELETE FROM AiPhoto WHERE id = :id") suspend fun deleteAiPhoto(id: Long)

    @Query("SELECT * FROM Workout ORDER BY start DESC") fun workouts(): Flow<List<Workout>>
    @Query("SELECT * FROM Workout WHERE id = :id") fun workoutFlow(id: Long): Flow<Workout?>
    @Query("SELECT * FROM Workout WHERE `end` IS NULL ORDER BY start DESC LIMIT 1") suspend fun activeWorkout(): Workout?
    @Query("SELECT * FROM Workout WHERE id = :id") suspend fun workout(id: Long): Workout?
    @Insert suspend fun insert(w: Workout): Long
    @Update suspend fun update(w: Workout)
    @Query("SELECT * FROM WorkoutSet WHERE workout = :workout ORDER BY pos, n") fun sets(workout: Long): Flow<List<WorkoutSet>>
    @Query("SELECT * FROM WorkoutSet WHERE workout = :workout ORDER BY pos, n") suspend fun setsOf(workout: Long): List<WorkoutSet>
    @Insert suspend fun insert(s: WorkoutSet): Long
    @Insert suspend fun insertSets(s: List<WorkoutSet>)
    @Update suspend fun update(s: WorkoutSet)
    @Update suspend fun updateSets(s: List<WorkoutSet>)
    @Delete suspend fun delete(s: WorkoutSet)
    @Query("DELETE FROM WorkoutSet WHERE workout = :workout") suspend fun clearSets(workout: Long)
    @Query("DELETE FROM Workout WHERE id = :id") suspend fun deleteWorkoutRow(id: Long)

    /** Every ticked set of [exercise] in finished workouts, newest workout first: its history. */
    @Query("SELECT s.* FROM WorkoutSet s JOIN Workout w ON w.id = s.workout WHERE s.exercise = :exercise AND s.done = 1 AND w.`end` IS NOT NULL ORDER BY w.start DESC, s.n")
    fun history(exercise: String): Flow<List<WorkoutSet>>

    /** The ticked sets of [exercise] in the latest other finished workout: "last time". */
    @Query(
        "SELECT * FROM WorkoutSet WHERE exercise = :exercise AND done = 1 AND workout = (SELECT w.id FROM Workout w JOIN WorkoutSet s ON s.workout = w.id " +
            "WHERE s.exercise = :exercise AND s.done = 1 AND w.id != :workout AND w.`end` IS NOT NULL ORDER BY w.start DESC LIMIT 1) ORDER BY n",
    )
    suspend fun lastTime(exercise: String, workout: Long): List<WorkoutSet>

    @Query("SELECT exercise AS food, COUNT(DISTINCT workout) AS n FROM WorkoutSet GROUP BY exercise") suspend fun exerciseUses(): List<Uses>

    /** [history] once, for the progression. */
    @Query("SELECT s.* FROM WorkoutSet s JOIN Workout w ON w.id = s.workout WHERE s.exercise = :exercise AND s.done = 1 AND w.`end` IS NOT NULL ORDER BY w.start DESC, s.n")
    suspend fun historyOf(exercise: String): List<WorkoutSet>

    /** The plan day of the latest finished workout started from the plan. */
    @Query("SELECT planDay FROM Workout WHERE planDay IS NOT NULL AND `end` IS NOT NULL ORDER BY start DESC LIMIT 1") suspend fun lastPlanDay(): Int?
    @Query("SELECT MAX(planDay) FROM Workout") suspend fun maxPlanDay(): Int?

    /** Ticked working sets of workouts on days [from] to [to], the one going on included: for hard sets per muscle. */
    @Query("SELECT s.* FROM WorkoutSet s JOIN Workout w ON w.id = s.workout WHERE w.day BETWEEN :from AND :to AND s.done = 1 AND s.warmup = 0")
    fun hardSets(from: Int, to: Int): Flow<List<WorkoutSet>>

    @Transaction
    suspend fun deleteWorkout(id: Long) {
        clearSets(id)
        deleteWorkoutRow(id)
    }

    @Query("SELECT * FROM CustomExercise ORDER BY name COLLATE NOCASE") fun customExercises(): Flow<List<CustomExercise>>
    @Insert suspend fun insert(e: CustomExercise): Long
    @Update suspend fun update(e: CustomExercise)
    @Delete suspend fun delete(e: CustomExercise)

    @Query("SELECT * FROM StepDay WHERE day >= :from ORDER BY day") fun steps(from: Int): Flow<List<StepDay>>
    @Query("SELECT * FROM StepDay WHERE day >= :from ORDER BY day") suspend fun stepsSince(from: Int): List<StepDay>
    @Query("SELECT steps FROM StepDay WHERE day = :day") suspend fun stepsOn(day: Int): Int?
    @Upsert suspend fun save(s: StepDay)

    /** Adds [n] steps to a day's count. */
    @Transaction
    suspend fun addSteps(day: Int, n: Int) = save(StepDay(day, (stepsOn(day) ?: 0) + n))

    @Query("DELETE FROM Entry") suspend fun clearEntries()
    @Query("DELETE FROM CustomFood") suspend fun clearFoods()
    @Query("DELETE FROM WeighIn") suspend fun clearWeighIns()
    @Query("DELETE FROM Favourite") suspend fun clearFavourites()
    @Query("DELETE FROM Portion") suspend fun clearPortions()
    @Query("DELETE FROM Recipe") suspend fun clearRecipes()
    @Query("DELETE FROM Ingredient") suspend fun clearAllIngredients()
    @Query("DELETE FROM IncompleteDay") suspend fun clearIncompleteDays()
    @Query("DELETE FROM Measurement") suspend fun clearMeasurements()
    @Query("DELETE FROM WaterDay") suspend fun clearWater()
    @Query("DELETE FROM StepDay") suspend fun clearSteps()
    @Upsert suspend fun saveWater(w: List<WaterDay>)
    @Upsert suspend fun saveSteps(s: List<StepDay>)
    @Query("DELETE FROM Workout") suspend fun clearWorkouts()
    @Query("DELETE FROM WorkoutSet") suspend fun clearAllSets()
    @Query("DELETE FROM CustomExercise") suspend fun clearCustomExercises()
    @Upsert suspend fun saveWorkouts(w: List<Workout>)
    @Upsert suspend fun saveSets(s: List<WorkoutSet>)
    @Upsert suspend fun saveCustomExercises(e: List<CustomExercise>)
    @Upsert suspend fun saveMeasurements(m: List<Measurement>)
    @Upsert suspend fun saveEntries(entries: List<Entry>)
    @Upsert suspend fun saveFoods(foods: List<CustomFood>)
    @Upsert suspend fun saveWeighIns(weighIns: List<WeighIn>)
    @Upsert suspend fun saveFavourites(favourites: List<Favourite>)
    @Upsert suspend fun savePortions(portions: List<Portion>)
    @Upsert suspend fun saveRecipes(recipes: List<Recipe>)
    @Upsert suspend fun saveIngredients(ingredients: List<Ingredient>)
    @Upsert suspend fun saveIncompleteDays(days: List<IncompleteDay>)

    /** Puts a backup's data in place of everything on the phone, all or nothing. */
    @Transaction
    suspend fun replaceAll(s: Snapshot) {
        clearEntries(); clearFoods(); clearWeighIns(); clearFavourites(); clearPortions(); clearRecipes(); clearAllIngredients(); clearIncompleteDays()
        clearMeasurements(); clearWater(); clearSteps(); clearWorkouts(); clearAllSets(); clearCustomExercises()
        saveEntries(s.entries); saveFoods(s.foods); saveWeighIns(s.weighIns); saveFavourites(s.favourites); savePortions(s.portions)
        saveRecipes(s.recipes); saveIngredients(s.ingredients); saveIncompleteDays(s.incompleteDays); saveMeasurements(s.measurements)
        saveWater(s.water); saveSteps(s.steps); saveWorkouts(s.workouts); saveSets(s.sets); saveCustomExercises(s.customExercises)
    }
}

class Converters {
    @TypeConverter fun toText(n: Nutrients): String = n.encode()

    // Only Vigore writes this column, so a value that doesn't decode means a broken database.
    @TypeConverter fun fromText(s: String): Nutrients = checkNotNull(Nutrients.decode(s)) { "bad nutrient list" }
}

/**
 * Version 2 (0.2) added favourites, units, recipes, incomplete days, products, barcodes and entry columns; version 3 (0.5)
 * body measurements; version 4 (0.6) water and steps; version 5 (0.7) the AI photo queue; version 6 (0.8) workouts.
 * Older data moves over as is.
 */
@Database(
    entities = [
        Entry::class, CustomFood::class, WeighIn::class, Favourite::class, Portion::class, Recipe::class, Ingredient::class,
        IncompleteDay::class, Product::class, Measurement::class, WaterDay::class, StepDay::class, AiPhoto::class,
        CustomExercise::class, Workout::class, WorkoutSet::class, UsdaFood::class,
    ],
    version = 8,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8),
    ],
)
@TypeConverters(Converters::class)
abstract class VigoreDb : RoomDatabase() {
    abstract fun log(): Log

    companion object {
        const val NAME = "vigore.db"
        fun open(context: Context) = Room.databaseBuilder(context, VigoreDb::class.java, NAME).build()
    }
}
