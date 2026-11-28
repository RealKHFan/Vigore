package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The AI photo queue with a stand-in bridge, the matching over the real food data, and the upgrade to version 5. */
@RunWith(RobolectricTestRunner::class)
class AiQueueTest {
    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()
    private val settings = BridgeSettings(null)
    private var aiOn = true
    private val answers = ArrayDeque<Analysis>()
    private val sentNotes = mutableListOf<String>()
    private val dir = context.filesDir.resolve("ai-test").apply { deleteRecursively() }
    private val queue = AiQueue(
        log, dir, settings, kotlinx.coroutines.Dispatchers.IO,
        status = { Result.success(BridgeStatus("0.3.0", "ollama", "qwen3.5:4b", aiOn)) },
        analyze = { _, _, note -> sentNotes += note; answers.removeFirst() },
    )
    private val oats = AiItem("rolled oats", "Haferflocken", 60, "raw", 0.8)

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    private fun pair() = settings.save(Pairing("10.0.0.2", 8787, "t".repeat(43), "AB"))

    @Test fun photosWaitUntilPairedAndTheAiComputerIsOn() = runBlocking {
        val id = queue.add(byteArrayOf(1, 2, 3), 20416, 12 * 60 + 30, "  ate half  ")
        assertTrue(queue.file(id).exists())
        assertFalse(dir.listFiles()!!.any { it.name.endsWith(".tmp") })
        queue.sendWaiting()
        assertTrue(log.aiPhoto(id)!!.problem!!.contains("Pair"))
        pair()
        aiOn = false
        queue.sendWaiting()
        assertTrue(log.aiPhoto(id)!!.problem!!.contains("off"))
        assertEquals(emptyList<String>(), sentNotes) // nothing uploaded while the AI computer is off
        aiOn = true
        answers += Analysis.Items(listOf(oats))
        queue.sendWaiting()
        val done = log.aiPhoto(id)!!
        assertEquals(listOf("ate half"), sentNotes)
        assertEquals(listOf(oats), AiItem.parse(done.items!!))
        assertNull(done.problem)
        queue.sendWaiting() // a ready photo isn't sent again
        assertEquals(1, sentNotes.size)
        queue.remove(id)
        assertNull(log.aiPhoto(id))
        assertFalse(queue.file(id).exists())
    }

    @Test fun whenTheBridgeGoesAwayTheRestWait() = runBlocking {
        pair()
        val a = queue.add(byteArrayOf(1), 20416, 600, "first", now = 1)
        val b = queue.add(byteArrayOf(2), 20416, 700, "second", now = 2)
        answers += Analysis.Later("Can't reach the bridge")
        queue.sendWaiting()
        assertEquals(listOf("first"), sentNotes)
        assertEquals("Can't reach the bridge", log.aiPhoto(a)!!.problem)
        assertNull(log.aiPhoto(b)!!.items)
        answers += Analysis.Items(emptyList())
        answers += Analysis.Items(listOf(oats))
        queue.sendWaiting()
        assertEquals(listOf("first", "first", "second"), sentNotes) // oldest first
        assertEquals(emptyList<AiItem>(), AiItem.parse(log.aiPhoto(a)!!.items!!))
    }

    @Test fun aTurnedDownPhotoWaitsForTryAgain() = runBlocking {
        pair()
        val id = queue.add(byteArrayOf(1), 20416, 600, "")
        answers += Analysis.Failed("The AI's answer couldn't be read.")
        queue.sendWaiting()
        assertTrue(log.aiPhoto(id)!!.failed)
        queue.sendWaiting()
        assertEquals(1, sentNotes.size)
        answers += Analysis.Items(listOf(oats))
        queue.retry(id)
        assertFalse(log.aiPhoto(id)!!.failed)
        assertEquals(listOf(oats), AiItem.parse(log.aiPhoto(id)!!.items!!))
    }

    @Test fun whatTheAiSawBecomesFoods() = runBlocking {
        val store = Store(db, { Foods.open(context) }, CoachStore(null), null, Photos(context.filesDir.resolve("photos")))
        fun best(item: AiItem) = runBlocking { store.match(item) }.first().name
        assertEquals("Hafer Flocken", best(oats))
        assertTrue(best(AiItem("boiled potatoes", "Kartoffeln", 200, "boiled", 0.7)).let { it.startsWith("Kartoffel") && "gekocht" in it })
        assertTrue(best(AiItem("chicken breast", "Hähnchenbrust", 150, "fried", 0.6)).let { "Hähnchenbrust" in it && "gebraten" in it })
        val broccoli = store.match(AiItem("broccoli", "Brokkoli", 100, "steamed", 0.6)).map { it.name }
        assertTrue(broccoli.toString(), broccoli.first().let { it.startsWith("Broccoli") && ("stewed" in it || "gedünstet" in it) }) // found in English, cooked form first
        // Your own history comes first.
        val mine = Entry(0, 20400, 600, "Hafer Flocken, gekocht", "bls:C133032", 50.0, "g", Nutrients.of())
        log.insertEntries(listOf(mine))
        assertEquals(mine.food, store.match(oats).first().ref)
        assertEquals(emptyList<FoodItem>(), store.match(AiItem("", "", 10, "other", null)))
        // RKF's first photo: baked eggs with cream cheese and spring onions came back as one dish no food is called.
        // The dish before "mit", not a baked pastry with "Schmand" in its filling (the last word).
        assertTrue(best(AiItem("omelette", "Rührei mit Schmand", 250, "baked", 0.85)).startsWith("Rührei"))
        // Listed separately (bridge 0.3.1), each finds its food.
        assertEquals("Hühnerei gebacken", best(AiItem("egg", "Hühnerei", 150, "baked", 0.8)))
        assertTrue(best(AiItem("cream cheese", "Frischkäse", 40, "raw", 0.7)).startsWith("Frischkäse"))
        assertEquals("Frühlingszwiebel/Lauchzwiebel, gebacken", best(AiItem("spring onion", "Lauchzwiebel", 20, "baked", 0.7)))
    }

    @Test fun dataFrom06SurvivesTheUpgrade() {
        val name = "upgrade5.db"
        migrations.createDatabase(name, 4).apply {
            execSQL("INSERT INTO StepDay (day, steps) VALUES (20416, 8432)")
            close()
        }
        migrations.runMigrationsAndValidate(name, 5, true)
        val upgraded = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking { assertEquals(listOf(StepDay(20416, 8432)), upgraded.log().allSteps()) }
        upgraded.close()
    }
}
