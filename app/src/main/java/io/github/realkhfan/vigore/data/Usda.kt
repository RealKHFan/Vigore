package io.github.realkhfan.vigore.data

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The answer of an online USDA search. */
sealed interface UsdaSearch {
    data class Found(val foods: List<FoodItem>) : UsdaSearch
    data object BadKey : UsdaSearch
    data object Failed : UsdaSearch
}

/**
 * The online USDA FoodData Central search (decided 2026-11-20: when nothing is found on the phone), for the
 * branded and survey foods that aren't built in. It needs your own free api.data.gov key, kept in this phone's
 * settings only (not in the backup). USDA sees the search words, the key and your IP. Data: public domain (CC0).
 */
object Usda {
    private const val SEARCH = "https://api.nal.usda.gov/fdc/v1/foods/search"
    private const val LIMIT = 4_000_000

    // FoodData Central nutrient ids per Vigore nutrient, first one present wins; as tools/build_foods.py.
    private val IDS = mapOf(
        Nutrient.ENERGY to listOf(1008, 2048, 2047), Nutrient.PROTEIN to listOf(1003), Nutrient.SUGARS to listOf(2000, 1063),
        Nutrient.FIBRE to listOf(1079, 2033), Nutrient.FAT to listOf(1004, 1085), Nutrient.SATURATED to listOf(1258),
        Nutrient.MONOUNSATURATED to listOf(1292), Nutrient.POLYUNSATURATED to listOf(1293), Nutrient.CHOLESTEROL to listOf(1253),
        Nutrient.ALCOHOL to listOf(1018), Nutrient.SODIUM to listOf(1093), Nutrient.POTASSIUM to listOf(1092),
        Nutrient.CALCIUM to listOf(1087), Nutrient.MAGNESIUM to listOf(1090), Nutrient.PHOSPHORUS to listOf(1091),
        Nutrient.IRON to listOf(1089), Nutrient.ZINC to listOf(1095), Nutrient.IODINE to listOf(1100), Nutrient.COPPER to listOf(1098),
        Nutrient.MANGANESE to listOf(1101), Nutrient.SELENIUM to listOf(1103), Nutrient.VITAMIN_A to listOf(1106),
        Nutrient.VITAMIN_D to listOf(1114), Nutrient.VITAMIN_E to listOf(1109), Nutrient.VITAMIN_K to listOf(1185),
        Nutrient.THIAMIN to listOf(1165), Nutrient.RIBOFLAVIN to listOf(1166), Nutrient.NIACIN to listOf(1167),
        Nutrient.PANTOTHENIC_ACID to listOf(1170), Nutrient.VITAMIN_B6 to listOf(1175), Nutrient.BIOTIN to listOf(1176),
        Nutrient.FOLATE to listOf(1190), Nutrient.VITAMIN_B12 to listOf(1178), Nutrient.VITAMIN_C to listOf(1162),
    )
    private const val CARBS_BY_DIFFERENCE = 1005 // includes fibre
    private const val CARBS_BY_SUMMATION = 1050

    fun search(query: String, key: String): UsdaSearch {
        // Only letters, digits and spaces, as for Open Food Facts.
        val words = query.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]+"), " ").trim()
        if (words.isEmpty()) return UsdaSearch.Found(emptyList())
        val body = JSONObject().put("query", words).put("dataType", JSONArray(listOf("Branded", "Survey (FNDDS)"))).put("pageSize", 30)
        val (status, answer) = post(SEARCH, key, body.toString()) ?: return UsdaSearch.Failed
        return when (status) {
            200 -> parse(answer)?.let { UsdaSearch.Found(it) } ?: UsdaSearch.Failed
            401, 403 -> UsdaSearch.BadKey // api.data.gov: missing, wrong or disabled key
            else -> UsdaSearch.Failed
        }
    }

    // The key goes in a header, not the address, so it never ends up in a URL.
    private fun post(url: String, key: String, json: String): Pair<Int, String>? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.instanceFollowRedirects = false
        c.setRequestProperty("X-Api-Key", key)
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", OpenFoodFacts.USER_AGENT)
        c.connectTimeout = 8_000
        c.readTimeout = 15_000
        try {
            c.outputStream.use { it.write(json.toByteArray()) }
            val status = c.responseCode
            val body = (if (status < 400) c.inputStream else c.errorStream)?.use { Backup.readLimited(it, LIMIT) }
            status to (body?.toString(Charsets.UTF_8) ?: "")
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) { // INTERNET permission missing
        null
    }

    /**
     * Foods from a search answer, values per 100 g (per 100 ml for drinks); carbs the EU way (by difference minus
     * fibre), as the built-in USDA foods. Foods without energy, protein, carbs and fat, or with impossible values, are
     * left out. Null if the answer isn't a search result.
     */
    fun parse(json: String): List<FoodItem>? = try {
        val foods = JSONObject(json).getJSONArray("foods")
        List(foods.length()) { foods.getJSONObject(it) }.mapNotNull { f ->
            val id = f.optLong("fdcId").takeIf { it > 0 } ?: return@mapNotNull null
            // A value past what a backup accepts would make the backup unrestorable once logged: it counts as unknown.
            val amounts = f.optJSONArray("foodNutrients")?.let { a ->
                List(a.length()) { a.getJSONObject(it) }.mapNotNull { n -> n.optDouble("value").takeIf { it.isFinite() && it in 0.0..Nutrients.MAX }?.let { n.optInt("nutrientId") to it } }.toMap()
            }.orEmpty()
            fun first(ids: List<Int>) = ids.firstNotNullOfOrNull { amounts[it] }
            val values = IDS.mapValues { (_, ids) -> first(ids) }.toMutableMap()
            val fibre = values[Nutrient.FIBRE] ?: 0.0
            values[Nutrient.CARBS] = amounts[CARBS_BY_DIFFERENCE]?.let { maxOf(0.0, it - fibre) } ?: amounts[CARBS_BY_SUMMATION]
            val kcal = values[Nutrient.ENERGY]
            val macros = listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT).map { values[it] }
            if (kcal == null || macros.any { it == null } || kcal > 950 || macros.any { it!! > 100 } || macros.sumOf { it!! } + fibre > 110) return@mapNotNull null
            val description = f.optString("description").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            // Branded names often come in capitals: "CHEDDAR CHEESE".
            val name = if (description == description.uppercase()) description.lowercase().replaceFirstChar { it.uppercase() } else description
            val brand = f.optString("brandName").ifBlank { f.optString("brandOwner") }.trim().let { b -> if (b == b.uppercase()) b.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else b }
            val unit = f.optString("servingSizeUnit").lowercase().let { if (it == "ml" || it == "mlt") "ml" else "g" }
            val serving = f.optDouble("servingSize").takeIf { it.isFinite() && it > 0 && it <= Nutrients.MAX && f.optString("servingSizeUnit").lowercase() in setOf("g", "grm", "ml", "mlt") }
            FoodItem("usda:$id", OpenFoodFacts.fullName(name.take(120), brand), Source.USDA, Nutrients.of(*values.mapNotNull { (k, v) -> v?.let { k to it } }.toTypedArray()), unit, serving)
        }.distinctBy { it.ref }
    } catch (e: Exception) { // not JSON
        null
    }
}

/** The api.data.gov key for the online USDA search, kept on this phone only. */
class UsdaSettings(private val prefs: SharedPreferences?) {
    var key by mutableStateOf(prefs?.getString("key", null))
        private set

    fun save(new: String?) {
        key = new?.trim()?.takeIf { it.isNotEmpty() }
        prefs?.edit { if (key == null) remove("key") else putString("key", key) }
    }
}
