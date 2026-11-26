package io.github.realkhfan.vigore.data

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Vigore's nutrient set, per 100 g or 100 ml. The order is stored in every food and log entry, and must match
 * NUTRIENTS in tools/build_foods.py: new nutrients only ever go at the end. Carbs are available carbohydrate
 * (EU labels), fibre is separate. Salt is not stored: salt = sodium × 2.5.
 */
enum class Nutrient(val label: String, val unit: String) {
    ENERGY("Energy", "kcal"), PROTEIN("Protein", "g"), CARBS("Carbs", "g"), SUGARS("Sugars", "g"), FIBRE("Fibre", "g"),
    FAT("Fat", "g"), SATURATED("Saturated fat", "g"), MONOUNSATURATED("Monounsaturated fat", "g"),
    POLYUNSATURATED("Polyunsaturated fat", "g"), OMEGA3("Omega-3", "g"), OMEGA6("Omega-6", "g"),
    CHOLESTEROL("Cholesterol", "mg"), ALCOHOL("Alcohol", "g"), SODIUM("Sodium", "mg"), POTASSIUM("Potassium", "mg"),
    CALCIUM("Calcium", "mg"), MAGNESIUM("Magnesium", "mg"), PHOSPHORUS("Phosphorus", "mg"), IRON("Iron", "mg"),
    ZINC("Zinc", "mg"), IODINE("Iodine", "µg"), COPPER("Copper", "mg"), MANGANESE("Manganese", "mg"),
    SELENIUM("Selenium", "µg"), VITAMIN_A("Vitamin A", "µg"), VITAMIN_D("Vitamin D", "µg"), VITAMIN_E("Vitamin E", "mg"),
    VITAMIN_K("Vitamin K", "µg"), THIAMIN("Thiamin (B1)", "mg"), RIBOFLAVIN("Riboflavin (B2)", "mg"), NIACIN("Niacin", "mg"),
    PANTOTHENIC_ACID("Pantothenic acid", "mg"), VITAMIN_B6("Vitamin B6", "mg"), BIOTIN("Biotin", "µg"), FOLATE("Folate", "µg"),
    VITAMIN_B12("Vitamin B12", "µg"), VITAMIN_C("Vitamin C", "mg");

    val key get() = name.lowercase()
}

/** Nutrient amounts; NaN means unknown (the source didn't measure it), which is not the same as 0. */
class Nutrients(private val values: DoubleArray) {
    operator fun get(n: Nutrient): Double = values.getOrElse(n.ordinal) { Double.NaN }

    /** A copy with these amounts replaced (NaN for unknown); the others stay. */
    fun with(vararg amounts: Pair<Nutrient, Double>): Nutrients {
        val copy = DoubleArray(maxOf(values.size, Nutrient.entries.size)) { values.getOrElse(it) { Double.NaN } }
        amounts.forEach { (n, v) -> copy[n.ordinal] = v }
        return Nutrients(copy)
    }

    /**
     * The sum, for adding up a recipe. Unknown stays unknown only if both are; otherwise the known amount counts.
     * shortcut: a nutrient known for only some ingredients reads low; the deep-dive (0.5) shows that coverage.
     */
    operator fun plus(o: Nutrients): Nutrients {
        val size = maxOf(values.size, o.values.size)
        return Nutrients(DoubleArray(size) { i ->
            val a = values.getOrElse(i) { Double.NaN }
            val b = o.values.getOrElse(i) { Double.NaN }
            if (a.isNaN()) b else if (b.isNaN()) a else a + b
        })
    }

    /** The amounts in [grams] of a food whose values are per 100 g. */
    fun forAmount(grams: Double) = times(grams / 100)

    fun times(factor: Double) = Nutrients(DoubleArray(values.size) { values[it] * factor })

    /** Comma-separated, empty for unknown. The same format the food database uses. */
    fun encode(): String = values.joinToString(",") { v ->
        if (v.isNaN()) "" else BigDecimal(v).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    override fun equals(other: Any?) = other is Nutrients && values.contentEquals(other.values)
    override fun hashCode() = values.contentHashCode()
    override fun toString() = encode()

    companion object {
        /** Null if [text] isn't a nutrient list or holds a value no food can have. */
        fun decode(text: String): Nutrients? {
            val parts = text.split(',')
            if (parts.size > 200) return null
            // Only an empty field means unknown; "NaN" or "Infinity" in a file is an error.
            val values = DoubleArray(parts.size) { i -> if (parts[i].isEmpty()) Double.NaN else parts[i].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null }
            return if (values.all { it.isNaN() || it in 0.0..MAX }) Nutrients(values) else null
        }

        fun of(vararg amounts: Pair<Nutrient, Double>) = Nutrients(DoubleArray(Nutrient.entries.size) { Double.NaN }.also { a ->
            amounts.forEach { (n, v) -> a[n.ordinal] = v }
        })

        /** The largest amount accepted, per 100 g or for a whole quick add (a day's food in one entry). */
        const val MAX = 100_000.0
    }
}

/** Energy and the three macros, the numbers the log and the targets use. */
data class Macros(val kcal: Double, val protein: Double, val fat: Double, val carbs: Double) {
    operator fun plus(o: Macros) = Macros(kcal + o.kcal, protein + o.protein, fat + o.fat, carbs + o.carbs)

    companion object {
        val ZERO = Macros(0.0, 0.0, 0.0, 0.0)

        /** Unknown macros count as 0, so a food without a fat value still adds its calories. */
        fun of(n: Nutrients) = Macros(n[Nutrient.ENERGY].orZero(), n[Nutrient.PROTEIN].orZero(), n[Nutrient.FAT].orZero(), n[Nutrient.CARBS].orZero())

        private fun Double.orZero() = if (isNaN()) 0.0 else this
    }
}
