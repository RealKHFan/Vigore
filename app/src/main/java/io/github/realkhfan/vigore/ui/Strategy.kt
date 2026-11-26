package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Coach
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.CoachState
import io.github.realkhfan.vigore.data.Goal
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Profile
import io.github.realkhfan.vigore.data.Program
import io.github.realkhfan.vigore.data.Targets
import io.github.realkhfan.vigore.data.weekday
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The week's average day. */
private fun List<Targets>.average() = Macros(
    map { it.kcal }.average(), map { it.protein }.average(), map { it.fat }.average(), map { it.carbs }.average(),
)

/** "Lose 0.5 % a week (0.41 kg)" or "Maintain 80 kg". */
private fun goalText(goal: Goal, rate: Double, goalWeight: Double, weight: Double) = when (goal) {
    Goal.MAINTAIN -> "Maintain ${decimal(goalWeight)} kg"
    else -> "${goal.label} ${decimal(rate, 2)} % a week (${decimal(weight * rate / 100, 2)} kg)"
}

/** "+60" or "−40". */
private fun signed(v: Double) = (if (v >= 0) "+" else "−") + whole(abs(v))

/**
 * Monday to Sunday as stacked bars, MacroFactor's program view: each day's calories on top, its protein, fat and
 * carbs as blocks in their colours, the bars scaled to the highest day. [today] is underlined.
 */
@Composable
fun WeekBars(week: List<Targets>, today: Int? = null) {
    val c = LocalMacroColors.current
    val most = week.maxOf { it.kcal }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        week.forEachIndexed { i, t ->
            Column(
                Modifier.weight(1f).clearAndSetSemantics {
                    contentDescription = "${WEEKDAYS[i]}: ${t.kcal} kcal, protein ${t.protein} g, fat ${t.fat} g, carbs ${t.carbs} g"
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(whole(t.kcal.toDouble()), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                val height = 110.dp * t.kcal / most
                val parts = listOf(t.protein * 4.0 to c.protein, t.fat * 9.0 to c.fat, t.carbs * 4.0 to c.carbs)
                val sum = parts.sumOf { it.first }.coerceAtLeast(1.0)
                Column(Modifier.padding(top = 4.dp).fillMaxWidth().height(height).clip(RoundedCornerShape(6.dp))) {
                    parts.forEach { (kcal, color) -> if (kcal > 0) Box(Modifier.fillMaxWidth().weight(kcal.toFloat()).background(color)) }
                    if (sum <= 1.0) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                }
                Text(
                    WEEKDAYS[i], style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp),
                    fontWeight = if (today != null && weekday(today) == i + 1) FontWeight.Bold else FontWeight.Normal,
                    color = if (today != null && weekday(today) == i + 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Check-in countdown, the program's week, the goal with today's trend weight and expenditure, and past check-ins.
 * [state] is null while the estimate is being worked out.
 */
@Composable
fun StrategyTab(data: CoachData, state: CoachState?, today: Int, onCheckIn: () -> Unit, onReopen: () -> Unit = {}, onChange: () -> Unit) {
    Secure()
    val p = data.profile
    val week = data.week
    var reopening by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Strategy", style = MaterialTheme.typography.headlineSmall)
        if (p == null || week == null) {
            Section("No targets yet") { Button(onClick = onChange) { Text("Set up") } }
            return@Column
        }
        val next = data.nextCheckIn() ?: today
        val left = (next - today).coerceAtLeast(0)
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(84.dp).semantics(mergeDescendants = true) {}, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { (7 - left) / 7f }, modifier = Modifier.fillMaxSize(), strokeWidth = 6.dp)
                    Text(if (left == 0) "✓" else "$left", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when (left) { 0 -> "Check-in ready"; 1 -> "1 day until check-in"; else -> "$left days until check-in" },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onCheckIn, enabled = left == 0) { Text("Check in") }
                        OutlinedButton(onClick = onChange) { Text("Goal") }
                    }
                }
            }
        }
        Section("Program") {
            Text(
                if (p.program == Program.COACHED) "Coached · ${p.style.label} · ${p.protein.label} protein" else "Collaborative",
                style = MaterialTheme.typography.bodyLarge,
            )
            data.since?.let { Muted("Since ${dayText(it, today)} · check-ins on ${WEEKDAY_NAMES[p.checkInDay - 1]}s") }
            WeekBars(week, today)
            val avg = week.average()
            Text("${whole(avg.kcal)} kcal a day on average", style = MaterialTheme.typography.bodyLarge)
            MacroLine(avg)
            if (p.program == Program.COACHED && p.floor > 0) Muted("No day below ${whole(p.floor.toDouble())} kcal.")
            OutlinedButton(onClick = onChange) { Text("Change program") }
        }
        Section("Goal") {
            val phase = data.phases.lastOrNull()
            Text(goalText(p.goal, p.rate, p.goalWeight, state?.trend ?: p.weightKg), style = MaterialTheme.typography.bodyLarge)
            phase?.let { Muted("Since ${dayText(it.start, today)}") }
            when {
                state == null -> {}
                state.today == null -> Muted(
                    "Expenditure ${whole(state.expenditure)} kcal a day, a starting estimate. Vigore learns your real one from your log and weigh-ins.",
                )
                else -> {
                    val e = state.today!!
                    Text("Trend weight ${decimal(e.trend)} kg · Expenditure ${whole(e.expenditure)} kcal a day", style = MaterialTheme.typography.bodyLarge)
                    if (e.paused) Muted("The expenditure is on hold: more than 3 of the last 7 days have no complete log. Weigh-ins still move the trend.")
                }
            }
            if (p.program == Program.COACHED) Muted("Fat never goes below ${decimal(Coach.FAT_MIN_PER_KG * (state?.trend ?: p.weightKg), 0)} g a day (0.6 g per kg).")
            data.previousGoal()?.let { g ->
                val text = goalText(g.goal, g.rate, g.goalWeight, state?.trend ?: p.weightKg)
                OutlinedButton(onClick = { reopening = true }, enabled = state != null) { Text("Reopen previous goal") }
                if (reopening) AlertDialog(
                    onDismissRequest = { reopening = false },
                    title = { Text("Reopen “$text”?") },
                    text = { Text("Your goal from ${dayInText(g.start, today)} comes back as a new phase, with targets from today's estimate, as when you change the goal.") },
                    confirmButton = { TextButton(onClick = { reopening = false; onReopen() }) { Text("Reopen") } },
                    dismissButton = { TextButton(onClick = { reopening = false }) { Text("Cancel") } },
                )
            }
        }
        Section("Check-ins") {
            if (data.checkIns.isEmpty()) Muted("Your first check-in is ${dayInText(next, today)}.")
            data.checkIns.reversed().take(8).forEachIndexed { i, c ->
                if (i > 0) HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(dayText(c.day, today), style = MaterialTheme.typography.bodyLarge)
                        Muted("Expenditure ${whole(c.expenditure.toDouble())} kcal" + (c.trend?.let { " · trend ${decimal(it)} kg" } ?: ""))
                    }
                    Text(
                        if (c.accepted) "${whole(c.kcal.toDouble())} kcal" else "Kept",
                        style = MaterialTheme.typography.bodyMedium, color = if (c.accepted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

val WEEKDAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

/**
 * The weekly check-in: what the week showed and the targets it gives, with Accept or Keep current. The targets are
 * made the same way as when the program was set up, from today's expenditure estimate and trend weight.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckInScreen(data: CoachData, state: CoachState?, today: Int, onDone: (accept: Boolean) -> Unit, onClose: () -> Unit) {
    Secure()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Weekly check-in") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
            )
        },
    ) { padding ->
        val p = data.profile
        val old = data.week
        if (p == null || old == null || state == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val trend = state.trend ?: p.weightKg
        val new = Coach.week(p, state.expenditure, trend)
        val before = old.average().kcal
        val after = new.average().kcal
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("Your week") {
                val e = state.today
                val last = data.checkIns.lastOrNull()?.expenditure?.toDouble() ?: old.first().expenditure.toDouble()
                Text("Expenditure ${whole(state.expenditure)} kcal a day", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                Muted("${signed(state.expenditure - last)} kcal since ${if (data.checkIns.isEmpty()) "your targets were set" else "the last check-in"}.")
                if (e == null) {
                    Text("No weigh-ins yet, so this is still the starting estimate.", style = MaterialTheme.typography.bodyLarge)
                } else {
                    val change = state.weekAgo?.let { e.trend - it.trend }
                    Text("Trend weight ${decimal(e.trend)} kg" + (change?.let { ", ${signed100(it)} kg this week" } ?: ""), style = MaterialTheme.typography.bodyLarge)
                    if (e.paused) Muted("More than 3 of the last 7 days have no complete log, so the expenditure didn't change this week.")
                }
                Text(
                    if (state.logged == 0) "No complete days logged this week." else "You ate ${whole(state.intake!!)} kcal a day on average on ${state.logged} logged ${if (state.logged == 1) "day" else "days"}.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Section("New targets") {
                Text("${whole(after)} kcal a day on average", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                Muted("${signed((after - before).roundToInt().toDouble())} kcal from your current ${whole(before)} kcal.")
                Text(reason(p, state.expenditure, trend), style = MaterialTheme.typography.bodyMedium)
                WeekBars(new, today)
                MacroLine(new.average())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(onClick = { onDone(false) }) { Text("Keep current") }
                Button(onClick = { onDone(true) }) { Text("Accept") }
            }
            Muted("Either way, the next check-in is in a week.")
        }
    }
}

/** "+0.3" or "−0.4" (one decimal). */
private fun signed100(v: Double) = (if (v >= 0) "+" else "−") + decimal(abs(v))

/** Why the average day is what it is, in one sentence. */
private fun reason(p: Profile, expenditure: Double, trend: Double): String {
    val week = abs(Coach.weeklyFraction(p)) * trend
    return when (p.goal) {
        Goal.MAINTAIN -> (p.goalWeight - trend).let { gap ->
            if (abs(gap) <= Coach.MAINTAIN_BAND) "Your trend is within ${decimal(Coach.MAINTAIN_BAND)} kg of your goal weight, so your calories follow your expenditure."
            else "Your trend is ${decimal(abs(gap))} kg ${if (gap < 0) "above" else "below"} your goal weight, so your calories nudge you back by about ${whole(Coach.NUDGE * trend * 1000)} g a week."
        }
        Goal.LOSE -> "Losing ${decimal(week, 2)} kg a week takes about ${whole(week * Coach.KCAL_PER_KG / 7)} kcal a day less than your expenditure."
        Goal.GAIN -> "Gaining ${decimal(week, 2)} kg a week takes about ${whole(week * Coach.KCAL_PER_KG / 7)} kcal a day more than your expenditure."
    }
}
