package io.github.realkhfan.vigore

import android.Manifest
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSensor
import org.robolectric.shadows.SensorEventBuilder
import java.time.Duration
import java.time.LocalDate

/** The step service end to end on Robolectric's sensor: readings become steps for today, a restart counts from zero. */
@RunWith(RobolectricTestRunner::class)
class StepServiceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val today = LocalDate.now().toEpochDay().toInt()

    private fun send(count: Float) {
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        shadowOf(sensors).sendSensorEventToListeners(SensorEventBuilder.newBuilder(sensor, floatArrayOf(count)).build())
    }

    /** Lets the 30-second wait pass and the database work finish. */
    private fun settle() = repeat(10) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        Thread.sleep(50)
    }

    private fun stepsToday() = runBlocking { Stores.get(app).log.stepsOn(today) }

    @Test fun readingsBecomeTodaysSteps() {
        shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION)
        shadowOf(sensors).addSensor(ShadowSensor.newInstance(Sensor.TYPE_STEP_COUNTER))
        assertTrue(StepCounter.permitted(app) && StepCounter.hasSensor(app))
        StepCounter.turnOn(app)
        val service = Robolectric.buildService(StepService::class.java).create().get()
        assertEquals(Notices.STEP_ID, shadowOf(service).lastForegroundNotificationId)

        send(5000f) // the first reading only sets the start
        settle()
        assertEquals(null, stepsToday())
        send(5200f)
        send(5350f)
        settle()
        assertEquals(350, stepsToday())
        // The phone restarted: the count starts again from zero, and all of it is new.
        StepCounter.save(app, StepCounter.last(app)!!.copy(boot = -1))
        send(120f)
        settle()
        assertEquals(470, stepsToday())

        StepCounter.turnOff(app)
        assertEquals(null, StepCounter.last(app))
    }
}
