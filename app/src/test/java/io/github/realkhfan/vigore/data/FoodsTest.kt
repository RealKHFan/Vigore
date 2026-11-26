package io.github.realkhfan.vigore.data

import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Search over the real bundled database (app/src/main/assets/foods.db). */
@RunWith(RobolectricTestRunner::class)
class FoodsTest {
    private val foods = Foods.open(RuntimeEnvironment.getApplication())
    private val db = foods.db

    @After fun close() = db.close()

    private fun search(q: String, uses: Map<String, Int> = emptyMap(), mine: List<Candidate> = emptyList()) = Foods.rank(q, mine + foods.search(q), uses)

    @Test fun normalizationMatchesTheBuildScript() {
        // Outputs of norm() in tools/build_foods.py for the same strings.
        mapOf(
            "Käse, Gouda 45 % Fett" to "kasegouda45fett", "Hafer Flocken" to "haferflocken", "Crème fraîche" to "cremefraiche",
            "Weißbrot" to "weissbrot", "Ærøskøbing" to "ærøskøbing", "Müsli (Früchte)" to "muslifruchte", "½ Liter" to "liter",
            "Ölsardinen in Öl" to "olsardineninol", "straße" to "strasse",
        ).forEach { (text, expected) -> assertEquals(text, expected, Foods.norm(text)) }
    }

    @Test fun nutrientOrderMatchesTheDatabase() {
        val order = db.rawQuery("SELECT value FROM meta WHERE key = 'nutrients'", null).use { it.moveToFirst(); it.getString(0) }
        assertEquals(order, Nutrient.entries.joinToString(",") { it.key })
    }

    @Test fun holdsBlsAndUsda() {
        val count = { src: String -> db.rawQuery("SELECT count(*) FROM food WHERE ref LIKE ?", arrayOf("$src:%")).use { it.moveToFirst(); it.getInt(0) } }
        assertEquals(7140, count("bls"))
        assertTrue(count("usda") > 8000)
    }

    @Test fun germanCompoundWordsFindSplitNames() {
        val first = search("Haferflocken").first()
        assertEquals("Hafer Flocken", first.name)
        assertEquals(Source.BLS, first.source)
        assertEquals(348.0, first.per100[Nutrient.ENERGY], 0.0)
    }

    @Test fun usdaCarbsLeaveOutFibre() {
        // SR Legacy "Oats": carbohydrate by difference 66.27 g includes 10.6 g fibre; EU-style that's 55.67 g.
        val oats = foods.search("oats includes foods").first { it.ref == "usda:169705" }.per100
        assertEquals(55.67, oats[Nutrient.CARBS], 1e-9)
        assertEquals(10.6, oats[Nutrient.FIBRE], 1e-9)
    }

    @Test fun umlautsAreOptional() {
        assertEquals(search("Käse").map { it.ref }, search("kase").map { it.ref })
        assertTrue(search("kase").isNotEmpty())
    }

    @Test fun englishQueriesShowEnglishNames() {
        val hits = search("oat flakes")
        assertEquals("Oat flakes", hits.first().name)
        assertTrue(search("egg whole raw").any { it.source == Source.USDA && it.name.startsWith("Egg, whole, raw") })
    }

    @Test fun everyWordMustMatch() {
        assertTrue(search("vollmilch 3,5").all { Foods.norm(it.name).let { n -> "vollmilch" in n && "3" in n && "5" in n } })
        assertTrue(search("zzqx").isEmpty())
        assertTrue(search("  ,. ").isEmpty())
    }

    @Test fun historyAndOwnFoodsComeFirst() {
        val plain = search("milch")
        val logged = plain[10].ref
        assertEquals(logged, search("milch", mapOf(logged to 3)).first().ref)
        val shake = Candidate("custom:1", null, "Milch Shake", Source.MINE, Nutrients.of(Nutrient.ENERGY to 70.0))
        assertEquals("custom:1", search("milch", mine = listOf(shake)).first().ref)
        assertEquals(logged, search("milch", mapOf(logged to 1), listOf(shake)).first().ref)
    }

    @Test fun startsOfNamesRankAboveMiddles() {
        val hits = search("apfel")
        assertTrue(hits.take(5).joinToString { it.name }, hits.take(5).all { Foods.spaced(it.name).startsWith("apfel") })
    }
}
