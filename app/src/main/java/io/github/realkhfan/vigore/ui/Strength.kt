package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Exercise
import io.github.realkhfan.vigore.data.MuscleGroup
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.Strength
import io.github.realkhfan.vigore.data.Workout
import io.github.realkhfan.vigore.data.WorkoutSet
import io.github.realkhfan.vigore.data.setText
import io.github.realkhfan.vigore.data.weekday

/** The dashboard's training week: weekdays trained (1 = Monday), planned, hard sets so far and the next planned workout. */
data class TrainingWeek(val done: Set<Int>, val planned: Set<Int>, val sets: Int, val next: String?)

@Composable
fun TrainingCard(week: TrainingWeek, onOpen: () -> Unit) {
    StatSection("Training", onOpen = onOpen) {
        val workouts = week.done.size
        Text(
            if (week.planned.isNotEmpty()) "$workouts of ${week.planned.size} workouts this week" else "$workouts ${if (workouts == 1) "workout" else "workouts"} this week",
            style = MaterialTheme.typography.bodyLarge,
        )
        val primary = MaterialTheme.colorScheme.primary
        val outline = MaterialTheme.colorScheme.outlineVariant
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = "Trained on ${weekdaysText(week.done).ifEmpty { "no day yet" }}" },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            WEEKDAYS.forEachIndexed { i, label ->
                val d = i + 1
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(20.dp).then(
                            when {
                                d in week.done -> Modifier.background(primary, CircleShape)
                                d in week.planned -> Modifier.border(2.dp, primary, CircleShape)
                                else -> Modifier.border(1.dp, outline, CircleShape)
                            },
                        ),
                    )
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        MutedText("${week.sets} hard sets" + (week.next?.let { " · next: $it" } ?: ""))
    }
}

/**
 * Values over time, evenly spaced: a line ([bars] false) or bars from zero, with the highest and lowest value on the
 * left. [description] is read out instead of the drawing.
 */
@Composable
fun ValueChart(values: List<Double>, bars: Boolean, description: String, modifier: Modifier = Modifier) {
    if (values.isEmpty()) return
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val high = values.max()
    val low = if (bars) 0.0 else values.min()
    val pad = if (bars) 0.0 else maxOf(1.0, (high - low) * 0.15)
    val bottom = low - pad
    val span = (high - low + 2 * pad).takeIf { it > 0 } ?: 1.0
    Row(modifier.fillMaxWidth().semantics { contentDescription = description }) {
        Column(Modifier.height(120.dp).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(whole(high), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(whole(if (bars) 0.0 else low), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.weight(1f).height(120.dp)) {
            fun y(v: Double) = size.height * (1 - ((v - bottom) / span).toFloat())
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            if (bars) {
                val slot = size.width / values.size
                val w = minOf(slot * 0.6f, 24.dp.toPx())
                values.forEachIndexed { i, v ->
                    val top = y(v)
                    drawRoundRect(color, Offset(slot * i + (slot - w) / 2, top), Size(w, size.height - top), CornerRadius(3.dp.toPx()))
                }
            } else {
                fun at(i: Int) = Offset(if (values.size == 1) size.width / 2 else size.width * i / (values.size - 1), y(values[i]))
                (0 until values.size - 1).forEach { drawLine(color, at(it), at(it + 1), 2.5.dp.toPx()) }
                values.indices.forEach { drawCircle(color, 3.5.dp.toPx(), at(it)) }
            }
        }
    }
}

private fun muscleText(m: String) = m.replaceFirstChar { it.uppercase() }

/** Hard sets per muscle this week and last, weekly sets over 8 weeks by muscle group, and records per exercise. */
@Composable
fun StrengthScreen(store: Store, today: Int, onExercise: (String) -> Unit, onClose: () -> Unit) {
    val monday = today - (weekday(today) - 1)
    val first = monday - 7 * 7
    val workouts by produceState(emptyList<Workout>()) { store.log.workouts().collect { value = it } }
    val sets by produceState(emptyList<WorkoutSet>(), first) { store.log.hardSets(first, today).collect { value = it } }
    val exercises by produceState(emptyMap<String, Exercise>(), workouts) { value = store.exercises().associateBy { it.ref } }
    val finished by produceState(emptyList<WorkoutSet>(), workouts) {
        val done = workouts.filter { it.end != null }.map { it.id }.toSet()
        value = store.log.allSets().filter { it.done && !it.warmup && it.workout in done }
    }
    var group by rememberSaveable { mutableStateOf<MuscleGroup?>(null) }
    val dayOf = workouts.associate { it.id to it.day }
    fun week(s: WorkoutSet) = ((dayOf[s.workout] ?: 0) - first).floorDiv(7)
    val byWeek = sets.groupBy(::week)
    StatScreen("Strength stats", onClose) {
        StatSection("Hard sets per muscle") {
            val now = Strength.setsPerMuscle(byWeek[7].orEmpty()) { exercises[it] }
            val before = Strength.setsPerMuscle(byWeek[6].orEmpty()) { exercises[it] }
            val muscles = (now.keys + before.keys).sortedByDescending { now[it] ?: 0.0 }
            if (muscles.isEmpty()) MutedText("Ticked working sets count here: 1 for the main muscle, ½ for each helping muscle.")
            else {
                Row {
                    Text("", modifier = Modifier.weight(1f))
                    Text("This week", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                    Text("Last week", style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                }
                val top = maxOf(10.0, muscles.maxOf { now[it] ?: 0.0 })
                muscles.forEach { m ->
                    val v = now[m] ?: 0.0
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(muscleText(m), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(decimal(v), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                            Text(decimal(before[m] ?: 0.0), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
                        }
                        Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(2.dp))) {
                            Box(Modifier.fillMaxWidth((v / top).toFloat().coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                        }
                    }
                }
                MutedText("1 for the main muscle, ½ for each helping muscle. The plans aim at about 10 a week.")
            }
        }
        StatSection("Hard sets per week") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(group == null, { group = null }, label = { Text("All") })
                MuscleGroup.entries.forEach { g -> FilterChip(group == g, { group = if (group == g) null else g }, label = { Text(g.label) }) }
            }
            val weekly = (0..7).map { w ->
                val s = byWeek[w].orEmpty()
                if (group == null) s.size.toDouble() else Strength.setsPerMuscle(s) { exercises[it] }.filterKeys { it in group!!.muscles }.values.sum()
            }
            ValueChart(weekly, bars = true, description = "Hard sets per week for ${group?.label ?: "all muscles"}, the last 8 weeks: ${weekly.joinToString { decimal(it) }}")
            MutedText("The last 8 weeks, this week on the right.")
        }
        StatSection("Records") {
            val by = finished.groupBy { it.exercise }
            if (by.isEmpty()) MutedText("Your best sets show here after your first finished workout.")
            by.entries.sortedByDescending { (_, s) -> s.size }.forEach { (ref, s) ->
                val r = Strength.records(s)
                Column(Modifier.fillMaxWidth().clickable { onExercise(ref) }.heightIn(min = 48.dp).padding(vertical = 4.dp)) {
                    Text(s.first().name, style = MaterialTheme.typography.bodyLarge)
                    MutedText(
                        r.best?.let { "Estimated 1RM ${whole(r.e1rm)} kg (${setText(it)}) · heaviest ${r.heaviest?.let(::setText)}" }
                            ?: "${s.size} sets without weight",
                    )
                }
            }
        }
    }
}

/** An exercise's records and charts, for its screen: [history] is its ticked sets of finished workouts, newest first. */
@Composable
fun ExerciseRecords(history: List<WorkoutSet>) {
    val working = history.filter { !it.warmup }
    val r = Strength.records(working)
    if (r.best == null) return
    StatSection("Records") {
        Text("Estimated 1RM ${whole(r.e1rm)} kg", style = MaterialTheme.typography.titleMedium)
        MutedText("From ${setText(r.best)}; reps in reserve count as reps (Epley).")
        r.heaviest?.let { Text("Heaviest: ${setText(it)}", style = MaterialTheme.typography.bodyMedium) }
        Text("Most reps: " + r.repsAt.take(6).joinToString(", ") { (kg, reps) -> "${kgText(kg)} × $reps" }, style = MaterialTheme.typography.bodyMedium)
    }
    val sessions = working.groupBy { it.workout }.values.reversed() // oldest first
    if (sessions.size >= 2) {
        val e1rm = sessions.map { s -> s.maxOf(Strength::e1rm) }
        val volume = sessions.map { s -> s.sumOf { (it.kg ?: 0.0) * (it.reps ?: 0) } }
        StatSection("Estimated 1RM") {
            ValueChart(e1rm, bars = false, description = "Estimated one-rep max over ${e1rm.size} workouts, from ${whole(e1rm.first())} to ${whole(e1rm.last())} kg")
        }
        StatSection("Volume per workout") {
            ValueChart(volume, bars = true, description = "Volume per workout over ${volume.size} workouts, last ${whole(volume.last())} kg")
            MutedText("Weight × reps of the working sets, in kg.")
        }
    }
}
