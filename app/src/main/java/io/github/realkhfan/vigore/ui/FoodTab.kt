package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Targets
import java.time.LocalDate
import kotlin.math.abs

/** How far ahead of today the Food tab goes. */
private const val DAYS_AHEAD = 400
val WEEKDAYS = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")

fun Iterable<Entry>.total(): Macros = fold(Macros.ZERO) { sum, e -> sum + e.macros }

/** Monday of [day]'s week. */
fun weekStart(day: Int) = day - LocalDate.ofEpochDay(day.toLong()).dayOfWeek.value + 1

/**
 * The timeline log for one day: week strip, totals, and one row per hour, each with its own +. Swipe sideways to
 * change days. [byDay] holds the entries of at least the shown week.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodTab(
    today: Int,
    day: Int,
    onDay: (Int) -> Unit,
    byDay: Map<Int, List<Entry>>,
    targetsFor: (Int) -> Targets?,
    nowMinute: Int,
    onAddAt: (day: Int, minute: Int) -> Unit,
    onEdit: (Entry) -> Unit,
    incomplete: Boolean = false,
    onToggleIncomplete: () -> Unit = {},
    onCopy: (List<Entry>) -> Unit = {},
    onRecipe: (List<Entry>) -> Unit = {},
    onDelete: (List<Entry>) -> Unit = {},
    water: Int? = null,
    waterGoal: Int = 0,
    onWater: () -> Unit = {},
    onGlass: () -> Unit = {},
    aiNote: String? = null,
    onAi: () -> Unit = {},
) {
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    // Long-press starts selecting; selected entries can be copied, saved as a recipe or deleted together.
    var selected by remember { mutableStateOf(setOf<Long>()) }
    LaunchedEffect(day) { selected = emptySet() }
    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    val dayEntries = byDay[day].orEmpty()
    val chosen = dayEntries.filter { it.id in selected }
    fun act(action: (List<Entry>) -> Unit) { action(chosen); selected = emptySet() }
    val pager = rememberPagerState(initialPage = day - FIRST_DAY) { today + DAYS_AHEAD - FIRST_DAY }
    val currentOnDay by rememberUpdatedState(onDay)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { currentOnDay(it + FIRST_DAY) } }
    LaunchedEffect(day) {
        val page = day - FIRST_DAY
        if (pager.settledPage != page) if (abs(pager.settledPage - page) > 7) pager.scrollToPage(page) else pager.animateScrollToPage(page)
    }

    Column(Modifier.fillMaxSize()) {
        if (chosen.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Default.Close, contentDescription = "Stop selecting") }
                Text("${chosen.size} selected", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { act(onCopy) }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy to other days") }
                IconButton(onClick = { act(onRecipe) }) { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = "Save as recipe") }
                IconButton(onClick = { act(onDelete) }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete") }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(dayText(day, today), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { picking = true }) { Icon(Icons.Outlined.CalendarMonth, contentDescription = "Pick a day") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More for this day") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (dayEntries.isNotEmpty()) {
                            DropdownMenuItem(text = { Text("Copy day…") }, onClick = { menu = false; onCopy(dayEntries) })
                            DropdownMenuItem(text = { Text("Select entries") }, onClick = { menu = false; selected = dayEntries.map { it.id }.toSet() })
                        }
                        DropdownMenuItem(text = { Text(if (incomplete) "Mark day as complete" else "Mark day as incomplete") }, onClick = { menu = false; onToggleIncomplete() })
                    }
                }
            }
        }
        if (incomplete) {
            Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    "Incomplete day: the coach won't trust this day's intake.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        if (aiNote != null) {
            Surface(
                onClick = onAi, color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 40.dp),
            ) {
                Text(aiNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }
        WeekStrip(day, today, byDay, targetsFor, onDay)
        TotalsRow(byDay[day].orEmpty().total(), targetsFor(day), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (water != null) WaterRow(water, waterGoal, onWater, onGlass, Modifier.padding(start = 16.dp, end = 4.dp))
        HorizontalDivider()
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0, key = { it }) { page ->
            val d = page + FIRST_DAY
            Timeline(
                byDay[d].orEmpty(), if (d == today) nowMinute else null, { onAddAt(d, it) }, selected,
                onTap = { e -> if (selected.isEmpty()) onEdit(e) else selected = if (e.id in selected) selected - e.id else selected + e.id },
                onLong = { e -> selected = selected + e.id },
                onHour = { entries -> if (selected.isNotEmpty()) selected = selected + entries.map { it.id } },
            )
        }
    }

    if (picking) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    state.selectedDateMillis?.let { onDay((it / DAY_MS).toInt().coerceIn(FIRST_DAY, today + DAYS_AHEAD - 1)) }
                }) { Text("Show") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}


/** Seven day circles, Monday to Sunday; each ring fills with that day's calories against the target. */
@Composable
private fun WeekStrip(day: Int, today: Int, byDay: Map<Int, List<Entry>>, targetsFor: (Int) -> Targets?, onDay: (Int) -> Unit) {
    val monday = weekStart(day)
    val ring = LocalMacroColors.current.kcal
    val selected = MaterialTheme.colorScheme.primaryContainer
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for (i in 0..6) {
            val d = monday + i
            val kcal = byDay[d].orEmpty().total().kcal
            val target = targetsFor(d)?.kcal ?: 0
            val share = if (target <= 0) 0f else (kcal / target).toFloat().coerceIn(0f, 1f)
            Column(
                Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable { onDay(d) }.padding(vertical = 4.dp)
                    .semantics { contentDescription = "${dayText(d, today)}, ${whole(kcal)} kcal" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(WEEKDAYS[i], style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize().padding(2.dp)) {
                        if (d == day) drawCircle(selected)
                        val stroke = 3.dp.toPx()
                        val inset = stroke / 2
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(ring.copy(alpha = 0.2f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        if (share > 0) drawArc(ring, -90f, 360f * share, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Text(
                        LocalDate.ofEpochDay(d.toLong()).dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (d == day) FontWeight.Bold else FontWeight.Normal,
                    )
                }
                Box(Modifier.size(4.dp).clip(CircleShape).then(if (d == today) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier))
            }
        }
    }
}

/** One row per hour (00:00 to 23:00) with a +, and the entries under their hour. [nowMinute] is set on today. */
@Composable
private fun Timeline(
    entries: List<Entry>,
    nowMinute: Int?,
    onAddAt: (Int) -> Unit,
    selected: Set<Long>,
    onTap: (Entry) -> Unit,
    onLong: (Entry) -> Unit,
    onHour: (List<Entry>) -> Unit,
) {
    val byHour = entries.groupBy { it.minute / 60 }
    // Today starts an hour before now; other days at their first meal, or at 07:00.
    fun startIndex(): Int {
        val hour = nowMinute?.let { maxOf(0, it / 60 - 1) } ?: entries.firstOrNull()?.minute?.div(60) ?: 7
        return (0 until hour).sumOf { 1 + (byHour[it]?.size ?: 0) }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startIndex())
    // A day's entries often arrive after its first frame: move to its first meal then, unless you already scrolled.
    var placed by remember { mutableStateOf(entries.isNotEmpty() || nowMinute != null) }
    LaunchedEffect(entries.isNotEmpty()) {
        if (!placed && entries.isNotEmpty()) {
            placed = true
            // Index 7 is the 07:00 row of an empty day, where the list started.
            if (!list.isScrollInProgress && list.firstVisibleItemIndex == 7) list.scrollToItem(startIndex())
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        for (hour in 0..23) {
            item(key = "h$hour") {
                HourRow(hour, nowMinute != null && nowMinute / 60 == hour, onLabel = { onHour(byHour[hour].orEmpty()) }) {
                    onAddAt(if (nowMinute != null && nowMinute / 60 == hour) nowMinute else hour * 60)
                }
            }
            items(byHour[hour].orEmpty(), key = { it.id }) { EntryRow(it, it.id in selected, onLongClick = { onLong(it) }) { onTap(it) } }
        }
    }
}

@Composable
private fun HourRow(hour: Int, now: Boolean, onLabel: () -> Unit, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // While selecting, tapping the hour selects its entries.
        Text(timeText(hour * 60), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clickable(onClick = onLabel))
        Box(Modifier.padding(start = 8.dp).size(6.dp).clip(CircleShape).then(if (now) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier))
        HorizontalDivider(Modifier.weight(1f).padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Add food at ${timeText(hour * 60)}") }
    }
}

@Composable
fun EntryRow(entry: Entry, selected: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val m = entry.macros
    Row(
        Modifier.fillMaxWidth().then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
            .heightIn(min = 48.dp).padding(start = 32.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(entry.meal, if (entry.isQuick) "Quick add" else amountText(entry.grams, entry.unit, entry.portion, entry.portionGrams), timeText(entry.minute)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("${whole(m.kcal)} kcal", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            MacroLine(m)
        }
    }
}

/** "P 13 · F 7 · C 53", each letter in its macro colour. */
@Composable
fun MacroLine(m: Macros) {
    val c = LocalMacroColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple("P", m.protein, c.protein), Triple("F", m.fat, c.fat), Triple("C", m.carbs, c.carbs)).forEach { (l, v, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                Text(" $l ${whole(v)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
