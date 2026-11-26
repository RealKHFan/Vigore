package io.github.realkhfan.vigore

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The rest between sets, shared by the workout screen and the workout service. [endsAt] is SystemClock.elapsedRealtime. */
object RestTimer {
    data class Rest(val endsAt: Long, val seconds: Int)

    val rest = MutableStateFlow<Rest?>(null)

    /** While the service runs it gives the signal at the end; otherwise the open workout screen does. */
    @Volatile var serviceRunning = false

    fun start(seconds: Int) {
        rest.value = Rest(SystemClock.elapsedRealtime() + seconds * 1000L, seconds)
    }

    fun add(seconds: Int) {
        val r = rest.value ?: return
        val end = r.endsAt + seconds * 1000L
        rest.value = if (end <= SystemClock.elapsedRealtime()) null else r.copy(endsAt = end, seconds = maxOf(1, r.seconds + seconds))
    }

    fun skip() {
        rest.value = null
    }
}

/**
 * Runs while a workout is going on: a quiet notification with the workout's time or the rest left, and the signal
 * when a rest is over, also with the screen off. A partial wake lock is held only during a rest, so the end comes on
 * time; Android would otherwise let the processor sleep.
 */
class WorkoutService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watching: Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var start = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getLongExtra(START, 0L)?.takeIf { it > 0 }?.let { start = it }
        if (start == 0L) start = System.currentTimeMillis()
        val n = Notices.workout(this, start, RestTimer.rest.value)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(Notices.WORKOUT_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            else startForeground(Notices.WORKOUT_ID, n)
        } catch (e: RuntimeException) { // not allowed now: the screen gives the signal while it's open
            stopSelf()
            return START_NOT_STICKY
        }
        RestTimer.serviceRunning = true
        if (watching == null) watching = scope.launch { RestTimer.rest.collectLatest(::follow) }
        // After Android stops the process the workout screen starts this again; a rest in progress is gone by then.
        return START_NOT_STICKY
    }

    private suspend fun follow(r: RestTimer.Rest?) {
        show(r)
        if (r == null) return release()
        val left = r.endsAt - SystemClock.elapsedRealtime()
        if (left > 0) {
            hold(left + 15_000)
            delay(left)
        }
        Notices.restOver(this)
        RestTimer.rest.compareAndSet(r, null)
    }

    private fun show(r: RestTimer.Rest?) {
        if (Notices.allowed(this)) getSystemService(NotificationManager::class.java).notify(Notices.WORKOUT_ID, Notices.workout(this, start, r))
    }

    private fun hold(ms: Long) {
        release()
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vigore:rest").apply { acquire(ms) }
    }

    private fun release() {
        wake?.takeIf { it.isHeld }?.release()
        wake = null
    }

    override fun onDestroy() {
        RestTimer.serviceRunning = false
        release()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val START = "start"

        /** From the open workout screen, so Android allows it. */
        fun start(context: Context, workoutStart: Long) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, WorkoutService::class.java).putExtra(START, workoutStart))
            } catch (e: IllegalStateException) { // not allowed right now; the screen still counts down
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WorkoutService::class.java))
            RestTimer.skip()
        }
    }
}
