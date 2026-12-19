package app.atmos.settings

import android.Manifest
import android.app.AlarmManager
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Everything Paper can be allowed to use, in one place: what each permission or access unlocks, whether
 * it is on, and one button that asks for it (or opens the exact system screen when Android requires that).
 */
internal enum class AccessKind { Runtime, Special, Role }

internal class Access(
    val id: String,
    val title: String,
    /** What turning it on gives you, in plain words. */
    val unlocks: String,
    val kind: AccessKind,
    val essential: Boolean = false,
    /** Runtime permissions to request (for [AccessKind.Runtime]). */
    val permissions: List<String> = emptyList(),
    val granted: (Context) -> Boolean,
    /** The system screen for special accesses (and the fallback when a runtime permission is blocked). */
    val settings: (Context) -> Intent = ::appDetails,
)

private fun appDetails(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

internal object PermissionCatalog {
    val all: List<Access> = listOf(
        Access("home", "Home app", "Paper opens when you press Home, and gestures and the depth reveal work everywhere.",
            AccessKind.Role, essential = true,
            granted = { it.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME) },
            settings = { Intent(Settings.ACTION_HOME_SETTINGS) }),
        Access("notifications", "Notification access", "The glance line, Needs you, media controls, codes, deliveries and calls, and swipe-to-clear.",
            AccessKind.Special, essential = true,
            granted = { c ->
                val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: ""
                flat.contains(ComponentName(c, app.atmos.notify.AtmosNotificationListener::class.java).flattenToString())
            },
            settings = { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }),
        Access("usage", "Usage access", "Predictions learn from your app history from day one, not only from launches in Paper.",
            AccessKind.Special,
            granted = { app.atmos.data.UsageAccess.granted(it) },
            settings = { Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS) }),
        Access("calendar", "Calendar", "Meetings in the glance (countdown, location, link) and your first event in the morning.",
            AccessKind.Runtime, permissions = listOf(Manifest.permission.READ_CALENDAR),
            granted = { has(it, Manifest.permission.READ_CALENDAR) }),
        Access("contacts", "Contacts", "\"Call mom\" and contact results when you search.",
            AccessKind.Runtime, permissions = listOf(Manifest.permission.READ_CONTACTS),
            granted = { has(it, Manifest.permission.READ_CONTACTS) }),
        Access("phone", "Phone calls", "Commands like \"call mom\" place the call directly instead of opening the dialer.",
            AccessKind.Runtime, permissions = listOf(Manifest.permission.CALL_PHONE),
            granted = { has(it, Manifest.permission.CALL_PHONE) }),
        Access("photos", "Photos", "Wallpaper folders and playlists from your gallery.",
            AccessKind.Runtime, permissions = listOf(Manifest.permission.READ_MEDIA_IMAGES),
            granted = { has(it, Manifest.permission.READ_MEDIA_IMAGES) || has(it, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) }),
        Access("post", "Notifications from Paper", "Reminders you set in the Station or with \"remind me\".",
            AccessKind.Runtime, permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
            granted = { has(it, Manifest.permission.POST_NOTIFICATIONS) }),
        Access("alarms", "Alarms and reminders", "Reminders arrive on the minute instead of approximately.",
            AccessKind.Special,
            granted = { it.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() },
            settings = { c -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")) }),
        Access("wallpaper", "Atmos live wallpaper", "Your Paper wallpapers on the lock screen too, with the depth reveal when you unlock.",
            AccessKind.Special,
            granted = { c -> WallpaperManager.getInstance(c).wallpaperInfo?.packageName == c.packageName },
            settings = { c ->
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(c, app.atmos.wallpaper.AtmosWallpaperService::class.java))
            }),
        Access("accessibility", "Paper gestures", "Gestures that lock the screen, open recents or take a screenshot.",
            AccessKind.Special,
            granted = { app.atmos.AtmosAccessibilityService.enabled },
            settings = { Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) }),
    )
}

/** The Permissions page. Status refreshes whenever you come back from a system screen. */
@Composable
internal fun PermissionsPage() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val prefs = remember { ctx.getSharedPreferences("permissions_asked", Context.MODE_PRIVATE) }
    var pending by remember { mutableStateOf<Access?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pending?.let { a -> prefs.edit().putBoolean(a.id, true).apply() }
        pending = null; tick++
    }
    val states = remember(tick) { PermissionCatalog.all.associateWith { runCatching { it.granted(ctx) }.getOrDefault(false) } }
    val on = states.count { it.value }

    fun act(a: Access) {
        val blocked = a.kind == AccessKind.Runtime && prefs.getBoolean(a.id, false) &&
            a.permissions.none { p -> (ctx as? android.app.Activity)?.shouldShowRequestPermissionRationale(p) == true }
        if (a.kind == AccessKind.Runtime && !blocked) {
            pending = a
            runCatching { request.launch(a.permissions.toTypedArray()) }
        } else {
            runCatching { ctx.startActivity(a.settings(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { runCatching { ctx.startActivity(appDetails(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        }
    }

    SettingsSection("Permissions", "$on of ${states.size} on. Paper asks only for what a feature needs; everything stays on this phone.") {
        PermissionCatalog.all.filter { it.essential }.forEach { a -> AccessRow(a, states[a] == true) { act(a) } }
    }
    SettingsSection("Optional", "Each one unlocks a feature; nothing breaks without it.") {
        PermissionCatalog.all.filter { !it.essential }.forEach { a -> AccessRow(a, states[a] == true) { act(a) } }
    }
    SettingsSection("Downloads", "Optional on-device models. Each runs only when needed, in a separate process that ends when it's done.") {
        ModelRows()
    }
    LaunchedEffect(Unit) { tick++ }
}

@Composable
private fun AccessRow(a: Access, granted: Boolean, onClick: () -> Unit) {
    RowShell(minHeight = 64.dp) {
        StatusDot(if (granted) Color(0xFF4CAF50) else if (a.essential) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
        Spacer(Modifier.width(12.dp))
        RowText(a.title, a.unlocks, true, Modifier.weight(1f).padding(end = 10.dp))
        if (granted) CardButton("On", tonal = true, enabled = false) {}
        else CardButton(if (a.kind == AccessKind.Runtime) "Allow" else "Open", onClick = onClick)
    }
}

/** Download, progress and delete for each optional model (see [app.atmos.vision.ModelStore]). */
@Composable
internal fun ModelRows() {
    val ctx = LocalContext.current
    val store = remember { (ctx.applicationContext as app.atmos.AtmosApp).models }
    app.atmos.vision.SmartModel.entries.forEach { m ->
        val state by store.state(m).collectAsStateWithLifecycle()
        RowShell(minHeight = 64.dp) {
            val sub = when (val s = state) {
                is app.atmos.vision.ModelStore.State.Downloading -> "Downloading… ${(s.fraction * 100).toInt()}%"
                is app.atmos.vision.ModelStore.State.Failed -> "Couldn't download: ${s.reason}"
                else -> m.blurb
            }
            RowText(m.label, sub, true, Modifier.weight(1f).padding(end = 10.dp))
            when (state) {
                app.atmos.vision.ModelStore.State.Ready -> CardButton("Delete", tonal = true) {
                    store.delete(m)
                    // Stored vectors belong to that model: drop them with it.
                    if (m == app.atmos.vision.SmartModel.Language) (ctx.applicationContext as app.atmos.AtmosApp).semantic.clear()
                    if (m == app.atmos.vision.SmartModel.Vision) (ctx.applicationContext as app.atmos.AtmosApp).sense.clear()
                }
                is app.atmos.vision.ModelStore.State.Downloading -> CardButton("Cancel", tonal = true) { store.cancel(m) }
                else -> CardButton("Get") { store.download(m) }
            }
        }
    }
}
