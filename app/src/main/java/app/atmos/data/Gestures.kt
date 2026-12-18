package app.atmos.data

/** Home gestures you can map. Swipe up (drawer) and swipe left (Station) stay fixed. */
enum class HomeGesture(val label: String) {
    DoubleTap("Double-tap"),
    SwipeDownLeft("Swipe down, left half"),
    SwipeDownRight("Swipe down, right half"),
    TwoFingerDown("Two fingers down"),
    TwoFingerUp("Two fingers up"),
    Pinch("Pinch in"),
    TwoFingerDoubleTap("Two-finger double-tap"),
}

/** What a gesture does. [accessibility] actions need the optional Atmos accessibility service. */
enum class GestureAction(val label: String, val accessibility: Boolean = false) {
    None("Nothing"),
    Notifications("Notifications"),
    QuickSettings("Quick settings"),
    Drawer("App drawer"),
    Search("Search"),
    Station("Station"),
    NextWallpaper("Next wallpaper"),
    PreviousWallpaper("Previous wallpaper"),
    WallpaperSheet("Wallpapers"),
    EditClock("Edit clock"),
    RegenerateClock("Regenerate clock"),
    Mood("Mood menu"),
    Torch("Flashlight"),
    PlayPause("Play / pause"),
    Camera("Camera"),
    LockScreen("Lock screen", accessibility = true),
    Recents("Recent apps", accessibility = true),
    Screenshot("Screenshot", accessibility = true),
    App("Open an app…"),
    ;

    companion object {
        val defaults = mapOf(
            HomeGesture.DoubleTap to "NextWallpaper",
            HomeGesture.SwipeDownLeft to "Notifications",
            HomeGesture.SwipeDownRight to "Notifications",
            HomeGesture.TwoFingerDown to "Search",
            HomeGesture.TwoFingerUp to "WallpaperSheet",
            HomeGesture.Pinch to "EditClock",
            HomeGesture.TwoFingerDoubleTap to "PreviousWallpaper",
        )

        /** "App:<key>" maps to an app; anything else is an action name. */
        fun parse(v: String?): Pair<GestureAction, String?> = when {
            v == null -> None to null
            v.startsWith("App:") -> App to v.removePrefix("App:")
            else -> (entries.firstOrNull { it.name == v } ?: None) to null
        }

        /** Bumped when a default changes, so maps saved with the old default pick up the new one. */
        private const val VERSION = "_v=2"

        fun encode(map: Map<HomeGesture, String>) = (map.entries.map { "${it.key.name}=${it.value}" } + VERSION).joinToString(";")
        fun decode(s: String?): Map<HomeGesture, String> {
            val saved = (s ?: "").split(';').mapNotNull { e ->
                val k = e.substringBefore('=', ""); val v = e.substringAfter('=', "")
                HomeGesture.entries.firstOrNull { it.name == k }?.let { it to v }
            }.filter { it.second.isNotEmpty() }.toMap().toMutableMap()
            // Before v2 the right half opened the full control panel; swiping down now means notifications.
            if (s != null && VERSION !in s && saved[HomeGesture.SwipeDownRight] == "QuickSettings") saved[HomeGesture.SwipeDownRight] = "Notifications"
            return defaults + saved
        }
    }
}
