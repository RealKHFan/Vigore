package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Balance
import io.github.realkhfan.vigore.data.BalanceDay
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.CoachState
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.Goal
import io.github.realkhfan.vigore.data.Nutrient
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Phase
import io.github.realkhfan.vigore.data.RefKind
import io.github.realkhfan.vigore.data.Reference
import io.github.realkhfan.vigore.data.References
import io.github.realkhfan.vigore.data.Stats
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.Targets
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@Composable
fun StatSection(title: String, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(
            (if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (onOpen != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
            content()
        }
    }
}

@Composable
fun MutedText(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatScreen(title: String, onClose: () -> Unit, secure: Boolean = false, content: @Composable () -> Unit) {
    if (secure) Secure()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

// ---- Expenditure and energy balance ----

/** "Deficit 340 kcal a day", or a surplus. */
private fun balanceText(b: Balance) = b.difference?.let { d -> "${if (d < 0) "Deficit" else "Surplus"} ${whole(abs(d))} kcal a day" }

/** "≈ 0.31 kg a week" of body weight, at 7,700 kcal per kg. */
private fun kgText(b: Balance) = b.kgPerWeek?.let { "≈ ${decimal(abs(it), 2)} kg of body weight a week" }

private fun phaseColor(goal: Goal, c: MacroColors): Color? = when (goal) {
    Goal.LOSE -> c.protein.copy(alpha = 0.10f)
    Goal.GAIN -> c.carbs.copy(alpha = 0.13f)
    Goal.MAINTAIN -> null
}

/**
 * Intake bars (complete days only) under the expenditure line, MacroFactor's energy balance chart, with losing and
 * gaining phases shaded behind. The bars start at the lower axis value, not at 0, so day-to-day changes show.
 */
@Composable
fun EnergyChart(days: List<BalanceDay>, phases: List<Phase>, modifier: Modifier = Modifier, height: Dp = 160.dp) {
    val c = LocalMacroColors.current
    val line = MaterialTheme.colorScheme.onSurface
    val grid = MaterialTheme.colorScheme.outlineVariant
    if (days.isEmpty()) {
        Box(modifier.fillMaxWidth().height(height / 2), contentAlignment = Alignment.Center) {
            MutedText("The estimate starts with your first weigh-in.", Modifier.padding(8.dp))
        }
        return
    }
    val values = days.mapNotNull { it.intake } + days.map { it.expenditure }
    val top = (values.max() * 1.05 / 100).toInt() * 100.0 + 100
    val bottom = (values.min() * 0.85 / 100).toInt() * 100.0
    val first = days.first().day
    val description = "Energy chart over ${days.size} days: expenditure ${whole(days.first().expenditure)} to ${whole(days.last().expenditure)} kcal, intake on ${days.count { it.intake != null }} logged days"
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description }) {
        Column(Modifier.height(height).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(whole(top), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(whole(bottom), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.weight(1f).height(height)) {
            val slot = size.width / days.size
            fun y(v: Double) = size.height * (1 - ((v - bottom) / (top - bottom)).toFloat().coerceIn(0f, 1f))
            phases.forEachIndexed { i, p ->
                val from = maxOf(p.start, first)
                val to = minOf(phases.getOrNull(i + 1)?.start ?: Int.MAX_VALUE, days.last().day + 1)
                val color = phaseColor(p.goal, c)
                if (color != null && from < to) drawRect(color, Offset((from - first) * slot, 0f), Size((to - from) * slot, size.height))
            }
            days.forEachIndexed { i, d ->
                d.intake?.let { v ->
                    val t = y(v)
                    drawRect(c.kcal.copy(alpha = 0.6f), Offset(i * slot + slot * 0.15f, t), Size(slot * 0.7f, size.height - t))
                }
            }
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            fun at(i: Int) = Offset(i * slot + slot / 2, y(days[i].expenditure))
            if (days.size == 1) drawCircle(line, 3.dp.toPx(), at(0))
            for (i in 1 until days.size) drawLine(line, at(i - 1), at(i), 2.5.dp.toPx(), StrokeCap.Round)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Key(c.kcal.copy(alpha = 0.6f), "Intake")
        Key(line, "Expenditure", thin = true)
        val last = days.last().day
        val goals = phases.filterIndexed { i, p -> p.start <= last && (phases.getOrNull(i + 1)?.start ?: Int.MAX_VALUE) > first }.map { it.goal }.toSet()
        if (Goal.LOSE in goals) Key(phaseColor(Goal.LOSE, c)!!, "Losing")
        if (Goal.GAIN in goals) Key(phaseColor(Goal.GAIN, c)!!, "Gaining")
    }
}

@Composable
private fun Key(color: Color, label: String, thin: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 12.dp, height = if (thin) 3.dp else 12.dp).clip(RoundedCornerShape(2.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
    }
}

/** The dashboard card: the last 30 days' chart and the 7-day balance. */
@Composable
fun EnergyCard(state: CoachState?, phases: List<Phase>, today: Int, onOpen: () -> Unit) {
    StatSection("Expenditure and energy balance", onOpen = onOpen) {
        val week = state?.let { Stats.balance(it.estimates, it.eaten, today, 7) }
        val now = state?.today
        Text(
            if (now != null) "Expenditure ${whole(now.expenditure)} kcal a day" else state?.let { "Starting estimate ${whole(it.expenditure)} kcal a day" } ?: "…",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (week != null) MutedText(balanceText(week)?.let { "Last 7 days: $it, ${kgText(week)}" } ?: "No complete days logged in the last 7 days")
        EnergyChart(state?.let { Stats.balance(it.estimates, it.eaten, today, 30).days }.orEmpty(), phases, height = 100.dp)
    }
}

/** Averages over 7, 30 or 90 days, as MacroFactor shows them. */
@Composable
fun EnergyScreen(state: CoachState?, phases: List<Phase>, today: Int, onClose: () -> Unit) {
    var length by rememberSaveable { mutableIntStateOf(30) }
    StatScreen("Energy balance", onClose, secure = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 30, 90).forEach { d -> FilterChip(selected = length == d, onClick = { length = d }, label = { Text("$d days") }) }
        }
        val b = state?.let { Stats.balance(it.estimates, it.eaten, today, length) }
        EnergyChart(b?.days.orEmpty(), phases, height = 200.dp)
        if (b != null && b.days.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    StatRow("Average expenditure", "${whole(b.expenditure)} kcal")
                    StatRow("Average intake", b.intake?.let { "${whole(it)} kcal" } ?: "–")
                    StatRow("Days logged completely", "${b.logged} of ${b.days.size}")
                    b.difference?.let { d ->
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        StatRow(if (d < 0) "Deficit a day" else "Surplus a day", "${whole(abs(d))} kcal")
                        StatRow("A week", "${whole(abs(d) * 7)} kcal")
                        StatRow("As body weight", "${decimal(abs(b.kgPerWeek!!), 2)} kg a week")
                    }
                }
            }
        }
        MutedText(
            "Expenditure is the estimate each morning from your log and weigh-ins. Intake counts only complete days: " +
                "not today, not days marked incomplete, not days without food. About 7,700 kcal make one kg of body weight. " +
                "Bars start at the lower axis value, not at zero.",
        )
    }
}

// ---- Nutrients ----

private val MACROS = Nutrient.entries.filter { it < Nutrient.SODIUM }
private val MINERALS = Nutrient.entries.filter { it >= Nutrient.SODIUM && it <= Nutrient.SELENIUM }
private val VITAMINS = Nutrient.entries.filter { it > Nutrient.SELENIUM }

/** Reference values for this person: D-A-CH, and their own targets for energy and macros. */
fun references(data: CoachData, today: Int, targets: Targets?): Map<Nutrient, Reference> {
    val p = data.profile ?: return emptyMap()
    val kcal = targets?.kcal?.toDouble() ?: 2000.0
    val own = targets?.let {
        mapOf(
            Nutrient.ENERGY to Reference(it.kcal.toDouble(), note = "Your target"), Nutrient.PROTEIN to Reference(it.protein.toDouble(), note = "Your target"),
            Nutrient.FAT to Reference(it.fat.toDouble(), note = "Your target"), Nutrient.CARBS to Reference(it.carbs.toDouble(), note = "Your target"),
        )
    }.orEmpty()
    return References.forAdult(p.sex, LocalDate.ofEpochDay(today.toLong()).year - p.birthYear, kcal) + own
}

/** Small amounts with decimals, so 0.9 mg copper doesn't read as 1. */
fun amountText(v: Double): String = when {
    v.isNaN() -> "–"
    v < 1 -> decimal(v, 2)
    v < 10 -> decimal(v, 1)
    else -> whole(v)
}

@Composable
fun NutrientRow(n: Nutrient, amount: Double, ref: Reference?, pinned: Boolean? = null, onPin: () -> Unit = {}, onClick: (() -> Unit)? = null) {
    val c = LocalMacroColors.current
    val share = if (ref == null || amount.isNaN() || ref.amount <= 0) null else amount / ref.amount
    val over = ref?.kind == RefKind.LIMIT && (share ?: 0.0) > 1
    val reached = ref?.kind == RefKind.REACH && (share ?: 0.0) >= 1
    val refText = ref?.let { r -> if (r.kind == RefKind.LIMIT) "of the ${amountText(r.amount)} ${n.unit} limit" else "of ${amountText(r.amount)} ${n.unit}" }
    val salt = if (n == Nutrient.SODIUM && !amount.isNaN()) " (${decimal(amount * 2.5 / 1000, 1)} g salt)" else ""
    Row(
        (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (pinned != null) IconButton(onClick = onPin) {
            Icon(if (pinned) Icons.Filled.Star else Icons.Outlined.StarOutline, contentDescription = if (pinned) "Unpin ${n.label} from the dashboard" else "Pin ${n.label} to the dashboard", tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(n.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(if (amount.isNaN()) "no data" else "${amountText(amount)} ${n.unit}$salt", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (over) c.overText else MaterialTheme.colorScheme.onSurface)
            }
            if (share != null) {
                LinearProgressIndicator(
                    progress = { share.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).height(4.dp),
                    color = when { over -> c.overText; reached -> c.carbs; else -> MaterialTheme.colorScheme.primary },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                )
            }
            if (refText != null) MutedText("${if (share != null) "${whole(share * 100)} % " else ""}$refText" + ref.note.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty())
        }
    }
}

/** The pinned nutrients today, on the dashboard. */
@Composable
fun NutrientsCard(data: CoachData, today: Int, todayEntries: List<Entry>, targets: Targets?, onOpen: () -> Unit) {
    StatSection("Nutrients today", onOpen = onOpen) {
        val totals = remember(todayEntries) { Stats.total(todayEntries) }
        val refs = references(data, today, targets)
        if (data.pinned.isEmpty()) MutedText("Pin nutrients with the star in the nutrient overview to see them here.")
        data.pinned.sorted().forEach { NutrientRow(it, totals[it], refs[it]) }
        Stats.coverage(todayEntries)?.takeIf { it < 0.95 }?.let { MutedText(coverageText(it)) }
    }
}

private fun coverageText(share: Double) =
    "${whole(share * 100)} % of these calories come from foods with vitamin and mineral data. Quick adds and most packaged foods have none, so vitamins and minerals read low."

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/**
 * Every nutrient against its reference, for one day or as the average of the complete days in the last 7 or 30;
 * tap one for the foods that supplied it, star it to pin it to the dashboard.
 */
@Composable
fun NutrientsScreen(store: Store, data: CoachData, today: Int, incomplete: Set<Int>, onPin: (Nutrient) -> Unit, onClose: () -> Unit) {
    var length by rememberSaveable { mutableIntStateOf(1) }
    var end by rememberSaveable { mutableIntStateOf(today) }
    var showing by remember { mutableStateOf<Nutrient?>(null) }
    val from = end - length + 1
    val entries by produceState(emptyList<Entry>(), from, end) { store.log.entries(from, end).collect { value = it } }
    // A day is shown as logged; an average uses only complete days, never today.
    val used = if (length == 1) entries else entries.filter { it.day !in incomplete && it.day < today }
    val days = used.map { it.day }.distinct().size
    val totals = remember(used, days) { if (days == 0) Nutrients.of() else Stats.total(used, days) }
    val refs = references(data, today, data.targetsFor(end))
    StatScreen("Nutrients", onClose, secure = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1 to "Day", 7 to "7 days", 30 to "30 days").forEach { (d, label) ->
                FilterChip(selected = length == d, onClick = { length = d; end = if (d == 1) today else today - 1 }, label = { Text(label) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { end -= length }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Earlier") }
            Text(
                if (length == 1) dayText(end, today) else "${shortDay.format(LocalDate.ofEpochDay(from.toLong()))} – ${shortDay.format(LocalDate.ofEpochDay(end.toLong()))}",
                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
            )
            val last = if (length == 1) today else today - 1
            IconButton(onClick = { end = minOf(end + length, last) }, enabled = end < last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Later") }
        }
        when {
            length > 1 && days == 0 -> MutedText("No complete days in this range. Days marked incomplete and today don't count.")
            length > 1 -> MutedText("Average of $days complete ${if (days == 1) "day" else "days"}.")
            end in incomplete -> MutedText("This day is marked incomplete.")
        }
        Stats.coverage(used)?.takeIf { it < 0.95 }?.let { MutedText(coverageText(it)) }
        listOf("Energy and macros" to MACROS, "Minerals" to MINERALS, "Vitamins" to VITAMINS).forEach { (title, list) ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 4.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                    list.forEach { n -> NutrientRow(n, totals[n], refs[n], n in data.pinned, { onPin(n) }) { showing = n } }
                }
            }
        }
        MutedText(
            "Reference values: D-A-CH (DGE, ÖGE) for healthy adults, from your sex and age; energy and macros are your targets. " +
                "A reference is an amount that covers nearly everyone's need, so a little below it on one day is no deficiency.",
        )
    }
    showing?.let { n ->
        val list = Stats.contributors(used, n)
        val total = list.sumOf { it.second }
        AlertDialog(
            onDismissRequest = { showing = null },
            title = { Text(n.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (list.isEmpty()) Text("None of these foods has a value for ${n.label.lowercase()}.")
                    else MutedText(if (length == 1) "Which foods supplied it" else "Which foods supplied it, in total over these $days days")
                    list.take(15).forEach { (name, v) ->
                        Row {
                            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 2)
                            Text("${amountText(v)} ${n.unit} · ${whole(v / total * 100)} %", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showing = null }) { Text("Close") } },
        )
    }
}

// ---- Consistency ----

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

/** A month of days with a complete food log (filled) and days weighed (dot), MacroFactor's consistency calendar. */
@Composable
fun ConsistencyCard(today: Int, logged: Set<Int>, incomplete: Set<Int>, weighed: Set<Int>) {
    var back by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.from(LocalDate.ofEpochDay(today.toLong())).minusMonths(back.toLong())
    val first = month.atDay(1).toEpochDay().toInt()
    val length = month.lengthOfMonth()
    val food = (first until first + length).count { it in logged && it !in incomplete }
    val scale = (first until first + length).count { it in weighed }
    StatSection("Consistency") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { back++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month") }
            Text(monthFormat.format(month), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            IconButton(onClick = { back-- }, enabled = back > 0) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month") }
        }
        val filled = MaterialTheme.colorScheme.primaryContainer
        val onFilled = MaterialTheme.colorScheme.onPrimaryContainer
        val dot = MaterialTheme.colorScheme.primary
        Row { WEEKDAYS.forEach { Text(it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)) } }
        val lead = month.atDay(1).dayOfWeek.value - 1
        (0 until (lead + length + 6) / 7).forEach { week ->
            Row {
                (0 until 7).forEach { col ->
                    val n = week * 7 + col - lead + 1
                    val day = first + n - 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (n in 1..length) {
                            val ate = day in logged && day !in incomplete
                            Box(
                                Modifier.fillMaxSize().clip(CircleShape).then(if (ate) Modifier.background(filled) else Modifier)
                                    .clearAndSetSemantics { contentDescription = "$n: " + listOfNotNull("food logged".takeIf { ate }, "weighed".takeIf { day in weighed }).ifEmpty { listOf("nothing") }.joinToString(", ") },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$n", style = MaterialTheme.typography.labelMedium,
                                    color = if (ate) onFilled else if (day > today) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                                )
                                if (day in weighed) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).size(4.dp).clip(CircleShape).background(dot))
                            }
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(filled))
                Text("Food logged: $food days", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                Text("Weighed: $scale days", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}
