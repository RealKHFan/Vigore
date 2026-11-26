package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.Activity
import io.github.realkhfan.vigore.data.Coach
import io.github.realkhfan.vigore.data.DietStyle
import io.github.realkhfan.vigore.data.Goal
import io.github.realkhfan.vigore.data.Profile
import io.github.realkhfan.vigore.data.Program
import io.github.realkhfan.vigore.data.ProteinLevel
import io.github.realkhfan.vigore.data.Sex
import kotlin.math.roundToInt

/**
 * The setup: about you, your goal, the program and how its week is spread, with the targets it gives shown live.
 * [weight] starts as the latest weigh-in. [expenditure] and [trend] are today's estimates once there are weigh-ins;
 * before that the targets come from the starting estimate. [onClose] is null on first start.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    initial: Profile?,
    weight: Double?,
    year: Int,
    onSave: (Profile) -> Unit,
    onClose: (() -> Unit)?,
    expenditure: Double? = null,
    trend: Double? = null,
    planDays: Set<Int>? = null,
) {
    Secure()
    var sex by rememberSaveable { mutableStateOf(initial?.sex) }
    var birthYear by rememberSaveable { mutableStateOf(initial?.birthYear?.toString() ?: "") }
    var height by rememberSaveable { mutableStateOf(initial?.heightCm?.let { inputText(it) } ?: "") }
    var weightText by rememberSaveable { mutableStateOf((weight ?: initial?.weightKg)?.let { inputText(it) } ?: "") }
    var bodyFat by rememberSaveable { mutableStateOf(initial?.bodyFat?.let { inputText(it) } ?: "") }
    var activity by rememberSaveable { mutableStateOf(initial?.activity) }
    var goal by rememberSaveable { mutableStateOf(initial?.goal ?: Goal.LOSE) }
    var rate by rememberSaveable { mutableDoubleStateOf(initial?.rate ?: Goal.LOSE.defaultRate) }
    var goalWeight by rememberSaveable { mutableStateOf(initial?.goalWeight?.let { inputText(it) } ?: "") }
    var targetWeight by rememberSaveable { mutableStateOf(initial?.targetWeight?.takeIf { it > 0 }?.let { inputText(it) } ?: "") }
    var program by rememberSaveable { mutableStateOf(initial?.program ?: Program.COACHED) }
    var style by rememberSaveable { mutableStateOf(initial?.style ?: DietStyle.BALANCED) }
    var protein by rememberSaveable { mutableStateOf(initial?.protein ?: ProteinLevel.MODERATE) }
    var highDays by rememberSaveable { mutableStateOf(initial?.highDays?.sorted()?.joinToString("") ?: "") }
    var onTraining by rememberSaveable { mutableStateOf(initial?.trainingDays ?: false) }
    var floor by rememberSaveable { mutableStateOf(initial?.floor?.takeIf { it > 0 }?.toString() ?: "") }
    var proteinGrams by rememberSaveable { mutableStateOf(initial?.proteinGrams?.takeIf { it > 0 }?.toString() ?: "") }
    var carbShare by rememberSaveable { mutableIntStateOf(initial?.carbShare ?: 50) }
    var split by rememberSaveable { mutableStateOf((initial?.split ?: Profile.EVEN).joinToString(",")) }
    var checkInDay by rememberSaveable { mutableIntStateOf(initial?.checkInDay ?: 1) }

    val kg = parseNumber(weightText, 30.0..300.0)
    val floorValue = if (floor.isBlank()) 0 else floor.toIntOrNull()?.takeIf { it in 0..Profile.FLOOR_MAX }
    val training = onTraining && planDays != null
    val days = if (training) planDays!! else highDays.map { it.digitToInt() }.toSet()
    val shares = split.split(',').map { it.toDouble() }
    // Optional; when given it must lie in the goal's direction.
    val target = if (goal == Goal.MAINTAIN || targetWeight.isBlank()) 0.0
    else parseNumber(targetWeight, 30.0..300.0)?.takeIf { t -> kg == null || if (goal == Goal.LOSE) t < kg else t > kg }
    // Collaborative protein starts as what the coached level would give.
    val base = run {
        Profile(
            sex ?: return@run null, birthYear.toIntOrNull() ?: return@run null, parseNumber(height, 100.0..250.0) ?: return@run null,
            kg ?: return@run null, parseNumber(bodyFat, 3.0..60.0) ?: return@run null, activity ?: return@run null, goal,
            if (goal == Goal.MAINTAIN) 0.0 else rate, if (goal == Goal.MAINTAIN) parseNumber(goalWeight.ifBlank { weightText }, 30.0..300.0) ?: return@run null else kg,
            style, protein, program, checkInDay, floorValue ?: return@run null, days, 0, carbShare, shares, target ?: return@run null,
            trainingDays = training,
        )
    }
    val suggestedProtein = base?.let { Coach.protein(it, trend ?: it.weightKg).roundToInt() }
    val grams = if (proteinGrams.isBlank()) suggestedProtein else proteinGrams.toIntOrNull()?.takeIf { it in 1..Profile.PROTEIN_MAX }
    val profile = if (base == null || (program == Program.COLLABORATIVE && grams == null)) null else base.copy(proteinGrams = grams ?: 0).checked(year)
    val week = profile?.let { Coach.week(it, expenditure ?: Coach.startExpenditure(it, year), trend ?: it.weightKg) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (initial == null) "Welcome to Vigore" else "Goal and program") },
                navigationIcon = { onClose?.let { IconButton(onClick = it) { Icon(Icons.Default.Close, contentDescription = "Close") } } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (initial == null) Text("A few questions give you starting targets. Vigore then learns your real expenditure from what you log and weigh, and suggests new targets at a weekly check-in.", style = MaterialTheme.typography.bodyMedium)
            Heading("About you")
            Choice(Sex.entries, sex, { it.label }) { sex = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(birthYear, { birthYear = it.take(4) }, "Birth year", Modifier.weight(1f), whole = true,
                    error = birthYear.length == 4 && birthYear.toIntOrNull().let { it == null || it !in (year - 100)..(year - 14) })
                NumberField(height, { height = it }, "Height", Modifier.weight(1f), "cm", error = height.isNotBlank() && parseNumber(height, 100.0..250.0) == null)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(weightText, { weightText = it }, "Weight", Modifier.weight(1f), "kg", error = weightText.isNotBlank() && kg == null)
                NumberField(bodyFat, { bodyFat = it }, "Body fat", Modifier.weight(1f), "%", error = bodyFat.isNotBlank() && parseNumber(bodyFat, 3.0..60.0) == null)
            }
            Text("A rough guess of your body fat is fine. It sets protein from your lean mass.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Heading("Activity")
            Activity.entries.forEach { a -> Option(a.label, a.description, activity == a) { activity = a } }
            if (expenditure != null) Text("Activity only shaped the starting estimate; your expenditure now comes from your log and weigh-ins.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Heading("Goal")
            Choice(Goal.entries, goal, { it.label }) { goal = it; rate = it.defaultRate }
            if (goal == Goal.MAINTAIN) {
                NumberField(goalWeight.ifBlank { weightText }, { goalWeight = it }, "Goal weight", Modifier.fillMaxWidth(), "kg")
                Text("Within ${decimal(Coach.MAINTAIN_BAND)} kg of it, your calories follow your expenditure; further away, they nudge you back gently.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val r = goal.rates
                Text(
                    "${decimal(rate, 2)} % of body weight per week" + (kg?.let { " ≈ ${decimal(it * rate / 100, 2)} kg" } ?: ""),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = rate.toFloat(), onValueChange = { rate = (it * 20).roundToInt() / 20.0 },
                    valueRange = r.start.toFloat()..r.endInclusive.toFloat(), steps = ((r.endInclusive - r.start) * 20).roundToInt() - 1,
                )
                NumberField(targetWeight, { targetWeight = it }, "Target weight (optional)", Modifier.fillMaxWidth(), "kg", error = target == null)
                Text(
                    if (target == null && parseNumber(targetWeight, 30.0..300.0) != null) "To ${goal.label.lowercase()}, the target must be ${if (goal == Goal.LOSE) "below" else "above"} your weight."
                    else "Only for the forecast of when you'll get there; it doesn't change your calories.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (target == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Heading("Program")
            Choice(Program.entries, program, { it.label }) { program = it }
            Text(program.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (program == Program.COACHED) {
                Heading("Diet style")
                DietStyle.entries.forEach { s -> Option(s.label, s.description, style == s) { style = s } }
                Heading("Protein")
                Choice(ProteinLevel.entries, protein, { it.label }) { protein = it }
                Text(
                    "${decimal(if (goal == Goal.LOSE) protein.cut else protein.bulk, 2)} g per kg of lean mass" + if (goal == Goal.LOSE) " (higher while losing)" else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Heading("Higher-calorie days")
                Text(
                    "Optional, for example training days. Together they get ${whole(Coach.SHIFT)} kcal of the week from the other days; the week's total stays the same.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (planDays != null) Row(Modifier.fillMaxWidth().toggleable(onTraining, role = Role.Switch) { onTraining = it }, verticalAlignment = Alignment.CenterVertically) {
                    Text("On my training days from the workout plan", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(onTraining, null)
                }
                MultiChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    WEEKDAYS.forEachIndexed { i, label ->
                        val d = i + 1
                        SegmentedButton(
                            checked = d in days, onCheckedChange = { highDays = (if (d in days) days - d else days + d).sorted().joinToString("") },
                            shape = SegmentedButtonDefaults.itemShape(i, 7), icon = {}, enabled = !training,
                        ) { Text(label, maxLines = 1) }
                    }
                }
                NumberField(floor, { floor = it.filter(Char::isDigit).take(4) }, "Calorie floor (optional)", Modifier.fillMaxWidth(), "kcal", whole = true, error = floorValue == null)
                Text("No day's target goes below it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Heading("Protein")
                NumberField(
                    proteinGrams.ifBlank { suggestedProtein?.toString() ?: "" }, { proteinGrams = it.filter(Char::isDigit).take(3) }, "Protein a day",
                    Modifier.fillMaxWidth(), "g", whole = true, error = proteinGrams.isNotBlank() && grams == null,
                )
                Heading("Carbs and fat")
                Text("Carbs $carbShare % · Fat ${100 - carbShare} % of the calories after protein", style = MaterialTheme.typography.bodyLarge)
                Slider(value = carbShare.toFloat(), onValueChange = { carbShare = (it / 5).roundToInt() * 5 }, valueRange = 0f..100f, steps = 19)
                Heading("Your week")
                Text("Move calories between days; the week's total stays the same.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                week?.let { w ->
                    WEEKDAY_NAMES.forEachIndexed { i, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            IconButton(onClick = { split = moved(shares, i, -STEP / w.map { it.kcal }.average()) }) { Icon(Icons.Default.Remove, contentDescription = "50 kcal less on $name") }
                            Text("${whole(w[i].kcal.toDouble())} kcal", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 88.dp))
                            IconButton(onClick = { split = moved(shares, i, STEP / w.map { it.kcal }.average()) }) { Icon(Icons.Default.Add, contentDescription = "50 kcal more on $name") }
                        }
                    }
                    if (shares.any { it != 1.0 }) TextButton(onClick = { split = Profile.EVEN.joinToString(",") }) { Text("Spread evenly") }
                } ?: Text("Fill in everything above to spread your week.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Heading("Check-in day")
            Choice(WEEKDAYS.indices.toList(), checkInDay - 1, { WEEKDAYS[it] }) { checkInDay = it + 1 }
            Text("Once a week on this day, Vigore suggests new targets from what it learned, and you decide.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (week != null) {
                Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val avg = week.map { it.kcal }.average()
                        Text(if (initial == null) "Your starting targets" else "Your targets", style = MaterialTheme.typography.titleMedium)
                        Text("${whole(avg)} kcal a day on average", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                        if (week.distinct().size == 1) {
                            Text("Protein ${week[0].protein} g · Fat ${week[0].fat} g · Carbs ${week[0].carbs} g", style = MaterialTheme.typography.bodyLarge)
                        } else {
                            WeekBars(week)
                        }
                        Text(
                            if (expenditure == null) "From an estimated expenditure of ${whole(week[0].expenditure.toDouble())} kcal a day."
                            else "From your current expenditure estimate of ${whole(expenditure)} kcal a day.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            } else {
                Text("Fill in everything above to see your targets.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = { onSave(profile!!) }, enabled = profile != null, modifier = Modifier.align(Alignment.End)) { Text("Save") }
        }
    }
}

/** kcal moved by one tap in the collaborative week. */
private const val STEP = 50.0

/** [shares] with day [i] changed by [delta] (a share of the average day) and the other days the opposite, evenly. */
private fun moved(shares: List<Double>, i: Int, delta: Double): String {
    val next = shares.mapIndexed { j, v -> if (j == i) v + delta else v - delta / 6 }
    return (if (next.all { it in Profile.SPLIT }) next else shares).joinToString(",")
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Choice(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            // Seven options leave no room for the check mark.
            SegmentedButton(
                selected = o == selected, onClick = { onPick(o) }, shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = { if (options.size < 7) SegmentedButtonDefaults.Icon(o == selected) },
            ) { Text(label(o), maxLines = 1) }
        }
    }
}

@Composable
private fun Option(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, onClick = onClick, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
