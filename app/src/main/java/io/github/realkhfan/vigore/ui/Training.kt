package io.github.realkhfan.vigore.ui

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.Notices
import io.github.realkhfan.vigore.RestTimer
import io.github.realkhfan.vigore.WorkoutService
import io.github.realkhfan.vigore.data.CoachStore
import io.github.realkhfan.vigore.data.BackupFormat
import io.github.realkhfan.vigore.data.CustomExercise
import io.github.realkhfan.vigore.data.Exercise
import io.github.realkhfan.vigore.data.Exercises
import io.github.realkhfan.vigore.data.MuscleGroup
import io.github.realkhfan.vigore.data.PlanExercise
import io.github.realkhfan.vigore.data.weekday
import io.github.realkhfan.vigore.data.Plates
import io.github.realkhfan.vigore.data.Progression
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.TrainingSettings
import io.github.realkhfan.vigore.data.Workout
import io.github.realkhfan.vigore.data.WorkoutSet
import io.github.realkhfan.vigore.data.setText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "80" or "82.5". */
fun kgText(kg: Double): String = if (kg == Math.rint(kg)) kg.toLong().toString() else decimal(kg, 2)

private fun clockOf(ms: Long): String = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** "52 min" or "1 h 05 min". */
private fun duration(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return if (m < 60) "$m min" else "${m / 60} h %02d min".format(m % 60)
}

/** "1:05" for a rest. */
private fun mmss(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

/** Volume in kg: weight × reps of the working sets. */
private fun volume(sets: List<WorkoutSet>) = sets.filter { !it.warmup && it.done }.sumOf { (it.kg ?: 0.0) * (it.reps ?: 0) }

private fun Exercise.subtitle() = (listOf(equipment.replaceFirstChar { it.uppercase() }) + primary.map { it.replaceFirstChar { c -> c.uppercase() } }).joinToString(" · ") +
    if (mine) " · Mine" else ""

/**
 * Starting or resuming a workout (the plan's next one, another of its days, or an empty one), the plan, stats,
 * library, plates and the history of finished workouts. [onOpen] opens a route.
 */
@Composable
fun TrainingTab(store: Store, today: Int, onWorkout: (Long) -> Unit, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val workouts by produceState(emptyList<Workout>()) { store.log.workouts().collect { value = it } }
    val setsBy by produceState(emptyMap<Long, List<WorkoutSet>>(), workouts) { value = store.log.allSets().groupBy { it.workout } } // Room runs it off the main thread
    val lastPlanDay by produceState<Int?>(null, workouts) { value = store.log.lastPlanDay() }
    val plan = store.coach.data.training.plan
    val active = workouts.firstOrNull { it.end == null }
    var choosing by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Training", style = MaterialTheme.typography.headlineSmall) }
        item {
            if (active != null) Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Workout in progress", style = MaterialTheme.typography.titleMedium)
                        MutedText("Started ${clockOf(active.start)}")
                    }
                    Button(onClick = { onWorkout(active.id) }) { Text("Resume") }
                }
            } else if (plan != null) Card(Modifier.fillMaxWidth()) {
                val next = plan.next(lastPlanDay)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MutedText(if (weekday(today) in plan.weekdays && workouts.none { it.day == today }) "Today is a training day" else "Next workout")
                    Text(next.name, style = MaterialTheme.typography.titleLarge)
                    MutedText(next.exercises.joinToString(", ") { it.name }.ifEmpty { "No exercises yet" })
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { scope.launch { onWorkout(store.startPlanned(today, System.currentTimeMillis(), next)) } }) {
                            Icon(Icons.Outlined.FitnessCenter, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                            Text("Start")
                        }
                        Box {
                            TextButton(onClick = { choosing = true }) { Text("Another day") }
                            DropdownMenu(choosing, { choosing = false }) {
                                plan.days.forEach { d ->
                                    DropdownMenuItem(text = { Text(d.name) }, onClick = { choosing = false; scope.launch { onWorkout(store.startPlanned(today, System.currentTimeMillis(), d)) } })
                                }
                                DropdownMenuItem(text = { Text("Empty workout") }, onClick = { choosing = false; scope.launch { onWorkout(store.training.start(today, System.currentTimeMillis())) } })
                            }
                        }
                    }
                }
            } else Button(onClick = { scope.launch { onWorkout(store.training.start(today, System.currentTimeMillis())) } }, Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FitnessCenter, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Start workout")
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                TrainingLink(if (plan == null) "Make a workout plan" else "Workout plan") { onOpen("plan") }
                HorizontalDivider()
                TrainingLink("Strength stats") { onOpen("strength") }
                HorizontalDivider()
                TrainingLink("Exercises") { onOpen("exercises") }
                HorizontalDivider()
                TrainingLink("Plates and rest") { onOpen("plates") }
            }
        }
        val done = workouts.filter { it.end != null }
        if (done.isNotEmpty()) item { Text("History", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp)) }
        items(done.take(100), key = { it.id }) { w ->
            val sets = setsBy[w.id].orEmpty()
            Card(Modifier.fillMaxWidth().clickable { onWorkout(w.id) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row {
                        Text(dayText(w.day, today) + (plan?.day(w.planDay)?.let { " · ${it.name}" } ?: ""), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        MutedText(duration((w.end ?: w.start) - w.start))
                    }
                    val names = sets.map { it.name }.distinct()
                    Text(names.take(3).joinToString(", ") + if (names.size > 3) " +${names.size - 3}" else "", style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    MutedText("${sets.count { !it.warmup && it.done }} sets · ${whole(volume(sets))} kg lifted")
                }
            }
        }
        if (done.isEmpty() && active == null) item { MutedText("Finished workouts show here.") }
    }
}

@Composable
private fun TrainingLink(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

/** A small number box for the set rows, with last time's value as a grey hint. */
@Composable
private fun SetNumber(value: String, onValue: (String) -> Unit, hint: String, label: String, decimal: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value, onValue, singleLine = true,
        textStyle = TextStyle(color = colors.onSurface, fontSize = MaterialTheme.typography.bodyLarge.fontSize, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.primary),
        modifier = modifier.heightIn(min = 44.dp).semantics { contentDescription = label },
        decorationBox = { field ->
            Box(
                Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (value.isEmpty()) Text(hint, color = colors.onSurfaceVariant.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyLarge)
                field()
            }
        },
    )
}

/** One set: label (W for a warm-up), weight, reps, reps in reserve, and the tick that starts the rest. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SetRow(set: WorkoutSet, label: String, last: WorkoutSet?, onChange: (WorkoutSet) -> Unit, onDone: (WorkoutSet) -> Unit, onDelete: () -> Unit) {
    var kg by remember(set.id) { mutableStateOf(set.kg?.let(::kgText) ?: "") }
    var reps by remember(set.id) { mutableStateOf(set.reps?.toString() ?: "") }
    var rir by remember(set.id) { mutableStateOf(set.rir?.toString() ?: "") }
    var menu by remember { mutableStateOf(false) }
    // Every change writes all three boxes, so a quick second edit can't undo the first one before it's saved.
    fun typed() = set.copy(kg = if (kg.isBlank()) null else parseNumber(kg, 0.0..1000.0) ?: set.kg, reps = reps.toIntOrNull(), rir = rir.toIntOrNull())
    val tint = if (set.done) Modifier.background(LocalMacroColors.current.carbs.copy(alpha = 0.12f), RoundedCornerShape(8.dp)) else Modifier
    Row(tint.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            Text(
                label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                color = if (set.warmup) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.width(36.dp).heightIn(min = 44.dp).combinedClickable(onClick = { menu = true }, onLongClick = { menu = true }).padding(top = 12.dp),
            )
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (set.warmup) "Make it a working set" else "Make it a warm-up") }, onClick = { menu = false; onChange(typed().copy(warmup = !set.warmup)) })
                DropdownMenuItem(text = { Text("Delete set") }, onClick = { menu = false; onDelete() })
            }
        }
        SetNumber(kg, { t -> kg = t.take(7); onChange(typed()) }, last?.kg?.let(::kgText) ?: "kg", "Weight, set $label", true, Modifier.weight(1.2f))
        SetNumber(reps, { t -> reps = t.filter(Char::isDigit).take(3); onChange(typed()) }, last?.reps?.toString() ?: "reps", "Reps, set $label", false, Modifier.weight(1f))
        SetNumber(rir, { t -> rir = t.filter(Char::isDigit).take(1); onChange(typed()) }, last?.rir?.toString() ?: "RIR", "Reps in reserve, set $label", false, Modifier.weight(0.8f))
        Checkbox(set.done, {
            // An empty box takes last time's value when ticked, as its grey hint suggested.
            val now = typed()
            val filled = now.copy(kg = now.kg ?: last?.kg, reps = now.reps ?: last?.reps, done = it)
            if (it) { kg = filled.kg?.let(::kgText) ?: ""; reps = filled.reps?.toString() ?: "" }
            onDone(filled)
        }, modifier = Modifier.semantics { contentDescription = "Set $label done" })
    }
}

/** The bar under the workout while resting: time left, −15/+15 s and Skip. */
@Composable
private fun RestBar(rest: RestTimer.Rest) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(rest) {
        while (now < rest.endsAt) {
            delay(250)
            now = SystemClock.elapsedRealtime()
        }
        // The service gives the signal when it runs; otherwise the open screen does.
        if (!RestTimer.serviceRunning) {
            Notices.restOver(context)
            RestTimer.rest.compareAndSet(rest, null)
        }
    }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Rest ${mmss(((rest.endsAt - now).coerceAtLeast(0) + 999) / 1000)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { RestTimer.add(-15) }) { Text("−15") }
            OutlinedButton(onClick = { RestTimer.add(15) }) { Text("+15") }
            Button(onClick = RestTimer::skip) { Text("Skip") }
        }
    }
}

/**
 * A workout: exercises with their sets, last time's numbers as hints, warm-ups, rest after each ticked set, and
 * finishing. A finished workout opens here too, for corrections.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(store: Store, id: Long, today: Int, onAddExercise: () -> Unit, onExercise: (String) -> Unit, onPlates: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val log = store.log
    val workout by produceState<Workout?>(null, id) { log.workoutFlow(id).collect { value = it } }
    val sets by produceState(emptyList<WorkoutSet>(), id) { log.sets(id).collect { value = it } }
    val rest by RestTimer.rest.collectAsState()
    val settings = store.coach.data.training
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var menu by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val w = workout
    val active = w != null && w.end == null
    LaunchedEffect(w?.id, active) { if (w != null && active) WorkoutService.start(context, w.start) }
    LaunchedEffect(active) { while (active) { now = System.currentTimeMillis(); delay(1000) } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (active) "Workout" else w?.let { dayText(it.day, today) } ?: "Workout")
                        w?.let { MutedText(if (active) duration(now - it.start) else "${clockOf(it.start)}–${clockOf(it.end ?: it.start)} · ${duration((it.end ?: it.start) - it.start)}") }
                    }
                },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Plate calculator") }, onClick = { menu = false; onPlates() })
                            DropdownMenuItem(text = { Text(if (active) "Discard workout" else "Delete workout") }, onClick = { menu = false; deleting = true })
                        }
                    }
                },
            )
        },
        bottomBar = { if (active) rest?.let { RestBar(it) } },
    ) { padding ->
        val groups = sets.groupBy { it.pos }.toSortedMap()
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val planDay = settings.plan?.day(w?.planDay)
            items(groups.entries.toList(), key = { it.key }) { (pos, mine) ->
                val ref = mine.first().exercise
                val planned = planDay?.exercises?.let { ex -> ex.getOrNull(pos)?.takeIf { it.ref == ref } ?: ex.firstOrNull { it.ref == ref } }
                ExerciseCard(store, id, pos, mine, settings, active, planned, onExercise)
            }
            if (w != null) item(key = "notes") {
                var notes by remember(w.id) { mutableStateOf(w.notes) }
                OutlinedTextField(
                    notes, { t -> notes = t.take(BackupFormat.NOTES); scope.launch { log.update(w.copy(notes = notes)) } },
                    Modifier.fillMaxWidth(), label = { Text("Notes") }, minLines = 1, maxLines = 5,
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onAddExercise, modifier = Modifier.fillMaxWidth()) { Text("Add exercise") }
                    if (active) Button(onClick = { finishing = true }, modifier = Modifier.fillMaxWidth()) { Text("Finish workout") }
                    if (groups.isEmpty()) MutedText("Add the exercises you do today. Last time's weights and reps show as grey hints; tick a set to start the rest.")
                }
            }
        }
    }
    if (finishing) {
        val open = sets.count { !it.done }
        val any = sets.any { it.done }
        AlertDialog(
            onDismissRequest = { finishing = false },
            title = { Text(if (any) "Finish workout?" else "Nothing ticked") },
            text = { Text(if (!any) "No set is ticked, so there's nothing to keep. Discard the workout?" else if (open > 0) "$open ${if (open == 1) "set" else "sets"} without a tick ${if (open == 1) "is" else "are"} left out." else "Well done.") },
            confirmButton = {
                TextButton(onClick = {
                    finishing = false
                    scope.launch {
                        if (any) {
                            sets.filter { !it.done }.forEach { log.delete(it) }
                            store.training.finish(id, System.currentTimeMillis())
                        } else store.training.delete(id)
                        WorkoutService.stop(context)
                        onClose()
                    }
                }) { Text(if (any) "Finish" else "Discard") }
            },
            dismissButton = { TextButton(onClick = { finishing = false }) { Text("Keep going") } },
        )
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(if (active) "Discard this workout?" else "Delete this workout?") },
        text = { Text("Its sets are gone from your history.") },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                scope.launch {
                    store.training.delete(id)
                    if (active) WorkoutService.stop(context)
                    onClose()
                }
            }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(if (active) "Discard" else "Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ExerciseCard(store: Store, workout: Long, pos: Int, sets: List<WorkoutSet>, settings: TrainingSettings, active: Boolean, planned: PlanExercise?, onExercise: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val log = store.log
    val first = sets.first()
    val last by produceState(emptyList<WorkoutSet>(), first.exercise, workout) { value = log.lastTime(first.exercise, workout) }
    // The progression's reason, worked out from the history again: the sets were filled from it when the workout started.
    val why by produceState<String?>(null, planned, workout, active) {
        value = if (planned == null || !active) null else store.training.suggestion(planned, settings, store.exercise(planned.ref)?.equipment, workout)?.why
    }
    val lastWorking = last.filter { !it.warmup }
    var menu by remember { mutableStateOf(false) }
    var resting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(first.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).clickable { onExercise(first.exercise) }.padding(vertical = 8.dp))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More for ${first.name}") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Add warm-up sets") }, onClick = {
                            menu = false
                            scope.launch {
                                val equipment = store.exercise(first.exercise)?.equipment
                                val owned = Progression.owned(equipment, settings)
                                if (!store.training.addWarmUps(workout, pos, settings.step, if (equipment == "barbell") settings.bar else 0.0, owned)) {
                                    message = if (sets.firstOrNull { !it.warmup }?.kg == null) "Enter the first working set's weight first." else "Nothing lighter to warm up with."
                                }
                            }
                        })
                        DropdownMenuItem(text = { Text("Rest ${mmss(settings.restFor(first.exercise, false).toLong())}") }, onClick = { menu = false; resting = true })
                        DropdownMenuItem(text = { Text("Remove exercise") }, onClick = { menu = false; scope.launch { store.training.removeExercise(workout, pos) } })
                    }
                }
            }
            planned?.let { MutedText("Plan: ${it.text}") }
            why?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            if (lastWorking.isNotEmpty()) MutedText("Last time: " + lastWorking.joinToString(", ") { setText(it) })
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.padding(top = 6.dp, end = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Set" to 36, "kg" to 0, "Reps" to 0, "RIR" to 0).forEachIndexed { i, (h, width) ->
                    val m = if (width > 0) Modifier.width(width.dp) else Modifier.weight(listOf(1.2f, 1f, 0.8f)[i - 1])
                    Text(h, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = m)
                }
            }
            var working = 0
            sets.forEach { s ->
                val label = if (s.warmup) "W" else (++working).toString()
                SetRow(
                    s, label, if (s.warmup) null else lastWorking.getOrNull(working - 1),
                    onChange = { scope.launch { log.update(it) } },
                    onDone = { done ->
                        scope.launch { log.update(done) }
                        if (done.done && active) RestTimer.start(settings.restFor(done.exercise, done.warmup))
                    },
                    onDelete = { scope.launch { log.delete(s) } },
                )
            }
            TextButton(onClick = { message = null; scope.launch { store.training.addSet(workout, pos) } }) { Text("+ Add set") }
        }
    }
    if (resting) RestDialog(settings.restFor(first.exercise, false), first.name, onDismiss = { resting = false }) { seconds ->
        resting = false
        store.coach.save(store.coach.data.copy(training = settings.copy(restBy = settings.restBy + (first.exercise to seconds))))
    }
}

@Composable
private fun RestDialog(seconds: Int, name: String, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var s by remember { mutableStateOf(seconds) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rest after $name") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { s = (s - 15).coerceIn(TrainingSettings.RESTS) }) { Text("−15 s") }
                Text(mmss(s.toLong()), style = MaterialTheme.typography.headlineSmall)
                OutlinedButton(onClick = { s = (s + 15).coerceIn(TrainingSettings.RESTS) }) { Text("+15 s") }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(s) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The library and your own exercises: search, filter by muscle group, add one of your own; [onPick] takes the one tapped. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisesScreen(store: Store, onPick: ((Exercise) -> Unit)?, onOpen: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<MuscleGroup?>(null) }
    var making by remember { mutableStateOf(false) }
    val custom by produceState(emptyList<CustomExercise>()) { store.log.customExercises().collect { value = it } }
    val uses by produceState(emptyMap<String, Int>(), custom) { value = store.log.exerciseUses().associate { it.food to it.n } }
    val library by produceState(emptyList<Exercise>()) { value = withContext(Dispatchers.IO) { store.library } }
    val all = remember(custom, library) { custom.map(Exercises::of) + library }
    val shown = remember(all, query, group, uses) { Exercises.search(all, query, group, uses) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (onPick != null) "Choose an exercise" else "Exercises") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = { making = true }) { Text("New") } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MuscleGroup.entries.forEach { g -> FilterChip(group == g, { group = if (group == g) null else g }, label = { Text(g.label) }) }
                    }
                }
            }
            items(shown.take(200), key = { it.ref }) { e ->
                Column(
                    Modifier.fillMaxWidth().clickable {
                        if (onPick != null) onPick(e) else onOpen(e.ref)
                    }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(e.name, style = MaterialTheme.typography.bodyLarge)
                    MutedText(e.subtitle() + (uses[e.ref]?.let { " · done $it×" } ?: ""))
                }
            }
            if (shown.isEmpty() && library.isNotEmpty()) item { MutedText("Nothing found. Make it with New.", Modifier.padding(16.dp)) }
            if (shown.size > 200) item { MutedText("${shown.size - 200} more: search to narrow it down.", Modifier.padding(16.dp)) }
            item { MutedText("Library: free-exercise-db (public domain), ${library.size} exercises.", Modifier.padding(16.dp)) }
        }
    }
    if (making) NewExerciseDialog(query, onDismiss = { making = false }) { e ->
        making = false
        scope.launch {
            val id = store.log.insert(e)
            onPick?.invoke(Exercises.of(e.copy(id = id)))
        }
    }
}

@Composable
private fun NewExerciseDialog(start: String, onDismiss: () -> Unit, onSave: (CustomExercise) -> Unit) {
    var name by remember { mutableStateOf(start.trim()) }
    var muscle by remember { mutableStateOf("chest") }
    var equipment by remember { mutableStateOf("barbell") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New exercise") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                Text("Main muscle", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Exercises.MUSCLES.forEach { m -> FilterChip(muscle == m, { muscle = m }, label = { Text(m.replaceFirstChar { it.uppercase() }) }) }
                }
                Text("Equipment", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Exercises.EQUIPMENT.forEach { q -> FilterChip(equipment == q, { equipment = q }, label = { Text(q.replaceFirstChar { it.uppercase() }) }) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(CustomExercise(name = name.trim(), equipment = equipment, muscle = muscle)) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** One exercise: muscles, equipment, how to do it, and every finished workout's sets of it, newest first. */
@Composable
fun ExerciseScreen(store: Store, ref: String, today: Int, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val exercise by produceState<Exercise?>(null, ref) { value = store.exercise(ref) }
    val history by produceState(emptyList<WorkoutSet>(), ref) { store.log.history(ref).collect { value = it } }
    val workouts by produceState(emptyMap<Long, Workout>()) { store.log.workouts().collect { list -> value = list.associateBy { it.id } } }
    var deleting by remember { mutableStateOf(false) }
    val e = exercise
    StatScreen(e?.name ?: history.firstOrNull()?.name ?: "Exercise", onClose) {
        if (e != null) {
            MutedText(e.subtitle())
            if (e.secondary.isNotEmpty()) MutedText("Also: " + e.secondary.joinToString(", "))
        } else if (history.isNotEmpty()) MutedText("This exercise isn't in your list any more; its history stays.")
        ExerciseRecords(history)
        StatSection("History") {
            if (history.isEmpty()) MutedText("Not done yet.")
            history.groupBy { it.workout }.forEach { (w, sets) ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(workouts[w]?.let { dayText(it.day, today) } ?: "", style = MaterialTheme.typography.titleSmall)
                    Text(sets.joinToString(", ") { (if (it.warmup) "W " else "") + setText(it) }, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (e != null && e.instructions.isNotEmpty()) StatSection("How to") {
            e.instructions.forEachIndexed { i, step -> Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
        }
        if (e?.mine == true) TextButton(onClick = { deleting = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete this exercise") }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete this exercise?") },
        text = { Text("Its history stays in your workouts.") },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                scope.launch {
                    store.log.allCustomExercises().find { it.ref == ref }?.let { store.log.delete(it) }
                    onClose()
                }
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

/** What's on the bar for a weight, the bar and plates you have, and the default rest. */
@Composable
fun PlatesScreen(coach: CoachStore, onClose: () -> Unit) {
    val t = coach.data.training
    var target by rememberSaveable { mutableStateOf("60") }
    var bar by rememberSaveable { mutableStateOf(kgText(t.bar)) }
    var dumbbells by rememberSaveable { mutableStateOf(kgText(t.dumbbellStep)) }
    var machines by rememberSaveable { mutableStateOf(kgText(t.machineStep)) }
    fun save(new: TrainingSettings) = coach.save(coach.data.copy(training = new))
    StatScreen("Plates and rest", onClose) {
        StatSection("Plate calculator") {
            NumberField(target, { target = it }, "Weight on the bar", Modifier.fillMaxWidth(), "kg", error = parseNumber(target, 0.0..1000.0) == null)
            parseNumber(target, 0.0..1000.0)?.let { kg ->
                val load = Plates.load(kg, t.bar, t.plates)
                Text(
                    when {
                        kg < t.bar - 1e-9 -> "Less than the bar (${kgText(t.bar)} kg)"
                        load.perSide.isEmpty() && load.leftover == 0.0 -> "Just the bar (${kgText(t.bar)} kg)"
                        else -> "Each side: " + load.perSide.joinToString(" + ") { kgText(it) }.ifEmpty { "nothing" }
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (load.leftover > 0) MutedText("Your plates can't make it exactly: ${kgText(kg - load.leftover)} kg is the nearest below.")
            }
        }
        StatSection("Bar and plates") {
            NumberField(bar, { b -> bar = b; parseNumber(b, 0.0..50.0)?.let { save(t.copy(bar = it)) } }, "Bar", Modifier.fillMaxWidth(), "kg", error = parseNumber(bar, 0.0..50.0) == null)
            Text("Plates you have (pairs)", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TrainingSettings.ALL_PLATES.forEach { p ->
                    val on = p in t.plates
                    FilterChip(on, { save(t.copy(plates = if (on) t.plates - p else (t.plates + p).sortedDescending())) }, label = { Text(kgText(p)) })
                }
            }
            MutedText("Warm-ups round down to a pair of the smallest plate (${kgText(t.step)} kg), and the plan adds that much to barbell lifts.")
        }
        StatSection("Load steps") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(dumbbells, { v -> dumbbells = v; parseNumber(v, TrainingSettings.STEPS)?.let { save(t.copy(dumbbellStep = it)) } }, "Dumbbells", Modifier.weight(1f), "kg", error = parseNumber(dumbbells, TrainingSettings.STEPS) == null)
                NumberField(machines, { v -> machines = v; parseNumber(v, TrainingSettings.STEPS)?.let { save(t.copy(machineStep = it)) } }, "Machines, cables", Modifier.weight(1f), "kg", error = parseNumber(machines, TrainingSettings.STEPS) == null)
            }
            MutedText("How much the plan adds when you've reached the top of the rep range.")
        }
        StatSection("Your dumbbells") {
            var adding by rememberSaveable { mutableStateOf("") }
            val kg = parseNumber(adding, TrainingSettings.DUMBBELL)
            if (t.dumbbells.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                t.dumbbells.forEach { d ->
                    InputChip(
                        true, { save(t.copy(dumbbells = t.dumbbells - d)) }, label = { Text("${kgText(d)} kg") },
                        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove ${kgText(d)} kg", Modifier.size(18.dp)) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(adding, { adding = it }, "Dumbbell", Modifier.weight(1f), "kg", error = adding.isNotBlank() && kg == null)
                FilledTonalButton(
                    onClick = { kg?.let { save(t.copy(dumbbells = (t.dumbbells + it).distinct().sorted())); adding = "" } },
                    enabled = kg != null && t.dumbbells.size < TrainingSettings.DUMBBELLS,
                ) { Text("Add") }
            }
            MutedText(
                if (t.dumbbells.isEmpty()) "For fixed dumbbells: add the weights you have, and the plan and warm-ups only use those. Without any, dumbbells go up in the load step above."
                else "The plan and warm-ups only use these, also for added weight on pull-ups, dips and ring exercises. When there's no heavier one, it tells you how to make the exercise harder.",
            )
        }
        StatSection("Rest") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { save(t.copy(rest = (t.rest - 15).coerceIn(TrainingSettings.RESTS))) }) { Text("−15 s") }
                Text(mmss(t.rest.toLong()), style = MaterialTheme.typography.headlineSmall)
                OutlinedButton(onClick = { save(t.copy(rest = (t.rest + 15).coerceIn(TrainingSettings.RESTS))) }) { Text("+15 s") }
            }
            MutedText("After each working set; warm-ups rest up to a minute. Set an exercise's own rest from its menu in a workout.")
            if (t.restBy.isNotEmpty()) FilledTonalButton(onClick = { save(t.copy(restBy = emptyMap())) }) { Text("Reset ${t.restBy.size} exercise rest times") }
        }
        Spacer(Modifier.height(8.dp))
    }
}
