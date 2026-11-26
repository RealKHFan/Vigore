package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.realkhfan.vigore.data.Portion
import io.github.realkhfan.vigore.data.Store
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.BackupFormat
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Nutrients

/**
 * Changing a logged entry: its amount (in any unit, or by calories or a macro) or a quick add's numbers, and its
 * time; deleting it; or splitting a logged recipe into its ingredients ([onExplode], null for anything else).
 */
@Composable
fun EntryDialog(
    entry: Entry,
    portions: List<Portion>,
    onSave: (Entry) -> Unit,
    onDelete: () -> Unit,
    onExplode: (() -> Unit)?,
    onAddPortion: (String, Double) -> Unit,
    onDeletePortion: (Portion) -> Unit,
    onDismiss: () -> Unit,
) {
    var minute by remember { mutableIntStateOf(entry.minute) }
    var pickTime by remember { mutableStateOf(false) }
    val extra = @Composable {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Time", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { pickTime = true }) { Text(timeText(minute)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
            }
            if (onExplode != null) TextButton(onClick = onExplode) { Text("Split into ingredients") }
        }
    }
    if (entry.isQuick) {
        QuickEditDialog(entry, extra, onDismiss) { name, m -> onSave(Entry.quick(entry.day, minute, name, m).copy(id = entry.id)) }
    } else {
        AmountDialog(
            FoodItem(entry.food, entry.name, Store.sourceOf(entry.food), entry.per100, entry.unit), entry.grams,
            entry.portion?.let { Portion(entry.food, it, entry.portionGrams!!) }, portions, "Save", onDismiss,
            onConfirm = { grams, p -> onSave(entry.copy(grams = grams, minute = minute, portion = p?.name, portionGrams = p?.grams)) },
            onAddPortion = onAddPortion, onDeletePortion = onDeletePortion, extra = extra,
        )
    }
    if (pickTime) TimeDialog(minute, { pickTime = false }) { minute = it; pickTime = false }
}

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

/** Choosing one or more days to copy [count] entries to, on a month calendar. [from] is the day they're on. */
@Composable
fun CopyDialog(count: Int, from: Int, today: Int, onDismiss: () -> Unit, onCopy: (Set<Int>) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.from(LocalDate.ofEpochDay(from.toLong()))) }
    var chosen by remember { mutableStateOf(setOf<Int>()) }
    val last = today + 400
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Copy ${if (count == 1) "1 entry" else "$count entries"} to…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { month = month.minusMonths(1) }, enabled = month.atDay(1).toEpochDay() > FIRST_DAY) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                    }
                    Text(monthFormat.format(month), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    IconButton(onClick = { month = month.plusMonths(1) }, enabled = month.atEndOfMonth().toEpochDay() < last) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                    }
                }
                Row { listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su").forEach { Text(it, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) } }
                val first = month.atDay(1)
                val offset = first.dayOfWeek.value - 1
                val weeks = (offset + month.lengthOfMonth() + 6) / 7
                for (w in 0 until weeks) Row {
                    for (d in 0..6) {
                        val n = w * 7 + d - offset + 1
                        Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                            if (n in 1..month.lengthOfMonth()) {
                                val day = month.atDay(n).toEpochDay().toInt()
                                val on = day in chosen
                                val usable = day in FIRST_DAY..last && day != from
                                Box(
                                    Modifier.fillMaxSize().padding(2.dp).clip(CircleShape)
                                        .then(if (on) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier)
                                        .then(if (day == from) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape) else Modifier)
                                        .clickable(enabled = usable) { chosen = if (on) chosen - day else chosen + day }
                                        .semantics { contentDescription = dayText(day, today) + if (on) ", chosen" else "" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "$n", style = MaterialTheme.typography.bodyMedium,
                                        color = when {
                                            on -> MaterialTheme.colorScheme.onPrimary
                                            !usable -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                Text(if (chosen.isEmpty()) "Tap the days to copy to." else "${chosen.size} ${if (chosen.size == 1) "day" else "days"} chosen, same times.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onCopy(chosen) }, enabled = chosen.isNotEmpty()) { Text("Copy") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun QuickEditDialog(entry: Entry, extra: @Composable () -> Unit, onDismiss: () -> Unit, onSave: (String, Macros) -> Unit) {
    val m = entry.macros
    var name by remember { mutableStateOf(entry.name) }
    var kcal by remember { mutableStateOf(inputText(m.kcal)) }
    var protein by remember { mutableStateOf(inputText(m.protein)) }
    var fat by remember { mutableStateOf(inputText(m.fat)) }
    var carbs by remember { mutableStateOf(inputText(m.carbs)) }
    val range = 0.0..Nutrients.MAX
    val values = listOf(kcal, protein, fat, carbs).map { parseNumber(it.ifBlank { "0" }, range) }
    val ok = name.isNotBlank() && values.all { it != null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick add") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(BackupFormat.NAME) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumberField(kcal, { kcal = it }, "Calories", Modifier.fillMaxWidth(), "kcal", error = values[0] == null)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(protein, { protein = it }, "Protein", Modifier.weight(1f), "g", error = values[1] == null)
                    NumberField(fat, { fat = it }, "Fat", Modifier.weight(1f), "g", error = values[2] == null)
                    NumberField(carbs, { carbs = it }, "Carbs", Modifier.weight(1f), "g", error = values[3] == null)
                }
                extra()
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), Macros(values[0]!!, values[1]!!, values[2]!!, values[3]!!)) }, enabled = ok) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Entering or changing one day's weight. Body data: the dialog can't be captured in screenshots. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightDialog(day: Int, today: Int, kg: Double?, onSave: (Int, Double) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var d by remember { mutableIntStateOf(day) }
    var text by remember { mutableStateOf(kg?.let { inputText(it) } ?: "") }
    val value = parseNumber(text, 20.0..400.0)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Weight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DayPick(d, today) { d = it }
                NumberField(text, { text = it }, "Weight", Modifier.fillMaxWidth(), "kg", error = text.isNotBlank() && value == null)
                Text("One weigh-in per day; a new one replaces that day's.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onDelete != null) {
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(d, value!!) }, enabled = value != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "Day: Today" with a date picker for a past day up to today, for body data (the picker can't be captured either). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPick(day: Int, today: Int, onDay: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Day", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { open = true }) { Text(dayText(day, today)) }
    }
    if (open) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    state.selectedDateMillis?.let { onDay((it / DAY_MS).toInt().coerceIn(FIRST_DAY, today)) }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        ) { DatePicker(state) }
    }
}
