package io.github.connectan.lumen.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlin.math.sqrt

/** Three hard jolts within a second count as a shake, so picking the phone up or walking does not. */
class ShakeCounter {
    private var first = 0L
    private var last = 0L
    private var count = 0
    private var quietUntil = 0L

    /** [g] is the acceleration in units of gravity at [now] ms. True when a shake completes. */
    fun add(g: Float, now: Long): Boolean {
        if (g < 2.1f || now < quietUntil || now - last < 120) return false
        if (count == 0 || now - first > 1000) { first = now; count = 0 }
        last = now
        if (++count < 3) return false
        count = 0
        quietUntil = now + 1500
        return true
    }
}

/** The accelerometer is read only while [active] and the launcher is in front. */
@Composable
fun ShakeDetector(active: Boolean, onShake: () -> Unit) {
    if (!active) return
    val context = LocalContext.current
    val shake by rememberUpdatedState(onShake)
    DisposableEffect(Unit) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val counter = ShakeCounter()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val (x, y, z) = e.values
                val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
                if (counter.add(g, SystemClock.elapsedRealtime())) shake()
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        fun listen() {
            sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val watcher = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) listen()
            if (event == Lifecycle.Event.ON_PAUSE) sensors.unregisterListener(listener)
        }
        if (lifecycle == null) listen() else lifecycle.addObserver(watcher)
        onDispose {
            lifecycle?.removeObserver(watcher)
            sensors.unregisterListener(listener)
        }
    }
}
