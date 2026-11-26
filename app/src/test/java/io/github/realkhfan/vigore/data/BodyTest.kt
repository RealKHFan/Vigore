package io.github.realkhfan.vigore.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.time.LocalDate

/** 0.5's body data: measurements in the database and backup, stats settings, progress photos. */
@RunWith(RobolectricTestRunner::class)
class BodyTest {
    private val context = RuntimeEnvironment.getApplication()

    @get:Rule val migrations = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VigoreDb::class.java)

    @Test fun dataFrom04SurvivesTheUpgradeAndMeasurementsWork() {
        val name = "upgrade3.db"
        migrations.createDatabase(name, 2).apply {
            execSQL("INSERT INTO WeighIn (day, kg) VALUES (20416, 81.4)")
            execSQL("INSERT INTO IncompleteDay (day) VALUES (20415)")
            close()
        }
        migrations.runMigrationsAndValidate(name, 3, true)
        val db = Room.databaseBuilder(context, VigoreDb::class.java, name).allowMainThreadQueries().build()
        runBlocking {
            val log = db.log()
            assertEquals(listOf(WeighIn(20416, 81.4)), log.allWeighIns())
            log.save(Measurement(20416, Measure.WAIST.name, 84.5))
            log.save(Measurement(20416, Measure.WAIST.name, 84.0)) // one per day and kind
            log.save(Measurement(20416, Measure.BODY_FAT.name, 17.5))
            assertEquals(listOf(Measurement(20416, "BODY_FAT", 17.5), Measurement(20416, "WAIST", 84.0)), log.measurements().first())
            log.delete(Measurement(20416, "BODY_FAT", 17.5))
            assertEquals(1, log.allMeasurements().size)
        }
        db.close()
    }

    private val sample = Snapshot(
        weighIns = listOf(WeighIn(20416, 81.4)),
        measurements = listOf(Measurement(20416, "WAIST", 84.5), Measurement(20423, "WAIST", 83.9), Measurement(20423, "BODY_FAT", 17.0)),
        coach = CoachData(pinned = setOf(Nutrient.VITAMIN_D, Nutrient.FIBRE), measures = setOf(Measure.WAIST, Measure.NECK)),
    )

    @Test fun measurementsAndSettingsAreInTheBackup() {
        val text = BackupFormat.encode(sample)
        assertEquals(sample, BackupFormat.decode(text.toByteArray()))
        fun broken(change: (org.json.JSONArray) -> Unit) =
            assertNull(BackupFormat.decode(JSONObject(text).apply { change(getJSONArray("measurements")) }.toString().toByteArray()))
        broken { it.getJSONArray(0).put(2, 840.0) } // an 840 cm waist
        broken { it.getJSONArray(2).put(2, 90.0) } // 90 % body fat
        broken { it.getJSONArray(0).put(1, "TAIL") }
        broken { it.getJSONArray(0).put(0, 20423) } // two waists on one day
    }

    @Test fun olderBackupsAndSettingsGetTheDefaults() {
        // A 0.4 backup: format 3, no measurements, no stats settings in the coach object.
        val old = JSONObject(BackupFormat.encode(sample)).put("format", 3).apply {
            remove("measurements")
            getJSONObject("coach").apply { remove("pinned"); remove("measures") }
        }
        val read = BackupFormat.decode(old.toString().toByteArray())!!
        assertEquals(emptyList<Measurement>(), read.measurements)
        assertEquals(CoachData.PINNED, read.coach.pinned)
        assertEquals(CoachData.MEASURES, read.coach.measures)
        // Format 4 must have them.
        assertNull(BackupFormat.decode(JSONObject(BackupFormat.encode(sample)).apply { remove("measurements") }.toString().toByteArray()))
        // A nutrient a later version adds is skipped, not an error.
        val later = CoachFormat.encode(sample.coach).put("pinned", org.json.JSONArray(listOf("FIBRE", "CHOLINE")))
        assertEquals(setOf(Nutrient.FIBRE), CoachFormat.decode(later, 0..100_000).pinned)
    }

    @Test fun targetWeightIsOptional() {
        val p = Profile(Sex.MALE, 2003, 182.0, 81.4, 18.0, Activity.MODERATE, Goal.LOSE, 0.5, 81.4, DietStyle.BALANCED, ProteinLevel.MODERATE)
        assertEquals(0.0, Profile.from(p.toMap() - "targetWeight")!!.targetWeight, 0.0)
        assertEquals(75.0, Profile.from(p.copy(targetWeight = 75.0).toMap())!!.targetWeight, 0.0)
        assertNull(Profile.from(p.copy(targetWeight = 12.0).toMap()))
        assertNull(p.copy(targetWeight = 500.0).checked(2026))
    }

    @Test fun photoNamesReadBack() {
        val day = LocalDate.of(2026, 11, 25).toEpochDay().toInt()
        assertEquals("2026-11-25-side.jpg", Photo(day, Pose.SIDE).name)
        assertEquals(Photo(day, Pose.BACK), Photo.parse("2026-11-25-back.jpg"))
        assertNull(Photo.parse("2026-02-30-front.jpg"))
        assertNull(Photo.parse("2026-11-25-front.jpg.tmp"))
        assertNull(Photo.parse("../2026-11-25-front.jpg"))
        assertNull(Photo.parse("vigore-backup.json"))
    }

    private fun picture(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 120, 60)) }

    @Test fun photosAreShrunkAndCarryNoExif() {
        val photos = Photos(File(context.filesDir, "photos-test").apply { deleteRecursively() })
        var saved = 0
        photos.onSaved = { saved++ }
        val p = Photo(20416, Pose.FRONT)
        photos.save(p, picture(3000, 2000))
        assertEquals(listOf(p), photos.all)
        assertEquals(1, saved)
        val bytes = photos.file(p).readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
        assertEquals(1600 to 1066, bounds.outWidth to bounds.outHeight)
        assertFalse("no EXIF block", String(bytes, Charsets.ISO_8859_1).contains("Exif"))
        assertFalse(File(photos.dir, "${p.name}.tmp").exists())
        var deleted: String? = null
        photos.onDeleted = { deleted = it }
        photos.delete(p)
        assertEquals(emptyList<Photo>(), photos.all)
        assertEquals(p.name, deleted)
    }

    @Test fun pickedPhotosAreTurnedUpright() {
        // A camera JPEG stored sideways with an EXIF note to turn it.
        val f = File(context.cacheDir, "sideways.jpg")
        f.outputStream().use { picture(400, 300).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "${ExifInterface.ORIENTATION_ROTATE_90}"); saveAttributes() }
        val upright = Photos.decode(f.readBytes())!!
        assertEquals(300 to 400, upright.width to upright.height)
        assertNull(Photos.decode("not a picture".toByteArray()))
        Photos.decode(f.readBytes().copyOf(200)) // a cut-off file must not crash
    }
}
