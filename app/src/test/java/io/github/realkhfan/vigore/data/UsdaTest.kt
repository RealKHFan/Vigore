package io.github.realkhfan.vigore.data

import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 1.1: the online USDA search's answers, the key, and foods kept from it. */
@RunWith(RobolectricTestRunner::class)
class UsdaTest {
    // The shape of FoodData Central's documented /v1/foods/search answer.
    private val answer = """
        {"totalHits": 3, "currentPage": 1, "foods": [
          {"fdcId": 1097512, "description": "CHEDDAR CHEESE", "dataType": "Branded", "brandOwner": "KRAFT HEINZ", "servingSize": 28.0, "servingSizeUnit": "g",
           "foodNutrients": [
             {"nutrientId": 1003, "nutrientNumber": "203", "unitName": "G", "value": 25.0},
             {"nutrientId": 1004, "nutrientNumber": "204", "unitName": "G", "value": 32.1},
             {"nutrientId": 1005, "nutrientNumber": "205", "unitName": "G", "value": 3.57},
             {"nutrientId": 1079, "nutrientNumber": "291", "unitName": "G", "value": 0.0},
             {"nutrientId": 1008, "nutrientNumber": "208", "unitName": "KCAL", "value": 393},
             {"nutrientId": 1093, "nutrientNumber": "307", "unitName": "MG", "value": 643}]},
          {"fdcId": 2005, "description": "Oat milk, Barista", "dataType": "Branded", "brandName": "Oatly", "servingSize": 240, "servingSizeUnit": "MLT",
           "foodNutrients": [
             {"nutrientId": 1003, "value": 0.8}, {"nutrientId": 1004, "value": 3.0}, {"nutrientId": 1005, "value": 7.1},
             {"nutrientId": 1079, "value": 0.8}, {"nutrientId": 1008, "value": 59}, {"nutrientId": 1162, "value": 250000}]},
          {"fdcId": 77, "description": "Mystery bar", "dataType": "Branded", "foodNutrients": [{"nutrientId": 1008, "value": 400}]}
        ]}
    """.trimIndent()

    @Test fun answersBecomeFoods() {
        val foods = Usda.parse(answer)!!
        assertEquals(listOf("usda:1097512", "usda:2005"), foods.map { it.ref }) // the one without macros is left out
        val cheese = foods[0]
        assertEquals("Cheddar cheese (Kraft Heinz)", cheese.name)
        assertEquals(Source.USDA, cheese.source)
        assertEquals("g", cheese.unit)
        assertEquals(28.0, cheese.serving!!, 0.0)
        assertEquals(Macros(393.0, 25.0, 32.1, 3.57), cheese.macros)
        assertEquals(643.0, cheese.per100[Nutrient.SODIUM], 0.0)
        val oat = foods[1]
        assertEquals("Oat milk, Barista (Oatly)", oat.name)
        assertEquals("ml", oat.unit)
        assertEquals(6.3, oat.per100[Nutrient.CARBS], 1e-9) // EU carbs: by difference minus fibre
        assertTrue(oat.per100[Nutrient.VITAMIN_C].isNaN()) // a data error past what a backup takes counts as unknown
        assertNotNull(Nutrients.decode(oat.per100.encode()))
        assertNull(Usda.parse("<html>busy</html>"))
        assertEquals(emptyList<FoodItem>(), Usda.parse("""{"foods": []}"""))
    }

    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val asked = mutableListOf<Pair<String, String>>()
    private val store = Store(
        db, { Foods.open(context) }, CoachStore(null), null, Photos(kotlin.io.path.createTempDirectory().toFile()), io = Dispatchers.Unconfined,
        usda = UsdaSettings(null), usdaSearch = { q, key -> asked += q to key; UsdaSearch.Found(Usda.parse(answer)!!) },
    )

    @After fun close() = db.close()

    @Test fun withoutAKeyNothingIsSent() = runBlocking {
        assertEquals(UsdaSearch.BadKey, store.searchUsda("cheddar"))
        assertTrue(asked.isEmpty())
        store.usda.save("  my-key ")
        assertEquals("my-key", store.usda.key)
        val found = store.searchUsda("cheddar") as UsdaSearch.Found
        assertEquals(listOf("cheddar" to "my-key"), asked)
        // Opened once, it's found on the phone afterwards; built-in USDA foods aren't copied.
        store.keep(found.foods[0])
        store.keep(Foods.open(context).get("usda:173414") ?: found.foods[1].copy(ref = "bls:X"))
        assertEquals(listOf(1097512L), db.log().allUsdaFoods().map { it.id })
        assertEquals("Cheddar cheese (Kraft Heinz)", store.search("cheddar kraft").first().name)
        store.usda.save("")
        assertNull(store.usda.key)
    }
}
