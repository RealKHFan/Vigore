package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NutrientsTest {
    @Test fun encodeKeepsUnknownApartFromZero() {
        val n = Nutrients.of(Nutrient.ENERGY to 348.0, Nutrient.PROTEIN to 13.22, Nutrient.FAT to 0.0)
        val text = n.encode()
        assertTrue(text.startsWith("348,13.22,,,,0,"))
        assertEquals(n, Nutrients.decode(text))
        assertTrue(Nutrients.decode(text)!![Nutrient.CARBS].isNaN())
    }

    @Test fun encodeRoundsToFourDecimalsWithoutExponents() {
        val n = Nutrients.of(Nutrient.VITAMIN_B12 to 0.000123456, Nutrient.ENERGY to 1234567.0 / 1000)
        assertEquals("1234.567", n.encode().split(',')[0])
        assertEquals("0.0001", n.encode().split(',')[Nutrient.VITAMIN_B12.ordinal])
    }

    @Test fun decodeReadsTheDatabaseFormat() {
        // Short lists (an older nutrient set) read as unknown for the newer nutrients.
        val n = Nutrients.decode("62,3.55,4.03")!!
        assertEquals(4.03, n[Nutrient.CARBS], 0.0)
        assertTrue(n[Nutrient.VITAMIN_C].isNaN())
    }

    @Test fun decodeRejectsWhatNoFoodHas() {
        assertNull(Nutrients.decode("12,abc"))
        assertNull(Nutrients.decode("-1,2"))
        assertNull(Nutrients.decode("1e9"))
        assertNull(Nutrients.decode("NaN,1"))
        assertNull(Nutrients.decode(List(300) { "1" }.joinToString(",")))
    }

    @Test fun amountsScaleFromPer100() {
        val m = Macros.of(Nutrients.of(Nutrient.ENERGY to 348.0, Nutrient.PROTEIN to 13.2, Nutrient.CARBS to 53.3).forAmount(60.0))
        assertEquals(208.8, m.kcal, 1e-9)
        assertEquals(7.92, m.protein, 1e-9)
        assertEquals(0.0, m.fat, 0.0) // unknown fat counts as 0
    }

    @Test fun withReplacesOnlyTheGivenNutrients() {
        val base = Nutrients.of(Nutrient.ENERGY to 100.0, Nutrient.VITAMIN_C to 30.0)
        val changed = base.with(Nutrient.ENERGY to 120.0, Nutrient.SODIUM to Double.NaN)
        assertEquals(120.0, changed[Nutrient.ENERGY], 0.0)
        assertEquals(30.0, changed[Nutrient.VITAMIN_C], 0.0)
        assertTrue(changed[Nutrient.SODIUM].isNaN())
    }
}
