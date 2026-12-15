package app.atmos.data

import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.app.NotificationManager
import android.os.BatteryManager
import androidx.compose.runtime.Immutable
import app.atmos.station.Event
import org.json.JSONObject
import java.io.File
import java.util.Calendar

/** What is true right now, as features for prediction, plus the situation label shown on Home. */
@Immutable
data class ContextSnapshot(val features: Set<String>, val label: String?, val why: String?)

/**
 * Infers your situation from cheap signals read on demand (never polled): time, weekday, headphones,
 * car audio, charging, Do Not Disturb, the calendar. Tapping the situation chip corrects it, and the
 * correction is remembered for that time slot and signal mix.
 */
class ContextEngine(private val context: Context) {
    private val file = File(context.filesDir, "context.json")
    private val overrides = HashMap<String, String>()

    init { runCatching { if (file.exists()) JSONObject(file.readText()).let { o -> o.keys().forEach { k -> overrides[k] = o.getString(k) } } } }

    val situations = listOf("Work", "Commute", "Driving", "Home", "Focus", "Workout", "Wind-down")

    fun snapshot(events: List<Event>, now: Long = System.currentTimeMillis()): ContextSnapshot {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val weekend = cal.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
        val f = mutableSetOf(if (weekend) "weekend" else "weekday", "slot:${h / 3}")
        val audio = context.getSystemService(AudioManager::class.java)
        val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val head = outs.firstOrNull { it.type in setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET) }
        val car = outs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && (it.productName?.toString()?.lowercase()?.let { n -> listOf("car", "auto", "sync", "uconnect", "mylink", "hyundai", "maruti", "tata", "kia", "toyota", "honda", "mahindra").any { k -> k in n } } == true) }
        if (head != null) f += "headphones"
        if (car) f += "car"
        val bm = context.getSystemService(BatteryManager::class.java)
        if (bm.isCharging) f += "charging"
        val dnd = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        if (dnd) f += "dnd"
        val inMeeting = events.any { !it.allDay && it.begin <= now && it.end > now }
        val meetingSoon = events.any { !it.allDay && it.begin - now in 0..15 * 60_000L }
        if (inMeeting) f += "meeting"
        if (meetingSoon) f += "meeting-soon"

        val (guess, why) = when {
            car -> "Driving" to "car audio connected"
            dnd -> "Focus" to "Do Not Disturb is on"
            inMeeting -> "Work" to "a meeting is on now"
            (h >= 22 || h < 5) -> "Wind-down" to "it's late"
            head != null && !weekend && (h in 7..9 || h in 17..19) -> "Commute" to "headphones at commute time"
            !weekend && h in 9..17 -> "Work" to "weekday working hours"
            else -> null to null
        }
        val key = overrideKey(h, weekend, f)
        val label = overrides[key]?.let { if (it == "none") null else it } ?: guess
        label?.let { f += "ctx:$it" }
        return ContextSnapshot(f, label, if (overrides.containsKey(key)) "you set this for this time" else why)
    }

    /** Remembers your correction for this time slot and signal mix. */
    fun correct(events: List<Event>, label: String?) {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val weekend = cal.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
        val f = snapshot(events, now).features
        overrides[overrideKey(cal.get(Calendar.HOUR_OF_DAY), weekend, f)] = label ?: "none"
        runCatching { file.writeText(JSONObject(overrides as Map<*, *>).toString()) }
    }

    fun reset() { overrides.clear(); file.delete() }
    fun corrections() = overrides.size

    private fun overrideKey(h: Int, weekend: Boolean, f: Set<String>) =
        "${if (weekend) "we" else "wd"}/${h / 2}/" + listOf("headphones", "car", "charging", "dnd", "meeting").filter { it in f }.joinToString(",")

    @Suppress("unused") private val keepProfile = BluetoothProfile.A2DP
}
