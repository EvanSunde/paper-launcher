package app.atmos

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Optional. Only used to run system actions you map to Home gestures (lock screen, recent apps,
 * screenshot). It listens to no events and reads nothing on screen.
 */
class AtmosAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        @Volatile var instance: AtmosAccessibilityService? = null
        fun run(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
        val enabled get() = instance != null
    }
}
