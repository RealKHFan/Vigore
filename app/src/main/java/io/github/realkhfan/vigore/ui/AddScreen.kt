package io.github.realkhfan.vigore.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.realkhfan.vigore.data.BackupFormat
import io.github.realkhfan.vigore.data.CustomFood
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.Favourite
import io.github.realkhfan.vigore.data.Hit
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Portion
import io.github.realkhfan.vigore.data.Recipe
import io.github.realkhfan.vigore.data.Scan
import io.github.realkhfan.vigore.data.Source
import io.github.realkhfan.vigore.data.Store
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import io.github.realkhfan.vigore.data.Targets
import io.github.realkhfan.vigore.data.Meal
import io.github.realkhfan.vigore.data.Suggestions
import io.github.realkhfan.vigore.data.TrayItem
import io.github.realkhfan.vigore.data.UsdaSearch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class AddTab(val label: String) { SCAN("Scan"), SEARCH("Search"), IDEAS("Ideas"), AI("AI"), QUICK("Quick add"), LIBRARY("Library") }

private val TraySaver = Saver<List<TrayItem>, String>({ TrayItem.encode(it) }, { TrayItem.decode(it) })

/**
 * What the scanner is doing: waiting, looking a code up, or showing that a code isn't known or couldn't be looked up.
 * A product picked from an Open Food Facts search is looked up the same way ([fromSearch]).
 */
private sealed interface ScanState {
    data object Ready : ScanState
    data object Looking : ScanState
    data class Done(val result: Scan, val fromSearch: Boolean) : ScanState
}

/** The Open Food Facts search under the search field, which only runs when tapped. */
private sealed interface Online {
    data object Idle : Online
    data object Searching : Online
    data object Failed : Online
    data class Found(val hits: List<Hit>) : Online
}

/**
 * Adding food to one day at one time. Foods go into a tray first (tap for the amount, + for the usual one) and
 * "Log foods" logs them all. Quick adds are logged at once. [incoming] is a food just made from a scan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(
    store: Store,
    day: Int,
    minute: Int,
    onMinute: (Int) -> Unit,
    dayKcal: Double,
    targetKcal: Int?,
    startTab: AddTab,
    onClose: () -> Unit,
    onNewFood: (barcode: String?, name: String?) -> Unit,
    onEditFood: (CustomFood) -> Unit,
    onNewRecipe: () -> Unit,
    onEditRecipe: (Long) -> Unit,
    onFixFood: (FoodItem) -> Unit,
    incoming: FoodItem? = null,
    onIncomingTaken: () -> Unit = {},
    onBridge: () -> Unit = {},
    onAiReview: (Long) -> Unit = {},
    onAiQueue: () -> Unit = {},
    targets: Targets? = null,
) {
    val context = LocalContext.current
    val log = store.log
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun say(text: String) = scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(text) }

    var tab by rememberSaveable { mutableIntStateOf(startTab.ordinal) }
    var tray by rememberSaveable(stateSaver = TraySaver) { mutableStateOf(listOf<TrayItem>()) }
    var trayOpen by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<TrayItem?>(null) } // the food whose amount is being asked
    var editing by remember { mutableStateOf<Int?>(null) } // its place in the tray when changing one there
    var pickTime by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var mealName by rememberSaveable { mutableStateOf<String?>(null) } // the meal the logged foods get, if any
    var mealMenu by remember { mutableStateOf(false) }
    var namingMeal by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf<ScanState>(ScanState.Ready) }
    var lastCode by remember { mutableStateOf("" to 0L) }

    val favourites by produceState(emptySet<String>()) { log.favourites().collect { list -> value = list.map { it.food }.toSet() } }
    val foods by produceState(emptyList<CustomFood>()) { log.customFoods().collect { value = it } }
    val recipes by produceState(emptyList<Pair<Recipe, FoodItem>>()) { store.recipeItems.collect { value = it } }

    // The tray bar's count is the feedback; a message here would cover its Log button.
    fun add(t: TrayItem) { tray = tray + t }
    fun close() = if (tray.isEmpty()) onClose() else discard = true
    BackHandler(enabled = tray.isNotEmpty()) { discard = true }

    LaunchedEffect(incoming) {
        if (incoming != null) {
            open = TrayItem.of(incoming)
            onIncomingTaken()
        }
    }

    fun lookUp(code: String, fromSearch: Boolean) {
        scan = ScanState.Looking
        scope.launch {
            when (val r = store.scan(code)) {
                is Scan.Found -> { scan = ScanState.Ready; open = TrayItem.of(r.item) }
                else -> scan = ScanState.Done(r, fromSearch)
            }
        }
    }

    fun onCode(code: String) {
        val now = System.currentTimeMillis()
        // The camera keeps seeing the same code for a moment after it's been handled.
        if (scan != ScanState.Ready || open != null || (code == lastCode.first && now - lastCode.second < 4000)) return
        lastCode = code to now
        lookUp(code, fromSearch = false)
    }

    Scaffold { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::close) { Icon(Icons.Default.Close, contentDescription = "Close") }
                TextButton(onClick = { pickTime = true }) { Text(timeText(minute), style = MaterialTheme.typography.titleMedium) }
                Box {
                    TextButton(onClick = { mealMenu = true }) { Text(mealName ?: "Meal name", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    DropdownMenu(mealMenu, { mealMenu = false }) {
                        Meal.entries.forEach { m -> DropdownMenuItem(text = { Text(m.label) }, onClick = { mealMenu = false; mealName = m.label }) }
                        DropdownMenuItem(text = { Text("Other name…") }, onClick = { mealMenu = false; namingMeal = true })
                        if (mealName != null) DropdownMenuItem(text = { Text("No name") }, onClick = { mealMenu = false; mealName = null })
                    }
                }
                Spacer(Modifier.weight(1f))
                val withTray = dayKcal + tray.sumOf { Macros.of(it.item.per100.forAmount(it.grams)).kcal }
                Text(
                    whole(withTray) + (targetKcal?.let { " / ${whole(it.toDouble())}" } ?: "") + " kcal",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 16.dp),
                )
            }
            // Five tabs don't fit at every font size; this row scrolls instead of cutting "Quick add".
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                AddTab.entries.forEach { t -> Tab(selected = tab == t.ordinal, onClick = { tab = t.ordinal }, text = { Text(t.label, maxLines = 1) }) }
            }
            // A product picked from the online search is being looked up (the Scan tab says so itself).
            if (scan == ScanState.Looking && AddTab.entries[tab] == AddTab.SEARCH) LinearProgressIndicator(Modifier.fillMaxWidth())
            Column(Modifier.weight(1f)) {
                when (AddTab.entries[tab]) {
                    AddTab.SCAN -> ScanCamera(active = scan == ScanState.Ready && open == null, onCode = ::onCode)
                    AddTab.SEARCH -> SearchPanel(store, day, minute, favourites, onOpen = { open = it }, onAdd = ::add) { if (scan == ScanState.Ready) lookUp(it, fromSearch = true) }
                    AddTab.IDEAS -> IdeasTab(store, minute, mealName, targets) { meal, idea ->
                        tray = tray + idea.parts
                        if (mealName == null) mealName = meal.label
                    }
                    AddTab.AI -> AiTab(store, day, minute, onBridge, onAiReview, onAiQueue)
                    AddTab.QUICK -> QuickTab { name, m ->
                        scope.launch { log.save(Entry.quick(day, minute, name, m).copy(meal = mealName)) }
                        say("Logged ${whole(m.kcal)} kcal")
                    }
                    AddTab.LIBRARY -> LibraryTab(recipes, foods, { open = TrayItem.of(it) }, onEditRecipe, onNewRecipe, onEditFood) { onNewFood(null, null) }
                }
            }
            // Messages show above the tray, never over its Log button.
            SnackbarHost(snackbar)
            if (tray.isNotEmpty()) TrayBar(
                tray, trayOpen, { trayOpen = !trayOpen },
                onEdit = { i -> editing = i; open = tray[i] },
                onRemove = { i -> tray = tray.filterIndexed { j, _ -> j != i } },
                onSaveRecipe = { naming = true },
            ) {
                scope.launch {
                    store.log(tray, day, minute, mealName)
                    tray = emptyList()
                    onClose()
                }
            }
        }
    }

    open?.let { t ->
        val portions by produceState(emptyList<Portion>(), t.item.ref) { log.portions(t.item.ref).collect { value = it } }
        val i = editing
        AmountDialog(
            t.item, t.grams, t.portion, portions, if (i == null) "Add to tray" else "Save",
            onDismiss = { open = null; editing = null },
            onConfirm = { grams, portion ->
                val changed = TrayItem(t.item, grams, portion)
                if (i == null) add(changed) else tray = tray.mapIndexed { j, old -> if (j == i) changed else old }
                open = null; editing = null
            },
            favourite = t.item.ref in favourites,
            onFavourite = { scope.launch { if (t.item.ref in favourites) log.delete(Favourite(t.item.ref)) else log.save(Favourite(t.item.ref)) } },
            onAddPortion = { name, g -> scope.launch { log.save(Portion(t.item.ref, name, g)) } },
            onDeletePortion = { p -> scope.launch { log.delete(p) } },
            extra = if (t.item.source == Source.OFF) {
                {
                    Text("Community data from Open Food Facts: check it against the package.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { open = null; editing = null; onFixFood(t.item) }) { Text("Fix this food") }
                }
            } else null,
        )
    }
    (scan as? ScanState.Done)?.let { done ->
        val r = done.result
        val code = when (r) { is Scan.Unknown -> r.code; is Scan.Offline -> r.code; is Scan.Found -> "" }
        AlertDialog(
            onDismissRequest = { scan = ScanState.Ready },
            title = {
                Text(
                    when {
                        r is Scan.Offline -> "Can't reach Open Food Facts"
                        r is Scan.Unknown && r.name != null -> "No nutrition values yet"
                        else -> "Not in Open Food Facts"
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            r is Scan.Offline -> "Barcode $code. Check your connection. If Network is turned off for Vigore, you can turn it on in its app info."
                            r is Scan.Unknown && r.name != null -> "Open Food Facts knows “${r.name}” ($code) but not its nutrition values. You can enter them from the label."
                            else -> "Nobody has added barcode $code yet. You can enter it from the label; next time this barcode finds it."
                        },
                    )
                    if (r is Scan.Offline) TextButton(onClick = { openAppInfo(context) }) { Text("Open app info") }
                }
            },
            confirmButton = { TextButton(onClick = { scan = ScanState.Ready; onNewFood(code, (r as? Scan.Unknown)?.name) }) { Text("Enter from label") } },
            dismissButton = {
                TextButton(onClick = { if (r is Scan.Offline) lookUp(code, done.fromSearch) else scan = ScanState.Ready }) {
                    Text(if (r is Scan.Offline) "Try again" else if (done.fromSearch) "Back" else "Scan again")
                }
            },
        )
    }
    if (pickTime) TimeDialog(minute, { pickTime = false }) { pickTime = false; onMinute(it) }
    if (namingMeal) {
        var name by remember { mutableStateOf(mealName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { namingMeal = false },
            title = { Text("Meal name") },
            text = { OutlinedTextField(name, { name = it.take(BackupFormat.MEAL) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Post-workout") }) },
            confirmButton = { TextButton(onClick = { namingMeal = false; mealName = name.trim().ifEmpty { null } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { namingMeal = false }) { Text("Cancel") } },
        )
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text("Discard the tray?") },
        text = { Text("${tray.size} ${if (tray.size == 1) "food isn't" else "foods aren't"} logged yet.") },
        confirmButton = { TextButton(onClick = { discard = false; tray = emptyList(); onClose() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep") } },
    )
    if (naming) RecipeNameDialog(tray.size, 0, { naming = false }) { name, servings ->
        naming = false
        scope.launch {
            // "Create & add": the new recipe takes the place of its ingredients in the tray, as one serving or the whole dish.
            tray = listOf(store.saveRecipe(name, servings, tray))
            say("Saved recipe “$name”")
        }
    }
}

/**
 * The search field, and before you type: favourites, what you usually eat around [minute] ("Picks"), and the latest foods.
 * Typing searches the phone; "Search Open Food Facts" sends the words there, and a product picked goes to [onLookup].
 */
@Composable
fun SearchPanel(store: Store, day: Int, minute: Int, favourites: Set<String>, onOpen: (TrayItem) -> Unit, onAdd: (TrayItem) -> Unit, onLookup: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoodItem>?>(null) }
    var online by remember(query) { mutableStateOf<Online>(Online.Idle) }
    var usda by remember(query) { mutableStateOf<UsdaSearch?>(null) } // null: not asked yet
    var usdaBusy by remember(query) { mutableStateOf(false) }
    val suggestions by produceState(Suggestions(), favourites) { value = store.suggestions(day, minute) }
    LaunchedEffect(query, favourites) {
        if (query.isBlank()) { results = null; return@LaunchedEffect }
        delay(200) // wait for a pause in typing
        results = store.search(query)
    }
    fun searchOnline() {
        val q = query
        online = Online.Searching
        scope.launch {
            val hits = store.searchOnline(q)
            if (q == query) online = hits?.let { Online.Found(it) } ?: Online.Failed
        }
    }
    fun searchUsda() {
        val q = query
        usdaBusy = true
        scope.launch {
            val r = store.searchUsda(q)
            if (q == query) { usda = r; usdaBusy = false }
        }
    }
    // A food from the online USDA search is kept on the phone once you open or add it.
    fun keep(t: TrayItem) { scope.launch { store.keep(t.item) } }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it.take(80) }, singleLine = true, placeholder = { Text("Search for a food") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        val list = results
        LazyColumn(Modifier.fillMaxSize()) {
            if (list == null) {
                fun section(title: String, items: List<TrayItem>) {
                    if (items.isEmpty()) return
                    item(key = "h$title") { Heading(title) }
                    items(items, key = { "$title:${it.item.ref}:${it.item.name}" }) { t -> FoodRow(t.item, t, onAdd = { onAdd(t) }) { onOpen(t) } }
                }
                section("Favourites", suggestions.favourites)
                section("${timeText(minute)} Picks", suggestions.picks)
                section("Latest", suggestions.latest)
                if (suggestions.latest.isEmpty()) item { Hint("Type a food in German or English. Vigore searches about 15,000 foods from BLS and USDA, plus your own foods, recipes and scanned products.") }
                return@LazyColumn
            }
            when (val o = online) {
                Online.Idle, Online.Failed -> item(key = "online") { OnlineRow(query, o == Online.Failed, ::searchOnline) }
                Online.Searching -> item(key = "online") { OnlineRow(query, failed = false, onClick = null) }
                is Online.Found -> {
                    item(key = "hOff") { Heading("Open Food Facts") }
                    if (o.hits.isEmpty()) item { Hint("Open Food Facts has nothing for “$query” either.") }
                    items(o.hits, key = { "hit:${it.code}" }) { HitRow(it) { onLookup(it.code) } }
                    if (list.isNotEmpty()) item(key = "hPhone") { Heading("On your phone") }
                }
            }
            // Decided: the online USDA search when nothing is found on the phone, with your key.
            if (list.isEmpty() && store.usda.key != null) when (val u = usda) {
                is UsdaSearch.Found -> {
                    item(key = "hUsda") { Heading("USDA online") }
                    if (u.foods.isEmpty()) item { Hint("USDA has nothing for “$query” either.") }
                    items(u.foods, key = { "usda:${it.ref}" }) { f -> FoodRow(f, null, onAdd = { TrayItem.of(f).let { keep(it); onAdd(it) } }) { TrayItem.of(f).let { keep(it); onOpen(it) } } }
                }
                else -> item(key = "usda") { UsdaRow(query, u, if (usdaBusy) null else ::searchUsda) }
            }
            if (list.isEmpty()) item {
                Hint("Nothing on your phone for “$query”. Try fewer or other words, " + (if (online is Online.Found) "" else "search Open Food Facts, ") + "or make it in Library → New food.")
            }
            items(list, key = { it.ref + it.name }) { item -> FoodRow(item, null, onAdd = { onAdd(TrayItem.of(item)) }) { onOpen(TrayItem.of(item)) } }
        }
    }
}

/** Runs the online USDA search on tap; [onClick] null while it runs, [last] a failed answer. */
@Composable
private fun UsdaRow(query: String, last: UsdaSearch?, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onClick == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Public, contentDescription = null)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            val failed = last != null
            Text(
                when {
                    onClick == null -> "Searching USDA…"
                    last == UsdaSearch.BadKey -> "USDA didn't accept your key. Check it in More → USDA online search."
                    failed -> "No answer from USDA. Tap to try again."
                    else -> "Search USDA online for “$query”"
                },
                style = MaterialTheme.typography.bodyLarge, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (onClick != null && !failed) Text("US branded and survey foods. Sends these words and your key to USDA.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Runs the Open Food Facts search on tap; [onClick] null while it runs. */
@Composable
private fun OnlineRow(query: String, failed: Boolean, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onClick == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.Public, contentDescription = null)
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(
                when {
                    onClick == null -> "Searching Open Food Facts…"
                    failed -> "Can't reach Open Food Facts. Tap to try again."
                    else -> "Search Open Food Facts for “$query”"
                },
                style = MaterialTheme.typography.bodyLarge, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text("Sends these words to Open Food Facts. Looks in Germany first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A product found on Open Food Facts; its values load when it's tapped. */
@Composable
private fun HitRow(hit: Hit, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
        Text(hit.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Open Food Facts · community data", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

/**
 * A food with where it comes from. With [amount] (a suggestion) it shows that amount and what it holds; without,
 * the values per 100 g (or ml). The + adds it to the tray, a tap asks for the amount first.
 */
@Composable
fun FoodRow(item: FoodItem, amount: TrayItem?, trailing: (@Composable () -> Unit)? = null, onAdd: () -> Unit, onClick: () -> Unit) {
    val m = if (amount != null) Macros.of(item.per100.forAmount(amount.grams)) else item.macros
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                (if (amount != null) "${amount.amount()} · ${whole(m.kcal)} kcal" else "${whole(m.kcal)} kcal per 100 ${item.unit}") + " · ${item.source.label}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            MacroLine(m)
        }
        trailing?.invoke()
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = "Add ${item.name} to the tray") }
    }
}

/** The foods waiting to be logged; tap the summary to see and change them. */
@Composable
private fun TrayBar(tray: List<TrayItem>, expanded: Boolean, onToggle: () -> Unit, onEdit: (Int) -> Unit, onRemove: (Int) -> Unit, onSaveRecipe: () -> Unit, onLog: () -> Unit) {
    val total = tray.fold(Macros.ZERO) { sum, t -> sum + Macros.of(t.item.per100.forAmount(t.grams)) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column {
            if (expanded) {
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    itemsIndexed(tray) { i, t ->
                        Row(Modifier.fillMaxWidth().clickable { onEdit(i) }.heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(t.item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.amount()} · ${whole(Macros.of(t.item.per100.forAmount(t.grams)).kcal)} kcal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onRemove(i) }) { Icon(Icons.Default.Close, contentDescription = "Remove ${t.item.name}") }
                        }
                    }
                }
                Row(Modifier.padding(horizontal = 8.dp)) { TextButton(onClick = onSaveRecipe) { Text("Save as recipe") } }
                HorizontalDivider()
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clickable(onClick = onToggle).heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (expanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess, contentDescription = if (expanded) "Hide the tray" else "Show the tray")
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("${tray.size} ${if (tray.size == 1) "food" else "foods"} · ${whole(total.kcal)} kcal", fontWeight = FontWeight.Medium, maxLines = 1)
                        MacroLine(total)
                    }
                }
                Button(onClick = onLog) { Text("Log foods") }
            }
        }
    }
}

@Composable
private fun QuickTab(onAdd: (String, Macros) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    val range = 0.0..Nutrients.MAX
    val p = parseNumber(protein.ifBlank { "0" }, range)
    val f = parseNumber(fat.ifBlank { "0" }, range)
    val c = parseNumber(carbs.ifBlank { "0" }, range)
    // Calories can be left out; then they come from the macros (4/9/4 kcal per g).
    val k = if (kcal.isBlank() && p != null && f != null && c != null) 4 * p + 9 * f + 4 * c else parseNumber(kcal, range)
    val ok = k != null && p != null && f != null && c != null && (k > 0 || p + f + c > 0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Calories and macros only, for when you know the numbers but not the food. Logged right away.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(name, { name = it.take(BackupFormat.NAME) }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        NumberField(kcal, { kcal = it }, "Calories", Modifier.fillMaxWidth(), "kcal", error = kcal.isNotBlank() && parseNumber(kcal, range) == null)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(protein, { protein = it }, "Protein", Modifier.weight(1f), "g", error = p == null)
            NumberField(fat, { fat = it }, "Fat", Modifier.weight(1f), "g", error = f == null)
            NumberField(carbs, { carbs = it }, "Carbs", Modifier.weight(1f), "g", error = c == null)
        }
        if (kcal.isBlank() && ok) Text("Calories from the macros: ${whole(k!!)} kcal", style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = {
                onAdd(name.trim().ifEmpty { "Quick add" }, Macros(k!!, p!!, f!!, c!!))
                name = ""; kcal = ""; protein = ""; fat = ""; carbs = ""
            },
            enabled = ok, modifier = Modifier.align(Alignment.End),
        ) { Text("Log") }
    }
}

@Composable
private fun LibraryTab(
    recipes: List<Pair<Recipe, FoodItem>>,
    foods: List<CustomFood>,
    onPick: (FoodItem) -> Unit,
    onEditRecipe: (Long) -> Unit,
    onNewRecipe: () -> Unit,
    onEditFood: (CustomFood) -> Unit,
    onNewFood: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize()) {
        header("My recipes", "New recipe", onNewRecipe)
        if (recipes.isEmpty()) item { Hint("Bundles of foods you eat together, like a shake or a usual breakfast. You can also save the tray as one.") }
        items(recipes, key = { "r${it.first.id}" }) { (r, item) ->
            FoodRow(item, null, trailing = { IconButton(onClick = { onEditRecipe(r.id) }) { Icon(Icons.Outlined.Edit, contentDescription = "Edit ${r.name}") } }, onAdd = { onPick(item) }) { onPick(item) }
        }
        header("My foods", "New food", onNewFood)
        if (foods.isEmpty()) item { Hint("Foods you make yourself, for example a product from its label.") }
        items(foods, key = { "f${it.id}" }) { f ->
            FoodRow(f.item(), null, trailing = { IconButton(onClick = { onEditFood(f) }) { Icon(Icons.Outlined.Edit, contentDescription = "Edit ${f.name}") } }, onAdd = { onPick(f.item()) }) { onPick(f.item()) }
        }
    }
}

private fun LazyListScope.header(title: String, action: String, onAction: () -> Unit) = item(key = "h$title") {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onAction) { Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(4.dp)); Text(action) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(minute: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val state = rememberTimePickerState(minute / 60, minute % 60, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onPick(state.hour * 60 + state.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Naming a new recipe made from [count] foods; [skipped] quick adds can't go in, having no weight. */
@Composable
fun RecipeNameDialog(
    count: Int, skipped: Int, onDismiss: () -> Unit, title: String = "Save as recipe", initial: String = "", hint: String? = null,
    onSave: (String, Double?) -> Unit,
) {
    var name by remember { mutableStateOf(initial.take(BackupFormat.NAME)) }
    var servings by remember { mutableStateOf("") }
    val s = if (servings.isBlank()) null else parseNumber(servings, 0.0..1000.0)?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "$count ${if (count == 1) "food" else "foods"} with their amounts." +
                        (if (skipped > 0) " $skipped quick ${if (skipped == 1) "add stays" else "adds stay"} out: they have no weight." else "") +
                        (hint?.let { " $it" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(name, { name = it.take(BackupFormat.NAME) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumberField(servings, { servings = it }, "Servings (optional)", Modifier.fillMaxWidth(), error = servings.isNotBlank() && s == null)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim(), s) }, enabled = name.isNotBlank() && (servings.isBlank() || s != null) && count > 0) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
