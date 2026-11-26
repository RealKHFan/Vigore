package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import io.github.realkhfan.vigore.data.Coach
import io.github.realkhfan.vigore.data.Estimate
import io.github.realkhfan.vigore.data.Goal
import io.github.realkhfan.vigore.data.Profile
import io.github.realkhfan.vigore.data.Stats
import io.github.realkhfan.vigore.data.WeighIn

/**
 * Weigh-ins of the last [days] days as dots, and the trend weight from the coach's estimates as a line. Water and
 * food in the gut make single weigh-ins jump; the trend is what changes in body mass.
 */
@Composable
fun WeightChart(weighIns: List<WeighIn>, today: Int, days: Int, modifier: Modifier = Modifier, trend: List<Estimate> = emptyList()) {
    val first = today - days + 1
    val shown = weighIns.filter { it.day in first..today }
    val line = trend.filter { it.day in first..today }
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    if (shown.isEmpty()) {
        Box(modifier.height(140.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No weigh-ins in this range yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val values = shown.map { it.kg } + line.map { it.trend }
    val low = values.min()
    val high = values.max()
    val pad = maxOf(0.5, (high - low) * 0.15)
    val bottom = low - pad
    val span = high - low + 2 * pad
    val description = "Weight chart, ${decimal(low)} to ${decimal(high)} kg over $days days" + (line.lastOrNull()?.let { ", trend now ${decimal(it.trend)} kg" } ?: "")
    Row(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Column(Modifier.height(140.dp).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(decimal(high), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(decimal(low), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.weight(1f).height(140.dp)) {
            fun at(day: Int, kg: Double) = Offset(
                size.width * (day - first) / (days - 1).coerceAtLeast(1),
                size.height * (1 - ((kg - bottom) / span).toFloat()),
            )
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            if (line.size > 1) {
                line.zipWithNext { a, b -> drawLine(color, at(a.day, a.trend), at(b.day, b.trend), 2.5.dp.toPx()) }
                shown.forEach { drawCircle(color.copy(alpha = 0.45f), 3.dp.toPx(), at(it.day, it.kg)) }
            } else {
                shown.zipWithNext { a, b -> drawLine(color.copy(alpha = 0.5f), at(a.day, a.kg), at(b.day, b.kg), 2.dp.toPx()) }
                shown.forEach { drawCircle(color, 3.5.dp.toPx(), at(it.day, it.kg)) }
            }
        }
    }
}

/** "+0.25" or "−0.42". */
private fun signedKg(v: Double) = (if (v >= 0) "+" else "−") + decimal(abs(v), 2)

/**
 * The trend weight, its change a week (over the last two weeks) against the goal's, and when the target weight is
 * reached at that rate; the forecast only shows while the trend moves towards the target.
 */
@Composable
fun TrendSummary(estimates: List<Estimate>, profile: Profile?, today: Int, modifier: Modifier = Modifier) {
    val now = estimates.lastOrNull() ?: return
    val rate = Stats.ratePerWeek(estimates)
    Column(modifier) {
        MutedText(
            "Trend ${decimal(now.trend)} kg" + rate?.let { " · ${signedKg(it)} kg a week" }.orEmpty() +
                profile?.takeIf { it.goal != Goal.MAINTAIN }?.let { " (goal ${signedKg(Coach.weeklyFraction(it) * now.trend)})" }.orEmpty(),
        )
        profile?.takeIf { it.goal != Goal.MAINTAIN && it.targetWeight > 0 }?.let { p ->
            val target = decimal(p.targetWeight)
            // Within 0.1 kg counts as there, as in Stats.forecast.
            val reached = if (p.goal == Goal.LOSE) now.trend <= p.targetWeight + 0.1 else now.trend >= p.targetWeight - 0.1
            val day = Stats.forecast(today, now.trend, p.targetWeight, rate)
            MutedText(
                when {
                    reached -> "Target weight $target kg reached"
                    day != null -> "$target kg around ${dayText(day, today)} at this rate"
                    else -> "No forecast for $target kg while the trend isn't moving towards it"
                },
            )
        }
    }
}

/** Every weigh-in, newest first, with a chart; tap one to change or delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightScreen(weighIns: List<WeighIn>, today: Int, onAdd: () -> Unit, onEdit: (WeighIn) -> Unit, onClose: () -> Unit, trend: List<Estimate> = emptyList(), profile: Profile? = null) {
    Secure()
    var range by rememberSaveable { mutableIntStateOf(90) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Weight") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Log weight") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30 to "30 days", 90 to "90 days", 365 to "1 year").forEach { (d, label) ->
                        FilterChip(selected = range == d, onClick = { range = d }, label = { Text(label) })
                    }
                }
                WeightChart(weighIns, today, range, Modifier.padding(16.dp), trend)
                if (trend.isNotEmpty()) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    TrendSummary(trend, profile, today)
                    MutedText("Single weigh-ins move with water and food; the trend shows what's changing.")
                }
                HorizontalDivider()
            }
            items(weighIns.sortedByDescending { it.day }, key = { it.day }) { w ->
                Row(Modifier.fillMaxWidth().clickable { onEdit(w) }.heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dayText(w.day, today), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text("${decimal(w.kg)} kg", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
