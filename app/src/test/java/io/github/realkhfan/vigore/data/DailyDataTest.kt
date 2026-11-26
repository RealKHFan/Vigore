package io.github.realkhfan.vigore.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 0.6's data: water and steps in the database and backup, the water goal and reminders in the settings. */
@RunWith(RobolectricTestRunner::class)
class DailyDataTest {
    private val context = RuntimeEnvironment.getApplication()

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    @Test fun dataFrom05SurvivesTheUpgradeAndWaterAndStepsAddUp() {
        val name = "upgrade4.db"
        migrations.createDatabase(name, 3).apply {
            execSQL("INSERT INTO Measurement (day, kind, value) VALUES (20416, 'WAIST', 84.5)")
            close()
        }
        migrations.runMigrationsAndValidate(name, 4, true)
        val db = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking {
            val log = db.log()
            assertEquals(listOf(Measurement(20416, "WAIST", 84.5)), log.allMeasurements())
            log.addWater(20416, 250)
            log.addWater(20416, 500)
            log.addWater(20416, -250)
            assertEquals(500, log.waterOn(20416))
            log.addWater(20416, -1000) // never below nothing
            assertEquals(0, log.waterOn(20416))
            log.addSteps(20416, 1200)
            log.addSteps(20416, 300)
            log.addSteps(20417, 40)
            assertEquals(listOf(StepDay(20416, 1500), StepDay(20417, 40)), log.allSteps())
            assertEquals(0, log.countOn(20416))
            assertNull(log.weighInOn(20416))
        }
        db.close()
    }

    private val sample = Snapshot(
        water = listOf(WaterDay(20416, 1750), WaterDay(20417, 500)),
        steps = listOf(StepDay(20416, 8432)),
        coach = CoachData(waterGoal = 2000, reminders = Reminders(food = 1200, weigh = 450, weighDays = setOf(1, 3, 5), checkIn = null)),
    )

    @Test fun waterStepsAndSettingsAreInTheBackup() {
        val text = BackupFormat.encode(sample)
        assertEquals(sample, BackupFormat.decode(text.toByteArray()))
        fun broken(change: JSONObject.() -> Unit) = assertNull(BackupFormat.decode(JSONObject(text).apply(change).toString().toByteArray()))
        broken { getJSONArray("water").getJSONArray(0).put(1, 50_000) } // 50 l
        broken { getJSONArray("steps").getJSONArray(0).put(1, -5) }
        broken { getJSONArray("water").put(JSONArray(listOf(20416, 100))) } // a day twice
        broken { remove("steps") }
        broken { getJSONObject("coach").put("waterGoal", 50) }
        broken { getJSONObject("coach").getJSONObject("reminders").put("food", 24 * 60) }
        broken { getJSONObject("coach").getJSONObject("reminders").put("weighDays", JSONArray(listOf(0, 8))) }
    }

    @Test fun olderBackupsHaveNoWaterOrSteps() {
        val old = JSONObject(BackupFormat.encode(sample)).put("format", 4).apply {
            remove("water"); remove("steps")
            getJSONObject("coach").apply { remove("waterGoal"); remove("reminders") }
        }
        val read = BackupFormat.decode(old.toString().toByteArray())!!
        assertEquals(emptyList<WaterDay>(), read.water)
        assertEquals(emptyList<StepDay>(), read.steps)
        assertEquals(CoachData.WATER_GOAL, read.coach.waterGoal)
        assertEquals(Reminders(), read.coach.reminders)
    }
}
