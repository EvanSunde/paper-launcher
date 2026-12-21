package app.atmos.station

import android.Manifest
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.CalendarContract
import android.provider.MediaStore
import android.telephony.TelephonyManager
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import app.atmos.data.UsageAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar

// ---- Calendar -------------------------------------------------------------------------------------

@Immutable
data class Event(
    val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean,
    val location: String?, val joinUrl: String?, val color: Int,
)

object CalendarSource {
    private val meeting = Regex("""https?://(?:[\w-]+\.)?(?:meet\.google\.com|zoom\.us|teams\.microsoft\.com|teams\.live\.com|webex\.com|whereby\.com)/\S+""", RegexOption.IGNORE_CASE)

    fun granted(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Today's remaining events plus tomorrow morning's, earliest first. */
    suspend fun upcoming(c: Context, hours: Int = 30): List<Event> = withContext(Dispatchers.IO) {
        if (!granted(c)) return@withContext emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 3_600_000L); ContentUris.appendId(it, now + hours * 3_600_000L)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.DISPLAY_COLOR,
        )
        runCatching {
            c.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { cur ->
                buildList {
                    while (cur.moveToNext()) {
                        val end = cur.getLong(3)
                        if (end < now) continue
                        val loc = cur.getString(5)?.takeIf { it.isNotBlank() }
                        val desc = cur.getString(6).orEmpty()
                        val join = meeting.find("$loc $desc")?.value
                        add(Event(cur.getLong(0), cur.getString(1) ?: "(No title)", cur.getLong(2), end, cur.getInt(4) == 1, loc?.takeIf { join == null || !it.contains(join) }, join, cur.getInt(7)))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    fun openIntent(e: Event): Intent = Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun joinIntent(e: Event): Intent? = e.joinUrl?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    fun directionsIntent(e: Event): Intent? = e.location?.let { Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(it))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}

// ---- Screen time ----------------------------------------------------------------------------------

@Immutable
data class ScreenTime(val todayMs: Long, val averageMs: Long, val pickups: Int, val top: List<Pair<String, Long>>)

object ScreenTimeSource {
    suspend fun today(c: Context): ScreenTime? = withContext(Dispatchers.IO) {
        if (!UsageAccess.granted(c)) return@withContext null
        val usm = c.getSystemService(UsageStatsManager::class.java)
        val midnight = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(midnight, now)
        val e = UsageEvents.Event()
        val open = HashMap<String, Long>(); val total = HashMap<String, Long>()
        var pickups = 0
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> open[e.packageName] = e.timeStamp
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> open.remove(e.packageName)?.let { s -> total[e.packageName] = (total[e.packageName] ?: 0) + (e.timeStamp - s) }
                UsageEvents.Event.KEYGUARD_HIDDEN -> pickups++
            }
        }
        open.forEach { (p, s) -> total[p] = (total[p] ?: 0) + (now - s) }
        total.remove(c.packageName)
        val week = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, midnight - 7 * 86_400_000L, midnight)
        val avg = week.filter { it.packageName != c.packageName }.sumOf { it.totalTimeInForeground } / 7
        val pm = c.packageManager
        val top = total.entries.sortedByDescending { it.value }.take(3).map { (p, t) ->
            (runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)) to t
        }
        ScreenTime(total.values.sum(), avg, pickups, top)
    }
}

// ---- Device ---------------------------------------------------------------------------------------

@Immutable
data class DeviceState(
    val battery: Int, val charging: Boolean, val tempC: Float, val minutesLeft: Int?, val minutesToFull: Int?,
    val network: String, val signal: Int?, val dataTodayMb: Long?, val storageFreeGb: Float, val storageTotalGb: Float, val torchOn: Boolean,
)

/** Battery, network, storage and torch, read on demand only while the Station is open. */
class DeviceSource(private val c: Context) {
    private val samples = ArrayDeque<Pair<Long, Int>>()
    private val torch = kotlinx.coroutines.flow.MutableStateFlow(false)
    val torchOn: kotlinx.coroutines.flow.StateFlow<Boolean> = torch
    private var torchId: String? = null
    private val camera = c.getSystemService(CameraManager::class.java)
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (torchId == null && (enabled || id == "0")) torchId = id
            if (id == torchId) torch.value = enabled
        }
        override fun onTorchModeUnavailable(id: String) {
            if (id == torchId) torch.value = false
        }
    }

    init { runCatching { camera.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper())) } }

    suspend fun read(): DeviceState = withContext(Dispatchers.IO) {
        val b = ContextCompat.registerReceiver(c, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0
        val scale = (b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
        val pct = level * 100 / scale
        val charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val bm = c.getSystemService(BatteryManager::class.java)
        val now = System.currentTimeMillis()
        if (!charging) { samples.addLast(now to pct); while (samples.size > 24 || (samples.isNotEmpty() && now - samples.first().first > 6 * 3_600_000L)) samples.removeFirst() } else samples.clear()
        // Time left from your own recent drain rate, not a generic estimate.
        val left = samples.takeIf { it.size >= 2 }?.let { s ->
            val dPct = s.first().second - s.last().second; val dH = (s.last().first - s.first().first) / 3_600_000f
            if (dPct > 0 && dH > 0.25f) ((pct / (dPct / dH)) * 60).toInt() else null
        }
        val toFull = if (charging) bm.computeChargeTimeRemaining().takeIf { it > 0 }?.let { (it / 60_000).toInt() } else null
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val network = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
            else -> "Connected"
        }
        val signal = runCatching { c.getSystemService(TelephonyManager::class.java).signalStrength?.level }.getOrNull()
        val data = if (UsageAccess.granted(c)) runCatching {
            val midnight = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis
            val bucket = c.getSystemService(NetworkStatsManager::class.java).querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, midnight, now)
            (bucket.rxBytes + bucket.txBytes) / 1_048_576L
        }.getOrNull() else null
        val st = StatFs(Environment.getDataDirectory().path)
        DeviceState(pct, charging, temp, left, toFull, network, signal, data, st.availableBytes / 1e9f, st.totalBytes / 1e9f, torch.value)
    }

    fun toggleTorch(): Boolean = runCatching {
        val id = torchId ?: camera.cameraIdList.firstOrNull {
            camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false
        torchId = id
        camera.setTorchMode(id, !torch.value)
        true
    }.getOrDefault(false)

}

// ---- Captures -------------------------------------------------------------------------------------

@Immutable
data class Capture(val uri: Uri, val name: String, val time: Long)

object CaptureSource {
    fun permission() = Manifest.permission.READ_MEDIA_IMAGES
    fun granted(c: Context) = ContextCompat.checkSelfPermission(c, permission()) == PackageManager.PERMISSION_GRANTED ||
        (android.os.Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(c, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED)

    /** The newest screenshot from the last two hours. */
    suspend fun latest(c: Context): Capture? = withContext(Dispatchers.IO) {
        if (!granted(c)) return@withContext null
        val since = (System.currentTimeMillis() - 2 * 3_600_000L) / 1000
        runCatching {
            c.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH),
                "${MediaStore.Images.Media.DATE_ADDED} > ? AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf(since.toString(), "%Screenshot%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cur ->
                if (!cur.moveToFirst()) null
                else Capture(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cur.getLong(0)), cur.getString(1) ?: "Screenshot", cur.getLong(2) * 1000)
            }
        }.getOrNull()
    }
}

// ---- Weather (opt-in, the only network use besides cloud AI) ---------------------------------------

@Immutable
data class Weather(val place: String, val tempC: Float, val code: Int, val hourly: List<Pair<Int, Float>>, val fetched: Long) {
    val summary: String get() = describe(code)

    companion object {
        fun describe(code: Int) = when (code) {
            0 -> "Clear"; 1, 2 -> "Partly cloudy"; 3 -> "Overcast"; 45, 48 -> "Fog"
            in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"; in 80..82 -> "Showers"; in 95..99 -> "Thunderstorm"
            else -> "Weather"
        }
    }
}

/** Open-Meteo: free, no key, no account. Fetched at most hourly, only while Home or the Station is open. */
class WeatherSource(private val c: Context) {
    private var cache: Weather? = null
    private var coords: Triple<String, Double, Double>? = null

    suspend fun get(city: String): Weather? = withContext(Dispatchers.IO) {
        if (city.isBlank()) return@withContext null
        cache?.let { if (System.currentTimeMillis() - it.fetched < 3_600_000L && it.place.equals(coords?.first, true)) return@withContext it }
        runCatching {
            val place = coords?.takeIf { it.first.equals(city, true) } ?: run {
                val g = JSONObject(http("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(city, "UTF-8")))
                val r = g.getJSONArray("results").getJSONObject(0)
                Triple(city, r.getDouble("latitude"), r.getDouble("longitude")).also { coords = it }
            }
            val f = JSONObject(http("https://api.open-meteo.com/v1/forecast?latitude=${place.second}&longitude=${place.third}&current=temperature_2m,weather_code&hourly=temperature_2m&forecast_hours=6&timezone=auto"))
            val cur = f.getJSONObject("current")
            val temps = f.getJSONObject("hourly").getJSONArray("temperature_2m")
            val times = f.getJSONObject("hourly").getJSONArray("time")
            val hourly = (0 until minOf(6, temps.length())).map { i -> times.getString(i).substringAfter('T').take(2).toInt() to temps.getDouble(i).toFloat() }
            Weather(city, cur.getDouble("temperature_2m").toFloat(), cur.getInt("weather_code"), hourly, System.currentTimeMillis()).also { cache = it }
        }.getOrNull() ?: cache
    }

    private fun http(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "Paper-Launcher")
        return conn.inputStream.bufferedReader().use { it.readText() }.also { conn.disconnect() }
    }
}
