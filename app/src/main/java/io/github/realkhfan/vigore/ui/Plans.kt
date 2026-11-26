package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Gear
import io.github.realkhfan.vigore.data.Plan
import io.github.realkhfan.vigore.data.PlanDay
import io.github.realkhfan.vigore.data.PlanExercise
import io.github.realkhfan.vigore.data.Program
import io.github.realkhfan.vigore.data.Programs
import io.github.realkhfan.vigore.data.Split
import io.github.realkhfan.vigore.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Mo, We, Fr". */
fun weekdaysText(days: Set<Int>) = days.sorted().joinToString(", ") { WEEKDAYS[it - 1] }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekdayRow(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    MultiChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        WEEKDAYS.forEachIndexed { i, label ->
            val d = i + 1
            SegmentedButton(
                checked = d in days, onCheckedChange = { onChange(if (d in days) days - d else days + d) },
                shape = SegmentedButtonDefaults.itemShape(i, 7), icon = {},
            ) { Text(label, maxLines = 1) }
        }
    }
}

/**
 * The workout plan: made from days a week and equipment, then every day, exercise, set count, rep range and target
 * RIR can be changed. [onPick] opens the exercise list to add to a day or swap the exercise at an index.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(store: Store, onPick: (dayId: Int, index: Int?) -> Unit, onClose: () -> Unit) {
    val plan = store.coach.data.training.plan
    var making by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (plan == null || making) "New workout plan" else "Workout plan") },
                navigationIcon = { IconButton(onClick = { if (making) making = false else onClose() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (plan == null || making) NewPlan(store, plan) { making = false }
            else PlanEditor(store, plan, onPick, onNew = { making = true })
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))

@Composable
private fun NewPlan(store: Store, old: Plan?, onMade: () -> Unit) {
    val scope = rememberCoroutineScope()
    var count by rememberSaveable { mutableIntStateOf(3) }
    var ppl by rememberSaveable { mutableStateOf(false) }
    var gear by rememberSaveable { mutableStateOf(Gear.GYM) }
    var days by rememberSaveable { mutableStateOf(Programs.weekdays(3).sorted().joinToString("")) }
    val weekdays = days.map { it.digitToInt() }.toSet()
    val split = when (count) {
        2 -> Split.FULL_BODY_2
        3 -> if (ppl) Split.PUSH_PULL_LEGS_3 else Split.FULL_BODY_3
        4 -> Split.UPPER_LOWER
        else -> Split.PUSH_PULL_LEGS_6
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            MutedText("Vigore makes a plan with about 10 hard sets per muscle a week, rep ranges and how many reps to keep in reserve. You can change all of it afterwards.")
        }
        item {
            Heading("Days a week")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2, 3, 4, 6).forEach { n ->
                    FilterChip(count == n, { count = n; days = Programs.weekdays(n).sorted().joinToString("") }, label = { Text("$n") }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        item {
            Heading("Split")
            if (count == 3) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!ppl, { ppl = false }, label = { Text("Full body") })
                FilterChip(ppl, { ppl = true }, label = { Text("Push/Pull/Legs") })
            } else Text(split.label, style = MaterialTheme.typography.bodyLarge)
        }
        item {
            Heading("Equipment")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Gear.entries.forEach { g -> FilterChip(gear == g, { gear = g }, label = { Text(g.label) }) }
            }
            if (gear == Gear.HOME) MutedText(
                "No bench: a pull-up bar, dip bars, rings you can hang at different heights, and light dumbbells. Mostly your body weight, legs one at a time, and higher reps. Where an exercise says bench, a sturdy chair or the sofa works. Add your dumbbells in Plates and rest so the plan only uses those.",
            )
        }
        item {
            Heading("Training days")
            WeekdayRow(weekdays) { days = it.sorted().joinToString("") }
            MutedText("The workouts come in turn, so a missed day doesn't skip one. The days show on the dashboard and can give your training days more calories.")
        }
        item {
            Button(
                onClick = {
                    scope.launch {
                        val firstId = maxOf(old?.nextId ?: 1, (store.log.maxPlanDay() ?: 0) + 1)
                        store.savePlan(Programs.make(split, gear, weekdays, withContext(Dispatchers.IO) { store.library }, firstId))
                        onMade()
                    }
                },
                enabled = weekdays.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) { Text(if (old == null) "Make plan" else "Make plan (replaces yours)") }
        }
    }
}

@Composable
private fun PlanEditor(store: Store, plan: Plan, onPick: (Int, Int?) -> Unit, onNew: () -> Unit) {
    var renaming by remember { mutableStateOf<Pair<Int?, String>?>(null) } // day id (null: the plan) and its name
    var editing by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val profile = store.coach.data.profile
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.fillMaxWidth().clickable { renaming = null to plan.name }.padding(vertical = 4.dp))
                Text("Training days", style = MaterialTheme.typography.labelLarge)
                WeekdayRow(plan.weekdays) { if (it.isNotEmpty()) store.savePlan(plan.copy(weekdays = it)) }
                if (profile?.program == Program.COACHED) MutedText(
                    if (profile.trainingDays) "Your higher-calorie days are these days; the week's total stays the same."
                    else "To give these days more calories, turn on \"On my training days\" in Strategy → Goal and program.",
                )
            }
        }
        items(plan.days, key = { it.id }) { d ->
            DayCard(
                d, plan.days.size,
                onRename = { renaming = d.id to d.name },
                onMove = { by -> store.savePlan(plan.move(d.id, by)) },
                onDelete = { store.savePlan(plan.copy(days = plan.days - d)) },
                onEdit = { i -> editing = d.id to i },
                onAdd = { onPick(d.id, null) },
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (plan.days.size < 7) OutlinedButton(
                    onClick = { store.savePlan(plan.copy(days = plan.days + PlanDay(plan.nextId, "Day ${plan.days.size + 1}", emptyList()))) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Add day") }
                OutlinedButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text("Make a new plan") }
                TextButton(onClick = { deleting = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete plan") }
            }
        }
    }
    renaming?.let { (id, name) ->
        NameDialog(if (id == null) "Plan name" else "Day name", name, onDismiss = { renaming = null }) { new ->
            renaming = null
            store.savePlan(if (id == null) plan.copy(name = new) else plan.change(id) { it.copy(name = new) })
        }
    }
    editing?.let { (dayId, i) ->
        val e = plan.day(dayId)?.exercises?.getOrNull(i)
        if (e != null) PlanExerciseDialog(
            e, i > 0,
            onDismiss = { editing = null },
            onSave = { new -> editing = null; store.savePlan(plan.change(dayId) { d -> d.copy(exercises = d.exercises.mapIndexed { j, x -> if (j == i) new else x }) }) },
            onUp = { editing = null; store.savePlan(plan.change(dayId) { d -> d.copy(exercises = d.exercises.toMutableList().apply { add(i - 1, removeAt(i)) }) }) },
            onSwap = { editing = null; onPick(dayId, i) },
            onRemove = { editing = null; store.savePlan(plan.change(dayId) { d -> d.copy(exercises = d.exercises.filterIndexed { j, _ -> j != i }) }) },
        )
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete the plan?") },
        text = { Text("Your workouts and their history stay.") },
        confirmButton = {
            TextButton(onClick = { deleting = false; store.savePlan(null) }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun DayCard(d: PlanDay, count: Int, onRename: () -> Unit, onMove: (Int) -> Unit, onDelete: () -> Unit, onEdit: (Int) -> Unit, onAdd: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                MutedText("${d.exercises.sumOf { it.sets }} sets")
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More for ${d.name}") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; onMove(-1) })
                        DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; onMove(1) })
                        if (count > 1) DropdownMenuItem(text = { Text("Delete day") }, onClick = { menu = false; onDelete() })
                    }
                }
            }
            d.exercises.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(Modifier.padding(end = 12.dp))
                Column(Modifier.fillMaxWidth().clickable { onEdit(i) }.heightIn(min = 52.dp).padding(vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                    Text(e.name, style = MaterialTheme.typography.bodyLarge)
                    MutedText(e.text)
                }
            }
            if (d.exercises.isEmpty()) MutedText("No exercises yet.", Modifier.padding(vertical = 8.dp))
            TextButton(onClick = onAdd) { Text("+ Add exercise") }
        }
    }
}

@Composable
private fun NameDialog(title: String, start: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(Plan.NAME) }, Modifier.fillMaxWidth(), singleLine = true) },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** − value + for a small whole number. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onChange((value - 1).coerceIn(range)) }, enabled = value > range.first, modifier = Modifier.semantics { contentDescription = "$label one less" }) { Text("−") }
        Text("$value", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp))
        OutlinedButton(onClick = { onChange((value + 1).coerceIn(range)) }, enabled = value < range.last, modifier = Modifier.semantics { contentDescription = "$label one more" }) { Text("+") }
    }
}

@Composable
private fun PlanExerciseDialog(e: PlanExercise, canMoveUp: Boolean, onDismiss: () -> Unit, onSave: (PlanExercise) -> Unit, onUp: () -> Unit, onSwap: () -> Unit, onRemove: () -> Unit) {
    var x by remember { mutableStateOf(e) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Stepper("Sets", x.sets, Plan.SETS) { x = x.copy(sets = it) }
                Stepper("Reps from", x.low, Plan.REPS) { x = x.copy(low = it, high = maxOf(it, x.high)) }
                Stepper("Reps to", x.high, Plan.REPS) { x = x.copy(high = it, low = minOf(it, x.low)) }
                Stepper("Reps in reserve", x.rir, Plan.RIR) { x = x.copy(rir = it) }
                MutedText("When every set reaches the top of the range with this many reps left, the next workout suggests more weight.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onSwap) { Text("Swap exercise") }
                    if (canMoveUp) TextButton(onClick = onUp) { Text("Move up") }
                    TextButton(onClick = onRemove, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Remove") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(x) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
