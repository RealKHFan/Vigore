package io.github.realkhfan.vigore.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.realkhfan.vigore.data.CoachState
import io.github.realkhfan.vigore.data.CustomFood
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.FoodItem
import io.github.realkhfan.vigore.Alarms
import io.github.realkhfan.vigore.StepCounter
import io.github.realkhfan.vigore.data.AiPhoto
import io.github.realkhfan.vigore.data.IncompleteDay
import io.github.realkhfan.vigore.data.Measurement
import io.github.realkhfan.vigore.data.Photo
import io.github.realkhfan.vigore.data.Pose
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Portion
import io.github.realkhfan.vigore.data.Recipe
import io.github.realkhfan.vigore.data.Recipes
import io.github.realkhfan.vigore.data.Profile
import io.github.realkhfan.vigore.data.Store
import androidx.compose.material.icons.automirrored.outlined.EventNote
import io.github.realkhfan.vigore.data.weekday
import io.github.realkhfan.vigore.data.WorkoutSet
import io.github.realkhfan.vigore.data.Workout
import io.github.realkhfan.vigore.data.TrayItem
import io.github.realkhfan.vigore.data.WeighIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    DASHBOARD("Dashboard", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    FOOD("Food", Icons.Outlined.Restaurant, Icons.Filled.Restaurant),
    TRAINING("Training", Icons.Outlined.FitnessCenter, Icons.Filled.FitnessCenter),
    STRATEGY("Strategy", Icons.Outlined.Flag, Icons.Filled.Flag),
    MORE("More", Icons.Outlined.MoreHoriz, Icons.Filled.MoreHoriz),
}

/**
 * The whole app. Screens on top of the tabs are routes on a small stack that survives process death:
 * "add:<day>:<minute>", "food:new", "food:fix:<barcode>", "food:<id>", "weight", "setup", "checkin", "sources",
 * "energy", "nutrients", "body", "camera", "photo:<day>:<pose>" and "compare:<day>:<day>".
 */
@Composable
fun VigoreApp(store: Store, version: String, resumeTick: Int) {
    // The date moves on at midnight (or a clock change) even while Vigore stays open in front.
    val context = LocalContext.current
    var dateTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { dateTick++ }
        }
        val filter = IntentFilter().apply { addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        // Only the system sends these; before Android 13 there is no flag to give.
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(receiver, filter)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val today = remember(resumeTick, dateTick) { LocalDate.now().toEpochDay().toInt() }
    val nowMinute = remember(resumeTick, dateTick) { LocalTime.now().let { it.hour * 60 + it.minute } }
    val year = remember(resumeTick, dateTick) { LocalDate.now().year }
    val scope = rememberCoroutineScope()
    val coach = store.coach
    val backup = store.backup
    val weighIns by produceState(emptyList<WeighIn>()) { store.log.weighIns().collect { value = it } }
    val latest = weighIns.lastOrNull()?.kg

    fun saveProfile(p: Profile, first: Boolean) {
        scope.launch {
            // Targets first: on first start they come from this profile's start estimate, before its weight is logged.
            store.setUp(p, today, store.coachState(today))
            // The setup weight is today's weigh-in on first start, or when it was changed from the latest one.
            if (first || p.weightKg != latest) store.log.save(WeighIn(today, p.weightKg))
        }
    }

    VigoreTheme {
        when {
            backup != null && !backup.asked && coach.profile == null -> {
                Surface(Modifier.fillMaxSize()) {}
                BackupQuestion(store, backup)
            }
            coach.profile == null -> SetupScreen(null, latest, year, { saveProfile(it, first = true) }, onClose = null)
            else -> Main(store, version, today, nowMinute, year, weighIns, resumeTick, ::saveProfile)
        }
    }
}

@Composable
private fun Main(store: Store, version: String, today: Int, nowMinute: Int, year: Int, weighIns: List<WeighIn>, resumeTick: Int, saveProfile: (Profile, Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val log = store.log
    val coach = store.coach
    var tab by rememberSaveable { mutableStateOf(Tab.FOOD) }
    var foodDay by rememberSaveable { mutableIntStateOf(today) }
    var routes by rememberSaveable { mutableStateOf(listOf<String>()) }
    var editing by remember { mutableStateOf<Entry?>(null) }
    var weighing by remember { mutableStateOf<Pair<Int, Double?>?>(null) } // day, current value
    var watering by remember { mutableStateOf<Int?>(null) } // the day
    var plusMenu by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf<List<Entry>?>(null) }
    var recipeFrom by remember { mutableStateOf<List<Entry>?>(null) }
    var deleting by remember { mutableStateOf<List<Entry>?>(null) }
    var incoming by remember { mutableStateOf<FoodItem?>(null) } // a food just made from a scan, for the add screen
    var scanName by rememberSaveable { mutableStateOf<String?>(null) }
    var fixing by rememberSaveable { mutableStateOf<String?>(null) } // the product being fixed, as tray text so it survives process death
    // Screens under the top one keep their state (the add screen's tray) while a food or recipe is edited on top.
    val holder = rememberSaveableStateHolder()
    fun key(depth: Int, route: String) = "$depth:${route.substringBefore(':')}"
    fun open(route: String) { if (routes.lastOrNull() != route) routes = routes + route } // a double tap opens it once
    fun close() {
        routes.lastOrNull()?.let { holder.removeState(key(routes.size, it)) }
        routes = routes.dropLast(1)
    }
    BackHandler(enabled = routes.isNotEmpty()) { close() }
    val startImport = rememberImport(store)
    fun share(ref: String) = scope.launch { shareFood(context, store, ref) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    val foods by produceState(emptyList<CustomFood>()) { log.customFoods().collect { value = it } }
    val todayEntries by produceState(emptyList<Entry>(), today) { log.entries(today, today).collect { value = it } }
    val incompleteDays by produceState(emptySet<Int>()) { log.incompleteDays().collect { list -> value = list.map { it.day }.toSet() } }
    val measurements by produceState(emptyList<Measurement>()) { log.measurements().collect { value = it } }
    val loggedDays by produceState(emptySet<Int>(), today) { log.loggedDays(FIRST_DAY, today).collect { value = it.toSet() } }
    val water by produceState(emptyMap<Int, Int>()) { log.water().collect { list -> value = list.associate { it.day to it.ml } } }
    val steps by produceState(emptyMap<Int, Int>(), today) { log.steps(today - 60).collect { list -> value = list.associate { it.day to it.steps } } }
    val stepsOn = remember(resumeTick, routes) { StepCounter.isOn(context) }
    fun addWater(day: Int, ml: Int) = scope.launch { log.addWater(day, ml) }
    // Reminders follow their settings and the check-in day; counting steps restarts with the app if Android stopped it.
    LaunchedEffect(coach.data.reminders, coach.data.profile?.checkInDay) { withContext(Dispatchers.IO) { Alarms.schedule(context, coach.data) } }
    LaunchedEffect(Unit) { StepCounter.resume(context) }
    // Food photos that waited for the AI computer go when the app comes back, if it's on by then.
    val aiQueue by produceState(emptyList<AiPhoto>()) { log.aiQueue().collect { value = it } }
    // The dashboard's training week: workouts since Monday, their hard sets, the plan's days and next workout.
    val monday = today - (weekday(today) - 1)
    val weekWorkouts by produceState(emptyList<Workout>(), monday) { log.workouts().collect { list -> value = list.filter { it.day in monday..today } } }
    val weekSets by produceState(emptyList<WorkoutSet>(), monday) { log.hardSets(monday, today).collect { value = it } }
    val lastPlanDay by produceState<Int?>(null, weekWorkouts) { value = log.lastPlanDay() }
    val plan = coach.data.training.plan
    val trainingWeek = TrainingWeek(weekWorkouts.map { weekday(it.day) }.toSet(), plan?.weekdays.orEmpty(), weekSets.size, plan?.next(lastPlanDay)?.name)
    LaunchedEffect(resumeTick) { store.ai.send() }
    val week = weekStart(foodDay)
    // The shown week plus one on each side, so swiping to a neighbouring day shows its entries at once.
    val window by produceState(emptyList<Entry>(), week) { log.entries(week - 7, week + 13).collect { value = it } }
    val byDay = remember(window) { window.groupBy { it.day } }
    // The expenditure estimate, worked out again when the data, the tab or the screen changes.
    val coachState by produceState<CoachState?>(null, today, weighIns, coach.data, tab, routes) { value = store.coachState(today) }

    val route = routes.lastOrNull()
    if (route != null && route.substringBefore(':') in setOf("add", "food", "recipe")) {
        holder.SaveableStateProvider(key(routes.size, route)) {
            when (route.substringBefore(':')) {
                // "add:<day>:<minute>" or "add:<day>:<minute>:scan"
                "add" -> {
                    val parts = route.split(':')
                    val day = parts[1].toInt()
                    val scan = parts.getOrNull(3) == "scan"
                    val dayEntries by produceState(emptyList<Entry>(), day) { log.entries(day, day).collect { value = it } }
                    AddScreen(
                        store, day, parts[2].toInt(),
                        onMinute = { m -> routes = routes.dropLast(1) + ("add:$day:$m" + if (scan) ":scan" else "") },
                        dayKcal = dayEntries.total().kcal, targetKcal = coach.data.targetsFor(day)?.kcal,
                        startTab = if (scan) AddTab.SCAN else AddTab.SEARCH,
                        onClose = ::close,
                        onNewFood = { code, name -> scanName = name; open(if (code != null) "food:new:$code" else "food:new") },
                        onEditFood = { open("food:${it.id}") },
                        onNewRecipe = { open("recipe:new") },
                        onEditRecipe = { open("recipe:$it") },
                        onFixFood = { item -> fixing = TrayItem.encode(listOf(TrayItem(item, 0.0))); open("food:fix:${item.ref.removePrefix("off:")}") },
                        incoming = incoming, onIncomingTaken = { incoming = null },
                        onBridge = { open("bridge") }, onAiReview = { open("ai:$it") }, onAiQueue = { open("ai") }, targets = coach.data.targetsFor(day),
                    )
                }
                // "food:new", "food:new:<barcode>", "food:fix:<barcode>" (your copy of an Open Food Facts product) or "food:<id>"
                "food" -> {
                    val rest = route.removePrefix("food:")
                    val isNew = rest.startsWith("new")
                    val fix = rest.takeIf { it.startsWith("fix:") }?.removePrefix("fix:")
                    val code = fix ?: if (isNew) rest.removePrefix("new").removePrefix(":").ifEmpty { null } else null
                    val food = if (isNew || fix != null) null else foods.firstOrNull { it.id == rest.toLongOrNull() }
                    val initial = when {
                        fix != null -> fixing?.let { TrayItem.decode(it).firstOrNull()?.item }?.let { CustomFood(0, it.name, it.unit, it.serving, it.per100, fix) }
                        code != null -> CustomFood(0, scanName ?: "", "g", null, Nutrients.of(), code)
                        else -> null
                    }
                    if (food != null || isNew || initial != null) FoodFormScreen(
                        food,
                        onSave = { f ->
                            scope.launch {
                                val id = log.save(f)
                                // Made from a scan: straight on to its amount, then the tray.
                                if (code != null && f.id == 0L) incoming = f.copy(id = id).item()
                            }
                            close()
                        },
                        onDelete = { f -> scope.launch { log.delete(f) }; close() },
                        onClose = ::close,
                        initial = initial,
                        note = if (fix != null) "Your own copy of this Open Food Facts product. Scans and search use it from now on." else null,
                        onShare = food?.let { { share(it.ref) } },
                    )
                }
                // "recipe:new" or "recipe:<id>"
                "recipe" -> RecipeScreen(store, route.removePrefix("recipe:").toLongOrNull(), today, nowMinute, ::close) { share(it) }
            }
        }
        return
    }
    when (route) {
        null -> {}
        "weight" -> WeightScreen(weighIns, today, { weighing = today to weighIns.firstOrNull { it.day == today }?.kg }, { weighing = it.day to it.kg }, ::close, coachState?.estimates.orEmpty(), coach.profile)
        "setup" -> SetupScreen(
            coach.profile, weighIns.lastOrNull()?.kg, year, { saveProfile(it, false); close() }, ::close,
            expenditure = coachState?.takeIf { it.today != null }?.expenditure, trend = coachState?.trend, planDays = coach.data.training.plan?.weekdays,
        )
        "checkin" -> CheckInScreen(coach.data, coachState, today, { accept -> coachState?.let { store.checkIn(today, it, accept) }; close() }, ::close)
        "sources" -> SourcesScreen(::close)
        "energy" -> EnergyScreen(coachState, coach.data.phases, today, ::close)
        "nutrients" -> NutrientsScreen(store, coach.data, today, incompleteDays, { n -> coach.data.let { d -> coach.save(d.copy(pinned = if (n in d.pinned) d.pinned - n else d.pinned + n)) } }, ::close)
        "body" -> BodyScreen(
            store, measurements, coach.data.measures, today, { coach.save(coach.data.copy(measures = it)) },
            onCamera = { open("camera") }, onCompare = { a, b -> open("compare:$a:$b") }, onPhoto = { open("photo:${it.day}:${it.pose.name}") }, onClose = ::close,
        )
        "camera" -> PhotoCameraScreen(store.photos, today, ::close)
        "steps" -> StepsScreen(steps, today, resumeTick, ::close)
        "reminders" -> RemindersScreen(coach.data, resumeTick, { coach.save(coach.data.copy(reminders = it)) }, ::close)
        "bridge" -> BridgeScreen(store.ai.settings, ::close)
        "usda" -> UsdaScreen(store, ::close)
        "ai" -> AiQueueScreen(store, today, { open("ai:$it") }, { open("bridge") }, ::close)
        else -> route.split(':').let { r ->
            when (r[0]) {
                "photo" -> PhotoScreen(store.photos, Photo(r[1].toInt(), Pose.valueOf(r[2])), today, ::close)
                "compare" -> CompareScreen(store.photos, r[1].toInt(), r[2].toInt(), today, ::close)
                "ai" -> AiReviewScreen(store, r[1].toLong(), today, ::close)
                "workout" -> WorkoutScreen(
                    store, r[1].toLong(), today, onAddExercise = { open("exercises:${r[1]}") }, onExercise = { open("exercise:$it") },
                    onPlates = { open("plates") }, onClose = ::close,
                )
                // "exercises" to browse, "exercises:<workout>" to add to a workout.
                "exercises" -> ExercisesScreen(
                    store, r.getOrNull(1)?.toLong()?.let { w -> { e -> scope.launch { store.training.add(w, e) }; close() } }, { open("exercise:$it") }, ::close,
                )
                // "pick:<plan day>" adds to the plan's day, "pick:<plan day>:<index>" swaps that exercise.
                "pick" -> ExercisesScreen(
                    store, { e -> coach.data.training.plan?.let { store.savePlan(it.put(r[1].toInt(), r.getOrNull(2)?.toInt(), e)) }; close() }, { open("exercise:$it") }, ::close,
                )
                "plan" -> PlanScreen(store, { day, i -> open("pick:$day" + (i?.let { ":$it" } ?: "")) }, ::close)
                "strength" -> StrengthScreen(store, today, { open("exercise:$it") }, ::close)
                "exercise" -> ExerciseScreen(store, route.removePrefix("exercise:"), today, ::close)
                "plates" -> PlatesScreen(coach, ::close)
            }
        }
    }

    if (route == null) Scaffold(
        bottomBar = {
            Column {
                if (tab == Tab.DASHBOARD || tab == Tab.FOOD) {
                    val day = if (tab == Tab.FOOD) foodDay else today
                    SearchBar({ open("add:$day:$nowMinute") }) { open("add:$day:$nowMinute:scan") }
                }
                NavigationBar {
                    val labelSize = labelSize()
                    for (t in listOf(Tab.DASHBOARD, Tab.FOOD)) TabItem(t, tab, labelSize) { tab = t }
                    NavigationBarItem(
                        selected = false,
                        onClick = { plusMenu = true },
                        icon = {
                            Box {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp)) {
                                    Icon(Icons.Default.Add, contentDescription = "Add", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(10.dp))
                                }
                                DropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Log food") }, leadingIcon = { Icon(Icons.Outlined.Restaurant, contentDescription = null) },
                                        onClick = { plusMenu = false; open("add:$today:$nowMinute") },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Log weight") }, leadingIcon = { Icon(Icons.Outlined.MonitorWeight, contentDescription = null) },
                                        onClick = { plusMenu = false; weighing = today to weighIns.firstOrNull { it.day == today }?.kg },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Log water") }, leadingIcon = { Icon(Icons.Outlined.WaterDrop, contentDescription = null) },
                                        onClick = { plusMenu = false; watering = today },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Start workout") }, leadingIcon = { Icon(Icons.Outlined.FitnessCenter, contentDescription = null) },
                                        onClick = { plusMenu = false; scope.launch { open("workout:${store.training.start(today, System.currentTimeMillis())}") } },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Body measurements") }, leadingIcon = { Icon(Icons.Outlined.Straighten, contentDescription = null) },
                                        onClick = { plusMenu = false; open("body") },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Workout plan") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.EventNote, contentDescription = null) },
                                        onClick = { plusMenu = false; open("plan") },
                                    )
                                }
                            }
                        },
                    )
                    // A dot on Strategy when a check-in is ready, as in MacroFactor.
                    val due = coach.profile != null && (coach.data.nextCheckIn() ?: today) <= today
                    for (t in listOf(Tab.TRAINING, Tab.STRATEGY, Tab.MORE)) TabItem(t, tab, labelSize, badge = due && t == Tab.STRATEGY) { tab = t }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (store.backup?.failing == true) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().clickable { tab = Tab.MORE }) {
                    Text(
                        "The last backup failed. Tap to choose the folder again in More.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            when (tab) {
                Tab.DASHBOARD -> DashboardTab(
                    today, todayEntries, coach.data, weighIns, coachState, measurements, store.photos.all, loggedDays, incompleteDays,
                    steps, stepsOn, water[today] ?: 0, { addWater(today, it) }, { watering = today },
                    { weighing = today to weighIns.firstOrNull { it.day == today }?.kg }, ::open, trainingWeek,
                )
                Tab.FOOD -> FoodTab(
                    today, foodDay, { foodDay = it }, byDay, { coach.data.targetsFor(it) }, nowMinute, { d, m -> open("add:$d:$m") }, { editing = it },
                    incomplete = foodDay in incompleteDays,
                    onToggleIncomplete = { val d = foodDay; scope.launch { if (d in incompleteDays) log.delete(IncompleteDay(d)) else log.save(IncompleteDay(d)) } },
                    onCopy = { copying = it }, onRecipe = { recipeFrom = it }, onDelete = { deleting = it },
                    water = water[foodDay] ?: 0, waterGoal = coach.data.waterGoal, onWater = { watering = foodDay }, onGlass = { addWater(foodDay, 250) },
                    aiNote = queueText(aiQueue)?.let { "AI photos: $it" }, onAi = { open("ai") },
                )
                Tab.TRAINING -> TrainingTab(store, today, { open("workout:$it") }, ::open)
                Tab.STRATEGY -> StrategyTab(coach.data, coachState, today, { open("checkin") }, { coachState?.let { store.reopenGoal(today, it) } }) { open("setup") }
                Tab.MORE -> MoreTab(version, { store.backup?.let { BackupSettings(store, it) } }, { open("weight") }, { open("body") }, { open("steps") }, { open("reminders") }, { open("bridge") }, startImport, { open("sources") }) { open("usda") }
            }
        }
    }

    editing?.let { e ->
        val portions by produceState(emptyList<Portion>(), e.food) { log.portions(e.food).collect { value = it } }
        EntryDialog(
            e, portions,
            onSave = { changed -> scope.launch { log.save(changed) }; editing = null },
            onDelete = { scope.launch { log.delete(e) }; editing = null },
            onExplode = if (e.parts != null) { { scope.launch { store.explode(e) }; editing = null } } else null,
            onAddPortion = { n, g -> scope.launch { log.save(Portion(e.food, n, g)) } },
            onDeletePortion = { p -> scope.launch { log.delete(p) } },
            onDismiss = { editing = null },
        )
    }
    copying?.let { list ->
        CopyDialog(list.size, list.first().day, today, { copying = null }) { days ->
            copying = null
            scope.launch { store.copy(list, days) }
            toast("Copied to ${days.size} ${if (days.size == 1) "day" else "days"}")
        }
    }
    recipeFrom?.let { list ->
        val usable = list.filterNot { it.isQuick }
        RecipeNameDialog(usable.size, list.size - usable.size, { recipeFrom = null }) { name, servings ->
            recipeFrom = null
            scope.launch {
                log.saveRecipe(
                    Recipe(0, name, servings, null, ""),
                    usable.map { Recipes.ingredient(it.name, it.food, it.grams, it.unit, it.per100, it.portion?.let { p -> Portion(it.food, p, it.portionGrams!!) }) },
                )
            }
            toast("Saved “$name”. It's in Library.")
        }
    }
    deleting?.let { list ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${if (list.size == 1) "1 entry" else "${list.size} entries"}?") },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { log.deleteEntries(list) } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    watering?.let { day ->
        WaterDialog(day, today, water[day] ?: 0, coach.data.waterGoal, { addWater(day, it) }, { coach.save(coach.data.copy(waterGoal = it)) }) { watering = null }
    }
    weighing?.let { (day, kg) ->
        WeightDialog(
            day, today, kg,
            onSave = { d, value -> scope.launch { log.save(WeighIn(d, value)) }; weighing = null },
            onDelete = kg?.let { { scope.launch { log.delete(WeighIn(day, it)) }; weighing = null } },
            onDismiss = { weighing = null },
        )
    }
}

@Composable
private fun RowScope.TabItem(t: Tab, current: Tab, labelSize: TextUnit, badge: Boolean = false, onClick: () -> Unit) {
    NavigationBarItem(
        selected = t == current,
        onClick = onClick,
        icon = {
            BadgedBox(badge = { if (badge) Badge() }) {
                Icon(if (t == current) t.selectedIcon else t.icon, contentDescription = if (badge) "Check-in ready" else null)
            }
        },
        label = { Text(t.label, maxLines = 1, softWrap = false, fontSize = labelSize) },
    )
}

/**
 * One label size for all tabs: the normal 12 sp, or smaller at large font sizes until the longest label fits its slot,
 * but never below about 10 dp on screen.
 */
@Composable
private fun labelSize(): TextUnit {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium
    val density = LocalDensity.current
    // NavigationBar spaces its six items 8 dp apart; keep 2 dp spare.
    val slot = with(density) { (LocalWindowInfo.current.containerSize.width - 40.dp.roundToPx()) / 6 - 2.dp.roundToPx() }
    val floor = 10f / density.fontScale
    return remember(slot, style, density) {
        generateSequence(12f) { it - 0.25f }.takeWhile { it >= floor }.firstOrNull { size ->
            Tab.entries.all { measurer.measure(it.label, style.copy(fontSize = size.sp), density = density).size.width <= slot }
        }?.sp ?: floor.sp
    }
}

/** "Search for a food" above the bottom bar, with the barcode button, as in MacroFactor. */
@Composable
private fun SearchBar(onClick: () -> Unit, onScan: () -> Unit) {
    Surface(
        onClick = onClick, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(48.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, contentDescription = null)
            Text("Search for a food", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp).weight(1f))
            IconButton(onClick = onScan) { Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan a barcode") }
        }
    }
}
