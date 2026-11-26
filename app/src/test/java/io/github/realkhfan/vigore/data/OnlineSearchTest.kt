package io.github.realkhfan.vigore.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 0.3: Open Food Facts name search answers, and a fixed product taking the original's place. */
@RunWith(RobolectricTestRunner::class)
class OnlineSearchTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private val photos = Photos(context.filesDir.resolve("photos"))
    private val store = Store(db, { Foods.open(context) }, CoachStore(null), null, photos, lookup = { Lookup.Failed })

    @After fun close() = db.close()

    private val skyr = Nutrients.of(Nutrient.ENERGY to 63.0, Nutrient.PROTEIN to 11.0, Nutrient.FAT to 0.2, Nutrient.CARBS to 4.0)

    @Test fun searchAnswersBecomeHits() {
        val json = """{"hits":[
            {"code":"4337185761638","product_name":"Skyr natur","product_name_de":"Skyr natur","brands":["xx:k-classic"]},
            {"code":"25814866","product_name":"Skyr","brands":["xx:Elite","xx:penny"]},
            {"code":"25814866","product_name":"Skyr again"},
            {"code":"","product_name":"No barcode"},
            {"code":"4016241050083","brands":["xx:arla"]},
            {"code":"012345678905","product_name_en":"Icelandic skyr","brands":"Siggi's, Other"},
            {"code":"4000000000001","product_name":"Arla Skyr","brands":["xx:arla"]}
          ],"count":5,"page":1}"""
        assertEquals(
            listOf(
                Hit("4337185761638", "Skyr natur (K-classic)"), Hit("25814866", "Skyr (Elite)"),
                Hit("0012345678905", "Icelandic skyr (Siggi's)"), Hit("4000000000001", "Arla Skyr"),
            ),
            OpenFoodFacts.parseSearch(json),
        )
        assertNull(OpenFoodFacts.parseSearch("""{"errors":[{"title":"QueryCheckError"}]}"""))
        assertNull(OpenFoodFacts.parseSearch("<html>busy</html>"))
    }

    @Test fun aFixedProductIsYourFoodFromThenOn() = runBlocking {
        val code = "4337185761638"
        val today = 20_000
        log.save(Product(code, "Skyr natur (K-classic)", "g", 150.0, skyr, 0L))
        log.insertEntries(listOf(Entry(day = today - 1, minute = 480, name = "Skyr natur (K-classic)", food = "off:$code", grams = 150.0, unit = "g", per100 = skyr)))
        assertEquals(listOf("off:$code"), store.search("skyr natur").filter { it.name.contains("K-classic") }.map { it.ref })

        val id = log.save(CustomFood(name = "Skyr natur (K-classic)", unit = "g", serving = 150.0, per100 = skyr.with(Nutrient.PROTEIN to 11.5), barcode = code))
        log.insertEntries(listOf(Entry(day = today, minute = 480, name = "Skyr natur (K-classic)", food = "custom:$id", grams = 150.0, unit = "g", per100 = skyr)))

        // Search shows your copy, not the original as well.
        assertEquals(listOf("custom:$id"), store.search("skyr natur").filter { it.name.contains("K-classic") }.map { it.ref })
        // Entries of the original suggest your copy, and both entries make one suggestion.
        val latest = store.suggestions(today, 480).latest
        assertEquals(listOf("custom:$id"), latest.map { it.item.ref })
        assertEquals(11.5, latest.single().item.per100[Nutrient.PROTEIN], 0.0)
    }
}
