package io.github.realkhfan.vigore.data

import java.text.Normalizer

/** What a photo of a nutrition table gave: values per 100 g or 100 ml (sodium in mg), and whether it's per 100 ml. */
data class LabelValues(val values: Map<Nutrient, Double>, val perMl: Boolean)

/**
 * Reads an EU nutrition table (German or English) from OCR text. EU labels must give the per-100 column first,
 * so the first number after a field's name is the one taken. Anything that doesn't look right is left out,
 * and the form shows what's missing.
 */
object Label {
    private const val SALT = "salt"
    private const val SODIUM = "sodium"
    private const val SKIP = "skip"

    /** Most specific first: "gesättigte Fettsäuren" must not count as fat, "ungesättigte" not as saturates. */
    private val KEYWORDS = listOf(
        SKIP to listOf("ungesatt", "unsaturat", "mehrwertig", "polyol", "starke", "starch"),
        Nutrient.SATURATED.name to listOf("gesatt", "saturat", "fettsaur"),
        Nutrient.SUGARS.name to listOf("zucker", "sugar"),
        Nutrient.FIBRE.name to listOf("ballast", "fibre", "fiber"),
        Nutrient.CARBS.name to listOf("kohlenhyd", "kohlehyd", "carbohyd"),
        Nutrient.PROTEIN.name to listOf("eiweis", "eiweib", "protein"),
        SALT to listOf("salz", "salt"),
        SODIUM to listOf("natrium", "sodium"),
        Nutrient.FAT.name to listOf("fett", "fat"),
        Nutrient.ENERGY.name to listOf("energ", "brennwert"),
    )

    private data class Hit(val field: String, val start: Int, val end: Int)
    private data class Token(val text: String, val value: Double, val unit: String, val below: Boolean, val end: Int)

    // A number, maybe "<" before it, maybe a unit after it; not the 12 of "B12".
    private val NUMBER = Regex("""(?<![a-z0-9.,])(<\s*)?(\d+(?:[.,]\d+)?)\s*(kcal|kj|mg|ml|g|%)?""")
    // OCR reads 0 as o and 1 as l, i or | next to digits.
    private val DIGIT_LEFT = Regex("""(?<![a-z])[oil|](?=[.,]?\d)""")
    private val DIGIT_RIGHT = Regex("""(?<=\d)[oil|](?![a-z])""")
    private val PER_ML = Regex("""100\s*ml""")
    private val STARTS_WITH_NUMBER = Regex("""^\W*[<\d]""")

    fun parse(text: String): LabelValues {
        val lines = text.lines().map(::clean).filter { it.isNotBlank() }
        val found = mutableMapOf<String, Double>()
        var pending: String? = null // a field whose number may be on the next line
        for ((i, line) in lines.withIndex()) {
            val hits = hits(line)
            val before = pending
            pending = null
            if (hits.isEmpty()) {
                if (before != null && continues(lines[i - 1], line)) take(before, line, null, found)
                continue
            }
            // Only a table row ("davon Zucker", "Fett / Fat") may have its number on the next line, not an ingredient list.
            val row = hits.distinctBy { it.field }.size == 1 && line.substring(0, hits[0].start).split(' ').count { it.isNotBlank() } <= 2
            var previous = before
            for ((j, h) in hits.withIndex()) {
                // "Fettsäuren" after "ungesättigte" (on this line or the one before) is not saturates.
                val field = if (h.field == Nutrient.SATURATED.name && line.startsWith("fettsaur", h.start) && previous == SKIP) SKIP else h.field
                val segment = line.substring(h.end, hits.getOrNull(j + 1)?.start ?: line.length)
                val last = j == hits.lastIndex && row
                val next = lines.getOrNull(i + 1)?.takeIf { last && continues(line, it) }
                if (!take(field, segment, next, found) && last) pending = field
                previous = field
            }
            if (previous == SKIP) pending = SKIP
        }
        // The word "Energie" can be lost; the first kcal (or kJ) value is then the energy per 100.
        if (Nutrient.ENERGY.name !in found) energy(lines.joinToString(" "))?.let { found[Nutrient.ENERGY.name] = it }

        val values = mutableMapOf<Nutrient, Double>()
        for ((k, v) in found) Nutrient.entries.firstOrNull { it.name == k }?.let { values[it] = v }
        (found[SALT]?.takeIf { it <= 100 }?.times(400) ?: found[SODIUM]?.takeIf { it <= 40 }?.times(1000))?.let { values[Nutrient.SODIUM] = it } // in mg
        values[Nutrient.ENERGY]?.let { if (it > 950) values.remove(Nutrient.ENERGY) }
        for (n in listOf(Nutrient.FAT, Nutrient.SATURATED, Nutrient.CARBS, Nutrient.SUGARS, Nutrient.FIBRE, Nutrient.PROTEIN)) values[n]?.let { if (it > 100) values.remove(n) }
        if ((values[Nutrient.SATURATED] ?: 0.0) > (values[Nutrient.FAT] ?: Double.MAX_VALUE)) values.remove(Nutrient.SATURATED)
        if ((values[Nutrient.SUGARS] ?: 0.0) > (values[Nutrient.CARBS] ?: Double.MAX_VALUE)) values.remove(Nutrient.SUGARS)
        return LabelValues(values, lines.any { PER_ML.containsMatchIn(it) })
    }

    /** Lower case without accents (ä → a, ß → ss), OCR's o/l for 0/1 next to digits fixed. */
    private fun clean(line: String): String {
        val plain = Normalizer.normalize(line.lowercase().replace("ß", "ss"), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        val left = DIGIT_LEFT.replace(plain) { if (it.value == "o") "0" else "1" }
        return DIGIT_RIGHT.replace(left) { if (it.value == "o") "0" else "1" }
    }

    /** The field names on a line, left to right; a more specific word hides the general one inside it. */
    private fun hits(line: String): List<Hit> {
        val taken = BooleanArray(line.length)
        val hits = mutableListOf<Hit>()
        for ((field, words) in KEYWORDS) for (w in words) {
            var at = line.indexOf(w)
            while (at >= 0) {
                if ((at until at + w.length).none { taken[it] }) {
                    // The rest of the word belongs to the keyword ("Kohlenhydrate", "gesättigte").
                    var end = at + w.length
                    while (end < line.length && line[end].isLetter()) end++
                    for (k in at until end) taken[k] = true
                    hits += Hit(field, at, end)
                }
                at = line.indexOf(w, at + w.length)
            }
        }
        return hits.sortedBy { it.start }
    }

    /**
     * Whether [next] holds the values of a field named at the end of [line]: it names no field, and it starts with a
     * number or [line] ends in "/" (the name goes on in another language). Not "Thiamin 0,42 mg" under "Salz og og".
     */
    private fun continues(line: String, next: String?) =
        next != null && hits(next).isEmpty() && (STARTS_WITH_NUMBER.containsMatchIn(next) || line.trimEnd(' ', ':', '|', '.').endsWith('/'))

    /**
     * Reads [field]'s value from [segment], or from [next] (a line that [continues] it) if [segment] has none. Energy
     * reads both, so "Brennwert 1.520 kJ" with "361 kcal" below gives the label's kcal rather than kJ ÷ 4.184.
     */
    private fun take(field: String, segment: String, next: String?, found: MutableMap<String, Double>): Boolean {
        if (field == SKIP) return tokens(segment).isNotEmpty()
        val free = next
        // The bar keeps a unit ending one line from being read as the unit of the next line's first number.
        val value = if (field == Nutrient.ENERGY.name) energy("$segment | ${free ?: ""}") else grams(tokens(segment), field == SODIUM) ?: free?.let { grams(tokens(it), field == SODIUM) }
        if (value != null && field !in found) found[field] = value
        return value != null
    }

    private fun tokens(text: String) = NUMBER.findAll(text).map { m ->
        val raw = m.groupValues[2]
        val unit = m.groupValues[3]
        // "1.046 kJ" is a thousands dot.
        val thousands = unit in setOf("kj", "kcal") && Regex("""\d+\.\d{3}""").matches(raw)
        val value = if (thousands) raw.replace(".", "").toDouble() else raw.replace(',', '.').toDouble()
        Token(raw, value, unit, m.groupValues[1].isNotEmpty(), m.range.last + 1)
    }.toList()

    /** kcal if given, else kJ ÷ 4.184, else a kJ/kcal pair ("1046/250"), else the number after a "kcal" or "kJ" heading. */
    private fun energy(text: String): Double? {
        val tokens = tokens(text)
        tokens.firstOrNull { it.unit == "kcal" }?.let { return it.value }
        tokens.firstOrNull { it.unit == "kj" }?.let { return it.value / 4.184 }
        val bare = tokens.filter { it.unit.isEmpty() }
        // "1074/254" read as "10747254": the slash became a 7 or a 1.
        for (t in bare) if (t.text.length >= 5 && t.text.all(Char::isDigit)) for (i in 1 until t.text.length - 1) {
            if (t.text[i] !in "71") continue
            val kj = t.text.substring(0, i).toDouble()
            val kcal = t.text.substring(i + 1).toDouble()
            if (kcal in 1.0..950.0 && kj / kcal in 3.9..4.4) return kcal
        }
        bare.zipWithNext().firstOrNull { (kj, kcal) -> kcal.value > 0 && kj.value / kcal.value in 3.9..4.4 }?.let { return it.second.value }
        text.indexOf("kcal").takeIf { it >= 0 }?.let { at -> bare.firstOrNull { it.end > at }?.let { return it.value } }
        text.indexOf("kj").takeIf { it >= 0 }?.let { at -> bare.firstOrNull { it.end > at }?.let { return it.value / 4.184 } }
        return null
    }

    private fun grams(tokens: List<Token>, sodium: Boolean): Double? {
        val t = tokens.firstOrNull { it.unit in setOf("", "g", "mg") } ?: return null
        // "<0,5 g" only says it's less: half is the middle, and keeps "davon gesättigte 0,1 g" below its "Fett <0,5 g".
        if (t.below) return t.value / 2
        if (t.unit == "mg") return t.value / 1000
        // When no unit on the line survived, a trailing 9 is usually the "g" read as a digit: "2,59" for "2,5g",
        // "229" for "22g", and "459 179" for "45g 17g".
        val bare = tokens.filter { it.unit.isEmpty() }
        val unitsLost = tokens.none { it.unit == "g" || it.unit == "mg" }
        val decimals = t.text.substringAfter(',', t.text.substringAfter('.', "")).length
        val nines = bare.size >= 2 && bare.all { it.text.endsWith('9') }
        var text = t.text
        if (t.unit.isEmpty() && unitsLost && text.length > 1 && text.endsWith('9') && (decimals >= 2 || nines || (!sodium && t.value > 100))) {
            text = text.dropLast(1).trimEnd(',', '.')
        }
        // "0,27" with the comma lost reads "027".
        if (text.length > 1 && text.startsWith('0') && text.all(Char::isDigit)) text = "0." + text.substring(1)
        return text.replace(',', '.').toDouble()
    }
}
