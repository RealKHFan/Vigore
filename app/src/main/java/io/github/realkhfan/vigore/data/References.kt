package io.github.realkhfan.vigore.data

/** How a reference value reads: an amount to reach, or one to stay under. */
enum class RefKind { REACH, LIMIT }

/** A day's reference for one nutrient; [note] says where it comes from or what it assumes. */
data class Reference(val amount: Double, val kind: RefKind = RefKind.REACH, val note: String = "")

/**
 * DGE/ÖGE reference values for healthy adults (19+, not pregnant or breast-feeding), the "D-A-CH" values, as published
 * up to the 3rd edition of 2025 (iodine and vitamin E revised 2025, iron and phosphorus 2024, magnesium 2021, zinc and
 * vitamin B6 2019, vitamin A 2020, thiamin, riboflavin, niacin and vitamin C 2015). Schätzwerte (estimated adequate
 * intakes) are used where DGE gives no recommendation. Nutrients without a value (sugars, cholesterol, alcohol,
 * mono- and polyunsaturated fat) are shown without one. Energy-based ones use the day's calorie target.
 */
object References {
    /** Rows: 19–<25, 25–<51, 51–<65, 65+. */
    private fun byAge(age: Int, a: Double, b: Double, c: Double, d: Double) = when {
        age < 25 -> a
        age < 51 -> b
        age < 65 -> c
        else -> d
    }

    fun forAdult(sex: Sex, age: Int, kcal: Double): Map<Nutrient, Reference> {
        val m = sex == Sex.MALE
        fun mf(man: Double, woman: Double) = if (m) man else woman
        return mapOf(
            Nutrient.FIBRE to Reference(30.0),
            Nutrient.SATURATED to Reference(0.10 * kcal / 9, RefKind.LIMIT, "10 % of your calories"),
            Nutrient.OMEGA6 to Reference(0.025 * kcal / 9, note = "2.5 % of your calories (linoleic acid)"),
            Nutrient.OMEGA3 to Reference(0.005 * kcal / 9, note = "0.5 % of your calories (alpha-linolenic acid)"),
            Nutrient.SODIUM to Reference(2400.0, RefKind.LIMIT, "= 6 g salt; the body needs about 1,500 mg"),
            Nutrient.POTASSIUM to Reference(4000.0),
            Nutrient.CALCIUM to Reference(1000.0),
            Nutrient.MAGNESIUM to Reference(mf(350.0, 300.0)),
            Nutrient.PHOSPHORUS to Reference(550.0),
            Nutrient.IRON to Reference(if (m) 11.0 else if (age < 51) 16.0 else 11.0, note = if (m) "" else "16 mg with menstruation, 11 mg without"),
            Nutrient.ZINC to Reference(mf(14.0, 8.0), note = "For a usual amount of whole grain and legumes (phytate)"),
            Nutrient.IODINE to Reference(150.0),
            Nutrient.COPPER to Reference(1.0, note = "Range 1.0–1.5 mg"),
            Nutrient.MANGANESE to Reference(2.0, note = "Range 2–5 mg"),
            Nutrient.SELENIUM to Reference(mf(70.0, 60.0)),
            Nutrient.VITAMIN_A to Reference(if (m) (if (age < 65) 850.0 else 800.0) else 700.0, note = "Retinol activity equivalents"),
            Nutrient.VITAMIN_D to Reference(20.0, note = "From food alone, when the skin makes none in sunlight"),
            Nutrient.VITAMIN_E to Reference(8.0, note = "Alpha-tocopherol"),
            Nutrient.VITAMIN_K to Reference(if (age < 51) mf(70.0, 60.0) else mf(80.0, 65.0)),
            Nutrient.THIAMIN to Reference(if (m) byAge(age, 1.3, 1.2, 1.2, 1.1) else 1.0),
            Nutrient.RIBOFLAVIN to Reference(if (age < 51) mf(1.4, 1.1) else mf(1.3, 1.0)),
            Nutrient.NIACIN to Reference(if (m) byAge(age, 16.0, 15.0, 15.0, 14.0) else byAge(age, 13.0, 12.0, 11.0, 11.0), note = "Niacin equivalents"),
            Nutrient.PANTOTHENIC_ACID to Reference(5.0),
            Nutrient.VITAMIN_B6 to Reference(mf(1.6, 1.4)),
            Nutrient.BIOTIN to Reference(40.0),
            Nutrient.FOLATE to Reference(300.0, note = "Folate equivalents; 400 µg when planning a pregnancy"),
            Nutrient.VITAMIN_B12 to Reference(4.0),
            Nutrient.VITAMIN_C to Reference(mf(110.0, 95.0)),
        )
    }

    /** Vitamins and minerals: the nutrients branded products usually lack. */
    val MICROS = Nutrient.entries.filter { it.ordinal >= Nutrient.SODIUM.ordinal }
}
