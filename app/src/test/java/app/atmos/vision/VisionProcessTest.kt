package app.atmos.vision

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SharedMemory
import app.atmos.wallpaper.DepthModel
import com.google.mlkit.common.sdkinternal.OptionalModuleUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VisionProcessTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test fun serviceIsPrivateAndOutsideHome() {
        val info = app.packageManager.getServiceInfo(ComponentName(app, VisionService::class.java), 0)
        assertFalse(info.exported)
        assertEquals(app.packageName + ":vision", info.processName)
    }

    @Test fun moduleCheckMatchesInstalledMlKitDependency() {
        assertEquals(OptionalModuleUtils.FEATURE_SUBJECT_SEGMENTATION, DepthModel.subjectModule.optionalFeatures.single())
    }

    @Test fun sharedOutputHasTheSameFloatLayoutInBothMappings() {
        SharedMemory.create("test-confidence", 12).use { memory ->
            val output = memory.mapReadWrite()
            try {
                output.order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(0f, 0.42f, 1f))
            } finally { SharedMemory.unmap(output) }
            Vision.readOutput(memory) { mask ->
                assertEquals(3, mask.remaining())
                assertEquals(0.42f, mask[1], 0f)
                assertTrue(mask.isReadOnly)
            }
        }
    }

    @Test fun nextPhotoCancelsThePreviousExitTimer() {
        val main = shadowOf(Looper.getMainLooper())
        var exits = 0
        val timer = VisionIdleTimer { exits++ }
        timer.schedule()
        main.idleFor(10, java.util.concurrent.TimeUnit.SECONDS)
        timer.cancel()
        main.idleFor(20, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(0, exits)
        timer.schedule()
        main.idleFor(12, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(1, exits)
    }

    private class Binding(app: Context, val reply: Boolean) : ContextWrapper(app) {
        var unbound = 0
        var bound = 0
        lateinit var connection: ServiceConnection
        override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
            connection = conn
            bound++
            if (reply) {
                val server = Messenger(Handler(Looper.getMainLooper()) { request ->
                    request.replyTo.send(Message.obtain().apply {
                        data = Bundle().apply { putBoolean(Vision.OK, true) }
                    })
                    true
                })
                conn.onServiceConnected(service.component!!, server.binder)
            }
            return true
        }
        override fun unbindService(conn: ServiceConnection) { assertSame(connection, conn); unbound++ }
    }

    private fun start(context: Context) = CoroutineScope(Dispatchers.Main.immediate).async {
        runCatching { Vision.call(context, Vision.SEGMENT, Bundle(), 10_000) }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun replyAndDisconnectReleaseOneBindingEach() {
        val ok = Binding(app, true)
        val first = start(ok)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(first.getCompleted().getOrThrow().getBoolean(Vision.OK))
        assertEquals(1, ok.unbound)
        val lost = Binding(app, false)
        val second = start(lost)
        shadowOf(Looper.getMainLooper()).idle()
        lost.connection.onServiceDisconnected(ComponentName(app, VisionService::class.java))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(second.getCompleted().exceptionOrNull() is IOException)
        assertEquals(1, lost.unbound)
    }

    @Test fun changingPhotoUnbindsEvenBeforeServiceConnects() {
        val context = Binding(app, false)
        val pending = start(context)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, context.bound)
        pending.cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, context.unbound)
    }
}
