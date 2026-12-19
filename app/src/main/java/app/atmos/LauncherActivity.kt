package app.atmos

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.PermissionController
import app.atmos.station.HealthSource
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.Toast
import app.atmos.search.TypedCommand
import app.atmos.search.TypedCommandParser
import app.atmos.ui.drawer.commandIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.atmos.ui.LauncherController
import app.atmos.ui.LauncherRoot
import kotlinx.coroutines.launch

private const val REQ_CONFIGURE = 4121

class LauncherActivity : ComponentActivity() {
    private lateinit var controller: LauncherController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        requestTopRefreshRate()
        controller = LauncherController(this)
        openClockStudio(intent)
        val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let { atmos.wallpapers.addFolder(it) } }
        val photoPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris -> if (uris.isNotEmpty()) atmos.wallpapers.addImages(uris) }
        controller.pickFolder = { runCatching { folderPicker.launch(null) } }
        controller.pickImages = { runCatching { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }

        // The system picker grants access only to the number the user selects. No contacts permission.
        val phonePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val uri = result.data?.data
                if (uri?.scheme == "content") lifecycleScope.launch {
                    val dial = withContext(Dispatchers.IO) {
                        runCatching {
                            contentResolver.query(uri, arrayOf(Phone.NUMBER), null, null, null)?.use {
                                if (it.moveToFirst()) TypedCommandParser.parse("dial ${it.getString(0)}") as? TypedCommand.Dial else null
                            }
                        }.getOrNull()
                    }
                    val started = dial?.let(::commandIntent)?.let { runCatching { startActivity(it) }.isSuccess } ?: false
                    if (!started) Toast.makeText(this@LauncherActivity, "Couldn't open that number in the dialer.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        controller.pickPhoneContact = {
            runCatching { phonePicker.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) }
                .onFailure { Toast.makeText(this, "No contacts picker is available.", Toast.LENGTH_SHORT).show() }
        }
        val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { controller.refreshEvents() }
        controller.requestPermission = { p -> runCatching { permission.launch(p) } }
        val health = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { }
        controller.requestHealth = {
            if (HealthSource.available(this)) runCatching { health.launch(HealthSource.permissions) }
            else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata"))) }
        }
        val bind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val id = pendingWidget
            if (r.resultCode == RESULT_OK && id != 0) configureOrAdd(id) else if (id != 0) atmos.widgets.host.deleteAppWidgetId(id)
        }
        controller.bindWidget = { code, info ->
            if (code >= 0) configureOrAdd(code)
            else {
                pendingWidget = -code - 1
                runCatching {
                    bind.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidget).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider))
                }
            }
        }
        setContent { LauncherRoot(controller) }

        // Status bar icons follow the wallpaper: dark icons on bright wallpapers.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                atmos.palette.palette.collect { p ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = p.isLight
                        isAppearanceLightNavigationBars = p.isLight
                    }
                }
            }
        }
    }

    private var pendingWidget = 0

    /** A widget that needs setting up opens its own configuration screen first. */
    private fun configureOrAdd(id: Int) {
        val info = atmos.widgets.info(id)
        if (info?.configure != null) {
            pendingWidget = id
            runCatching { atmos.widgets.host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIGURE, null) }
                .onFailure { atmos.widgets.add(id, controller.pickerStack) }
        } else atmos.widgets.add(id, controller.pickerStack)
    }

    @Deprecated("Widget configuration still reports through onActivityResult.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE) {
            if (resultCode == RESULT_OK) atmos.widgets.add(pendingWidget, controller.pickerStack) else atmos.widgets.host.deleteAppWidgetId(pendingWidget)
            pendingWidget = 0
        }
    }

    override fun onStart() {
        super.onStart()
        atmos.status.start()
        runCatching { atmos.widgets.host.startListening() }
    }

    override fun onResume() {
        super.onResume()
        atmos.wallpapers.spatial.batterySaverChanged()
        controller.onResume()
    }

    override fun onStop() {
        super.onStop()
        atmos.status.stop()
        runCatching { atmos.widgets.host.stopListening() }
        controller.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home: close whatever is open, like every launcher.
        if (!openClockStudio(intent) && intent.hasCategory(Intent.CATEGORY_HOME)) controller.onHomeIntent()
    }

    private fun openClockStudio(intent: Intent): Boolean {
        val key = "app.atmos.EDIT_CLOCK"
        if (!intent.getBooleanExtra(key, false)) return false
        intent.removeExtra(key)
        controller.clockEditRequested = true
        return true
    }

    /**
     * Realme UI (and some other skins) run third-party apps at 60 Hz unless the window asks for more.
     * Ask for the fastest mode at the current resolution, so scrolling and springs run at 90/120 Hz.
     */
    private fun requestTopRefreshRate() {
        val d = display ?: return
        val cur = d.mode
        val best = d.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId; preferredRefreshRate = best.refreshRate }
    }
}
