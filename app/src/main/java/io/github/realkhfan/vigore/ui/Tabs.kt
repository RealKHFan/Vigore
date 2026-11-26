package io.github.realkhfan.vigore.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.CoachState
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.Measurement
import io.github.realkhfan.vigore.data.Photo
import io.github.realkhfan.vigore.data.WeighIn

@Composable
private fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * The plan's order: expenditure and energy balance, pinned nutrients, weight trend, today's numbers, steps, water,
 * body and the consistency calendar (training comes in 0.8). Cards open their screens through [onOpen] with a route.
 */
@Composable
fun DashboardTab(
    today: Int,
    todayEntries: List<Entry>,
    data: CoachData,
    weighIns: List<WeighIn>,
    state: CoachState?,
    measurements: List<Measurement>,
    photos: List<Photo>,
    logged: Set<Int>,
    incomplete: Set<Int>,
    steps: Map<Int, Int>,
    stepsOn: Boolean,
    water: Int,
    onAddWater: (Int) -> Unit,
    onWater: () -> Unit,
    onLogWeight: () -> Unit,
    onOpen: (String) -> Unit,
    training: TrainingWeek = TrainingWeek(emptySet(), emptySet(), 0, null),
) {
    Secure()
    val targets = data.targetsFor(today)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Dashboard", style = MaterialTheme.typography.headlineSmall)
        EnergyCard(state, data.phases, today) { onOpen("energy") }
        NutrientsCard(data, today, todayEntries, targets) { onOpen("nutrients") }
        StatSection("Weight", onOpen = { onOpen("weight") }) {
            val last = weighIns.lastOrNull()
            Text(last?.let { "${decimal(it.kg)} kg · ${dayText(it.day, today)}" } ?: "No weigh-ins yet", style = MaterialTheme.typography.bodyLarge)
            TrendSummary(state?.estimates.orEmpty(), data.profile, today)
            WeightChart(weighIns, today, 90, trend = state?.estimates.orEmpty())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onLogWeight) { Text("Log weight") }
                OutlinedButton(onClick = { onOpen("weight") }) { Text("History") }
            }
        }
        Section("Today") { TotalsRow(todayEntries.total(), targets) }
        StepsCard(today, steps, stepsOn) { onOpen("steps") }
        TrainingCard(training) { onOpen("strength") }
        WaterCard(water, data.waterGoal, onWater, onAddWater)
        BodyCard(measurements, data.measures, photos, today) { onOpen("body") }
        ConsistencyCard(today, logged, incomplete, weighIns.map { it.day }.toSet())
    }
}

@Composable
fun MoreTab(
    version: String,
    backup: @Composable () -> Unit,
    onWeight: () -> Unit,
    onBody: () -> Unit,
    onSteps: () -> Unit,
    onReminders: () -> Unit,
    onBridge: () -> Unit,
    onImport: () -> Unit,
    onSources: () -> Unit,
    onUsda: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("More", style = MaterialTheme.typography.headlineSmall)
        Section("Backup") { backup() }
        Card(Modifier.fillMaxWidth()) {
            Link("Weight history", onWeight)
            HorizontalDivider()
            Link("Body measurements and photos", onBody)
            HorizontalDivider()
            Link("Steps", onSteps)
            HorizontalDivider()
            Link("Reminders", onReminders)
            HorizontalDivider()
            Link("AI bridge", onBridge)
            HorizontalDivider()
            Link("USDA online search", onUsda)
            HorizontalDivider()
            Link("Import a food or recipe", onImport)
            HorizontalDivider()
            Link("Data sources and licences", onSources)
        }
        Muted("Vigore $version · free software under the GPL-3.0 · github.com/RealKHFan/Vigore")
    }
}

@Composable
private fun Link(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

/** Credits the food databases as their licences ask, and says what Vigore changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(onClose: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Data sources") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Section("BLS 4.0") {
                Text("Bundeslebensmittelschlüssel (German Nutrient Database), version 4.0, published by the Max Rubner-Institut, licensed under CC BY 4.0 (creativecommons.org/licenses/by/4.0). Source: blsdb.de")
                Muted("Changed by Vigore: copper, manganese and vitamin B6 converted to mg; 37 of the 138 nutrients kept.")
            }
            Section("USDA FoodData Central") {
                Text("U.S. Department of Agriculture, Agricultural Research Service. FoodData Central: SR Legacy (2018) and Foundation Foods (October 2026) built in; Branded Foods and FNDDS through the online search with your key. Public domain (CC0). Source: fdc.nal.usda.gov")
                Muted("Changed by Vigore: carbohydrate is counted without fibre, as on EU labels; omega-3 and omega-6 are summed from the single fatty acids.")
            }
            Section("Open Food Facts") {
                Text("Contains information from Open Food Facts (openfoodfacts.org), made available under the Open Database License (ODbL). Products are added by volunteers, so their values can be wrong: check them against the label.")
                Muted("Changed by Vigore: salt is kept as sodium (salt ÷ 2.5); only energy, macros, sugars, fibre, saturated fat and salt are used. A product you scan or open is kept on your phone and refreshed after 30 days. Fix this food saves your own copy, which is used instead from then on.")
            }
            Section("Your own foods") { Text("Stay on your phone and in your backup folder.") }
            Section("Label reading") {
                Text("Tesseract OCR 5.5 (github.com/tesseract-ocr) with its German and English tessdata_fast models, Apache License 2.0, through the tesseract-android library (Apache License 2.0). It runs on the phone; the photo stays in memory and is dropped after reading.")
            }
            Section("Exercises") {
                Text("free-exercise-db by yuhonas (github.com/yuhonas/free-exercise-db), released into the public domain under the Unlicense.")
                Muted("Changed by Vigore: only exercises done with weight and reps are kept (no stretching or cardio), without the pictures.")
            }
            Spacer(Modifier.padding(4.dp))
        }
    }
}
