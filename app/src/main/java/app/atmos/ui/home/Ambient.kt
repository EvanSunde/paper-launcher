package app.atmos.ui.home

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.atmos.core.color.AtmosPalette
import app.atmos.core.color.OkLch

/**
 * True in bright sunlight. The light sensor runs only while Home is resumed, at the slowest rate,
 * with hysteresis so the glass does not flicker at the threshold.
 */
@Composable
fun rememberOutdoor(enabled: Boolean): State<Boolean> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val out = remember { mutableStateOf(false) }
    DisposableEffect(enabled, owner) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val lux = e.values[0]
                if (!out.value && lux > 9000f) out.value = true
                else if (out.value && lux < 4000f) out.value = false
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        fun start() { if (enabled && sensor != null) sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL) }
        fun stop() { sm.unregisterListener(l) }
        val obs = LifecycleEventObserver { _, ev -> when (ev) { Lifecycle.Event.ON_RESUME -> start(); Lifecycle.Event.ON_PAUSE -> stop(); else -> Unit } }
        owner.lifecycle.addObserver(obs)
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        onDispose { owner.lifecycle.removeObserver(obs); stop() }
    }
    return out
}

fun isLateNight(now: Long = System.currentTimeMillis()): Boolean {
    val h = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
    return h >= 22 || h < 6
}

/** Late at night the glow and accent drift toward a warm amber. */
fun warmed(p: AtmosPalette): AtmosPalette {
    fun warm(c: androidx.compose.ui.graphics.Color, amount: Double): androidx.compose.ui.graphics.Color {
        val o = OkLch.from(c)
        var dh = 65.0 - o.h; if (dh > 180) dh -= 360; if (dh < -180) dh += 360
        return OkLch(o.l, o.c, (o.h + dh * amount + 360) % 360).toColor(c.alpha)
    }
    return p.copy(glow = warm(p.glow, 0.6), accent = warm(p.accent, 0.25))
}
