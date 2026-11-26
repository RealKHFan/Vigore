package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 0.2: the upgrade from 0.1, recipes, backups, shared files, barcodes and suggestions. */
@RunWith(RobolectricTestRunner::class)
class FastLoggingTest {
    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private var answers = mutableMapOf<String, Lookup>()
    private val lookedUp = mutableListOf<String>()
    private val photos = Photos(context.filesDir.resolve("photos"))
    private val store = Store(db, { Foods.open(context) }, CoachStore(null), null, photos, lookup = { code -> lookedUp += code; answers[code] ?: Lookup.Failed })

    @After fun close() = db.close()

    private fun food(kcal: Double, p: Double, f: Double, c: Double) =
        Nutrients.of(Nutrient.ENERGY to kcal, Nutrient.PROTEIN to p, Nutrient.FAT to f, Nutrient.CARBS to c)

    private val milk = food(64.0, 3.4, 3.5, 4.8)
    private val whey = food(380.0, 78.0, 6.0, 6.0)

    @Test fun dataFrom01SurvivesTheUpgrade() {
        val name = "upgrade.db"
        migrations.createDatabase(name, 1).apply {
            execSQL("INSERT INTO Entry (id, day, minute, name, food, grams, unit, per100) VALUES (7, 20416, 450, 'Hafer Flocken', 'bls:C133000', 60.0, 'g', '348,13.22,53.3')")
            execSQL("INSERT INTO CustomFood (id, name, unit, serving, per100) VALUES (3, 'Shake', 'ml', 330.0, '61,9')")
            execSQL("INSERT INTO WeighIn (day, kg) VALUES (20416, 81.4)")
            close()
        }
        migrations.runMigrationsAndValidate(name, 2, true)
        val upgraded = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking {
            val e = upgraded.log().allEntries().single()
            assertEquals(Entry(7, 20416, 450, "Hafer Flocken", "bls:C133000", 60.0, "g", Nutrients.decode("348,13.22,53.3")!!), e)
            assertNull(e.portion); assertNull(e.parts)
            assertEquals(CustomFood(3, "Shake", "ml", 330.0, Nutrients.decode("61,9")!!), upgraded.log().allFoods().single())
            assertEquals(listOf(WeighIn(20416, 81.4)), upgraded.log().allWeighIns())
        }
        upgraded.close()
    }

    @Test fun recipeValuesComeFromItsIngredients() {
        val r = Recipe(1, "Protein shake", servings = 2.0, cookedGrams = null, notes = "")
        val parts = listOf(Recipes.ingredient("Milk", "bls:M", 300.0, "ml", milk, null), Recipes.ingredient("Whey", "custom:1", 30.0, "g", whey, null))
        assertEquals(330.0, Recipes.weight(r, parts), 0.0)
        val item = Recipes.item(r, parts)
        // 300 ml milk = 192 kcal, 30 g whey = 114 kcal: 306 kcal in 330 g.
        assertEquals(306.0 / 330 * 100, item.per100[Nutrient.ENERGY], 1e-9)
        assertEquals(165.0, item.serving!!, 1e-9)
        // A cooked weight (water boiled off) concentrates the same total in fewer grams.
        assertEquals(306.0 / 250 * 100, Recipes.per100(r.copy(cookedGrams = 250.0), parts)[Nutrient.ENERGY], 1e-9)
        assertTrue(Recipes.per100(r, parts)[Nutrient.VITAMIN_C].isNaN()) // unknown everywhere stays unknown
    }

    @Test fun aLoggedRecipeSplitsIntoItsIngredientsAsLogged() = runBlocking {
        val id = log.saveRecipe(Recipe(0, "Shake", 2.0, null, ""), listOf(Recipes.ingredient("Milk", "bls:M", 300.0, "ml", milk, null), Recipes.ingredient("Whey", "custom:1", 30.0, "g", whey, Portion("custom:1", "scoop", 30.0))))
        val (r, i) = store.recipe(id)!!
        store.log(listOf(TrayItem(Recipes.item(r, i), 165.0, Portion(r.ref, "serving", 165.0))), 20416, 480)
        // Changing the recipe afterwards doesn't change what was logged.
        log.saveRecipe(r.copy(name = "Shake v2"), listOf(Recipes.ingredient("Water", "usda:1", 300.0, "ml", Nutrients.of(Nutrient.ENERGY to 0.0), null)))
        val logged = log.allEntries().single()
        assertEquals(153.0, logged.macros.kcal, 1e-3) // values are kept to 4 decimals per 100 g
        assertTrue(store.explode(logged))
        val split = log.allEntries()
        assertEquals(listOf("Milk", "Whey"), split.map { it.name })
        assertEquals(listOf(150.0, 15.0), split.map { it.grams })
        assertEquals(logged.macros.kcal, split.sumOf { it.macros.kcal }, 1e-3)
        assertEquals("scoop", split[1].portion)
        assertFalse(store.explode(split[0])) // a plain food has nothing to split
    }

    @Test fun copyingPutsEntriesOnEveryChosenDay() = runBlocking {
        val e = Entry(day = 20416, minute = 720, name = "Lunch", food = "usda:9", grams = 200.0, unit = "g", per100 = milk)
        store.copy(listOf(e, e.copy(minute = 730)), listOf(20417, 20420))
        assertEquals(listOf(20417 to 720, 20417 to 730, 20420 to 720, 20420 to 730), log.allEntries().map { it.day to it.minute }.sortedWith(compareBy({ it.first }, { it.second })))
    }

    @Test fun backupHoldsEverythingAndReads01Files() = runBlocking {
        val id = log.saveRecipe(Recipe(0, "Shake", null, 320.0, "Blend well"), listOf(Recipes.ingredient("Milk", "bls:M", 300.0, "ml", milk, null)))
        val (r, i) = store.recipe(id)!!
        store.log(listOf(TrayItem(Recipes.item(r, i), 100.0)), 20416, 480)
        log.save(Favourite("bls:M")); log.save(Portion("bls:M", "glass", 250.0)); log.save(IncompleteDay(20415))
        log.save(CustomFood(name = "Skyr", unit = "g", serving = 150.0, per100 = food(63.0, 11.0, 0.2, 4.0), barcode = "4000417025005"))
        val s = store.snapshot()
        assertEquals(s, BackupFormat.decode(BackupFormat.encode(s).toByteArray()))
        assertNotNull(Recipes.decodeParts(s.entries.single().parts))

        val v01 = """{"app":"vigore","format":1,"entries":[[1,20416,450,"Hafer","bls:C133000",60,"g","348,13"]],"foods":[[1,"Shake","ml",330,"61,9"]],"weighIns":[[20416,81.4]]}"""
        val old = BackupFormat.decode(v01.toByteArray())!!
        assertEquals(1, old.entries.size)
        assertTrue(old.recipes.isEmpty() && old.favourites.isEmpty())
        // A 0.2 file must have the new lists.
        assertNull(BackupFormat.decode(v01.replace("\"format\":1", "\"format\":2").toByteArray()))
    }

    @Test fun sharedFilesRoundTripWithoutLocalReferences() {
        val food = Shared.Food(CustomFood(5, "Skyr", "g", 150.0, food(63.0, 11.0, 0.2, 4.0), "4000417025005"), listOf(Portion("custom:5", "cup", 150.0)))
        val back = ShareFormat.decode(ShareFormat.encode(food).toByteArray()) as Shared.Food
        assertEquals(food.food.copy(id = 0), back.food)
        assertEquals(listOf("cup" to 150.0), back.portions.map { it.name to it.grams })

        val dish = Shared.Dish(Recipe(9, "Shake", 2.0, null, ""), listOf(Recipes.ingredient("Milk", "bls:M", 300.0, "ml", milk, null), Recipes.ingredient("Whey", "custom:1", 30.0, "g", whey, null)))
        val read = ShareFormat.decode(ShareFormat.encode(dish).toByteArray()) as Shared.Dish
        assertEquals(listOf("bls:M", ShareFormat.IMPORTED), read.ingredients.map { it.food })
        assertEquals(0L, read.recipe.id)

        assertNull(ShareFormat.decode("""{"app":"vigore","format":1,"kind":"recipe","name":"x","ingredients":[]}""".toByteArray()))
        assertNull(ShareFormat.decode(ShareFormat.encode(food).replace("4000417025005", "12ab").toByteArray()))
        assertNull(ShareFormat.decode(ByteArray(300_000) { ' '.code.toByte() }))
    }

    @Test fun openFoodFactsAnswersBecomeProducts() {
        val found = """{"code":"1","product":{"product_name":"Haselnusscreme","brands":"Acme, Other","serving_quantity":15,
            "nutriments":{"energy-kcal_100g":539,"proteins_100g":6.3,"carbohydrates_100g":57.5,"sugars_100g":56.3,"fat_100g":30.9,
            "saturated-fat_100g":10.6,"salt_100g":0.1075,"sodium_100g":0.043}},"status":1,"status_verbose":"product found"}"""
        val p = (OpenFoodFacts.parse("40000001", found, 5L) as Lookup.Found).product
        assertEquals("Haselnusscreme (Acme)", p.name)
        assertEquals(43.0, p.per100[Nutrient.SODIUM], 1e-9) // 0.1075 g salt
        assertEquals("g", p.unit); assertEquals(15.0, p.serving!!, 0.0)
        assertTrue(p.per100[Nutrient.FIBRE].isNaN())

        val drink = """{"product":{"product_name":"Cola Original","brands":"COLA SERVICES SA","serving_quantity":330,"serving_quantity_unit":"ml",
            "nutriments":{"energy-kj_100g":185,"proteins_100g":0,"carbohydrates_100g":10.9,"fat_100g":0}},"status":1}"""
        val cola = (OpenFoodFacts.parse("40000002", drink, 5L) as Lookup.Found).product
        assertEquals("ml", cola.unit)
        assertEquals("Cola Original", cola.name) // the brand is already in the name
        assertEquals(185 / 4.184, cola.per100[Nutrient.ENERGY], 1e-9)

        assertEquals(Lookup.Incomplete("Mystery bar"), OpenFoodFacts.parse("1", """{"product":{"product_name":"Mystery bar","nutriments":{}},"status":1}""", 0))
        assertEquals(Lookup.NotFound, OpenFoodFacts.parse("1", """{"code":"1","status":0,"status_verbose":"product not found"}""", 0))
        assertEquals(Lookup.Failed, OpenFoodFacts.parse("1", "<html>busy</html>", 0))
        assertTrue(OpenFoodFacts.isBarcode("4000417025005") && !OpenFoodFacts.isBarcode("12345") && !OpenFoodFacts.isBarcode("40004170250a5"))
    }

    @Test fun scanningPrefersYourOwnFoodsThenTheCacheThenTheInternet() = runBlocking {
        val day = 86_400_000L
        val cola = Product("40000002", "Cola", "ml", 330.0, food(42.0, 0.0, 0.0, 10.6), 0L)
        answers["40000002"] = Lookup.Found(cola)
        assertEquals(Scan.Found(cola.item()), store.scan("40000002", now = 1 * day))
        assertEquals(cola, log.product("40000002")) // kept on the phone
        assertEquals(Scan.Found(cola.item()), store.scan("40000002", now = 2 * day))
        assertEquals(1, lookedUp.size) // the second scan didn't go online

        // Older than 30 days: asked again, and the kept one still works when that fails.
        answers.remove("40000002")
        assertEquals(Scan.Found(cola.item()), store.scan("40000002", now = 40 * day))
        assertEquals(2, lookedUp.size)

        log.save(CustomFood(name = "My cola", unit = "ml", serving = null, per100 = food(40.0, 0.0, 0.0, 10.0), barcode = "40000002"))
        assertEquals("My cola", (store.scan("40000002") as Scan.Found).item.name)

        assertEquals(Scan.Offline("40000003"), store.scan("40000003"))
        answers["40000004"] = Lookup.Incomplete("Bar")
        assertEquals(Scan.Unknown("40000004", "Bar"), store.scan("40000004"))
    }

    @Test fun suggestionsShowPicksAroundNowAndTheLatest() = runBlocking {
        fun e(day: Int, minute: Int, food: String, grams: Double) = Entry(day = day, minute = minute, name = food, food = food, grams = grams, unit = "g", per100 = milk)
        log.insertEntries(listOf(
            e(100, 8 * 60, "usda:oats", 60.0), e(101, 8 * 60 + 30, "usda:oats", 70.0), e(102, 7 * 60, "usda:oats", 80.0),
            e(102, 7 * 60, "usda:coffee", 200.0), e(102, 19 * 60, "usda:pasta", 120.0), e(50, 8 * 60, "usda:old", 10.0),
        ))
        log.save(Entry.quick(102, 8 * 60, "Snack", Macros(100.0, 1.0, 1.0, 1.0)))
        log.save(Favourite("usda:pasta"))
        val s = store.suggestions(today = 102, nowMinute = 8 * 60 + 15)
        assertEquals(listOf("usda:oats", "usda:coffee"), s.picks.map { it.item.ref })
        assertEquals(80.0, s.picks.first().grams, 0.0) // the latest amount
        assertEquals(listOf("usda:pasta", "usda:coffee", "usda:oats"), s.latest.map { it.item.ref }) // newest first, once each
        assertFalse(s.latest.any { it.item.ref == "usda:old" || it.item.ref == Entry.QUICK }) // older than 30 days, quick adds
        assertEquals(listOf("usda:pasta"), s.favourites.map { it.item.ref })
    }

    @Test fun theTraySurvivesAsText() {
        val tray = listOf(
            TrayItem(FoodItem("bls:M", "Milch", Source.BLS, milk, "ml", 250.0), 500.0, Portion("bls:M", "glass", 250.0)),
            TrayItem(FoodItem("off:1", "Cola", Source.OFF, food(42.0, 0.0, 0.0, 10.6), "ml"), 330.0),
        )
        assertEquals(tray, TrayItem.decode(TrayItem.encode(tray)))
        assertEquals(emptyList<TrayItem>(), TrayItem.decode("nonsense"))
    }

    @Test fun favouritesComeFirstInSearch() = runBlocking {
        val plain = store.search("milch")
        val star = plain[12].ref
        log.save(Favourite(star))
        assertEquals(star, store.search("milch").first().ref)
    }

    @Test fun incompleteDaysAreKept() = runBlocking {
        log.save(IncompleteDay(20416))
        assertEquals(listOf(IncompleteDay(20416)), log.incompleteDays().first())
        log.delete(IncompleteDay(20416))
        assertTrue(log.incompleteDays().first().isEmpty())
    }

    /** 1.4: an AI photo's foods saved as a meal for meal prep, then logged as that one meal. */
    @Test fun foodsSavedAsAMealLogAsOneEntry() = runBlocking {
        val foods = listOf(TrayItem(FoodItem("bls:M", "Milch", Source.BLS, milk, "ml"), 300.0), TrayItem(FoodItem("bls:W", "Whey", Source.BLS, whey, "g"), 30.0))
        val kcal = 300 * 0.64 + 30 * 3.8
        val whole = store.saveRecipe("Shake", null, foods)
        assertEquals("Shake", whole.item.name)
        assertNull(whole.portion) // no servings: the whole dish
        assertEquals(330.0, whole.grams, 1e-9)
        assertEquals(kcal, whole.item.macros.kcal * whole.grams / 100, 1e-3)

        val batch = store.saveRecipe("Prep box", 4.0, foods) // the whole batch in the photo, four boxes
        assertEquals("serving", batch.portion!!.name)
        assertEquals(330.0 / 4, batch.grams, 1e-9)
        store.log(listOf(batch), 20416, 12 * 60)
        val e = log.allEntries().single()
        assertEquals(batch.item.ref, e.food)
        assertEquals(kcal / 4, Macros.of(e.per100.times(e.grams / 100)).kcal, 1e-3)
        assertTrue(e.parts!!.contains("Whey")) // it can still be split into its foods
        assertEquals(listOf("Shake", "Prep box"), log.allRecipes().map { it.name })
    }
}
