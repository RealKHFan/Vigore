package io.github.realkhfan.vigore.data

import kotlin.math.abs
import kotlin.math.ceil

/** One day of the energy balance: kcal eaten (null when not completely logged) and the expenditure estimate that morning. */
data class BalanceDay(val day: Int, val intake: Double?, val expenditure: Double)

/** Averages over a range: intake on the logged days, expenditure over all days, and their difference. */
data class Balance(val days: List<BalanceDay>, val intake: Double?, val expenditure: Double, val logged: Int) {
    /** kcal a day above (+) or below (−) expenditure on the logged days. */
    val difference get() = intake?.let { i -> i - days.filter { it.intake != null }.map { it.expenditure }.average() }

    /** The difference as body weight a week, at 7,700 kcal per kg. */
    val kgPerWeek get() = difference?.let { it * 7 / Coach.KCAL_PER_KG }
}

/** Pure calculations behind the dashboard and the stats screens. */
object Stats {
    /** The last [length] days up to yesterday (today is still being logged) from the coach's estimates and [eaten] kcal per complete day. */
    fun balance(estimates: List<Estimate>, eaten: Map<Int, Double>, today: Int, length: Int): Balance {
        val byDay = estimates.associateBy { it.day }
        val days = (today - length until today).mapNotNull { d -> byDay[d]?.let { BalanceDay(d, eaten[d], it.expenditure) } }
        val logged = days.mapNotNull { it.intake }
        return Balance(days, logged.average().takeIf { logged.isNotEmpty() }, days.map { it.expenditure }.average().takeIf { days.isNotEmpty() } ?: 0.0, logged.size)
    }

    /** Trend weight change per week over the last 14 days (or 7 if that's all there is); null with less. */
    fun ratePerWeek(estimates: List<Estimate>): Double? {
        val last = estimates.lastOrNull() ?: return null
        val span = if (estimates.size > 14) 14 else if (estimates.size > 7) 7 else return null
        return (last.trend - estimates[estimates.size - 1 - span].trend) * 7 / span
    }

    /**
     * The day the trend reaches [target] at [perWeek] kg a week, or null when it's moving the other way, barely
     * moving (under 50 g a week), or already there.
     */
    fun forecast(today: Int, trend: Double, target: Double, perWeek: Double?): Int? {
        val rate = perWeek ?: return null
        val gap = target - trend
        if (abs(rate) < 0.05 || abs(gap) < 0.1 || gap * rate <= 0) return null
        return today + ceil(gap / rate * 7).toInt()
    }

    /** A day's intake (or a period's, divided by [days]) per nutrient; unknown amounts add nothing, and a nutrient no food has stays unknown (NaN). */
    fun total(entries: List<Entry>, days: Int = 1): Nutrients =
        entries.fold(Nutrients.of()) { sum, e -> sum + e.eaten }.times(1.0 / days)

    /**
     * The share of [entries]' calories from foods with at least 80 % of vitamins and minerals known. BLS and USDA
     * foods have them; quick adds, most own foods and Open Food Facts products don't, so their days read low.
     */
    fun coverage(entries: List<Entry>): Double? {
        val kcal = entries.sumOf { it.macros.kcal }
        if (kcal <= 0) return null
        val full = entries.filter { e -> References.MICROS.count { !e.per100[it].isNaN() } >= 0.8 * References.MICROS.size }.sumOf { it.macros.kcal }
        return full / kcal
    }

    /** Which foods supplied [n] in [entries], most first, as (name, amount); foods logged several times add up. */
    fun contributors(entries: List<Entry>, n: Nutrient): List<Pair<String, Double>> =
        entries.groupBy { it.name }.mapValues { (_, es) -> es.sumOf { e -> e.eaten[n].takeUnless { it.isNaN() } ?: 0.0 } }
            .filter { it.value > 0 }.toList().sortedByDescending { it.second }

    /** Days with a complete log: something logged and not marked incomplete. */
    fun loggedDays(entries: List<Entry>, incomplete: Set<Int>) = entries.map { it.day }.filter { it !in incomplete }.toSet()
}
