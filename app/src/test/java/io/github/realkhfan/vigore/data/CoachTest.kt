package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class CoachTest {
    private val year = 2026
    private val man = Profile(
        Sex.MALE, 1996, 180.0, 80.0, 20.0, Activity.MODERATE, Goal.LOSE, 0.5, 80.0, DietStyle.BALANCED, ProteinLevel.MODERATE,
    )

    @Test fun mifflinStJeor() {
        assertEquals(1780.0, Coach.bmr(man, year), 1e-9) // 800 + 1125 − 150 + 5
        assertEquals(1614.0, Coach.bmr(man.copy(sex = Sex.FEMALE), year), 1e-9) // − 161 instead of + 5
    }

    @Test fun goalCorrectionLowersTheStartWhenLosing() {
        // × 1.55 activity, × (1 + 4 × −0.005)
        assertEquals(1780 * 1.55 * 0.98, Coach.startExpenditure(man, year), 1e-9)
        assertEquals(1780 * 1.55, Coach.startExpenditure(man.copy(goal = Goal.MAINTAIN, rate = 0.0), year), 1e-9)
        assertEquals(1780 * 1.55 * 1.01, Coach.startExpenditure(man.copy(goal = Goal.GAIN, rate = 0.25), year), 1e-9)
    }

    @Test fun targetIsExpenditurePlusThePlannedChange() {
        val t = Coach.targets(man, year)[0]
        // 0.5 % of 80 kg = 0.4 kg a week = 0.4 × 7700 / 7 = 440 kcal a day below expenditure.
        assertEquals(Math.round(1780 * 1.55 * 0.98).toInt(), t.expenditure)
        assertEquals(Math.round(1780 * 1.55 * 0.98 - 440).toInt(), t.kcal)
    }

    @Test fun proteinComesFromLeanMassAndIsHigherWhileLosing() {
        // 80 kg at 20 % fat = 64 kg lean; moderate = 2.5 g/kg cutting, 2.35 otherwise.
        assertEquals(160, Coach.targets(man, year)[0].protein)
        assertEquals(150, Coach.targets(man.copy(goal = Goal.GAIN, rate = 0.25), year)[0].protein)
    }

    @Test fun balancedSplitsTheRestEqually() {
        val (p, f, c) = Coach.macros(2500.0, man)
        assertEquals(9 * f, 4 * c, 1e-9)
        assertEquals(2500.0, 4 * p + 9 * f + 4 * c, 1e-9)
    }

    @Test fun eachStyleFollowsItsRule() {
        val kcal = 2500.0
        Coach.macros(kcal, man.copy(style = DietStyle.LOW_FAT)).let { (_, f, _) -> assertEquals(0.2 * kcal / 9, f, 1e-9) }
        Coach.macros(kcal, man.copy(style = DietStyle.LOW_CARB)).let { (_, _, c) -> assertEquals(125.0, c, 1e-9) } // 20 % = 125 g
        Coach.macros(4000.0, man.copy(style = DietStyle.LOW_CARB)).let { (_, _, c) -> assertEquals(129.0, c, 1e-9) } // capped
        Coach.macros(kcal, man.copy(style = DietStyle.KETO)).let { (p, f, c) -> assertEquals(30.0, c, 0.0); assertEquals(kcal, 4 * p + 9 * f + 4 * c, 1e-9) }
        Coach.macros(kcal, man.copy(style = DietStyle.NO_CARB)).let { (_, _, c) -> assertEquals(10.0, c, 0.0) }
    }

    @Test fun fatNeverGoesBelowTheMinimum() {
        // A small budget on low fat: 20 % of 1500 kcal = 33 g, under 0.6 × 80 = 48 g, so fat is 48 g and carbs give way.
        val (p, f, c) = Coach.macros(1500.0, man.copy(style = DietStyle.LOW_FAT))
        assertEquals(48.0, f, 1e-9)
        assertEquals(1500.0, 4 * p + 9 * f + 4 * c, 1e-9)
        // Protein plus the fat minimum above the budget: carbs 0 and the day runs over, fat stays at the minimum.
        val (_, f2, c2) = Coach.macros(900.0, man)
        assertEquals(48.0, f2, 1e-9)
        assertEquals(0.0, c2, 0.0)
    }

    @Test fun profileChecksRanges() {
        assertNotNull(man.checked(year))
        assertNull(man.copy(birthYear = 2015).checked(year))
        assertNull(man.copy(rate = 1.5).checked(year))
        assertNull(man.copy(bodyFat = 70.0).checked(year))
        assertNotNull(man.copy(goal = Goal.MAINTAIN, rate = 0.0).checked(year))
    }

    @Test fun highDaysTakeTheShiftFromTheOthersAndTheWeekStaysTheSame() {
        val even = Coach.week(man, 2500.0, 80.0)
        val shifted = Coach.week(man.copy(highDays = setOf(2, 5)), 2500.0, 80.0)
        assertEquals(even.sumOf { it.kcal }.toDouble(), shifted.sumOf { it.kcal }.toDouble(), 3.0) // rounding
        assertEquals(even[0].kcal + 115, shifted[1].kcal) // 230 kcal over 2 high days
        assertEquals(even[0].kcal - 46, shifted[0].kcal) // from the 5 others
        assertTrue(shifted.all { it.protein == even[0].protein }) // protein the same every day
    }

    @Test fun noDayGoesBelowTheFloor() {
        val week = Coach.week(man.copy(floor = 2200), 2500.0, 80.0) // 2500 − 440 = 2060 a day
        assertTrue(week.all { it.kcal == 2200 })
    }

    @Test fun collaborativeSpreadsTheWeekAndSplitsWhatProteinLeaves() {
        val p = man.copy(program = Program.COLLABORATIVE, proteinGrams = 150, carbShare = 60, split = listOf(1.0, 1.0, 1.0, 1.0, 1.0, 1.5, 0.5))
        val week = Coach.week(p, 2500.0, 80.0)
        assertEquals(7 * 2060.0, week.sumOf { it.kcal }.toDouble(), 3.0)
        assertEquals(3090, week[5].kcal) // 1.5 × 2060
        assertEquals(1030, week[6].kcal)
        val sat = week[5]
        assertEquals(150, sat.protein)
        assertEquals(((3090 - 600) * 0.6 / 4).roundToInt(), sat.carbs)
        assertEquals(((3090 - 600) * 0.4 / 9).roundToInt(), sat.fat)
    }

    @Test fun maintainingFollowsExpenditureNearTheGoalAndNudgesBackFurtherAway() {
        val keep = man.copy(goal = Goal.MAINTAIN, rate = 0.0, goalWeight = 80.0)
        assertEquals(2500.0, Coach.average(keep, 2500.0, 80.6), 1e-9)
        // 1.5 kg above: 0.1 % of 81.5 kg a week = 81.5 g × 7700 / 7 ≈ 90 kcal a day less.
        assertEquals(2500 - 0.001 * 81.5 * 7700 / 7, Coach.average(keep, 2500.0, 81.5), 1e-9)
        assertEquals(2500 + 0.001 * 78.0 * 7700 / 7, Coach.average(keep, 2500.0, 78.0), 1e-9)
    }

    @Test fun targetsFollowTheTrendWeightNotTheSetupWeight() {
        // 0.5 % of a 76 kg trend is 0.38 kg a week; protein from 76 kg × 80 % lean.
        val t = Coach.week(man, 2500.0, 76.0)[0]
        assertEquals((2500 - 0.005 * 76 * 7700 / 7).roundToInt(), t.kcal)
        assertEquals((76 * 0.8 * 2.5).roundToInt(), t.protein)
    }

    @Test fun checkInsComeOnTheChosenDayAWeekApart() {
        val wednesday = 20_460 // 2026-01-07
        assertEquals(3, weekday(wednesday))
        val d = CoachData(man.copy(checkInDay = 1), Coach.targets(man, year), since = wednesday)
        assertEquals(wednesday + 5, d.nextCheckIn()) // the next Monday
        assertEquals(wednesday + 12, d.copy(checkIns = listOf(CheckIn(wednesday + 5, 2400, 80.0, 1960, true))).nextCheckIn())
        assertEquals(wednesday + 7, d.copy(profile = man.copy(checkInDay = 3)).nextCheckIn()) // same weekday: a week later
    }

    @Test fun profileAndTargetsSurviveTheirTextForm() {
        assertEquals(man, Profile.from(man.toMap()))
        assertNull(Profile.from(man.toMap() + ("goal" to "SHRINK")))
        val t = Coach.targets(man, year)[0]
        assertEquals(t, Targets.from(t.toMap()))
        assertNull(Targets.from(t.toMap() - "fat"))
        assertTrue(Targets.from(t.toMap() + ("kcal" to "-5")) == null)
    }
}
