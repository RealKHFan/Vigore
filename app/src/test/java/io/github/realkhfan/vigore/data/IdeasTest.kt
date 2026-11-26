package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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

/** 1.1: meal ideas over the real food data, and meal names on entries. */
@RunWith(RobolectricTestRunner::class)
class IdeasTest {
    private val context = RuntimeEnvironment.getApplication()
    private val foods = Foods.open(context)
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val store = Store(db, { foods }, CoachStore(null), null, Photos(kotlin.io.path.createTempDirectory().toFile()), io = Dispatchers.Unconfined)

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    @After fun close() = db.close()

    private val day = Macros(2400.0, 180.0, 80.0, 240.0)
    private fun ideas(meal: Meal, targets: Macros? = day, leaveOut: Set<LeaveOut> = emptySet()) = Ideas.ideas(meal, targets, leaveOut) { foods.get(it) }

    @Test fun everyDishIsBuiltFromRealFoods() {
        assertTrue(Ideas.refs.all { foods.get(it) != null })
        for (meal in Meal.entries) assertTrue("$meal", ideas(meal, null).size >= 6)
        assertEquals(Ideas.DISHES.size, Ideas.DISHES.map { it.name }.toSet().size)
        for (d in Ideas.DISHES) assertTrue(d.name, d.minutes > 0 && d.steps.isNotEmpty() && d.steps.all { it.endsWith(".") })
    }

    @Test fun ideasAreSizedToTheMealsShareOfTheDay() {
        for (meal in Meal.entries) for (idea in ideas(meal)) {
            val want = day.kcal * meal.share
            assertTrue("${idea.dish.name}: ${idea.macros.kcal} for $want", idea.macros.kcal in want * 0.8..want * 1.2) // whole eggs and 5 g steps
            assertTrue(idea.parts.all { it.grams >= 5 && it.grams % 5 == 0.0 })
        }
        // Eggs come whole.
        assertTrue(ideas(Meal.BREAKFAST).first { it.dish.name.startsWith("Scrambled eggs") }.parts.first().grams % 60 == 0.0)
        // Without targets: ordinary portions in list order.
        assertEquals("Overnight oats with skyr and blueberries", ideas(Meal.BREAKFAST, null).first().dish.name)
    }

    @Test fun theClosestToTheTargetsComeFirst() {
        // The first dinner comes within a fifth of the dinner's protein (30 % of 180 g).
        val first = ideas(Meal.DINNER).first().macros
        assertTrue("${first.protein}", kotlin.math.abs(first.protein - 54) < 54 * 0.2)
        // Keto: a low-carb dinner first.
        val keto = ideas(Meal.DINNER, Macros(2400.0, 150.0, 185.0, 30.0)).first().macros
        assertTrue("${keto.carbs}", keto.carbs < 20)
    }

    @Test fun leftOutFoodsStayOut() {
        val all = ideas(Meal.DINNER).map { it.dish.name }
        assertTrue("Pork schnitzel with potatoes and cucumber salad" in all)
        val noPork = ideas(Meal.DINNER, leaveOut = setOf(LeaveOut.PORK)).map { it.dish.name }
        assertFalse("Pork schnitzel with potatoes and cucumber salad" in noPork)
        assertTrue("Chicken with rice and broccoli" in noPork)
        val veggie = ideas(Meal.DINNER, leaveOut = setOf(LeaveOut.MEAT_FISH)).map { it.dish.name }
        assertTrue("Vegetable omelette with bread" in veggie && "Chicken with rice and broccoli" !in veggie && "Salmon with potatoes and green beans" !in veggie)
        val vegan = ideas(Meal.DINNER, leaveOut = setOf(LeaveOut.ANIMAL)).map { it.dish.name }
        assertTrue(vegan.isNotEmpty() && "Vegetable omelette with bread" !in vegan && "Red lentil curry with rice" in vegan)
        assertTrue(ideas(Meal.BREAKFAST, leaveOut = setOf(LeaveOut.ANIMAL)).isNotEmpty())
        assertTrue(ideas(Meal.SNACK, leaveOut = setOf(LeaveOut.ANIMAL)).isNotEmpty())
    }

    @Test fun mealsByTimeAndName() {
        assertEquals(Meal.BREAKFAST, Meal.at(7 * 60))
        assertEquals(Meal.LUNCH, Meal.at(12 * 60 + 30))
        assertEquals(Meal.SNACK, Meal.at(16 * 60))
        assertEquals(Meal.DINNER, Meal.at(19 * 60))
        assertEquals(Meal.SNACK, Meal.at(23 * 60))
        assertEquals(Meal.LUNCH, Meal.named(" lunch"))
        assertNull(Meal.named("Post-workout"))
    }

    @Test fun mealNamesAreLoggedKeptAndBackedUp() = runBlocking {
        val oats = TrayItem(foods.get("bls:C133000")!!, 60.0)
        store.log(listOf(oats), 20416, 450, "Breakfast")
        val e = db.log().allEntries().single()
        assertEquals("Breakfast", e.meal)
        store.copy(listOf(e), listOf(20417))
        assertEquals(listOf("Breakfast", "Breakfast"), db.log().allEntries().map { it.meal })

        val snapshot = Snapshot(entries = db.log().allEntries(), coach = CoachData(leaveOut = setOf(LeaveOut.PORK)))
        val text = BackupFormat.encode(snapshot)
        assertEquals(snapshot, BackupFormat.decode(text.toByteArray()))
        val older = JSONObject(text).put("format", 7).apply { getJSONArray("entries").getJSONArray(0).put(11, "ignored") }
        assertNull(BackupFormat.decode(older.toString().toByteArray())!!.entries.first().meal) // format 7 had no meal names
        val long = JSONObject(text).apply { getJSONArray("entries").getJSONArray(0).put(11, "x".repeat(41)) }
        assertNull(BackupFormat.decode(long.toString().toByteArray()))
        val unknown = JSONObject(text).apply { getJSONObject("coach").put("leaveOut", org.json.JSONArray(listOf("PORK", "GLUTEN"))) }
        assertEquals(setOf(LeaveOut.PORK), BackupFormat.decode(unknown.toString().toByteArray())!!.coach.leaveOut) // unknown names are skipped
    }

    @Test fun entriesFrom10SurviveTheUpgrade() {
        val name = "upgrade8.db"
        migrations.createDatabase(name, 7).apply {
            execSQL("INSERT INTO Entry (id, day, minute, name, food, grams, unit, per100) VALUES (1, 20416, 450, 'Oats', 'bls:C133000', 60, 'g', '348,13')")
            close()
        }
        migrations.runMigrationsAndValidate(name, 8, true)
        val upgraded = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking { assertNull(upgraded.log().allEntries().single().meal) }
        upgraded.close()
    }
}
