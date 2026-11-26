package io.github.realkhfan.vigore.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Idea
import io.github.realkhfan.vigore.data.Ideas
import io.github.realkhfan.vigore.data.LeaveOut
import io.github.realkhfan.vigore.data.Meal
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.Targets
import kotlin.math.roundToInt

/**
 * Meal ideas for breakfast, lunch, dinner or a snack (preset from [meal] or the time), sized to that meal's share of
 * the day's [targets]. Tapping one shows how to make it. "Add to tray" hands the dish's foods to [onAdd] to adjust
 * and log.
 */
@Composable
fun IdeasTab(store: Store, minute: Int, meal: String?, targets: Targets?, onAdd: (Meal, Idea) -> Unit) {
    var chosen by rememberSaveable(meal) { mutableStateOf(Meal.named(meal) ?: Meal.at(minute)) }
    val foods by produceState<Map<String, FoodItem>?>(null) { value = store.builtIn(Ideas.refs) }
    val leaveOut = store.coach.data.leaveOut
    val ideas = foods?.let { f -> Ideas.ideas(chosen, targets?.macros, leaveOut) { f[it] } }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    ideas?.firstOrNull { it.dish.name == open }?.let { idea ->
        BackHandler { open = null }
        IdeaDetail(idea, chosen, onBack = { open = null }) { onAdd(chosen, idea) }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Meal.entries.forEach { m -> FilterChip(chosen == m, { chosen = m }, label = { Text(m.label) }) }
                }
                Text("Leave out", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LeaveOut.entries.forEach { l ->
                        FilterChip(l in leaveOut, { store.coach.save(store.coach.data.copy(leaveOut = if (l in leaveOut) leaveOut - l else leaveOut + l)) }, label = { Text(l.label) })
                    }
                }
                MutedText(
                    (targets?.let { t -> "Sized to ${(chosen.share * 100).roundToInt()} % of today's targets: about ${whole(t.kcal * chosen.share)} kcal and ${whole(t.protein * chosen.share)} g protein. " }
                        ?: "Ordinary portions; set up your goal to size them to your targets. ") + "Weights before cooking.",
                )
            }
        }
        if (ideas != null && ideas.isEmpty()) item { MutedText("No dish for this meal without what you leave out.") }
        items(ideas.orEmpty(), key = { it.dish.name }) { idea -> IdeaCard(idea, onOpen = { open = idea.dish.name }) { onAdd(chosen, idea) } }
    }
}

@Composable
private fun IdeaCard(idea: Idea, onOpen: () -> Unit, onAdd: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(idea.dish.name, style = MaterialTheme.typography.titleMedium)
            MutedText("About ${idea.dish.minutes} min · tap for how to make it")
            idea.parts.forEach { t -> MutedText("${amountText(t.grams, t.item.unit, null, null)} ${t.item.name}") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${whole(idea.macros.kcal)} kcal", style = MaterialTheme.typography.bodyMedium)
                    MacroLine(idea.macros)
                }
                TextButton(onClick = onAdd) { Text("Add to tray") }
            }
        }
    }
}

/** One idea in full: what goes in at this size, what it gives, and how to make it. */
@Composable
private fun IdeaDetail(idea: Idea, meal: Meal, onBack: () -> Unit, onAdd: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 4.dp, end = 16.dp, bottom = 16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to ideas") }
                Text(idea.dish.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
            }
        }
        item {
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MutedText("About ${idea.dish.minutes} minutes · ${meal.label}")
                Text("${whole(idea.macros.kcal)} kcal", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                MacroLine(idea.macros)
                Text("Ingredients", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp).semantics { heading() })
                MutedText("Weights before cooking.")
                idea.parts.forEach { t -> Text("${amountText(t.grams, t.item.unit, null, null)} ${t.item.name}", style = MaterialTheme.typography.bodyMedium) }
                Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Add to tray") }
                Text("How to make it", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp).semantics { heading() })
                idea.dish.steps.forEachIndexed { i, step ->
                    Row(Modifier.padding(top = 4.dp)) {
                        Text("${i + 1}.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
                        Text(step, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    }
                }
                MutedText("Salt, spices, herbs, lemon and vinegar aren't counted; they add next to nothing.", Modifier.padding(top = 12.dp))
            }
        }
    }
}
