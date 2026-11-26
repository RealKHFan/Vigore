package io.github.realkhfan.vigore.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.BackupFormat
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Ingredient
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Portion
import io.github.realkhfan.vigore.data.Recipe
import io.github.realkhfan.vigore.data.Recipes
import io.github.realkhfan.vigore.data.Scan
import io.github.realkhfan.vigore.data.ShareFormat
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.TrayItem
import kotlinx.coroutines.launch
import org.json.JSONArray

private val IngredientsSaver = Saver<List<Ingredient>, String>(
    { list -> JSONArray(list.map { Recipes.row(it) }).toString() },
    { text -> JSONArray(text).let { a -> List(a.length()) { Recipes.ingredient(a.getJSONArray(it), 0, it) } } },
)

/**
 * Making or changing a recipe: its ingredients (added through the same search as logging), an optional cooked
 * weight for dishes that lose water, servings and notes. [id] null makes a new one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeScreen(store: Store, id: Long?, day: Int, minute: Int, onClose: () -> Unit, onShare: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var looking by remember { mutableStateOf(false) } // a product from the online search is being looked up
    val loaded by produceState<Pair<Recipe, List<Ingredient>>?>(null, id) { value = id?.let { store.recipe(it) } }
    var ready by rememberSaveable { mutableStateOf(id == null) }
    var name by rememberSaveable { mutableStateOf("") }
    var servings by rememberSaveable { mutableStateOf("") }
    var cooked by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var ingredients by rememberSaveable(stateSaver = IngredientsSaver) { mutableStateOf(listOf<Ingredient>()) }
    LaunchedEffect(loaded) {
        val (r, i) = loaded ?: return@LaunchedEffect
        if (ready) return@LaunchedEffect // already filled (or changed) before a restart
        name = r.name; servings = r.servings?.let { inputText(it) } ?: ""; cooked = r.cookedGrams?.let { inputText(it) } ?: ""
        notes = r.notes; ingredients = i; ready = true
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<TrayItem?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val favourites by produceState(emptySet<String>()) { store.log.favourites().collect { list -> value = list.map { it.food }.toSet() } }

    val s = if (servings.isBlank()) null else parseNumber(servings, 0.0..1000.0)?.takeIf { it > 0 }
    val c = if (cooked.isBlank()) null else parseNumber(cooked, 0.0..Nutrients.MAX)?.takeIf { it > 0 }
    val recipe = Recipe(id ?: 0, name.trim(), s, c, notes.trim())
    val problem = when {
        name.isBlank() -> "Give it a name."
        ingredients.isEmpty() -> "Add at least one ingredient."
        servings.isNotBlank() && s == null -> "Servings must be a number above 0."
        cooked.isNotBlank() && c == null -> "The cooked weight must be a number above 0."
        else -> null
    }
    BackHandler(enabled = picking) { picking = false }

    if (picking) {
        Scaffold(
            topBar = {
                TopAppBar(title = { Text("Add ingredient") }, navigationIcon = { IconButton(onClick = { picking = false }) { Icon(Icons.Default.Close, contentDescription = "Close") } })
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
                if (looking) LinearProgressIndicator(Modifier.fillMaxWidth())
                SearchPanel(
                    store, day, minute, favourites, onOpen = { open = it },
                    onAdd = { t ->
                        ingredients = ingredients + Recipes.ingredient(t.item.name, t.item.ref, t.grams, t.item.unit, t.item.per100, t.portion)
                        picking = false
                    },
                ) { code ->
                    if (!looking) scope.launch {
                        looking = true
                        val r = store.scan(code)
                        looking = false
                        when (r) {
                            is Scan.Found -> open = TrayItem.of(r.item)
                            is Scan.Offline -> Toast.makeText(context, "Can't reach Open Food Facts", Toast.LENGTH_SHORT).show()
                            is Scan.Unknown -> Toast.makeText(context, "Open Food Facts has no nutrition values for it", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    } else Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (id == null) "New recipe" else "Edit recipe") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") } },
                actions = { if (id != null) IconButton(onClick = { onShare("recipe:$id") }) { Icon(Icons.Outlined.Share, contentDescription = "Share") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(BackupFormat.NAME) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(servings, { servings = it }, "Servings (optional)", Modifier.weight(1f), error = servings.isNotBlank() && s == null)
                NumberField(cooked, { cooked = it }, "Cooked weight", Modifier.weight(1f), "g", error = cooked.isNotBlank() && c == null)
            }
            Text("Leave the cooked weight empty unless cooking changes the weight, e.g. rice soaking up water.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ingredients", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { picking = true }) { Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Add") }
            }
            ingredients.forEachIndexed { i, ing ->
                Row(Modifier.fillMaxWidth().clickable { editing = i }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(ing.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${amountText(ing.grams, ing.unit, ing.portion, ing.portionGrams)} · ${whole(Macros.of(ing.per100.forAmount(ing.grams)).kcal)} kcal",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { ingredients = ingredients.filterIndexed { j, _ -> j != i } }) { Icon(Icons.Default.Close, contentDescription = "Remove ${ing.name}") }
                }
                HorizontalDivider()
            }
            if (ingredients.isNotEmpty()) {
                val total = Macros.of(Recipes.total(ingredients))
                val weight = Recipes.weight(recipe, ingredients)
                Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Whole recipe · ${decimal(weight)} g", style = MaterialTheme.typography.titleSmall)
                        Text("${whole(total.kcal)} kcal", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                        MacroLine(total)
                        if (s != null) {
                            Text("Per serving · ${decimal(weight / s)} g", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            val per = Macros(total.kcal / s, total.protein / s, total.fat / s, total.carbs / s)
                            Text("${whole(per.kcal)} kcal", style = MaterialTheme.typography.titleMedium)
                            MacroLine(per)
                        }
                    }
                }
            }
            OutlinedTextField(notes, { notes = it.take(ShareFormat.NOTES) }, label = { Text("Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (id != null) TextButton(onClick = { confirmDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
                Button(onClick = { scope.launch { store.log.saveRecipe(recipe, ingredients); onClose() } }, enabled = problem == null && ready) { Text("Save") }
            }
        }
    }

    open?.let { t ->
        val portions by produceState(emptyList<Portion>(), t.item.ref) { store.log.portions(t.item.ref).collect { value = it } }
        AmountDialog(
            t.item, t.grams, t.portion, portions, "Add", { open = null },
            onConfirm = { g, p ->
                ingredients = ingredients + Recipes.ingredient(t.item.name, t.item.ref, g, t.item.unit, t.item.per100, p)
                open = null
                picking = false
            },
            onAddPortion = { n, g -> scope.launch { store.log.save(Portion(t.item.ref, n, g)) } },
        )
    }
    editing?.let { i ->
        val ing = ingredients[i]
        val portions by produceState(emptyList<Portion>(), ing.food) { store.log.portions(ing.food).collect { value = it } }
        AmountDialog(
            FoodItem(ing.food, ing.name, Store.sourceOf(ing.food), ing.per100, ing.unit), ing.grams,
            ing.portion?.let { Portion(ing.food, it, ing.portionGrams!!) }, portions, "Save", { editing = null },
            onConfirm = { g, p ->
                ingredients = ingredients.mapIndexed { j, old -> if (j == i) old.copy(grams = g, portion = p?.name, portionGrams = p?.grams) else old }
                editing = null
            },
        )
    }
    if (confirmDelete && id != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${name.ifBlank { "this recipe" }}?") },
        text = { Text("Days where you logged it keep their numbers.") },
        confirmButton = { TextButton(onClick = { scope.launch { store.log.deleteRecipe(id); onClose() } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
