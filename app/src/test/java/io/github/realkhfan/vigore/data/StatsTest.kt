package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsTest {
    private fun estimate(day: Int, trend: Double, expenditure: Double = 2500.0) = Estimate(day, trend, expenditure, 100.0, false)

    @Test fun referencesFollowAgeAndSex() {
        val young = References.forAdult(Sex.MALE, 23, 2600.0)
        assertEquals(1.3, young.getValue(Nutrient.THIAMIN).amount, 0.0)
        assertEquals(16.0, young.getValue(Nutrient.NIACIN).amount, 0.0)
        assertEquals(850.0, young.getValue(Nutrient.VITAMIN_A).amount, 0.0)
        assertEquals(14.0, young.getValue(Nutrient.ZINC).amount, 0.0)
        val older = References.forAdult(Sex.FEMALE, 55, 1800.0)
        assertEquals(11.0, older.getValue(Nutrient.IRON).amount, 0.0)
        assertEquals(1.0, older.getValue(Nutrient.RIBOFLAVIN).amount, 0.0)
        assertEquals(65.0, older.getValue(Nutrient.VITAMIN_K).amount, 0.0)
        assertEquals(16.0, References.forAdult(Sex.FEMALE, 30, 2000.0).getValue(Nutrient.IRON).amount, 0.0)
        // Saturated fat: at most 10 % of 1,800 kcal = 20 g; sodium is a limit too.
        assertEquals(20.0, older.getValue(Nutrient.SATURATED).amount, 1e-9)
        assertEquals(RefKind.LIMIT, older.getValue(Nutrient.SODIUM).kind)
        assertNull(older[Nutrient.SUGARS])
    }

    @Test fun balanceAveragesLoggedDaysAgainstTheirExpenditure() {
        val today = 100
        val estimates = (90..100).map { estimate(it, 80.0, if (it < 95) 2400.0 else 2600.0) }
        // Logged on 93 and 96 only; today (100) never counts.
        val b = Stats.balance(estimates, mapOf(93 to 2000.0, 96 to 2200.0, 100 to 5000.0), today, 7)
        assertEquals((93 until 100).toList(), b.days.map { it.day })
        assertEquals(2, b.logged)
        assertEquals(2100.0, b.intake!!, 1e-9)
        assertEquals(-400.0, b.difference!!, 1e-9) // 2000 − 2400 and 2200 − 2600
        assertEquals(-400.0 * 7 / 7700, b.kgPerWeek!!, 1e-9)
        assertNull(Stats.balance(estimates, emptyMap(), today, 7).difference)
    }

    @Test fun rateUsesTheLastTwoWeeksOfTheTrend() {
        val falling = (0..20).map { estimate(it, 80.0 - it * 0.05) } // −0.35 kg a week
        assertEquals(-0.35, Stats.ratePerWeek(falling)!!, 1e-9)
        assertEquals(-0.35, Stats.ratePerWeek(falling.take(10))!!, 1e-9) // only 7 days back
        assertNull(Stats.ratePerWeek(falling.take(7)))
    }

    @Test fun forecastOnlyWhenTheTrendPointsTheRightWay() {
        assertEquals(170, Stats.forecast(100, 80.0, 75.0, -0.5)) // 5 kg at 0.5 kg a week = 70 days
        assertNull(Stats.forecast(100, 80.0, 75.0, 0.2)) // gaining while the target is lower
        assertNull(Stats.forecast(100, 80.0, 75.0, -0.01)) // barely moving
        assertNull(Stats.forecast(100, 75.05, 75.0, -0.5)) // there already
        assertNull(Stats.forecast(100, 80.0, 75.0, null))
        assertEquals(128, Stats.forecast(100, 70.0, 72.0, 0.5)) // gaining: 2 kg at 0.5 kg = 28 days
    }

    private val full = Nutrients.of(*Nutrient.entries.map { it to 1.0 }.toTypedArray()).with(Nutrient.ENERGY to 250.0, Nutrient.IRON to 4.0)
    private val oats = Entry(1, 10, 480, "Oats", "bls:1", 100.0, "g", full)
    private val quick = Entry.quick(10, 720, "Pizza", Macros(750.0, 30.0, 30.0, 90.0))

    @Test fun coverageIsTheShareOfCaloriesWithMicronutrientData() {
        assertEquals(0.25, Stats.coverage(listOf(oats, quick))!!, 1e-9) // 250 of 1,000 kcal
        assertEquals(1.0, Stats.coverage(listOf(oats))!!, 1e-9)
        assertNull(Stats.coverage(emptyList()))
    }

    @Test fun totalsAndContributors() {
        val twice = listOf(oats, oats.copy(id = 2, grams = 50.0), quick)
        val day = Stats.total(twice)
        assertEquals(6.0, day[Nutrient.IRON], 1e-9) // 4 + 2; the quick add has no iron and adds none
        assertEquals(1125.0, day[Nutrient.ENERGY], 1e-9)
        assertEquals(3.0, Stats.total(twice, days = 2)[Nutrient.IRON], 1e-9)
        assertEquals(Double.NaN, Stats.total(listOf(quick))[Nutrient.IRON], 0.0) // unknown, not zero
        assertEquals(listOf("Oats" to 6.0), Stats.contributors(twice, Nutrient.IRON))
        assertEquals(listOf("Pizza" to 750.0, "Oats" to 375.0), Stats.contributors(twice, Nutrient.ENERGY))
    }

    @Test fun loggedDaysLeaveOutIncompleteOnes() {
        val entries = listOf(oats, oats.copy(id = 2, day = 11), oats.copy(id = 3, day = 12))
        assertEquals(setOf(10, 12), Stats.loggedDays(entries, setOf(11)))
    }
}
