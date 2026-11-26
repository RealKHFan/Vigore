package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nutrition tables as Tesseract returns them: clean, with lost umlauts and split lines, and with typical misreads. */
class LabelTest {
    private fun check(text: String, perMl: Boolean = false, vararg expected: Pair<Nutrient, Double>) {
        val r = Label.parse(text.trimIndent())
        assertEquals(expected.toMap().keys, r.values.keys)
        for ((n, v) in expected) assertEquals("$n", v, r.values.getValue(n), 0.05)
        assertEquals(perMl, r.perMl)
    }

    @Test fun cleanGermanTable() = check(
        """
        Nährwerte pro 100 g pro Portion (30 g)
        Energie 1567 kJ / 372 kcal 470 kJ / 112 kcal
        Fett 6,7 g 2,0 g
        davon gesättigte Fettsäuren 1,2 g 0,4 g
        Kohlenhydrate 58,7 g 17,6 g
        davon Zucker 0,7 g 0,2 g
        Ballaststoffe 10 g 3,0 g
        Eiweiß 13,5 g 4,1 g
        Salz 0,02 g 0,01 g
        """,
        false,
        Nutrient.ENERGY to 372.0, Nutrient.FAT to 6.7, Nutrient.SATURATED to 1.2, Nutrient.CARBS to 58.7, Nutrient.SUGARS to 0.7,
        Nutrient.FIBRE to 10.0, Nutrient.PROTEIN to 13.5, Nutrient.SODIUM to 8.0,
    )

    @Test fun drinkWithSplitLinesAndMisreads() = check(
        """
        Durchschnittliche Nahrwerte je 100 ml
        Brennwert kJ/kcal 180/43
        Fett <0,5 g
        davon gesattigte
        Fettsauren 0,1 g
        einfach ungesättigte Fettsäuren 0,3 g
        Kohlenhydrate 10,6 g
        davon Zucker 10,6 g
        EiweiB O,5 g
        Salz 0,01 g
        """,
        true,
        Nutrient.ENERGY to 43.0, Nutrient.FAT to 0.25, Nutrient.SATURATED to 0.1, Nutrient.CARBS to 10.6, Nutrient.SUGARS to 10.6,
        Nutrient.PROTEIN to 0.5, Nutrient.SODIUM to 4.0,
    )

    @Test fun englishWithUnitsReadAsNines() = check(
        """
        NUTRITION INFORMATION Typical values per 100g
        Energy 1.046kJ
        250kcal
        Fat 12,59 3,19
        of which saturates 4,89
        Carbohydrate 259 8,09
        of which sugars 21g
        Fibre 3.0g
        Protein 9.1g
        Salt 0.89
        """,
        false,
        Nutrient.ENERGY to 250.0, Nutrient.FAT to 12.5, Nutrient.SATURATED to 4.8, Nutrient.CARBS to 25.0, Nutrient.SUGARS to 21.0,
        Nutrient.FIBRE to 3.0, Nutrient.PROTEIN to 9.1, Nutrient.SODIUM to 320.0,
    )

    @Test fun twoLanguagesAndSodium() = check(
        """
        Energie / Energy 2255 kJ / 539 kcal
        Fett / Fat 30,9 g
        Natrium / Sodium 400 mg
        """,
        false,
        Nutrient.ENERGY to 539.0, Nutrient.FAT to 30.9, Nutrient.SODIUM to 400.0,
    )

    @Test fun ingredientsDontGiveValues() = check(
        """
        Zutaten: Weizenmehl, Zucker, Palmfett, Salz.
        Nährwertangaben 100 g
        2000 kJ 478 kcal
        Fett 20 g
        """,
        false,
        Nutrient.ENERGY to 478.0, Nutrient.FAT to 20.0,
    )

    @Test fun kilojouleAndKcalRows() = check(
        """
        Energie kJ 1046 523
        kcal 250 125
        Eiweiß
        8 g 4 g
        """,
        false,
        Nutrient.ENERGY to 250.0, Nutrient.PROTEIN to 8.0,
    )

    /** Tesseract 5 (tessdata_fast deu+eng, page mode 6) on volunteers' photos from Open Food Facts, as the app reads them. */
    @Test fun realOatsPhoto() = check(
        """
        NÄHRWERT- pro 100g pro Portion
        ANGABEN (409)
        Brennwert 1.520kJ 608k)
        361kcal 1qakcal
        Fett 6,79 2,79
        davon gesättigte |
        Fettsäuren 1,39 0,59 |
        Kohlenhydrate 56g 229 |
        Ballaststoffe 119 4,49
        Eiweiß 149 5,59
        Salz og og |
        Thiamin (Vitamin B1) 0,42m 0,17m
        """,
        false,
        Nutrient.ENERGY to 361.0, Nutrient.FAT to 6.7, Nutrient.SATURATED to 1.3, Nutrient.CARBS to 56.0, Nutrient.FIBRE to 11.0, Nutrient.PROTEIN to 14.0,
    )

    @Test fun realGermanFrenchPhoto() = check(
        """
        Durchschnittliche Nährwerte? | Pro/Pour |
        Valeurs nutritionnelles moyennes 100g |
        Energie/Energie 2177W/ |
        521 kcal :
        Fett/Matiéres grasses 29,0g |
        davon gesättigte Fettsäuren/ :
        dont acides grassaturés 12,79 |
        Kohlenhydrate/Glucides 58,99 |
        davon Zucker/dont sucres 48,89 |
        Eiweiß/Proteines — 6,09
        Salz/Sel | 0279
        """,
        false,
        Nutrient.ENERGY to 521.0, Nutrient.FAT to 29.0, Nutrient.SATURATED to 12.7, Nutrient.CARBS to 58.9, Nutrient.SUGARS to 48.8,
        Nutrient.PROTEIN to 6.0, Nutrient.SODIUM to 108.0,
    )

    @Test fun realToastPhotoWithGluedEnergy() = check(
        """
        Durchschnittliche pro proPortion Anteil an Referenz |
        Energie (kJ/kcal}: 10747254 . 408/97 i
        Fett: et En .
        davongesittigte 9 oe |
        Kohlenhydrate: 459 179 ray, 4
        Eiweiß: 8,59 3,29 Fa
        """,
        false,
        Nutrient.ENERGY to 254.0, Nutrient.CARBS to 45.0, Nutrient.PROTEIN to 8.5,
    )

    @Test fun impossibleValuesAreLeftOut() {
        val r = Label.parse("Fett 3 g\ndavon gesättigte Fettsäuren 5 g\nKohlenhydrate 120 g\nZucker 4 g")
        assertEquals(3.0, r.values.getValue(Nutrient.FAT), 0.0)
        assertFalse(Nutrient.SATURATED in r.values) // more than fat
        assertFalse(Nutrient.CARBS in r.values) // over 100 g
        assertTrue(Nutrient.SUGARS in r.values)
    }

    @Test fun nothingReadable() = assertTrue(Label.parse("Mindestens haltbar bis\nL1234 12.05.2027").values.isEmpty())
}
