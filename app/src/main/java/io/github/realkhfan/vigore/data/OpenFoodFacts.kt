package io.github.realkhfan.vigore.data

import io.github.realkhfan.vigore.BuildConfig
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What a barcode lookup found. */
sealed interface Lookup {
    data class Found(val product: Product) : Lookup

    /** Open Food Facts knows the product but not its calories and macros; you can enter them from the label. */
    data class Incomplete(val name: String?) : Lookup
    data object NotFound : Lookup

    /** No answer: no connection, Network turned off for Vigore, or Open Food Facts busy. */
    data object Failed : Lookup
}

/** A product found by name; its values come from a barcode lookup when it's opened. */
data class Hit(val code: String, val name: String)

/**
 * Product lookups by barcode (API v2) and by name (Search-a-licious). They send only the barcode or the search words
 * and a User-Agent naming the app; Open Food Facts sees your IP. Product reads are limited to 15 per minute and
 * searches to 10 per minute per IP, so a name search only runs when you ask for it.
 */
object OpenFoodFacts {
    private const val FIELDS = "code,product_name,product_name_de,product_name_en,generic_name,brands,nutriments,serving_quantity,serving_quantity_unit,product_quantity_unit"
    private const val SEARCH_FIELDS = "code,product_name,product_name_de,product_name_en,generic_name,brands"
    private const val LIMIT = 1024 * 1024
    val USER_AGENT = "Vigore/${BuildConfig.VERSION_NAME} (https://github.com/RealKHFan/Vigore)"

    /** EAN-8, UPC-A (12), EAN-13 and GTIN-14 are digits only. */
    fun isBarcode(text: String) = text.length in 8..14 && text.all { it in '0'..'9' }

    /** A 12-digit UPC-A as the 13-digit EAN it also is, so the same product is one code everywhere. */
    fun normalize(code: String) = if (code.length == 12) "0$code" else code

    fun fetch(code: String, now: Long = System.currentTimeMillis()): Lookup {
        if (!isBarcode(code)) return Lookup.NotFound
        // An unknown barcode is HTTP 404 with a JSON body saying status 0.
        val (status, body) = get("https://world.openfoodfacts.org/api/v2/product/$code?fields=$FIELDS") ?: return Lookup.Failed
        return if (status == 200 || status == 404) parse(code, body, now) else Lookup.Failed
    }

    /** Products sold in Germany whose name matches [query], or from anywhere if none are; null if there's no answer. */
    fun search(query: String): List<Hit>? {
        // Only letters, digits and spaces, so nothing is read as search syntax ("AND", quotes, colons).
        val words = query.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]+"), " ").trim()
        if (words.isEmpty()) return emptyList()
        fun find(q: String): List<Hit>? {
            val (status, body) = get("https://search.openfoodfacts.org/search?q=${URLEncoder.encode(q, "UTF-8")}&langs=de,en&page_size=30&fields=$SEARCH_FIELDS") ?: return null
            return if (status == 200) parseSearch(body) else null
        }
        val germany = find("$words countries:\"en:germany\"") ?: return null
        return germany.ifEmpty { find(words) }
    }

    /** The status and body of a GET, or null when there's no answer: offline, Network off for Vigore, timeout, TLS failure. */
    private fun get(url: String): Pair<Int, String>? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", USER_AGENT)
        c.connectTimeout = 8_000
        c.readTimeout = 10_000
        try {
            val status = c.responseCode
            val body = (if (status < 400) c.inputStream else c.errorStream)?.use { Backup.readLimited(it, LIMIT) }
            body?.let { status to it.toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) { // INTERNET permission missing
        null
    }

    /** Search hits with a barcode and a name, without repeats; null if the answer isn't a search result. */
    fun parseSearch(json: String): List<Hit>? = try {
        val hits = JSONObject(json).getJSONArray("hits")
        List(hits.length()) { hits.getJSONObject(it) }.mapNotNull { p ->
            val code = normalize(p.optString("code"))
            // Brands come as tags: "xx:k-classic".
            val brand = (p.optJSONArray("brands")?.optString(0) ?: p.optString("brands").split(',').first()).substringAfter(':').trim().replaceFirstChar { it.uppercase() }
            val name = listOf("product_name_de", "product_name", "product_name_en", "generic_name").map { p.optString(it).trim() }.firstOrNull { it.isNotEmpty() }
            if (isBarcode(code) && name != null) Hit(code, fullName(name.take(120), brand)) else null
        }.distinctBy { it.code }
    } catch (e: Exception) { // not a search answer
        null
    }

    /** "Skyr (Arla)"; a name that already starts with the brand ("Coca-Cola Original") keeps it once. */
    private fun fullName(name: String, brand: String) =
        if (brand.isEmpty() || name.contains(brand.split(' ').first(), ignoreCase = true)) name else "$name ($brand)".take(BackupFormat.NAME)

    /** Turns an API answer into a product. Values per 100 g (per 100 ml for drinks); carbs as the label gives them. */
    fun parse(code: String, json: String, now: Long): Lookup = try {
        val o = JSONObject(json)
        val p = o.optJSONObject("product")
        if (o.optInt("status") != 1 || p == null) {
            Lookup.NotFound
        } else {
            val name = listOf("product_name", "product_name_de", "product_name_en", "generic_name")
                .map { p.optString(it).trim() }.firstOrNull { it.isNotEmpty() }?.take(120)
            // "Coca-Cola Original" needs no "(COCA-COLA SERVICES SA/NV)".
            val full = name?.let { fullName(it, p.optString("brands").split(',').first().trim()) }
            val n = p.optJSONObject("nutriments") ?: JSONObject()
            fun g(key: String) = if (n.has("${key}_100g") && !n.isNull("${key}_100g")) n.optDouble("${key}_100g").takeIf { it.isFinite() && it >= 0 } else null
            val kcal = g("energy-kcal") ?: g("energy-kj")?.div(4.184) ?: g("energy")?.div(4.184) // energy_100g is in kJ
            val protein = g("proteins")
            val carbs = g("carbohydrates")
            val fat = g("fat")
            val sodium = g("salt")?.times(400) ?: g("sodium")?.times(1000) // salt in g -> sodium in mg
            val per100 = Nutrients.of(
                Nutrient.ENERGY to (kcal ?: Double.NaN), Nutrient.PROTEIN to (protein ?: Double.NaN), Nutrient.CARBS to (carbs ?: Double.NaN),
                Nutrient.FAT to (fat ?: Double.NaN), Nutrient.SUGARS to (g("sugars") ?: Double.NaN), Nutrient.FIBRE to (g("fiber") ?: Double.NaN),
                Nutrient.SATURATED to (g("saturated-fat") ?: Double.NaN), Nutrient.SODIUM to (sodium ?: Double.NaN),
            )
            val macros = listOfNotNull(protein, carbs, fat, g("fiber"))
            val sane = kcal != null && protein != null && carbs != null && fat != null && kcal <= 950 && macros.all { it <= 100 } && macros.sum() <= 110
            if (full == null || !sane) {
                Lookup.Incomplete(full)
            } else {
                val ml = p.optString("serving_quantity_unit") == "ml" || p.optString("product_quantity_unit") == "ml"
                val serving = p.optDouble("serving_quantity").takeIf { it.isFinite() && it > 0 && it <= Nutrients.MAX }
                Lookup.Found(Product(code, full, if (ml) "ml" else "g", serving, per100, now))
            }
        }
    } catch (e: Exception) { // not JSON: treat as no answer
        Lookup.Failed
    }
}
