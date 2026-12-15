package app.atmos.data

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.provider.Telephony
import android.view.View
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

@Immutable
data class AppEntry(
    /** Stable id: component plus user, so work-profile copies are distinct apps. */
    val key: String,
    val label: String,
    val packageName: String,
    val component: ComponentName,
    val user: UserHandle,
    val isWork: Boolean,
    val firstInstallTime: Long,
    val category: AppCategory = AppCategory.Other,
) {
    /** First letter used by the A-Z scrubber; digits and symbols group under '#'. */
    val section: Char get() = label.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: '#'
}

class AppRepository(private val context: Context, private val scope: CoroutineScope) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val infos = HashMap<String, LauncherActivityInfo>()

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    /** All launchable apps, sorted by label for the current locale. */
    val apps: StateFlow<List<AppEntry>> = _apps

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload()
    }

    @androidx.annotation.VisibleForTesting
    fun setForPreview(list: List<AppEntry>) { previewLocked = true; _apps.value = list }
    @Volatile private var previewLocked = false

    /** The main-profile app for a package, used to map usage history onto apps. */
    fun keyForPackage(pkg: String): String? = _apps.value.firstOrNull { it.packageName == pkg && !it.isWork }?.key

    fun info(key: String): LauncherActivityInfo? = synchronized(infos) { infos[key] }

    fun reload() {
        scope.launch(Dispatchers.IO) {
            val collator = Collator.getInstance(Locale.getDefault())
            val me = Process.myUserHandle()
            val fresh = HashMap<String, LauncherActivityInfo>()
            val list = userManager.userProfiles.flatMap { user ->
                runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList()).mapNotNull { info ->
                    if (info.componentName.packageName == context.packageName) return@mapNotNull null
                    val key = "${info.componentName.flattenToShortString()}#${user.hashCode()}"
                    fresh[key] = info
                    AppEntry(
                        key = key,
                        label = info.label.toString().trim(),
                        packageName = info.componentName.packageName,
                        component = info.componentName,
                        user = user,
                        isWork = user != me,
                        firstInstallTime = runCatching { info.firstInstallTime }.getOrDefault(0L),
                        category = AppCategory.of(info.applicationInfo, info.label.toString(), info.componentName.packageName),
                    )
                }
            }.sortedWith { a, b -> collator.compare(a.label, b.label) }
            synchronized(infos) { infos.clear(); infos.putAll(fresh) }
            shortcutIndex = null
            if (!previewLocked) _apps.value = list
        }
    }

    /** Launches with the system "grow from the icon" animation, starting at [bounds] (window pixels). */
    fun launch(app: AppEntry, view: View, bounds: Rect?) {
        val opts = bounds?.let {
            ActivityOptions.makeScaleUpAnimation(view, it.left, it.top, it.width(), it.height()).toBundle()
        }
        runCatching { launcherApps.startMainActivity(app.component, app.user, bounds, opts) }
    }

    /** Plain launch without an origin view (used by "Ask Atmos"). */
    fun launchPlain(app: AppEntry) {
        runCatching { launcherApps.startMainActivity(app.component, app.user, null, null) }
    }

    fun openAppInfo(app: AppEntry, bounds: Rect?) {
        runCatching { launcherApps.startAppDetailsActivity(app.component, app.user, bounds, null) }
    }

    fun uninstall(app: AppEntry) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** App shortcuts ("New message", "Scan") are only available while Atmos is the default home app. */
    @Volatile private var shortcutIndex: List<Pair<AppEntry, ShortcutInfo>>? = null

    /**
     * Every app's shortcuts ("New tab", "Scan QR", "Message Mom"...), so search finds actions inside apps.
     * Built in the background the first time the drawer opens and after any install or update.
     */
    fun shortcutIndex(): List<Pair<AppEntry, ShortcutInfo>> {
        shortcutIndex?.let { return it }
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val built = _apps.value.flatMap { app -> runCatching { shortcuts(app, max = 8) }.getOrDefault(emptyList()).map { app to it } }
        shortcutIndex = built
        return built
    }

    /** The index if it's already built (search never waits for it). */
    fun cachedShortcuts(): List<Pair<AppEntry, ShortcutInfo>> = shortcutIndex ?: emptyList()

    fun shortcuts(app: AppEntry, max: Int = 4): List<ShortcutInfo> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val q = LauncherApps.ShortcutQuery()
            .setPackage(app.packageName)
            .setActivity(app.component)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        return runCatching { launcherApps.getShortcuts(q, app.user) }.getOrNull().orEmpty()
            .filter { it.isEnabled }
            .sortedBy { it.rank }
            .take(max)
    }

    fun startShortcut(s: ShortcutInfo, bounds: Rect?) {
        runCatching { launcherApps.startShortcut(s, bounds, null) }
    }

    /**
     * Apps a new user most likely needs on day one, before Atmos has learned anything:
     * phone, messages, browser, camera.
     */
    fun coldStartPackages(): List<String> {
        val pm = context.packageManager
        fun resolve(i: Intent) = runCatching { pm.resolveActivity(i, 0)?.activityInfo?.packageName }.getOrNull()
            ?.takeIf { it != "android" }
        return listOfNotNull(
            resolve(Intent(Intent.ACTION_DIAL)),
            runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull(),
            resolve(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
            resolve(Intent("android.media.action.STILL_IMAGE_CAMERA")),
            resolve(Intent(Settings.ACTION_SETTINGS)),
        ).distinct()
    }
}
