package app.atmos.station

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.Immutable
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.atmos.R
import app.atmos.atmos
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@Immutable
data class Reminder(val id: Long, val text: String, val time: Long?, val done: Boolean = false, val source: String = "you")

/** Reminders and to-dos. Timed ones ring as Atmos notifications; exact times need Android's alarm permission. */
class Reminders(private val context: Context) {
    private val file = File(context.filesDir, "reminders.json")
    private val _items = MutableStateFlow<List<Reminder>>(emptyList())
    val items: StateFlow<List<Reminder>> = _items
    private val alarms = context.getSystemService(AlarmManager::class.java)

    init { load() }

    fun canExact() = alarms.canScheduleExactAlarms()
    fun exactIntent() = Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    fun canNotify() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun add(text: String, time: Long?, source: String = "you"): Reminder {
        val r = Reminder(System.currentTimeMillis(), text.trim(), time, source = source)
        _items.value = (_items.value + r).sortedWith(compareBy<Reminder> { it.done }.thenBy { it.time ?: Long.MAX_VALUE })
        schedule(r); save()
        return r
    }

    /** "call dad 7pm", "pay rent tomorrow", "buy milk" (no time = a to-do). */
    fun addNatural(input: String): Reminder {
        val (text, time) = app.atmos.notify.Extractor.parseReminder(input)
        return add(text, time)
    }

    fun toggle(id: Long) {
        _items.value = _items.value.map { if (it.id == id) it.copy(done = !it.done) else it }
        _items.value.firstOrNull { it.id == id }?.let { if (it.done) cancel(it) else schedule(it) }
        save()
    }

    fun reschedule(id: Long, time: Long) {
        val old = _items.value.firstOrNull { it.id == id && !it.done } ?: return
        val updated = old.copy(time = time)
        cancel(old)
        context.getSystemService(NotificationManager::class.java).cancel(old.id.toInt())
        _items.value = _items.value.map { if (it.id == id) updated else it }
            .sortedWith(compareBy<Reminder> { it.done }.thenBy { it.time ?: Long.MAX_VALUE })
        schedule(updated)
        save()
    }

    fun delete(id: Long) {
        _items.value.firstOrNull { it.id == id }?.let { cancel(it) }
        _items.value = _items.value.filter { it.id != id }; save()
    }

    fun clearDone() { _items.value = _items.value.filter { !it.done }; save() }

    fun rescheduleAll() = _items.value.filter { !it.done }.forEach { schedule(it) }

    private fun pending(r: Reminder) = PendingIntent.getBroadcast(
        context, r.id.toInt(), Intent(context, ReminderReceiver::class.java).putExtra("id", r.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun schedule(r: Reminder) {
        val t = r.time ?: return
        if (t < System.currentTimeMillis() || r.done) return
        if (canExact()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pending(r))
        else alarms.setWindow(AlarmManager.RTC_WAKEUP, t, 10 * 60_000L, pending(r))
    }

    private fun cancel(r: Reminder) = alarms.cancel(pending(r))

    fun fire(id: Long) {
        val r = _items.value.firstOrNull { it.id == id } ?: return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0, Intent(context, app.atmos.LauncherActivity::class.java).addCategory(Intent.CATEGORY_HOME), PendingIntent.FLAG_IMMUTABLE)
        val done = PendingIntent.getBroadcast(context, r.id.toInt() + 1, Intent(context, ReminderReceiver::class.java).putExtra("id", r.id).putExtra("done", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (!canNotify()) return
        nm.notify(
            r.id.toInt(),
            NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(r.text).setContentText("Reminder from Paper").setContentIntent(open).setAutoCancel(true)
                .addAction(0, "Done", done).setCategory(NotificationCompat.CATEGORY_REMINDER).build(),
        )
    }

    private fun save() = runCatching {
        file.writeText(JSONArray(_items.value.map { JSONObject().put("id", it.id).put("t", it.text).put("time", it.time ?: 0L).put("d", it.done).put("s", it.source) }).toString())
    }

    private fun load() = runCatching {
        if (!file.exists()) return@runCatching
        val a = JSONArray(file.readText())
        _items.value = (0 until a.length()).map { a.getJSONObject(it) }.map { Reminder(it.getLong("id"), it.getString("t"), it.optLong("time").takeIf { t -> t > 0 }, it.optBoolean("d"), it.optString("s", "you")) }
    }

    companion object { const val CHANNEL = "reminders" }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val reminders = c.atmos.reminders
        when {
            i.action == Intent.ACTION_BOOT_COMPLETED -> reminders.rescheduleAll()
            i.getBooleanExtra("done", false) -> {
                val id = i.getLongExtra("id", 0)
                reminders.toggle(id)
                c.getSystemService(NotificationManager::class.java).cancel(id.toInt())
            }
            else -> reminders.fire(i.getLongExtra("id", 0))
        }
    }
}
