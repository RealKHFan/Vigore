package io.github.realkhfan.vigore

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import io.github.realkhfan.vigore.data.StepMath
import io.github.realkhfan.vigore.data.StepReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The step counter: on or off, and what it needs. Its settings stay on this phone (not in the backup), because the
 * permission and the sensor belong to the phone; the counted steps are in the backup.
 */
object StepCounter {
    private fun prefs(context: Context) = context.getSharedPreferences("steps", Context.MODE_PRIVATE)

    fun isOn(context: Context) = prefs(context).getBoolean("on", false)

    fun hasSensor(context: Context) = context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    /** "Physical activity", asked since Android 10; GrapheneOS's Sensors toggle can still silence the sensor. */
    fun permitted(context: Context) =
        Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    // The last reading goes too: the first one after switching on only sets the start, so steps the sensor may have
    // counted while Vigore wasn't listening don't land on one day.
    fun turnOn(context: Context) {
        prefs(context).edit { putBoolean("on", true); remove("count") }
        resume(context)
    }

    fun turnOff(context: Context) {
        prefs(context).edit { putBoolean("on", false); remove("count") }
        context.stopService(Intent(context, StepService::class.java))
    }

    /**
     * Starts counting if it's on and allowed: from the app, after a restart and after an update. Android refuses a
     * start from the background at other times; counting then waits for the next app start.
     */
    fun resume(context: Context) {
        if (!isOn(context) || !permitted(context) || !hasSensor(context)) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, StepService::class.java))
        } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException: not allowed right now
        }
    }

    fun last(context: Context): StepReading? = prefs(context).takeIf { it.contains("count") }?.let { StepReading(it.getInt("boot", 0), it.getLong("count", 0)) }

    fun save(context: Context, r: StepReading) = prefs(context).edit(commit = true) { putInt("boot", r.boot); putLong("count", r.count) }

    fun bootCount(context: Context) = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}

/**
 * Keeps the step sensor registered all day, as a foreground service with a quiet notification: Android sends no
 * sensor data to apps in the background. Readings are handled at most every 30 s, so walking doesn't mean a
 * database write per step.
 */
class StepService : Service(), SensorEventListener {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val main = Handler(Looper.getMainLooper())
    private var sensors: SensorManager? = null
    @Volatile private var latest = -1L
    private var waiting = false
    private var shown: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val n = Notices.steps(this, null)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notices.STEP_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notices.STEP_ID, n)
        } catch (e: RuntimeException) { // permission taken back since the start was asked
            stopSelf()
            return
        }
        val sm = getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null || !StepCounter.permitted(this)) {
            stopSelf()
            return
        }
        sensors = sm
        // Batching lets the sensor hub collect steps for up to a minute while the phone sleeps.
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, 60_000_000)
        work.launch { show(Stores.get(this@StepService).log.stepsOn(today()) ?: 0) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onSensorChanged(event: SensorEvent) {
        latest = event.values[0].toLong()
        if (waiting) return
        waiting = true
        main.postDelayed({
            waiting = false
            val count = latest
            work.launch { record(count) }
        }, if (shown == null) 0 else 30_000)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private suspend fun record(count: Long) {
        val now = StepReading(StepCounter.bootCount(this), count)
        val n = StepMath.delta(StepCounter.last(this), now)
        // Saved first: a crash in between loses a few steps rather than counting them twice.
        StepCounter.save(this, now)
        val store = Stores.get(this)
        val day = today()
        if (n > 0) store.addSteps(day, n.toInt())
        show(store.log.stepsOn(day) ?: 0)
    }

    private fun show(steps: Int) {
        if (steps == shown) return
        shown = steps
        if (Notices.allowed(this)) getSystemService(NotificationManager::class.java).notify(Notices.STEP_ID, Notices.steps(this, steps))
    }

    private fun today() = LocalDate.now().toEpochDay().toInt()

    override fun onDestroy() {
        sensors?.unregisterListener(this)
        main.removeCallbacksAndMessages(null)
        work.cancel()
        super.onDestroy()
    }
}
