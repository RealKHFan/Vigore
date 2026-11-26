package io.github.realkhfan.vigore.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import io.github.realkhfan.vigore.BuildConfig
import java.io.File
import java.text.Normalizer

/** Something that can be logged: a BLS or USDA food, or one of your own. Values are per 100 g or 100 ml. */
data class FoodItem(
    val ref: String,
    val name: String,
    val source: Source,
    val per100: Nutrients,
    val unit: String = "g",
    val serving: Double? = null,
) {
    val macros get() = Macros.of(per100)
}

enum class Source(val label: String) { BLS("BLS"), USDA("USDA"), MINE("My food"), RECIPE("My recipe"), OFF("Open Food Facts") }

/** A search match before ranking: German and English names (one of them may be missing). */
class Candidate(val ref: String, val nameDe: String?, val nameEn: String?, val source: Source, val per100: Nutrients, val unit: String = "g", val serving: Double? = null)

/** The bundled read-only food database (BLS + USDA), built by tools/build_foods.py. */
class Foods(internal val db: SQLiteDatabase) {
    /** Up to [LIMIT] foods whose German or English name contains every word of [query], roughly best first. */
    fun search(query: String): List<Candidate> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        val where = words.joinToString(" AND ") { "k LIKE ?" }
        // Words are letters and digits only, so they can't carry LIKE wildcards.
        val args = words.map { "%$it%" } + words[0] + words[0]
        val sql = "SELECT ref, name_de, name_en, n FROM food WHERE $where " +
            "ORDER BY CASE WHEN instr(k, ?) = 1 OR instr(k, '|' || ?) > 0 THEN 0 ELSE 1 END, length(k) LIMIT $LIMIT"
        return db.rawQuery(sql, args.toTypedArray()).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val ref = c.getString(0)
                    val per100 = Nutrients.decode(c.getString(3)) ?: continue
                    add(Candidate(ref, c.getString(1), c.getString(2), if (ref.startsWith("bls:")) Source.BLS else Source.USDA, per100))
                }
            }
        }
    }

    /** One bundled food by its reference, under its German name if it has one. */
    fun get(ref: String): FoodItem? = db.rawQuery("SELECT name_de, name_en, n FROM food WHERE ref = ?", arrayOf(ref)).use { c ->
        if (!c.moveToFirst()) return null
        val per100 = Nutrients.decode(c.getString(2)) ?: return null
        FoodItem(ref, c.getString(0) ?: c.getString(1), if (ref.startsWith("bls:")) Source.BLS else Source.USDA, per100)
    }

    companion object {
        const val LIMIT = 400

        /** Lowercase letters and digits only: accents and umlauts stripped, ß as ss. Same as norm() in build_foods.py. */
        fun norm(text: String): String = spaced(text).replace(" ", "")

        /** Like [norm], with one space where words were separated. */
        fun spaced(text: String): String {
            val out = StringBuilder()
            for (ch in Normalizer.normalize(text.replace("ß", "ss").replace("ẞ", "ss"), Normalizer.Form.NFD).lowercase()) {
                when {
                    Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> {} // accents, umlaut dots
                    ch.isLetterOrDigit() -> out.append(ch)
                    out.isNotEmpty() && out.last() != ' ' -> out.append(' ')
                }
            }
            return out.trimEnd().toString()
        }

        /** The search words of [query], normalized. */
        fun words(query: String) = spaced(query).split(' ').filter { it.isNotEmpty() }.take(8)

        /**
         * Best first: favourites, then foods you've logged before (most often first), then your own foods and recipes, then names that start
         * with the first word, then names where a word starts with it, then shorter names. A BLS food shows its
         * German or English name, whichever the query matches (German when both do).
         */
        fun rank(query: String, candidates: List<Candidate>, uses: Map<String, Int>, favourites: Set<String> = emptySet(), max: Int = 60): List<FoodItem> {
            val words = words(query)
            if (words.isEmpty()) return emptyList()
            val ranked = candidates.mapNotNull { c ->
                val de = c.nameDe?.let { quality(it, words) }
                val en = c.nameEn?.let { quality(it, words) }
                val (name, q) = when {
                    de != null && (en == null || de <= en) -> c.nameDe to de
                    en != null -> c.nameEn!! to en
                    else -> return@mapNotNull null
                }
                Triple(FoodItem(c.ref, name, c.source, c.per100, c.unit, c.serving), q, uses[c.ref] ?: 0)
            }
            return ranked.sortedWith(
                compareByDescending<Triple<FoodItem, Int, Int>> { it.first.ref in favourites }
                    .thenByDescending { it.third }
                    .thenBy { if (it.first.source == Source.MINE || it.first.source == Source.RECIPE) 0 else 1 }
                    .thenBy { it.second }
                    .thenBy { it.first.name.length },
            ).take(max).map { it.first }
        }

        /**
         * Null if [name] doesn't contain every word; else 0 starts with the first word, 1 a word starts with it, 2 contains
         * it. Spaces are ignored after a word start, so "haferflocken" starts "Hafer Flocken".
         */
        private fun quality(name: String, words: List<String>): Int? {
            val s = spaced(name)
            val compact = s.replace(" ", "")
            if (words.any { it !in compact }) return null
            val starts = s.indices.filter { it == 0 || s[it - 1] == ' ' }.map { s.substring(it).replace(" ", "") }
            return when {
                compact.startsWith(words[0]) -> 0
                starts.any { it.startsWith(words[0]) } -> 1
                else -> 2
            }
        }

        /** Copies the bundled database out of the APK once per app version and opens it read-only. */
        fun open(context: Context): Foods {
            val file = context.getDatabasePath("foods-${BuildConfig.VERSION_CODE}.db")
            if (!file.exists()) {
                file.parentFile?.mkdirs()
                val tmp = File(file.path + ".tmp")
                context.assets.open("foods.db").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                check(tmp.renameTo(file)) { "can't place the food database" }
                file.parentFile?.listFiles { f -> f.name.startsWith("foods-") && f != file }?.forEach { it.delete() }
            }
            return Foods(SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS))
        }
    }
}
