package io.github.realkhfan.vigore.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/**
 * The expenditure filter on synthetic people with a known expenditure: water swings of about ±0.6 kg, weigh-ins
 * a few times a week, days not logged, a heavy day and a missed week.
 */
class FilterTest {
    private class Person(
        val seed: Long,
        val days: Int = 140,
        val expenditure: (Int) -> Double,
        val eats: (Int) -> Double,
        val weighDays: Set<Int> = setOf(0, 2, 4, 6),
        val spike: Int? = null,
        val gap: IntRange? = null,
        val steps: ((Int) -> Int)? = null,
    ) {
        fun data(): List<DayIn> {
            val rnd = Random(seed)
            val stepNoise = Random(seed + 1000) // its own, so adding steps leaves the rest of the data as it was
            var mass = 82.0
            var water = 0.0
            return List(days) { d ->
                water = 0.6 * water + rnd.nextGaussian() * 0.45
                val inGap = gap != null && d in gap
                val weight = (mass + water + rnd.nextGaussian() * 0.1 + if (d == spike) 1.8 else 0.0).takeIf { d % 7 in weighDays && !inGap }
                val eaten = eats(d) + rnd.nextGaussian() * 300
                val logged = rnd.nextDouble() < 0.95 && !inGap
                mass += (eaten - expenditure(d)) / Coach.KCAL_PER_KG
                DayIn(eaten.takeIf { logged }, weight, steps?.let { (it(d) + stepNoise.nextGaussian() * 1500).toInt().coerceAtLeast(0) })
            }
        }
    }

    private fun run(p: Person, start: Double, goalChanges: Map<Int, Double> = emptyMap()) = Expenditure.run(0, p.data(), start, goalChanges)

    @Test fun aWrongStartIsCorrectedWithinWeeks() {
        val errors = (1L..20L).map { seed ->
            val e = run(Person(seed, expenditure = { 2600.0 }, eats = { 2600.0 }), start = 2300.0)
            e.drop(42).take(28).map { abs(it.expenditure - 2600) }.average()
        }
        assertTrue("mean error ${errors.average()}", errors.average() < 80)
        assertTrue("worst ${errors.max()}", errors.max() < 160)
    }

    @Test fun itFollowsAnExpenditureThatDropsWhileDieting() {
        val ends = (1L..20L).map { seed ->
            val truth = { d: Int -> 2700 - minOf(d, 84) / 84.0 * 150 }
            val e = run(Person(seed, expenditure = truth, eats = { 2200.0 }), start = 2650.0)
            e.last().expenditure - truth(139)
        }
        assertTrue("mean end error ${ends.average()}", abs(ends.average()) < 60)
    }

    @Test fun itIsAboutAsStableAsMacroFactorReports() {
        val changes = (1L..20L).flatMap { seed ->
            run(Person(seed, expenditure = { 2500.0 }, eats = { 2300.0 }), start = 2500.0).drop(28).zipWithNext { a, b -> abs(b.expenditure - a.expenditure) }
        }
        assertTrue("average daily change ${changes.average()}", changes.average() in 4.0..11.0)
    }

    @Test fun aLastingChangeInStepsLetsTheEstimateCatchUpSooner() {
        // Walking 6,000 steps a day more from day 70 burns 300 kcal more; intake stays the same.
        val truth = { d: Int -> if (d < 70) 2500.0 else 2800.0 }
        fun error(seed: Long, steps: ((Int) -> Int)?) =
            run(Person(seed, expenditure = truth, eats = { 2500.0 }, steps = steps), 2500.0).subList(77, 98).map { abs(it.expenditure - 2800) }.average()
        val plain = (1L..20L).map { error(it, null) }.average()
        val informed = (1L..20L).map { seed -> error(seed) { d -> if (d < 70) 6000 else 12000 } }.average()
        assertTrue("with steps $informed, without $plain", informed < 0.85 * plain)
        // Steps that change while the expenditure doesn't make the estimate a little less steady, not wrong.
        val noise = (1L..20L).map { seed ->
            run(Person(seed, expenditure = { 2500.0 }, eats = { 2500.0 }, steps = { d -> if (d < 70) 6000 else 12000 }), 2500.0).subList(77, 98).map { abs(it.expenditure - 2500) }.average()
        }.average()
        val calm = (1L..20L).map { seed -> run(Person(seed, expenditure = { 2500.0 }, eats = { 2500.0 }), 2500.0).subList(77, 98).map { abs(it.expenditure - 2500) }.average() }.average()
        assertTrue("no real change: $noise vs $calm", noise < calm + 60)
    }

    @Test fun everydayStepsChangeNothing() {
        // Steps that only vary from day to day (±1,500) never reach the shift: the estimate is the same as without.
        val with = run(Person(4, expenditure = { 2500.0 }, eats = { 2300.0 }, steps = { 8000 }), 2500.0)
        val without = run(Person(4, expenditure = { 2500.0 }, eats = { 2300.0 }), 2500.0)
        assertEquals(without.map { it.expenditure }, with.map { it.expenditure })
    }

    @Test fun stepShiftNeedsEnoughDays() {
        val days = List(28) { DayIn(null, null, if (it < 21) 5000 else 9000) }
        assertEquals(4000.0, Expenditure.stepShift(days, 27)!!, 1e-9)
        assertEquals(null, Expenditure.stepShift(days, 19)) // only 13 days before the last 7
        assertEquals(null, Expenditure.stepShift(days.mapIndexed { i, d -> if (i > 24) d.copy(steps = null) else d }, 27)) // 4 recent days
    }

    @Test fun oneHeavyDayHardlyMovesIt() {
        val p = Person(3, expenditure = { 2500.0 }, eats = { 2300.0 }, spike = 60)
        val e = run(p, 2500.0)
        val withoutSpike = run(Person(3, expenditure = { 2500.0 }, eats = { 2300.0 }), 2500.0)
        assertTrue(abs(e[61].expenditure - withoutSpike[61].expenditure) < 60)
    }

    @Test fun aMissedWeekPausesTheExpenditureButNotTheTrend() {
        val e = run(Person(3, expenditure = { 2500.0 }, eats = { 2300.0 }, gap = 80 until 88), 2500.0)
        assertTrue(e[85].paused && e[90].paused)
        assertEquals(e[85].expenditure, e[90].expenditure, 0.0)
        assertTrue(!e[100].paused)
    }

    @Test fun aGoalChangeNudgesTheExpenditureOverTwoWeeks() {
        // No weigh-ins after day 20, so only the nudge moves it: losing 1 % → gaining 0.5 % is +6 %.
        val days = List(60) { d -> DayIn(2500.0, if (d < 20) 80.0 else null) }
        val e = Expenditure.run(0, days, 2500.0, mapOf(30 to 0.015))
        assertEquals(e[29].expenditure * 1.06, e[43].expenditure, 1.0)
        assertEquals(e[43].expenditure, e[59].expenditure, 0.001)
    }
}
