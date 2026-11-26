package io.github.realkhfan.vigore.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BackupAndDbTest {
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), VigoreDb::class.java).allowMainThreadQueries().build()
    private val log = db.log()

    @After fun close() = db.close()

    private val oats = Nutrients.of(Nutrient.ENERGY to 348.0, Nutrient.PROTEIN to 13.22, Nutrient.CARBS to 53.3, Nutrient.FAT to 6.65)
    private val profile = Profile(Sex.FEMALE, 1990, 168.0, 64.5, 26.0, Activity.LIGHT, Goal.GAIN, 0.25, 64.5, DietStyle.LOW_CARB, ProteinLevel.HIGH)
    private val sample = Snapshot(
        entries = listOf(
            Entry(1, 20416, 450, "Hafer Flocken", "bls:C133000", 60.0, "g", oats),
            Entry(2, 20416, 780, "Quick add", Entry.QUICK, 100.0, "g", Nutrients.of(Nutrient.ENERGY to 650.0, Nutrient.PROTEIN to 30.0)),
        ),
        foods = listOf(CustomFood(1, "Protein shake, \"vanilla\"", "ml", 330.0, Nutrients.of(Nutrient.ENERGY to 61.0, Nutrient.SODIUM to 40.0))),
        weighIns = listOf(WeighIn(20415, 64.5), WeighIn(20416, 64.25)),
        coach = CoachData(
            profile.copy(program = Program.COLLABORATIVE, checkInDay = 5, proteinGrams = 120, carbShare = 35, split = listOf(1.0, 1.0, 1.0, 1.0, 1.2, 1.4, 0.4)),
            Coach.targets(profile, 2026), 2100, 20410, listOf(Phase(20410, Goal.GAIN, 0.25, 64.5)), listOf(CheckIn(20416, 2200, 64.3, 2300, true), CheckIn(20423, 2210, null, 2310, false)),
        ),
    )

    @Test fun backupRoundTrips() {
        assertEquals(sample, BackupFormat.decode(BackupFormat.encode(sample).toByteArray()))
        assertEquals(Snapshot(), BackupFormat.decode(BackupFormat.encode(Snapshot()).toByteArray()))
    }

    @Test fun backupIsReadableJson() {
        val text = BackupFormat.encode(sample)
        assertTrue(text, text.contains("\"app\": \"vigore\"") && text.contains("Hafer Flocken"))
    }

    @Test fun anythingOddIsNotABackup() {
        fun broken(change: (String) -> String) = assertNull(BackupFormat.decode(change(BackupFormat.encode(sample)).toByteArray()))
        assertNull(BackupFormat.decode(null))
        assertNull(BackupFormat.decode("not json".toByteArray()))
        assertNull(BackupFormat.decode("""{"app":"kotoba","format":1}""".toByteArray()))
        broken { it.replace("\"format\": 7", "\"format\": 8") }
        broken { it.replace("\"checkInDay\": \"5\"", "\"checkInDay\": \"8\"") }
        broken { it.replace("64.25", "4000") } // weight out of range
        broken { it.replace("450", "1440") } // minute past the day
        broken { it.replace("\"ml\"", "\"cups\"") }
        broken { it.replace("\"LOW_CARB\"", "\"MAGIC\"") }
        broken { it.replace("348,13.22", "348,-13") }
        broken { it.replace("[\n   2,", "[\n   1,") } // two entries with the same id
    }

    @Test fun entriesAreFoundByDayInTimeOrder() = runBlocking {
        log.save(sample.entries[1])
        log.save(sample.entries[0])
        log.save(Entry(day = 20417, minute = 60, name = "Late", food = "usda:1", grams = 10.0, unit = "g", per100 = oats))
        assertEquals(listOf(1L, 2L), log.entries(20416, 20416).first().map { it.id })
        assertEquals(3, log.entries(20410, 20420).first().size)
        assertEquals(mapOf("bls:C133000" to 1, Entry.QUICK to 1, "usda:1" to 1), log.uses().associate { it.food to it.n })
    }

    @Test fun aSecondWeighInTheSameDayReplacesTheFirst() = runBlocking {
        log.save(WeighIn(20416, 64.5))
        log.save(WeighIn(20416, 64.1))
        assertEquals(listOf(WeighIn(20416, 64.1)), log.weighIns().first())
    }

    @Test fun restoreReplacesEverything() = runBlocking {
        log.save(Entry(day = 1, minute = 0, name = "Old", food = "usda:9", grams = 1.0, unit = "g", per100 = oats))
        log.save(WeighIn(1, 90.0))
        log.replaceAll(sample)
        assertEquals(sample.entries, log.allEntries())
        assertEquals(sample.foods, log.allFoods())
        assertEquals(sample.weighIns, log.allWeighIns())
    }

    @Test fun storeSnapshotsAndRestores() = runBlocking {
        val store = Store(db, { error("no food search here") }, CoachStore(null), null, Photos(kotlin.io.path.createTempDirectory().toFile()))
        store.restore(sample)
        assertEquals(sample, store.snapshot())
        assertNotNull(store.coach.data.week)
    }

    @Test fun quickAddKeepsItsNumbersAsEaten() {
        val e = Entry.quick(20416, 600, "Pizza", Macros(850.0, 35.0, 30.0, 105.0))
        assertEquals(Macros(850.0, 35.0, 30.0, 105.0), e.macros)
        assertTrue(e.isQuick)
    }
}
