package app.atmos.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gemini Nano through ML Kit's GenAI Prompt API. Runs fully on the phone, but only where
 * Android's AICore ships the model (recent Pixel, Galaxy and some other flagships). On phones
 * without it (the Realme 9 included) [status] is [Status.Unsupported] and Atmos never asks again.
 */
class OnDeviceAi {
    enum class Status(val label: String) {
        Unknown("Checking…"), Unsupported("Not supported on this phone"), Downloadable("Available to download"),
        Downloading("Downloading the model…"), Ready("Ready, runs on this phone"),
    }

    @Volatile var status: Status = Status.Unknown; private set
    private var model: GenerativeModel? = null

    private fun client(): GenerativeModel = model ?: Generation.getClient().also { model = it }

    suspend fun refresh(): Status = withContext(Dispatchers.IO) {
        status = runCatching {
            when (client().checkStatus()) {
                FeatureStatus.AVAILABLE -> Status.Ready
                FeatureStatus.DOWNLOADABLE -> Status.Downloadable
                FeatureStatus.DOWNLOADING -> Status.Downloading
                else -> Status.Unsupported
            }
        }.getOrDefault(Status.Unsupported)
        status
    }

    /** Starts the system download of Gemini Nano (done by AICore, over Wi-Fi when the system decides). */
    suspend fun download(): Status {
        runCatching {
            client().download().collect { s ->
                status = when (s) {
                    is DownloadStatus.DownloadCompleted -> Status.Ready
                    is DownloadStatus.DownloadFailed -> Status.Downloadable
                    else -> Status.Downloading
                }
            }
        }
        return refresh()
    }

    suspend fun generate(prompt: String): String? {
        if (status != Status.Ready) return null
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(20_000) {
                runCatching { client().generateContent(prompt).candidates.firstOrNull()?.text?.trim() }.getOrNull()
            }
        }
    }
}
