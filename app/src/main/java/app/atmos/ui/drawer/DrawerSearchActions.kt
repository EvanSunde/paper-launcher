package app.atmos.ui.drawer

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.widget.Toast
import app.atmos.atmos
import app.atmos.data.AppEntry
import app.atmos.search.SearchEngine
import app.atmos.search.SearchResult
import app.atmos.search.TypedCommand
import app.atmos.ui.LauncherController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date

/** A primary result is deliberately narrower than the set of tappable cards. */
internal data class DrawerSearchSnapshot(val query: String, val results: List<SearchResult>) {
    fun enterTarget(currentQuery: String): SearchResult? {
        if (currentQuery != query || commandHint(query) != null) return null
        return when (val first = results.firstOrNull()) {
            is SearchResult.App, is SearchResult.Calc -> first
            else -> null
        }
    }
}

internal fun commandHint(query: String): String? {
    val q = query.trim().lowercase(java.util.Locale.ROOT)
    return when {
        q.startsWith("timer ") || q.startsWith("set timer ") || q.startsWith("set a timer ") -> "Try ‘timer 10 minutes’."
        q.startsWith("alarm ") || q.startsWith("set alarm ") || q.startsWith("set an alarm ") -> "Try ‘alarm 7:30 am’. For a date, use the Clock app."
        q.startsWith("call ") || q.startsWith("dial ") -> "Enter a phone number or a contact name."
        q.startsWith("remind me ") || q.startsWith("reminder ") -> "Try ‘remind me to stretch in 20 minutes’."
        else -> null
    }
}

internal data class CommandCard(val title: String, val detail: String, val canRun: Boolean = true)

internal fun describeCommand(command: TypedCommand, apps: List<AppEntry>, flashlightPresent: Boolean): CommandCard =
    when (command) {
        is TypedCommand.Timer -> {
            val duration = listOf(
                command.seconds / 3600 to "h",
                command.seconds / 60 % 60 to "m",
                command.seconds % 60 to "s",
            ).filter { it.first != 0 }.joinToString(" ") { (value, unit) -> "$value$unit" }
            CommandCard("Start a $duration timer", command.label ?: "Clock · Tap to start")
        }
        is TypedCommand.Alarm -> CommandCard("Set an alarm for %02d:%02d".format(command.hour, command.minute),
            "Review in Clock")
        is TypedCommand.Dial -> CommandCard("Dial ${command.number}", "Opens the phone app without placing the call")
        is TypedCommand.PickContact -> CommandCard("Choose ${command.label} in Contacts", "You pick the number. Paper opens the dialer without calling.")
        is TypedCommand.Open -> when (val matches = SearchEngine.exactOpenMatches(command.appQuery, apps)) {
            emptyList<AppEntry>() -> CommandCard("No exact app match", "Type the app's full name.", false)
            else -> if (matches.size == 1) CommandCard("Open ${matches[0].label}", "Installed app")
            else CommandCard("More than one app matches", "Choose the app below.", false)
        }
        is TypedCommand.Flashlight -> if (flashlightPresent) {
            CommandCard("Turn flashlight ${if (command.enabled) "on" else "off"}", "Tap to change")
        } else CommandCard("No flashlight available", "Use the flashlight tile if your device has one.", false)
        is TypedCommand.Reminder -> CommandCard("Add reminder: ${command.text}", if (command.delaySeconds == null && !command.tomorrow) {
            "Station · No due time"
        } else {
            val due = reminderDue(command, System.currentTimeMillis()) ?: error("Unsupported reminder duration")
            "Station · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(due))}"
        })
    }

internal fun reminderDue(command: TypedCommand.Reminder, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? =
    if (command.tomorrow) Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        .atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    else command.delaySeconds?.let { seconds -> Math.addExact(now, Math.multiplyExact(seconds, 1000L)) }

/** Explicit command-card intents. Alarms are reviewed in Clock; calls are never placed here. */
internal fun commandIntent(command: TypedCommand): Intent? = when (command) {
    is TypedCommand.Timer -> Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, command.seconds)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        .also { i -> command.label?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
    is TypedCommand.Alarm -> Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, command.hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, command.minute)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        .also { i -> command.label?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) } }
    is TypedCommand.Dial -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", command.number, null))
    else -> null
}

internal fun runTypedCommand(ctx: Context, controller: LauncherController, command: TypedCommand, apps: List<AppEntry>) {
    commandIntent(command)?.let { intent ->
        val started = runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!started) Toast.makeText(ctx, "No installed app can handle this command.", Toast.LENGTH_SHORT).show()
        return
    }
    when (command) {
        is TypedCommand.PickContact -> controller.pickPhoneContact()
        is TypedCommand.Open -> SearchEngine.exactOpenMatches(command.appQuery, apps).singleOrNull()?.let { controller.launch(it, null) }
        is TypedCommand.Reminder -> {
            val result = runCatching { ctx.atmos.reminders.add(command.text, reminderDue(command, System.currentTimeMillis()), source = "search") }
            if (result.isSuccess) {
                controller.query = ""
                controller.haptics.confirm()
            }
            val message = when {
                result.isFailure -> "Couldn't add this reminder."
                (command.delaySeconds != null || command.tomorrow) && !ctx.atmos.reminders.canNotify() ->
                    "Saved in Station. Notifications are off."
                else -> "Reminder added to Station"
            }
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
        }
        is TypedCommand.Flashlight -> controller.launchUi {
            val changed = withContext(Dispatchers.IO) {
                runCatching {
                    if (!ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) return@runCatching false
                    val camera = ctx.getSystemService(CameraManager::class.java) ?: return@runCatching false
                    val id = camera.cameraIdList.firstOrNull { id ->
                        val chars = camera.getCameraCharacteristics(id)
                        chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                            chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    } ?: return@runCatching false
                    camera.setTorchMode(id, command.enabled)
                    true
                }.getOrDefault(false)
            }
            if (changed) controller.haptics.confirm()
            Toast.makeText(ctx, if (changed) "Flashlight ${if (command.enabled) "on" else "off"}"
                else "Flashlight unavailable. Try the Quick Settings tile.", Toast.LENGTH_SHORT).show()
        }
        else -> Unit
    }
}
