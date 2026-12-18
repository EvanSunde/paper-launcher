package app.atmos.wallpaper

import android.content.Context
import android.util.Log
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.common.Feature
import com.google.android.gms.common.api.OptionalModuleApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

/**
 * Google's subject-segmentation model is not inside the APK: Play services downloads it on demand.
 * Until it lands, segmentation fails, so Atmos asks for it explicitly, tracks progress, and lets the
 * wallpaper repo re-run the depth pass the moment it is ready (instead of waiting for overnight upkeep).
 */
object DepthModel {
    enum class State(val label: String) {
        Unknown("Checking the depth model…"),
        Downloading("Downloading the depth model from Google Play services…"),
        Ready("Depth model ready"),
        Unavailable("Google Play services can't provide the depth model on this phone"),
    }

    private val _state = MutableStateFlow(State.Unknown)
    val state: StateFlow<State> = _state
    @Volatile private var started = false

    // Same feature as SubjectSegmenter.getOptionalFeatures(). Constructing the detector just
    // to query Play services would start ML Kit initialization in Home. See VisionProcessTest.
    internal val subjectModule = OptionalModuleApi { arrayOf(Feature("mlkit.segmentation.subject", 1L)) }

    /** Returns true when the model can be used now; otherwise starts (or keeps) the download going. */
    suspend fun ensure(context: Context): Boolean {
        if (_state.value == State.Ready) return true
        val client = ModuleInstall.getClient(context.applicationContext)
        return try {
            if (client.areModulesAvailable(subjectModule).await().areModulesAvailable()) {
                _state.value = State.Ready; true
            } else {
                if (!started) {
                    started = true
                    _state.value = State.Downloading
                    val listener = object : InstallStatusListener {
                        override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                            when (update.installState) {
                                ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> { _state.value = State.Ready; client.unregisterListener(this) }
                                ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                                ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> { _state.value = State.Unavailable; started = false; client.unregisterListener(this) }
                                else -> _state.value = State.Downloading
                            }
                        }
                    }
                    val resp = client.installModules(ModuleInstallRequest.newBuilder().addApi(subjectModule).setListener(listener).build()).await()
                    if (resp.areModulesAlreadyInstalled()) { _state.value = State.Ready; client.unregisterListener(listener); return true }
                }
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("AtmosDepth", "module install: ${e.message}")
            started = false
            _state.value = State.Unavailable
            false
        }
    }

    @androidx.annotation.VisibleForTesting fun setReadyForTest() { _state.value = State.Ready }
}
