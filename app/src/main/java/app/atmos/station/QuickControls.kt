package app.atmos.station

import android.content.Intent
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings

/** The first four entries in a user's order are always within reach. */
internal const val FAVORITE_COUNT = 4

enum class QuickControl(val label: String, private val action: String? = null) {
    Torch("Torch"),
    Timer("Timer"),
    Calculator("Calculator"),
    Camera("Camera", MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
    Alarm("Alarms", AlarmClock.ACTION_SHOW_ALARMS),
    Calendar("Calendar"),
    Display("Display", Settings.ACTION_DISPLAY_SETTINGS),
    Storage("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
    Cast("Cast", Settings.ACTION_CAST_SETTINGS),
    Location("Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS),
    Quiet("Do not disturb", "android.settings.ZEN_MODE_SETTINGS"),
    Saver("Saver", Settings.ACTION_BATTERY_SAVER_SETTINGS),
    Apps("Apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
    Airplane("Airplane", Settings.ACTION_AIRPLANE_MODE_SETTINGS),
    Data("Data", Settings.ACTION_DATA_USAGE_SETTINGS),
    Hotspot("Hotspot", "android.settings.TETHER_SETTINGS");

    internal fun intent(): Intent? = when (this) {
        Calendar -> Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
            .appendPath(System.currentTimeMillis().toString()).build())
        else -> action?.let { Intent(it) }
    }
}

internal fun restoreControls(names: List<String>): List<QuickControl> =
    (names.mapNotNull { name -> QuickControl.entries.find { it.name == name } } + QuickControl.entries).distinct()

internal fun List<QuickControl>.replaceFavorite(slot: Int, choice: QuickControl): List<QuickControl> {
    val old = indexOf(choice)
    if (slot !in 0 until FAVORITE_COUNT || slot !in indices || old < 0 || old == slot) return this
    return toMutableList().apply { this[old] = this[slot]; this[slot] = choice }
}

internal fun timerIntent(minutes: Int?): Intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
    if (minutes != null) {
        require(minutes in 1..1440)
        putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    }
}
