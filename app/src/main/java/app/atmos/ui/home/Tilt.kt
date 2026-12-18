package app.atmos.ui.home

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.atmos.ui.MotionBudget
import kotlin.math.PI

/**
 * Phone tilt as an offset in -1..1, for the depth clock's parallax. The sensor runs only while Home is
 * resumed and [enabled], at the UI rate, and never in battery saver. It slowly re-centres, so holding
 * the phone at any angle reads as neutral.
 */
@Composable
fun rememberTilt(enabled: Boolean): State<Offset> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(enabled, owner) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val power = ctx.getSystemService(PowerManager::class.java)
        val rot = FloatArray(9); val angles = FloatArray(3)
        var base: FloatArray? = null
        var filtered = Offset.Zero
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, angles)
                val pitch = angles[1]; val roll = angles[2]
                val b = base ?: floatArrayOf(pitch, roll).also { base = it }
                b[0] += (pitch - b[0]) * 0.02f; b[1] += (roll - b[1]) * 0.02f
                val range = (PI / 9).toFloat() // 20 degrees reaches the full offset
                val target = Offset(((roll - b[1]) / range).coerceIn(-1f, 1f), ((pitch - b[0]) / range).coerceIn(-1f, 1f))
                filtered += (target - filtered) * 0.25f
                val previous = tilt.value
                val next = Offset(MotionBudget.axis(filtered.x, previous.x), MotionBudget.axis(filtered.y, previous.y))
                if (next != previous) tilt.value = next
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        fun start() { if (enabled && sensor != null && !power.isPowerSaveMode) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) }
        fun stop() { sm.unregisterListener(listener); tilt.value = Offset.Zero; filtered = Offset.Zero; base = null }
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) { Lifecycle.Event.ON_RESUME -> start(); Lifecycle.Event.ON_PAUSE -> stop(); else -> Unit }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); stop() }
    }
    return tilt
}
