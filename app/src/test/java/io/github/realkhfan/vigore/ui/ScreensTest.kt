package io.github.realkhfan.vigore.ui

import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.realkhfan.vigore.data.Activity
import io.github.realkhfan.vigore.data.AiItem
import io.github.realkhfan.vigore.data.CheckIn
import io.github.realkhfan.vigore.data.Coach
import io.github.realkhfan.vigore.data.CoachData
import io.github.realkhfan.vigore.data.CoachStore
import io.github.realkhfan.vigore.data.CustomFood
import io.github.realkhfan.vigore.data.DietStyle
import io.github.realkhfan.vigore.data.Entry
import io.github.realkhfan.vigore.data.Exercises
import io.github.realkhfan.vigore.data.Favourite
import io.github.realkhfan.vigore.data.Foods
import io.github.realkhfan.vigore.data.Gear
import io.github.realkhfan.vigore.data.Goal
import io.github.realkhfan.vigore.data.Hit
import io.github.realkhfan.vigore.data.IncompleteDay
import io.github.realkhfan.vigore.data.Lookup
import io.github.realkhfan.vigore.data.Macros
import io.github.realkhfan.vigore.data.Measure
import io.github.realkhfan.vigore.data.Measurement
import io.github.realkhfan.vigore.data.Nutrient
import io.github.realkhfan.vigore.data.Nutrients
import io.github.realkhfan.vigore.data.Pairing
import io.github.realkhfan.vigore.data.Phase
import io.github.realkhfan.vigore.data.Photo
import io.github.realkhfan.vigore.data.Photos
import io.github.realkhfan.vigore.data.Pose
import io.github.realkhfan.vigore.data.Product
import io.github.realkhfan.vigore.data.Profile
import io.github.realkhfan.vigore.data.Program
import io.github.realkhfan.vigore.data.Programs
import io.github.realkhfan.vigore.data.ProteinLevel
import io.github.realkhfan.vigore.data.Recipe
import io.github.realkhfan.vigore.data.Recipes
import io.github.realkhfan.vigore.data.Reminders
import io.github.realkhfan.vigore.data.Sex
import io.github.realkhfan.vigore.data.Split
import io.github.realkhfan.vigore.data.StepDay
import io.github.realkhfan.vigore.data.Store
import io.github.realkhfan.vigore.data.TrainingSettings
import io.github.realkhfan.vigore.data.VigoreDb
import io.github.realkhfan.vigore.data.WaterDay
import io.github.realkhfan.vigore.data.WeighIn
import io.github.realkhfan.vigore.data.Workout
import io.github.realkhfan.vigore.data.WorkoutSet
import io.github.realkhfan.vigore.data.weekday
import io.github.realkhfan.vigore.RestTimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate

/**
 * Screenshots of the main screens at Pixel 10 size. Run with ./gradlew recordRoborazziDebug and look at them.
 * SDK 30 has no wallpaper colours, so they show the app's own palette.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private val app = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now().toEpochDay().toInt()
    private val profile = Profile(Sex.MALE, 2003, 182.0, 81.4, 18.0, Activity.MODERATE, Goal.LOSE, 0.5, 81.4, DietStyle.BALANCED, ProteinLevel.MODERATE)
    private val targets = Coach.targets(profile, 2026)
    private val foods by lazy { Foods.open(app) }
    // Everything runs in place on the test thread: results handed over from other threads sometimes never showed up.
    private val db = Room.inMemoryDatabaseBuilder(app, VigoreDb::class.java).allowMainThreadQueries()
        .setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
    private val skyr = Product("4337185761638", "Skyr natur (K-classic)", "g", 150.0, food(63.0, 11.0, 0.2, 4.0), 0L)
    private val photos = Photos(app.filesDir.resolve("photos"))
    private val store = Store(
        db, { foods }, CoachStore(null), null, photos,
        lookup = { code -> if (code == skyr.code) Lookup.Found(skyr) else Lookup.NotFound },
        searcher = { listOf(Hit(skyr.code, skyr.name), Hit("25814866", "Skyr (Elite)"), Hit("4061462952814", "Skyr - Natur (MILSLANI)")) },
        io = Dispatchers.Unconfined,
        library = { app.assets.open("exercises.json").use(Exercises::read) },
    )

    @After fun close() = db.close()

    private fun food(kcal: Double, p: Double, f: Double, c: Double) = Nutrients.of(Nutrient.ENERGY to kcal, Nutrient.PROTEIN to p, Nutrient.FAT to f, Nutrient.CARBS to c)

    private val oats = food(348.0, 13.2, 6.7, 53.3)
    private val entries = listOf(
        Entry(1, today, 7 * 60 + 15, "Hafer Flocken", "bls:C133000", 80.0, "g", oats, meal = "Breakfast"),
        Entry(2, today, 7 * 60 + 15, "Vollmilch frisch, 3,5 % Fett, pasteurisiert", "bls:M111300", 250.0, "ml", food(62.0, 3.6, 3.5, 4.0), "glass", 250.0, meal = "Breakfast"),
        Entry(3, today, 10 * 60, "Protein shake", "custom:1", 330.0, "ml", food(61.0, 9.0, 1.2, 3.3), "serving", 330.0),
        Entry(4, today, 13 * 60 + 30, "Chicken, broilers or fryers, breast, meat only, cooked, roasted", "usda:171477", 180.0, "g", food(165.0, 31.0, 3.6, 0.0)),
        Entry(5, today, 13 * 60 + 30, "Reis parboiled, gegart", "bls:X", 220.0, "g", food(118.0, 2.6, 0.4, 25.9)),
        Entry.quick(today, 16 * 60, "Kantine dessert", Macros(420.0, 6.0, 18.0, 58.0)).copy(id = 6),
    ) + (1..6).map { d -> Entry(10L + d, today - d, 12 * 60, "Lunch", "usda:1", 100.0, "g", food(500.0 + 300 * d, 40.0, 20.0, 60.0)) }
    private val weighIns = listOf(82.6, 82.4, 82.5, 82.1, 81.9, 82.0, 81.8, 81.6, 81.7, 81.4).mapIndexed { i, kg -> WeighIn(today - 40 + 4 * i, kg) }
    private val shake = CustomFood(1, "Protein shake", "ml", 330.0, food(61.0, 9.0, 1.2, 3.3), "4000417025005")

    /** A history to suggest from: oats most mornings, lunch around 13:30, a favourite, an own food and a recipe. */
    private fun seed() = runBlocking {
        val log = db.log()
        log.insertEntries((1..5).flatMap { d -> entries.filter { it.day == today && !it.isQuick }.map { it.copy(id = 0, day = today - d) } })
        log.save(shake)
        log.save(Favourite("bls:C133000"))
        log.saveRecipe(
            Recipe(0, "Overnight oats", 2.0, null, "Soak overnight"),
            listOf(Recipes.ingredient("Hafer Flocken", "bls:C133000", 80.0, "g", oats, null), Recipes.ingredient("Skyr", "usda:2", 250.0, "g", food(63.0, 11.0, 0.2, 4.0), null)),
        )
        weighIns.forEach { log.save(it) }
        store.coach.save(coachData)
    }

    /** Set up 40 days ago, two check-ins since, the next one due today. */
    private val coachData by lazy {
        CoachData(
            profile.copy(checkInDay = weekday(today)), targets, 2700, today - 40, listOf(Phase(today - 40, Goal.LOSE, 0.5, 81.4)),
            listOf(CheckIn(today - 21, 2650, 81.9, 2200, true), CheckIn(today - 14, 2610, 81.7, 2170, false), CheckIn(today - 7, 2630, 81.5, 2190, true)),
        )
    }

    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                VigoreTheme(dark = dark) { Surface { content() } }
            }
        }
        again(name)
    }

    private fun again(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")

    /**
     * Results from other threads (Room, the store's IO work) come back through the main looper, partly as delayed
     * posts, so the wait moves Robolectric's clock as well as Compose's.
     */
    private fun waitFor(text: String) = compose.waitUntil(30_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * A text field inside a dialog window never lets Robolectric's Compose idling settle (even a plain BasicTextField in a
     * plain Dialog), so such dialogs are shot by running the clock for a moment instead of waiting for idle.
     */
    private fun dialogShot(name: String) {
        repeat(3) {
            compose.mainClock.advanceTimeBy(400)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        }
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Composable private fun foodTab(incomplete: Boolean = false) =
        FoodTab(today, today, {}, entries.groupBy { it.day }, { targets.first() }, 13 * 60 + 40, { _, _ -> }, {}, incomplete = incomplete, water = 750, waterGoal = 1500)

    @Test fun food() = shot("01-food") { foodTab() }

    @Test fun foodDark() = shot("02-food-dark", dark = true) { foodTab(incomplete = true) }

    @Composable private fun add(tab: AddTab = AddTab.SEARCH) = AddScreen(
        store, today, 13 * 60 + 40, {}, entries.filter { it.day == today }.total().kcal, targets.first().kcal, tab, {}, { _, _ -> }, {}, {}, {}, {},
        targets = targets.first(),
    )

    @OptIn(ExperimentalTestApi::class)
    @Test fun usdaRow() {
        seed()
        store.usda.save("my-key")
        shot("66-usda-row") { add() }
        compose.onNode(hasSetTextAction()).performTextInput("takis fuego")
        compose.waitUntilAtLeastOneExists(hasText("Search USDA online", substring = true), 5_000)
        again("66-usda-row")
    }

    @Test fun usdaKey() = shot("67-usda-key") { UsdaScreen(store) {} }

    @Test fun ideas() {
        seed()
        store.coach.save(coachData.copy(leaveOut = setOf(io.github.realkhfan.vigore.data.LeaveOut.PORK)))
        shot("64-ideas") { add(AddTab.IDEAS) }
        waitFor("Add to tray")
        again("64-ideas")
        compose.onAllNodesWithText("Add to tray")[0].performClick()
        settle()
        again("65-ideas-tray")
    }

    @Test fun ideaDetail() {
        seed()
        shot("69-idea-detail") { add(AddTab.IDEAS) }
        waitFor("Add to tray")
        compose.onAllNodesWithText("tap for how to make it", substring = true)[0].performClick()
        waitFor("How to make it")
        again("69-idea-detail")
        compose.onNodeWithContentDescription("Back to ideas").performClick()
        waitFor("Leave out")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun addSearch() {
        seed()
        shot("03-add-search") { add() }
        compose.onNode(hasSetTextAction()).performTextInput("haferflocken")
        waitFor("kcal per 100 g")
        again("03-add-search")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun addSuggestions() {
        seed()
        shot("04-add-suggestions") { add() }
        waitFor("Latest")
        again("04-add-suggestions")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun addTray() {
        seed()
        shot("05-add-tray") { add() }
        waitFor("Latest")
        compose.onAllNodesWithContentDescription("Add Hafer Flocken to the tray").onFirst().performClick()
        compose.onAllNodesWithContentDescription("Add Reis parboiled, gegart to the tray").onFirst().performClick()
        compose.onNodeWithContentDescription("Show the tray").performClick()
        compose.waitForIdle()
        again("05-add-tray")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun addLibrary() {
        seed()
        shot("06-add-library") { add(AddTab.LIBRARY) }
        waitFor("Overnight oats")
        again("06-add-library")
    }

    @Test fun addScan() = shot("07-add-scan") { add(AddTab.SCAN) }

    @OptIn(ExperimentalTestApi::class)
    @Test fun amountDialog() {
        seed()
        shot("08-amount") { add() }
        waitFor("Latest")
        compose.onAllNodesWithText("Protein shake").onFirst().performClick()
        dialogShot("08-amount")
    }

    @Test fun setupFirstStart() = shot("09-setup") { SetupScreen(null, null, 2026, {}, null) }

    @Test fun setupFilled() = shot("10-setup-filled") { SetupScreen(profile, 81.4, 2026, {}, {}) }

    @Test fun strategy() {
        seed()
        val state = runBlocking { store.coachState(today) }
        shot("11-strategy") { StrategyTab(coachData.copy(phases = listOf(Phase(today - 90, Goal.GAIN, 0.25, 78.0)) + coachData.phases), state, today, {}) {} }
        compose.onNodeWithText("Reopen previous goal").performScrollTo().performClick()
        dialogShot("68-strategy-reopen")
    }

    /** Five weeks of eating and daily weigh-ins drifting down, so the energy chart and trend have something to show. */
    private fun seedHistory() = runBlocking {
        val log = db.log()
        (1..35).forEach { d ->
            log.save(WeighIn(today - d, 82.6 - (35 - d) * 0.035 + listOf(0.3, -0.2, 0.1, -0.3, 0.2)[d % 5]))
            if (d % 9 != 4) log.insertEntries(listOf(Entry.quick(today - d, 19 * 60, "Dinner", Macros(1300.0 + (d % 5) * 90, 60.0, 50.0, 140.0))))
        }
        log.save(IncompleteDay(today - 3))
        listOf(today - 28 to 87.0, today - 14 to 86.2, today - 1 to 85.4).forEach { (d, waist) ->
            log.save(Measurement(d, Measure.WAIST.name, waist))
            log.save(Measurement(d, Measure.BODY_FAT.name, 18.4 - (28 - (today - d)) * 0.02))
        }
        log.save(Measurement(today - 1, Measure.CHEST.name, 102.0))
        (0..35).forEach { d -> log.save(StepDay(today - d, if (d == 0) 4120 else 6500 + (d * 1931) % 5200)) }
        log.save(WaterDay(today, 1250))
    }

    private val steps get() = runBlocking { db.log().allSteps() }.associate { it.day to it.steps }

    /** A plain figure as a stand-in for a progress photo, a bit slimmer on later days. */
    private fun fakePhoto(width: Float, tint: Int) = android.graphics.Bitmap.createBitmap(600, 800, android.graphics.Bitmap.Config.ARGB_8888).apply {
        val c = android.graphics.Canvas(this)
        c.drawColor(tint)
        val p = android.graphics.Paint().apply { color = android.graphics.Color.rgb(90, 96, 110); isAntiAlias = true }
        c.drawCircle(300f, 170f, 70f, p)
        c.drawRoundRect(300 - width / 2, 260f, 300 + width / 2, 620f, 60f, 60f, p)
        c.drawRect(240f, 600f, 285f, 790f, p); c.drawRect(315f, 600f, 360f, 790f, p)
    }

    private fun seedPhotos() {
        listOf(today - 28 to 260f, today - 1 to 230f).forEach { (d, w) ->
            Pose.entries.forEach { pose -> photos.save(Photo(d, pose), fakePhoto(if (pose == Pose.SIDE) w * 0.6f else w, android.graphics.Color.rgb(236, 230, 220))) }
        }
    }

    /** Lets images decoded on the IO thread arrive. */
    private fun settle() = repeat(10) {
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        compose.mainClock.advanceTimeBy(100)
    }

    @Composable private fun dashboard(state: io.github.realkhfan.vigore.data.CoachState) {
        val m = runBlocking { db.log().allMeasurements() }
        DashboardTab(
            today, entries.filter { it.day == today }, coachData, runBlocking { db.log().allWeighIns() }, state, m, photos.all,
            runBlocking { db.log().allEntries() }.map { it.day }.toSet(), setOf(today - 3), steps, true, 1250, {}, {}, {}, {},
            TrainingWeek(setOf(1, 3), setOf(1, 3, 5), 31, "Full body C"),
        )
    }

    @Test fun dashboard() {
        seed()
        seedHistory()
        seedPhotos()
        val state = runBlocking { store.coachState(today) }
        shot("12-dashboard") { dashboard(state) }
        compose.onNodeWithText("Log weight").performScrollTo()
        again("30-dashboard-weight")
        compose.onNodeWithText("Weighed", substring = true).performScrollTo()
        again("31-dashboard-consistency")
        compose.onNodeWithText("+500 ml").performScrollTo()
        again("40-dashboard-steps-water")
    }

    @Test fun energy() {
        seed()
        seedHistory()
        val state = runBlocking { store.coachState(today) }
        shot("32-energy") { EnergyScreen(state, coachData.phases, today) {} }
    }

    /** A day of real BLS and USDA foods, so vitamins and minerals have values, and one quick add without them. */
    private fun seedNutrientDay() = runBlocking {
        val day = listOf("bls:C133000" to 80.0, "bls:M111300" to 250.0, "bls:F503100" to 120.0, "bls:B106000" to 100.0, "bls:T410100" to 150.0, "bls:G211152" to 150.0)
        db.log().insertEntries(day.mapIndexed { i, (ref, g) -> foods.get(ref)!!.let { f -> Entry(0, today, 7 * 60 + i * 90, f.name, ref, g, f.unit, f.per100) } } +
            Entry.quick(today, 16 * 60, "Kantine dessert", Macros(420.0, 6.0, 18.0, 58.0)))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun nutrients() {
        seedNutrientDay()
        shot("33-nutrients") { NutrientsScreen(store, coachData, today, emptySet(), {}, {}) }
        waitFor("of these calories")
        again("33-nutrients")
        compose.onNodeWithText("Vitamin A").performScrollTo()
        again("34-nutrients-vitamins")
        compose.onNodeWithText("Iron").performScrollTo().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/35-contributors.png")
    }

    @Test fun body() {
        seedHistory()
        seedPhotos()
        val m = runBlocking { db.log().allMeasurements() }
        shot("36-body") { BodyScreen(store, m, coachData.measures, today, {}, {}, { _, _ -> }, {}, {}) }
        settle()
        again("36-body")
        compose.onNodeWithContentDescription("Back photo, Yesterday").performScrollTo()
        settle()
        again("37-body-photos")
    }

    @Test fun compare() {
        seedPhotos()
        shot("38-compare") { CompareScreen(photos, today - 28, today - 1, today) {} }
        settle()
        again("38-compare")
    }

    @Test fun photoCamera() = shot("39-photo-camera") { PhotoCameraScreen(photos, today) {} }

    @Test fun steps() {
        seedHistory()
        shot("41-steps") { StepsScreen(steps, today, 0) {} }
    }

    @Test fun reminders() = shot("42-reminders") {
        RemindersScreen(coachData.copy(reminders = Reminders(food = 20 * 60, weigh = 7 * 60 + 30, weighDays = setOf(1, 3, 5))), 0, {}, {})
    }

    private fun pairBridge() = store.ai.settings.save(
        Pairing("10.0.0.2", 8787, "t".repeat(43), "5F:E0:58:2E:E3:BD:B3:33:1F:32:AC:2C:13:C4:F2:69:65:20:4D:44:F4:D7:69:AB:44:F6:F9:56:B8:C3:CB:74"),
    )

    /** A ready photo of rice, chicken, broccoli and something no database has; one waiting; one turned down. */
    private fun seedAiQueue(): Long = runBlocking {
        val jpeg = java.io.ByteArrayOutputStream().also { fakePhoto(300f, android.graphics.Color.rgb(240, 236, 226)).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        val ai = store.ai
        val ready = ai.add(jpeg, today, 12 * 60 + 30, "extra sauce", now = 3)
        db.log().update(
            db.log().aiPhoto(ready)!!.copy(
                items = AiItem.encode(
                    listOf(
                        AiItem("cooked rice", "Reis", 180, "boiled", 0.75), AiItem("chicken breast", "Hähnchenbrust", 150, "fried", 0.6),
                        AiItem("broccoli", "Brokkoli", 100, "steamed", 0.8), AiItem("gochujang glaze", "Gochujang-Glasur", 30, "other", 0.3),
                    ),
                ),
            ),
        )
        ai.add(jpeg, today, 8 * 60, "", now = 2).let { db.log().update(db.log().aiPhoto(it)!!.copy(problem = "Your AI computer is off. Photos go as soon as it's on again.")) }
        ai.add(jpeg, today - 1, 19 * 60 + 10, "", now = 1).let { db.log().update(db.log().aiPhoto(it)!!.copy(failed = true, problem = "The AI's answer couldn't be read.")) }
        ready
    }

    @Test fun aiSetup() = shot("44-ai-setup") { add(AddTab.AI) }

    @Test fun aiTab() {
        pairBridge()
        seedAiQueue()
        shot("45-ai-tab") { add(AddTab.AI) }
        waitFor("to review")
        again("45-ai-tab")
    }

    @Test fun aiQueue() {
        pairBridge()
        seedAiQueue()
        shot("46-ai-queue") { AiQueueScreen(store, today, {}, {}, {}) }
        waitFor("Review 4 foods")
        settle()
        again("46-ai-queue")
    }

    @Test fun aiReview() {
        val id = seedAiQueue()
        shot("47-ai-review") { AiReviewScreen(store, id, today) {} }
        waitFor("Together")
        settle()
        again("47-ai-review")
        compose.onNodeWithText("Discard photo").performScrollTo()
        again("48-ai-review-end")
    }

    @Test fun aiSaveMeal() {
        val id = seedAiQueue()
        shot("73-ai-save-meal") { AiReviewScreen(store, id, today) {} }
        waitFor("Together")
        compose.onNodeWithText("Save as meal").performScrollTo().performClick()
        // No taps inside the dialog: its text field never lets Robolectric go idle (see 0.1). Saving is in FastLoggingTest.
        dialogShot("73-ai-save-meal")
    }

    @Test fun bridge() = shot("49-bridge") { BridgeScreen(store.ai.settings) {} }

    @Test fun bridgePaired() {
        pairBridge()
        shot("50-bridge-paired") { BridgeScreen(store.ai.settings) {} }
    }

    private val noon get() = java.time.LocalDate.ofEpochDay(today.toLong()).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    /**
     * Four finished full-body workouts two or three days apart, a little heavier each time, and today's one going on:
     * squat and bench started from last time, two squat sets ticked.
     */
    private fun seedTraining(active: Boolean = true): Long = runBlocking {
        val log = db.log()
        val lifts = listOf(
            Triple("fed:Barbell_Squat", "Barbell Squat", 90.0), Triple("fed:Barbell_Bench_Press_-_Medium_Grip", "Barbell Bench Press - Medium Grip", 70.0),
            Triple("fed:Bent_Over_Barbell_Row", "Bent Over Barbell Row", 60.0),
        )
        listOf(10, 7, 5, 2).forEachIndexed { i, ago ->
            val start = noon - ago * 86_400_000L + 6 * 3_600_000L
            val w = log.insert(Workout(day = today - ago, start = start, end = start + (58 + 3 * i) * 60_000L))
            log.insertSets(lifts.flatMapIndexed { pos, (ref, name, kg) -> List(3) { n -> WorkoutSet(workout = w, exercise = ref, name = name, pos = pos, n = n, kg = kg + 2.5 * i, reps = if (n == 2) 7 else 8, rir = if (n == 2) 1 else 2, done = true) } })
        }
        if (!active) return@runBlocking 0L
        val w = store.training.start(today, System.currentTimeMillis() - 38 * 60_000L)
        Exercises.read(app.assets.open("exercises.json")).filter { it.ref in setOf(lifts[0].first, lifts[1].first) }.sortedBy { it.name != "Barbell Squat" }.forEach { store.training.add(w, it) }
        store.training.addWarmUps(w, 0, 2.5, 20.0)
        log.setsOf(w).filter { it.pos == 0 }.take(4).forEach { log.update(it.copy(done = true)) }
        log.setsOf(w).first { it.pos == 0 && !it.warmup }.let { log.update(it.copy(kg = 100.0, reps = 8, rir = 2, done = true)) }
        log.setsOf(w).filter { it.pos == 0 && !it.warmup }[1].let { log.update(it.copy(kg = null, reps = null, rir = null)) }
        w
    }

    @Test fun training() {
        seedTraining()
        shot("51-training") { TrainingTab(store, today, {}, {}) }
        waitFor("kg lifted")
        again("51-training")
    }

    @Test fun workout() {
        val w = seedTraining()
        RestTimer.start(95)
        compose.mainClock.autoAdvance = false // the workout's clock and the rest count down for ever
        try {
            shot("52-workout") { WorkoutScreen(store, w, today, {}, {}, {}, {}) }
            repeat(10) {
                compose.mainClock.advanceTimeBy(100)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            }
            again("52-workout")
        } finally {
            RestTimer.skip()
        }
    }

    @Test fun workoutDark() {
        val w = seedTraining()
        compose.mainClock.autoAdvance = false
        shot("56-workout-dark", dark = true) { WorkoutScreen(store, w, today, {}, {}, {}, {}) }
        repeat(10) {
            compose.mainClock.advanceTimeBy(100)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        again("56-workout-dark")
    }

    @Test fun exercises() {
        seedTraining()
        shot("53-exercises") { ExercisesScreen(store, null, {}, {}) }
        waitFor("done 5×")
        settle()
        again("53-exercises")
    }

    @Test fun exercise() {
        seedTraining(active = false)
        shot("54-exercise") { ExerciseScreen(store, "fed:Barbell_Squat", today) {} }
        waitFor("97.5 × 7 @1")
        settle()
        again("54-exercise")
        compose.onNodeWithText("History").performScrollTo()
        again("63-exercise-history")
    }

    @Test fun plates() {
        store.coach.save(coachData)
        shot("55-plates") { PlatesScreen(store.coach) {} }
        compose.onNode(hasSetTextAction() and hasText("60")).performTextReplacement("102.5")
        again("55-plates")
    }

    private val fullBody by lazy { Programs.make(Split.FULL_BODY_3, Gear.GYM, setOf(1, 3, 5), store.library) }

    /** The history above, then a plan whose Full body A has squat, bench and row; bench reached the top of its range last time. */
    private fun seedPlan() {
        seedTraining(active = false)
        store.coach.save(coachData)
        store.savePlan(fullBody)
        runBlocking {
            val last = db.log().allWorkouts().maxBy { it.start }
            db.log().update(last.copy(planDay = fullBody.days[2].id))
            db.log().setsOf(last.id).filter { it.name.startsWith("Barbell Bench") }.forEach { db.log().update(it.copy(reps = 10, rir = 2)) }
        }
    }

    @Test fun trainingPlan() {
        seedPlan()
        shot("57-training-plan") { TrainingTab(store, today, {}, {}) }
        waitFor("kg lifted")
        again("57-training-plan")
    }

    @Test fun planNew() = shot("58-plan-new") { PlanScreen(store, { _, _ -> }, {}) }

    @Test fun planNewHome() {
        shot("70-plan-new-home") { PlanScreen(store, { _, _ -> }, {}) }
        compose.onNodeWithText("Home: bars, rings, light dumbbells").performClick()
        settle()
        again("70-plan-new-home")
    }

    @Test fun dumbbells() {
        store.coach.save(coachData.copy(training = TrainingSettings(dumbbells = listOf(2.0, 7.5))))
        shot("71-dumbbells") { PlatesScreen(store.coach) {} }
        compose.onNodeWithText("Your dumbbells").performScrollTo()
        settle()
        again("71-dumbbells")
    }

    /** RKF's home: a full-body plan with 2 and 7.5 kg dumbbells; last time the split squats with 7.5 kg reached the top. */
    @Test fun workoutHome() {
        store.coach.save(coachData.copy(training = TrainingSettings(dumbbells = listOf(2.0, 7.5))))
        val home = Programs.make(Split.FULL_BODY_3, Gear.HOME, setOf(1, 3, 5), store.library)
        store.savePlan(home)
        val a = home.days[0]
        runBlocking {
            val start = noon - 2 * 86_400_000L
            val w = db.log().insert(Workout(day = today - 2, start = start, end = start + 50 * 60_000L, planDay = home.days[2].id))
            db.log().insertSets(
                listOf(Triple(a.exercises[0], 7.5, 15), Triple(a.exercises[1], null, 9), Triple(a.exercises[2], null, 15)).flatMapIndexed { pos, (e, kg, reps) ->
                    List(3) { n -> WorkoutSet(workout = w, exercise = e.ref, name = e.name, pos = pos, n = n, kg = kg, reps = reps, rir = 2, done = true) }
                },
            )
        }
        val w = runBlocking { store.startPlanned(today, System.currentTimeMillis() - 6 * 60_000L, a) }
        compose.mainClock.autoAdvance = false
        shot("72-workout-home") { WorkoutScreen(store, w, today, {}, {}, {}, {}) }
        repeat(10) {
            compose.mainClock.advanceTimeBy(100)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        again("72-workout-home")
    }

    @Test fun plan() {
        store.coach.save(coachData.copy(profile = coachData.profile!!.copy(trainingDays = true)))
        store.savePlan(Programs.make(Split.UPPER_LOWER, Gear.GYM, setOf(1, 2, 4, 5), store.library))
        shot("59-plan") { PlanScreen(store, { _, _ -> }, {}) }
    }

    @Test fun workoutPlanned() {
        seedPlan()
        val w = runBlocking { store.startPlanned(today, System.currentTimeMillis() - 12 * 60_000L, fullBody.days[0]) }
        compose.mainClock.autoAdvance = false
        shot("60-workout-planned") { WorkoutScreen(store, w, today, {}, {}, {}, {}) }
        repeat(10) {
            compose.mainClock.advanceTimeBy(100)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        again("60-workout-planned")
    }

    @Test fun strength() {
        seedTraining()
        shot("61-strength") { StrengthScreen(store, today, {}, {}) }
        waitFor("Estimated 1RM")
        settle()
        again("61-strength")
    }

    @Test fun setupTrainingDays() {
        shot("62-setup-training-days") { SetupScreen(profile.copy(highDays = setOf(1, 3, 5), trainingDays = true), 81.4, 2026, {}, {}, 2650.0, 81.2, planDays = setOf(1, 3, 5)) }
        compose.onNodeWithText("Calorie floor", substring = true).performScrollTo()
        again("62-setup-training-days")
    }

    @Test fun water() {
        // Opened from the Food tab's water row; the dialog's text fields never let Compose idle (see dialogShot).
        compose.setContent {
            VigoreTheme {
                Surface {
                    var open by remember { mutableStateOf(false) }
                    WaterRow(1250, 1500, { open = true }, {})
                    if (open) WaterDialog(today, today, 1250, 1500, {}, {}, {})
                }
            }
        }
        compose.onNodeWithText("Water", substring = true).performClick()
        dialogShot("43-water")
    }

    @Test fun checkIn() {
        seed()
        val state = runBlocking { store.coachState(today) }
        shot("25-check-in") { CheckInScreen(coachData, state, today, {}, {}) }
    }

    @Test fun setupCollaborative() {
        shot("26-setup-collaborative") {
            SetupScreen(profile.copy(program = Program.COLLABORATIVE, proteinGrams = 150, carbShare = 60, split = listOf(1.0, 1.0, 1.0, 1.0, 1.15, 1.3, 0.55)), 81.4, 2026, {}, {}, 2650.0, 81.2)
        }
        compose.onNodeWithText("Carbs and fat").performScrollTo()
        again("26-setup-collaborative")
        compose.onNodeWithText("Your targets").performScrollTo()
        again("27-setup-collaborative-end")
    }

    @Test fun setupHighDays() {
        shot("28-setup-high-days") { SetupScreen(profile.copy(highDays = setOf(2, 4, 6), floor = 1800), 81.4, 2026, {}, {}, 2650.0, 81.2) }
        compose.onNodeWithText("Higher-calorie days").performScrollTo()
        again("28-setup-high-days")
        compose.onNodeWithText("Your targets").performScrollTo()
        again("29-setup-high-days-end")
    }

    @Test fun foodForm() = shot("13-food-form") { FoodFormScreen(shake.copy(per100 = shake.per100.with(Nutrient.SODIUM to 12.0)), {}, {}, {}, onShare = {}, canReadLabel = true) }

    @Test fun weight() {
        seed()
        seedHistory()
        val state = runBlocking { store.coachState(today) }
        shot("14-weight") { WeightScreen(runBlocking { db.log().allWeighIns() }, today, {}, {}, {}, state.estimates, coachData.profile!!.copy(targetWeight = 78.0)) }
    }

    @Test fun sources() = shot("15-sources") { SourcesScreen {} }

    @OptIn(ExperimentalTestApi::class)
    @Test fun recipe() {
        seed()
        shot("16-recipe") { RecipeScreen(store, 1, today, 13 * 60, {}, {}) }
        waitFor("Skyr")
        again("16-recipe")
    }

    @Test fun foodSelecting() {
        shot("17-food-select") { foodTab() }
        compose.onNodeWithText("Chicken, broilers or fryers, breast, meat only, cooked, roasted").performTouchInput { longClick() }
        compose.onNodeWithText("Reis parboiled, gegart").performClick()
        again("17-food-select")
    }

    @Test fun copyDialog() {
        shot("18-copy") { CopyDialog(2, today, today, {}, {}) }
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/18-copy.png")
    }

    /** "Search Open Food Facts" on tap, its hits, and a picked product with "Fix this food". */
    @OptIn(ExperimentalTestApi::class)
    @Test fun onlineSearch() {
        shot("21-online-search") { add() }
        compose.onNode(hasSetTextAction()).performTextInput("skyr natur")
        waitFor("Search Open Food Facts")
        again("21-online-row")
        compose.onNodeWithText("Search Open Food Facts", substring = true).performClick()
        waitFor("Skyr (Elite)")
        again("21-online-search")
        compose.onNodeWithText(skyr.name).performClick()
        // The lookup answers from another thread; the dialog's text field never lets Compose idle (see dialogShot).
        repeat(5) { Thread.sleep(100); shadowOf(Looper.getMainLooper()).idle() }
        dialogShot("22-amount-community")
    }

    @Test fun fixFood() = shot("23-food-fix") {
        FoodFormScreen(
            null, {}, {}, {}, initial = CustomFood(0, skyr.name, skyr.unit, skyr.serving, skyr.per100, skyr.code),
            note = "Your own copy of this Open Food Facts product. Scans and search use it from now on.", canReadLabel = true,
        )
    }

    @Test fun labelCamera() = shot("24-label-camera") { LabelScanScreen({}, {}) }

    /** The whole app with real data loading, at the largest font size: the bottom bar's labels must still fit. */
    @OptIn(ExperimentalTestApi::class)
    @Test fun appLargeFont() {
        runBlocking {
            store.coach.save(coachData)
            entries.filter { it.day == today }.forEach { db.log().save(it) }
        }
        shot("19-app-large-font", fontScale = 2f) { VigoreApp(store, "1.1.0", 0) }
        // The list starts an hour before the real time now, so wait for the totals rather than a meal.
        compose.waitUntilAtLeastOneExists(hasText("of ${whole(targets.first().kcal.toDouble())}"), 5_000)
        again("19-app-large-font")
        compose.onNodeWithContentDescription("Add").performClick()
        compose.onNodeWithText("Log weight").assertExists()
        captureScreenRoboImage("src/test/screenshots/20-plus-menu.png")
    }

    /** RKF couldn't take a screenshot of a reviewed food photo: only body data and the bridge token block them. */
    @Test fun screenshotsAreBlockedOnlyWhereNeeded() {
        val id = seedAiQueue()
        var window: android.view.Window? = null
        var route by mutableStateOf("review")
        compose.setContent {
            window = androidx.activity.compose.LocalActivity.current?.window
            when (route) {
                "review" -> AiReviewScreen(store, id, today) {}
                "queue" -> AiQueueScreen(store, today, {}, {}, {})
                "bridge" -> BridgeScreen(store.ai.settings) {}
                else -> {}
            }
        }
        fun secure(): Boolean { compose.waitForIdle(); return (window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0 }
        assertFalse(secure())
        route = "queue"
        assertFalse(secure())
        route = "bridge"
        assertTrue(secure())
        route = "none"
        assertFalse(secure())
    }
}
