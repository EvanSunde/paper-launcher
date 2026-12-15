package app.atmos.core.haptics

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Haptics routed through the View system, so they follow the user's system haptic settings
 * and degrade cleanly on simpler vibration motors like the Realme 9's.
 */
class Haptics(private val view: View) {
    /** One crossing during a glide: dock icon, scrubber letter, menu item. */
    fun tick() {
        val c = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(c)
    }

    /** Committing a choice: launch, select. */
    fun confirm() {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    /** A long-press that opens a menu. */
    fun longPress() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** Crossing a threshold, such as the drawer passing its open point. */
    fun threshold() {
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
    }
}
