package io.github.realkhfan.vigore.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.Notices
import io.github.realkhfan.vigore.StepCounter
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.Reminders
import java.time.LocalDate

// ---- Water ----

@Composable
private fun WaterProgress(ml: Int, goal: Int) {
    LinearProgressIndicator(
        progress = { (ml.toFloat() / goal).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(4.dp),
        color = LocalMacroColors.current.kcal, trackColor = LocalMacroColors.current.kcal.copy(alpha = 0.2f),
        strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
    )
}

/** Under the Food tab's totals: the day's water, tap for the dialog, + for a glass. */
@Composable
fun WaterRow(ml: Int, goal: Int, onOpen: () -> Unit, onGlass: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.WaterDrop, contentDescription = null, tint = LocalMacroColors.current.kcal, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        Column(Modifier.weight(1f)) {
            Text("Water ${whole(ml.toDouble())} of ${whole(goal.toDouble())} ml", style = MaterialTheme.typography.bodyMedium)
            WaterProgress(ml, goal)
        }
        IconButton(onClick = onGlass) { Icon(Icons.Default.Add, contentDescription = "Add a glass of water, 250 ml") }
    }
}

@Composable
fun WaterCard(ml: Int, goal: Int, onOpen: () -> Unit, onAdd: (Int) -> Unit) {
    StatSection("Water", onOpen = onOpen) {
        Text("${whole(ml.toDouble())} of ${whole(goal.toDouble())} ml", style = MaterialTheme.typography.bodyLarge)
        WaterProgress(ml, goal)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onAdd(250) }) { Text("+250 ml") }
            FilledTonalButton(onClick = { onAdd(500) }) { Text("+500 ml") }
        }
    }
}

/** A day's water: glasses, another amount, taking some back, and the daily goal. Changes save at once. */
@Composable
fun WaterDialog(day: Int, today: Int, ml: Int, goal: Int, onAdd: (Int) -> Unit, onGoal: (Int) -> Unit, onDismiss: () -> Unit) {
    var other by remember { mutableStateOf("") }
    var goalText by remember { mutableStateOf(goal.toString()) }
    val amount = parseNumber(other, 1.0..5000.0)?.toInt()
    val newGoal = parseNumber(goalText, CoachData.WATER_GOALS.first.toDouble()..CoachData.WATER_GOALS.last.toDouble())?.toInt()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Water · ${dayText(day, today)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${whole(ml.toDouble())} of ${whole(goal.toDouble())} ml", style = MaterialTheme.typography.titleMedium)
                WaterProgress(ml, goal)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { onAdd(250) }) { Text("+250") }
                    FilledTonalButton(onClick = { onAdd(500) }) { Text("+500") }
                    OutlinedButton(onClick = { onAdd(-250) }, enabled = ml > 0) { Text("−250") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberField(other, { other = it }, "Other amount", Modifier.weight(1f), "ml", error = other.isNotBlank() && amount == null)
                    TextButton(onClick = { amount?.let(onAdd); other = "" }, enabled = amount != null) { Text("Add") }
                }
                NumberField(goalText, { goalText = it }, "Daily goal", Modifier.fillMaxWidth(), "ml", error = newGoal == null)
                MutedText("The DGE suggests about 1,500 ml of drinks a day; more when it's hot or you sweat.")
            }
        },
        confirmButton = { TextButton(onClick = { newGoal?.let { if (it != goal) onGoal(it) }; onDismiss() }, enabled = newGoal != null) { Text("Done") } },
    )
}

// ---- Steps ----

/** One bar per day, labelled with weekday letters when there are few. */
@Composable
fun StepBars(days: List<Int>, steps: Map<Int, Int>, modifier: Modifier = Modifier, height: Dp = 80.dp) {
    val bar = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceVariant
    val top = maxOf(steps.filterKeys { it in days }.values.maxOrNull() ?: 0, 1000)
    Column(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Steps for ${days.size} days" }) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val slot = size.width / days.size
            days.forEachIndexed { i, d ->
                val v = steps[d]
                val h = if (v == null) 2.dp.toPx() else maxOf(2.dp.toPx(), size.height * v / top)
                drawRect(if (v == null) empty else bar, Offset(i * slot + slot * 0.18f, size.height - h), Size(slot * 0.64f, h))
            }
        }
        if (days.size <= 7) Row {
            days.forEach { d ->
                Text(
                    WEEKDAYS[LocalDate.ofEpochDay(d.toLong()).dayOfWeek.value - 1], style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Average of the counted days before today, or null. */
private fun average(steps: Map<Int, Int>, today: Int, days: Int) =
    (today - days until today).mapNotNull { steps[it] }.takeIf { it.isNotEmpty() }?.average()

@Composable
fun StepsCard(today: Int, steps: Map<Int, Int>, on: Boolean, onOpen: () -> Unit) {
    StatSection("Steps", onOpen = onOpen) {
        if (!on) {
            MutedText("Count steps with the phone's own sensor. They help the expenditure estimate notice when your activity changes.")
            return@StatSection
        }
        Text("${whole((steps[today] ?: 0).toDouble())} today", style = MaterialTheme.typography.bodyLarge)
        average(steps, today, 7)?.let { MutedText("7-day average ${whole(it)}") }
        StepBars((today - 6..today).toList(), steps)
    }
}

@Composable
fun StepsScreen(steps: Map<Int, Int>, today: Int, resumeTick: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(StepCounter.isOn(context)) }
    var denied by remember { mutableStateOf(false) }
    val permitted = remember(resumeTick, denied) { StepCounter.permitted(context) }
    val sensor = remember { StepCounter.hasSensor(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (StepCounter.permitted(context)) { StepCounter.turnOn(context); on = true } else denied = true
    }
    fun switch(to: Boolean) {
        if (!to) { StepCounter.turnOff(context); on = false; return }
        if (StepCounter.permitted(context)) { StepCounter.turnOn(context); on = true; return }
        ask.launch(listOfNotNull(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 }).toTypedArray())
    }
    StatScreen("Steps", onClose) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Count steps", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(on, ::switch, enabled = sensor)
                }
                when {
                    !sensor -> MutedText("This phone has no step sensor.")
                    on && !permitted || denied -> {
                        MutedText("Vigore isn't allowed to count steps. Allow \"Physical activity\" in Vigore's app info, and keep its Sensors permission on.")
                        OutlinedButton(onClick = { openAppInfo(context) }) { Text("Open app info") }
                    }
                    on -> MutedText("Counting with a quiet notification, which Android needs to send step data to Vigore. On Android 14 and later you can swipe it away; counting goes on.")
                    else -> MutedText("Vigore asks for \"Physical activity\" and shows a quiet notification while it counts.")
                }
            }
        }
        if (on || steps.isNotEmpty()) StatSection("Last 30 days") {
            Text("${whole((steps[today] ?: 0).toDouble())} steps today", style = MaterialTheme.typography.bodyLarge)
            average(steps, today, 7)?.let { MutedText("7-day average ${whole(it)}") }
            average(steps, today, 30)?.let { MutedText("30-day average ${whole(it)}") }
            StepBars((today - 29..today).toList(), steps, height = 120.dp)
            if (on && steps[today] == null) MutedText("No steps yet today. If this stays empty while you walk, check Vigore's Sensors permission.")
        }
        MutedText(
            "Steps come from the phone's sensor, so only while you carry it. They never add calories to your targets: " +
                "when your daily steps change for a week or more, the expenditure estimate follows new weigh-ins faster.",
        )
    }
}

// ---- Reminders ----

private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

@Composable
private fun ReminderRow(title: String, note: String, minute: Int?, default: Int, enabled: Boolean = true, onChange: (Int?) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                MutedText(note)
            }
            Switch(minute != null, { onChange(if (it) default else null) }, enabled = enabled)
        }
        if (minute != null) TextButton(onClick = { picking = true }) { Text("At ${clock(minute)}", fontWeight = FontWeight.Medium) }
    }
    if (picking && minute != null) TimeDialog(minute, onDismiss = { picking = false }) { picking = false; onChange(it) }
}

/** Three optional reminders, each only when it still applies, at times you set. */
@Composable
fun RemindersScreen(data: CoachData, resumeTick: Int, onChange: (Reminders) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val allowed = remember(resumeTick, asked) { Notices.allowed(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true }
    val r = data.reminders
    fun change(new: Reminders) {
        if (new.any && !Notices.allowed(context) && Build.VERSION.SDK_INT >= 33 && !asked) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        onChange(new)
    }
    StatScreen("Reminders", onClose) {
        if (r.any && !allowed) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Notifications are off for Vigore, so reminders can't show.", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Open notification settings") }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                ReminderRow("Log food", "Only when nothing is logged that day.", r.food, 20 * 60) { change(r.copy(food = it)) }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ReminderRow("Weigh-in", "Only when you haven't weighed in that day.", r.weigh, 7 * 60 + 30) { change(r.copy(weigh = it)) }
                if (r.weigh != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WEEKDAYS.forEachIndexed { i, name ->
                        val d = i + 1
                        val chosen = d in r.weighDays
                        FilterChip(chosen, { change(r.copy(weighDays = if (chosen) r.weighDays - d else r.weighDays + d)) }, label = { Text(name) })
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                val checkInDay = data.profile?.checkInDay
                ReminderRow(
                    "Weekly check-in", checkInDay?.let { "On ${WEEKDAY_NAMES[it - 1]}, your check-in day, when it's due." } ?: "Set up your goal first.",
                    r.checkIn, 9 * 60, enabled = checkInDay != null,
                ) { change(r.copy(checkIn = it)) }
            }
        }
        MutedText("Reminders come within about 10 minutes of the time, so Vigore needs no permission for exact alarms. They say nothing about what you logged.")
    }
}
