package app.atmos.data

import java.util.Locale

data class PaperSettingEntry(
    val id: String,
    val title: String,
    val category: String,
    val aliases: String,
    internal val page: String,
    internal val section: String?,
)

/** The allowlist shared by Paper Settings and launcher search. IDs are persistent navigation keys. */
object PaperSettingsCatalog {
    val entries: List<PaperSettingEntry> = listOf(
        PaperSettingEntry("clock-face-and-size", "Clock face and size", "Clock Studio", "font typeface digits resize submerged style editor live preview", "Clock", null),
        PaperSettingEntry("perspective-wrap", "Perspective wrap", "Clock Studio", "scene wrapping curvature tilt depth angle lane road flat", "Clock", "Defaults"),
        PaperSettingEntry("clock-color", "Clock color", "Clock Studio", "ink tint neutral pigment", "Clock", "Defaults"),
        PaperSettingEntry("liquid-glass-clock", "Liquid Glass clock", "Clock Studio", "reflection refraction lens bend wallpaper sheen lit edge contrast bleed fill frosted occlusion finish", "Clock", null),
        PaperSettingEntry("submerged-clock", "Submerged clock", "Clock Studio", "water ripple motion gloss reflective dye density lens refraction aquarium waterline finish", "Clock", null),
        PaperSettingEntry("spatial-wallpaper-depth", "Spatial wallpaper depth", "Spatial depth", "depth anything parallax foreground model layers geometry v2 v3 small download", "Spatial", "Depth Anything"),
        PaperSettingEntry("window-perspective", "Window perspective", "Spatial depth", "window camera tilt depth parallax horizon roll pose photo camera", "Spatial", "Camera motion"),
        PaperSettingEntry("depth-light-and-atmosphere", "Depth light and atmosphere", "Spatial depth", "depth light sun relight shading lighting haze fog mist dusk golden hour moonlight rim finger touch lamp atmosphere air photo light v3", "Spatial", "Light and air"),
        PaperSettingEntry("depth-focus-in-the-drawer", "Depth focus in the drawer", "Spatial depth", "drawer selective focus defocus blur near far foreground distance", "Spatial", "Drawer focus"),
        PaperSettingEntry("blur-behind-the-subject", "Blur behind the subject", "Spatial depth", "background fog blur portrait foreground subject wallpaper", "Spatial", "Wallpaper layering"),
        PaperSettingEntry("composed-clock", "Composed clock", "Clock Studio", "procedural generative typography font weight width regenerate lock digit motion animation per wallpaper", "Clock", "Composition"),
        PaperSettingEntry("split-hours-and-minutes", "Split hours and minutes", "Clock Studio", "split clock two parts digits placement", "Clock", "Composition"),
        PaperSettingEntry("wallpaper-playlists", "Wallpaper playlists", "Wallpaper & Spatial", "folder album local photos slideshow rotation images", "Wallpaper", "Playlists"),
        PaperSettingEntry("learn-shuffle-preferences", "Learn shuffle preferences", "Wallpaper & Spatial", "taste wallpaper rotation learning shuffle personalization", "Wallpaper", "Changing"),
        PaperSettingEntry("wallpaper-location", "Wallpaper location", "Wallpaper & Spatial", "Home only lock screen wallpaper", "Wallpaper", "Show Paper wallpapers on"),
        PaperSettingEntry("at-a-glance", "At a glance", "Home & Dock", "glance relevance situation meeting timer navigation delivery missed call reply suggestions actions shortcuts private hide details sensitive", "Home", "At a glance"),
        PaperSettingEntry("icons-and-glow", "Icons and glow", "Icons & Glass", "icon style color pack ring luminous duotone two tone glowing", "Look", "Icons"),
        PaperSettingEntry("wallpaper-driven-materials", "Wallpaper-driven materials", "Icons & Glass", "scene materials local glass lighting temperature frost palette adaptive icon treatments adaptive wallpaper brand glass", "Look", "Icons"),
        PaperSettingEntry("frosted-glass-panes", "Frosted glass panes", "Glass & effects", "frost blur darkness clarity vibrancy grain edge light drawer station dock cards auto manual", "Effects", "Frosted glass"),
        PaperSettingEntry("liquid-response", "Liquid response", "Glass & effects", "reactive touch finger light swell stretch gel squash sway tilt swipe velocity water ripple tap", "Effects", "Liquid response"),
        PaperSettingEntry("icon-glass-lens", "Icon glass lens", "Glass & effects", "bead lens refraction frost rim tint icon glass glow diffusion symbol size", "Effects", "Icon glass"),
        PaperSettingEntry("icon-pack", "Icon pack", "Glass & effects", "icon pack lawnicons arcticons adw nova third party line", "Effects", "Icon glass"),
        PaperSettingEntry("background-effect", "Background effect", "Glass & effects", "blur dim zoom behind drawer station wallpaper focus", "Effects", "Background"),
        PaperSettingEntry("glass-clock-and-water", "Glass clock and water", "Glass & effects", "liquid glass frosted clear finish submerged water flow motion slosh", "Effects", "Clock glass and water"),
        PaperSettingEntry("clock-vibrancy-and-glow", "Clock vibrancy and glow", "Glass & effects", "vibrancy glow bloom shine clock glass water submerged colour color vivid light halo caustics", "Effects", "Clock glass and water"),
        PaperSettingEntry("widget-card-background", "Widget card background", "Glass & effects", "widget card glass tinted none background", "Effects", "Station and widgets"),
        PaperSettingEntry("dock-position-and-size", "Dock position and size", "Home & Dock", "alignment center right maximum apps adaptive dock icon mis tap suggestions", "Home", "Dock"),
        PaperSettingEntry("dock-icon-glass", "Dock icon glass", "Icons & Glass", "frosted dock icons glass tint sheen reflection opacity strength no base wallpaper color", "Look", "Dock icons"),
        PaperSettingEntry("date-and-status-placement", "Date and status placement", "Home & Dock", "battery headphones sound notification chips glance center bottom date", "Home", "Date and status"),
        PaperSettingEntry("home-gestures", "Home gestures", "Home & Dock", "double tap swipe pinch shortcuts two finger previous wallpaper", "Home", "Gestures"),
        PaperSettingEntry("drawer-tint-and-glass", "Drawer tint and glass", "Drawer & Search", "transparent solid custom color background hex frosted wallpaper", "Drawer", "Appearance"),
        PaperSettingEntry("drawer-icon-glass", "Drawer icon glass", "Icons & Glass", "frosted drawer icons sheen reflection strength no base wallpaper color", "Look", "Drawer icons"),
        PaperSettingEntry("drawer-icon-size-and-spacing", "Drawer icon size and spacing", "Drawer & Search", "larger bigger comfortable compact grid size icon labels rows density", "Drawer", "Layout"),
        PaperSettingEntry("prediction-ranking", "Prediction ranking", "Home & Dock", "experimental compare local learn app prediction suggestions dock routines model", "Home", "Dock"),
        PaperSettingEntry("drawer-layout-and-suggestions", "Drawer layout and suggestions", "Drawer & Search", "grid list number categories sort next up labels", "Drawer", "Layout"),
        PaperSettingEntry("drawer-keyboard-and-clipboard", "Drawer keyboard and clipboard", "Drawer & Search", "auto keyboard open typing paste clipboard", "Drawer", "Search"),
        PaperSettingEntry("station-appearance", "Station appearance", "Station", "color contrast wallpaper tint readable panel frosted backdrop", "Surfaces", "Cards"),
        PaperSettingEntry("station-media-tint", "Station media tint", "Station", "album art poster player color playing now", "Surfaces", "Media"),
        PaperSettingEntry("long-press-menu-appearance", "Long-press menu appearance", "Icons & Glass", "color contrast popup wallpaper tint shortcuts context menu", "Look", "Press and hold"),
        PaperSettingEntry("app-and-drawer-animations", "App and drawer animations", "Motion & accessibility", "opening closing gesture speed adaptive settle reduce motion animation", "Motion", "Transitions"),
        PaperSettingEntry("hidden-apps", "Hidden apps", "Drawer & Search", "hide unhide never suggest exclude", "Drawer", "Apps"),
        PaperSettingEntry("apps-hidden-during-focus", "Apps hidden during Focus", "Drawer & Search", "focus mode distract distraction focus apps allow block paused apps", "Drawer", "Apps"),
        PaperSettingEntry("notification-priority", "Notification priority", "Notifications", "notification VIP important apps alerts", "Notifications", "Needs you"),
        PaperSettingEntry("ai-and-providers", "AI and providers", "AI", "assistant on device local claude key", "Ai", null),
        PaperSettingEntry("privacy-and-backups", "Privacy and backups", "Privacy and data", "export import erase reset learning privacy data backup restore", "Privacy", null),
    )

    private val byId = entries.associateBy { it.id }
    private val token = Regex("[\\p{L}\\p{N}]+")
    private val filler = setOf("a", "an", "the", "how", "do", "i", "to", "my", "please", "change", "adjust", "open", "set", "make")
    private fun words(value: String): List<String> = token.findAll(value.lowercase(Locale.ROOT)).map { it.value }.toList()
    private data class Index(val entry: PaperSettingEntry, val title: List<String>, val category: Set<String>, val aliases: Set<String>)
    private val index = entries.map {
        Index(it, words(it.title), words(it.category + " " + it.section.orEmpty()).toSet(), words(it.aliases).toSet())
    }

    fun find(id: String): PaperSettingEntry? = byId[id]

    fun search(query: String, limit: Int = 4): List<PaperSettingEntry> {
        if (limit <= 0) return emptyList()
        val terms = words(query.take(160)).filterNot(filler::contains).distinct()
        if (terms.isEmpty()) return emptyList()
        return index.mapNotNull { row ->
            val weights = terms.map { word ->
                when {
                    word in row.title -> 12
                    word in row.category -> 7
                    word in row.aliases -> 6
                    word.length >= 3 && row.title.any { it.startsWith(word) } -> 8
                    word.length >= 3 && row.category.any { it.startsWith(word) } -> 4
                    word.length >= 3 && row.aliases.any { it.startsWith(word) } -> 3
                    else -> 0
                }
            }
            if (0 in weights) null else row.entry to (weights.sum() + if (row.title == terms) 30 else 0)
        }.sortedWith(compareByDescending<Pair<PaperSettingEntry, Int>> { it.second }.thenBy { it.first.title })
            .take(limit).map { it.first }
    }
}
