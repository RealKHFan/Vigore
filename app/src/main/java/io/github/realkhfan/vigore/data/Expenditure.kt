package io.github.realkhfan.vigore.data

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One day for the estimate: the kcal eaten (null when the day isn't logged or is marked incomplete), the morning
 * weigh-in, and the day's steps when the step counter was on.
 */
data class DayIn(val intake: Double?, val weight: Double?, val steps: Int? = null)

/**
 * The estimate on one morning: trend weight (kg), expenditure (kcal/day) and its uncertainty. [paused] is true when
 * more than 3 of the 7 days before had no complete log, so weigh-ins moved the trend but not the expenditure.
 */
data class Estimate(val day: Int, val trend: Double, val expenditure: Double, val sd: Double, val paused: Boolean)

/**
 * Trend weight and expenditure estimated together by one small Kalman filter, MacroFactor's principle done openly:
 * each day the trend moves by (intake − expenditure) ÷ 7,700 kcal/kg, and each weigh-in corrects the trend and,
 * through the gap, the expenditure. Days without a weigh-in carry the prediction forward. Tuned on synthetic people
 * (FilterTest) to about 7 kcal average daily change, close to the 7.5 kcal MacroFactor reports for its V3.
 */
object Expenditure {
    private const val RHO = Coach.KCAL_PER_KG
    private const val SD_STEP = 10.0 // kcal: day-to-day random walk of the expenditure
    private const val SD_WEIGH = 0.65 // kg: water and scale noise of one weigh-in
    private const val SD_DRIFT = 0.01 // kg/day: trend changes not explained by energy
    private const val SD_UNKNOWN = 700.0 // kcal: what a day without a complete log may have held
    private const val LOG_ERROR = 0.10 // of logged intake
    const val SD_START = 300.0 // kcal: the start estimate is a formula, so real data takes over within weeks

    /** Days a goal change takes to move the expenditure by 4 × the change in weekly rate (predictive goal adjustment). */
    const val GOAL_DAYS = 14

    /**
     * Step-informed updates (MacroFactor's idea, Vigore's own rule): when the last 7 days' steps differ from the 21
     * days before by at least this many a day, the expenditure may move [STEP_BOOST] times as fast. Steps never add
     * calories; they only tell the filter to trust new weigh-ins sooner.
     */
    const val STEP_SHIFT = 2000.0
    private const val STEP_BOOST = 5.0

    /** The last 7 days' average steps (up to day [i]) minus the 21 days' before; null without 5 and 14 days counted. */
    fun stepShift(days: List<DayIn>, i: Int): Double? {
        val recent = (maxOf(0, i - 6)..i).mapNotNull { days[it].steps }
        val before = (maxOf(0, i - 27) until maxOf(0, i - 6)).mapNotNull { days[it].steps }
        if (recent.size < 5 || before.size < 14) return null
        return recent.average() - before.average()
    }

    /**
     * Runs over [days], where [days][i] is day [first] + i and day [first] has the first weigh-in. [start] is the
     * expenditure estimate before any data. [goalChanges] maps a day to the change in weekly rate starting there
     * (fraction of body weight per week, gaining positive): MacroFactor's predictive goal adjustment nudges the
     * expenditure by 4 × that change over [GOAL_DAYS] days, and prediction errors carry on from there.
     */
    fun run(first: Int, days: List<DayIn>, start: Double, goalChanges: Map<Int, Double> = emptyMap()): List<Estimate> {
        val out = ArrayList<Estimate>(days.size)
        var w = Double.NaN
        var t = start
        var pw = 0.0
        var pwt = 0.0
        var pt = SD_START * SD_START
        val r = SD_WEIGH * SD_WEIGH
        val nudges = mutableListOf<Pair<Int, Double>>() // (last day, kcal per day)
        for ((i, d) in days.withIndex()) {
            val day = first + i
            goalChanges[day]?.let { change -> nudges += (day + GOAL_DAYS - 1) to 4 * change * t / GOAL_DAYS }
            nudges.removeAll { it.first < day }
            t += nudges.sumOf { it.second }
            val unlogged = (maxOf(0, i - 7) until i).count { days[it].intake == null }
            val paused = unlogged > 3
            d.weight?.let { z ->
                if (w.isNaN()) {
                    w = z
                    pw = r
                    pwt = 0.0
                } else {
                    val s = pw + r
                    val kw = pw / s
                    val kt = if (paused) 0.0 else pwt / s
                    val gap = z - w
                    w += kw * gap
                    t += kt * gap
                    // Joseph form, right for the zeroed expenditure gain too.
                    val (a, b, c) = Triple(pw, pwt, pt)
                    pw = (1 - kw) * (1 - kw) * a + kw * kw * r
                    pwt = (1 - kw) * (b - kt * a) + kw * kt * r
                    pt = c - 2 * kt * b + kt * kt * a + kt * kt * r
                }
            }
            if (w.isNaN()) continue // only before the first weigh-in, which [first] should be
            out += Estimate(day, w, t, sqrt(pt), paused)
            // To the next morning. An unlogged day is assumed eaten at the estimated expenditure, with wide uncertainty.
            val intake = d.intake
            val sdIntake = if (intake == null) SD_UNKNOWN else LOG_ERROR * intake
            if (intake != null) w += (intake - t) / RHO
            val (a, b, c) = Triple(pw, pwt, pt)
            pw = a - 2 * b / RHO + c / (RHO * RHO) + SD_DRIFT * SD_DRIFT + sdIntake * sdIntake / (RHO * RHO)
            pwt = b - c / RHO
            val sdStep = if (abs(stepShift(days, i) ?: 0.0) >= STEP_SHIFT) SD_STEP * STEP_BOOST else SD_STEP
            pt = c + sdStep * sdStep
        }
        return out
    }
}
