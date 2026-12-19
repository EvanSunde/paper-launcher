package app.atmos.data

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Date

enum class ChipKind { Battery, Charging, Network, Airplane, Dnd, Ringer, Headphones, Alarm, Needs, Media, Code, Live, Event, Context }

@Immutable
data class StatusChip(val kind: ChipKind, val label: String, val warning: Boolean = false, val value: String? = null)

@Immutable
data class GlanceState(
    /** The single most relevant line under the date, or null for the calm default. */
    val line: String? = null,
    val lineKind: ChipKind? = null,
    /** Chips appear only when something is unusual or relevant. */
    val chips: List<StatusChip> = emptyList(),
    /** Stable identity of what the line shows (for hysteresis and expand-in-place). */
    val id: String? = null,
    val surface: GlanceKind? = null,
    /** What the line expands into when tapped: a little more, and 1-3 actions. */
    val detail: GlanceDetail? = null,
    /** Urgent and actionable: Home may open the detail by itself, once. */
    val prominent: Boolean = false,
    /** Device facts behind the chips, read by the glance ranker. */
    val device: DeviceFacts = DeviceFacts(),
    /** What must change for a swiped-away item to come back (see GlanceDismissals). */
    val signature: String? = null,
    /** An event's start, for its snooze ("until 10 minutes before"). */
    val startsAt: Long? = null,
    /** The notification behind the item, if any (a swipe may also clear it). */
    val notificationKey: String? = null,
    /** The app the item is about, for learning. */
    val pkg: String? = null,
)

/**
 * Phase-1 glance engine: device state only (battery, alarm, network, sound, headphones).
 * It listens only while Home is on screen; nothing runs in the background.
 * Phase 3-4 add calendar, media and notification-derived items on the same priority ladder.
 */
class StatusMonitor(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)

    private val _state = MutableStateFlow(GlanceState())
    val state: StateFlow<GlanceState> = _state

    private var started = false
    private var lastBattery: Intent? = null
    private var online = true

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BATTERY_CHANGED) lastBattery = i
            refresh()
        }
    }
    private val audioCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
    }
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED); main.post { refresh() }
        }
        override fun onLost(network: Network) { online = false; main.post { refresh() } }
        override fun onUnavailable() { online = false; main.post { refresh() } }
    }

    @androidx.annotation.VisibleForTesting
    fun setForPreview(s: GlanceState) { _state.value = s }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        lastBattery = ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        audio.registerAudioDeviceCallback(audioCallback, main)
        online = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        runCatching { connectivity.registerDefaultNetworkCallback(netCallback) }
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { context.unregisterReceiver(receiver) }
        audio.unregisterAudioDeviceCallback(audioCallback)
        runCatching { connectivity.unregisterNetworkCallback(netCallback) }
    }

    fun refresh() {
        val chips = mutableListOf<StatusChip>()
        var line: String? = null
        var lineKind: ChipKind? = null
        val now = System.currentTimeMillis()
        var facts = DeviceFacts(powerSave = runCatching { context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode }.getOrDefault(false))

        // Imminent: an alarm within the next 12 hours, with the sleep time it leaves.
        alarms.nextAlarmClock?.let { next ->
            val delta = next.triggerTime - System.currentTimeMillis()
            if (delta in 1..12 * 3_600_000L) facts = facts.copy(alarmAt = next.triggerTime)
            if (delta in 1..12 * 3_600_000L) {
                val time = DateFormat.getTimeFormat(context).format(Date(next.triggerTime))
                line = "Alarm $time · in ${duration(delta)}"
                lineKind = ChipKind.Alarm
            }
        }

        lastBattery?.let { b ->
            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) level * 100 / scale else -1
            val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged && pluggedSince == 0L) pluggedSince = now
            if (!plugged) pluggedSince = 0L
            // The estimate wobbles on every battery broadcast (every few seconds while charging); rounding
            // it to 5 minutes keeps Home from recomposing for changes nobody would notice.
            val toFull = if (plugged) battery.computeChargeTimeRemaining().let { if (it > 0) ((it + 150_000) / 300_000) * 300_000 else it } else -1L
            facts = facts.copy(batteryPct = pct, plugged = plugged, pluggedSince = pluggedSince, chargeLeftMs = toFull)
            if (pct >= 0 && plugged) {
                val label = if (pct >= 100) "Charged" else if (toFull > 0) "$pct% · ${duration(toFull)} to full" else "$pct% · charging"
                chips += StatusChip(ChipKind.Charging, label)
            } else if (pct in 0..20) {
                chips += StatusChip(ChipKind.Battery, "$pct% battery", warning = true)
            }
        }

        val airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        if (airplane) chips += StatusChip(ChipKind.Airplane, "Airplane mode")
        else if (!online) chips += StatusChip(ChipKind.Network, "No internet", warning = true)

        val headphones = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type in setOf(
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
            )
        }
        if (headphones != null && headphonesSince == 0L) headphonesSince = now
        if (headphones == null) headphonesSince = 0L
        headphones?.let {
            val name = it.productName?.toString()?.takeIf { n -> n.isNotBlank() && n.length < 24 } ?: "Headphones"
            facts = facts.copy(headphones = name, headphonesSince = headphonesSince)
            chips += StatusChip(ChipKind.Headphones, name)
        }

        if (notifications.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL) {
            chips += StatusChip(ChipKind.Dnd, "Do Not Disturb")
        } else when (audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> chips += StatusChip(ChipKind.Ringer, "Silent")
            AudioManager.RINGER_MODE_VIBRATE -> chips += StatusChip(ChipKind.Ringer, "Vibrate")
        }

        _state.value = GlanceState(line, lineKind, chips, device = facts)
    }
    private var pluggedSince = 0L
    private var headphonesSince = 0L

    /** What tapping a chip opens: Android's own quick panels wherever one exists. */
    fun intentFor(kind: ChipKind): Intent? = when (kind) {
        ChipKind.Battery, ChipKind.Charging -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
        ChipKind.Network -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        ChipKind.Airplane -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
        ChipKind.Dnd -> Intent("android.settings.ZEN_MODE_SETTINGS")
        ChipKind.Ringer -> Intent(Settings.Panel.ACTION_VOLUME)
        ChipKind.Headphones -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        else -> null
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openAlarm() {
        runCatching { alarms.nextAlarmClock?.showIntent?.send() }
    }

    private fun duration(ms: Long): String {
        val totalMin = (ms / 60_000).coerceAtLeast(1)
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "${m}m"
            m == 0L -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }
}
