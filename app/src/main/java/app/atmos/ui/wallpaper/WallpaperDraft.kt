package app.atmos.ui.wallpaper

internal data class WallpaperDraft(val previewId: String?, val applyId: String?)

internal fun wallpaperDraft(selected: String?, current: String?, available: List<String>): WallpaperDraft {
    val selectedPhoto = selected?.takeIf { it in available }
    val preview = selectedPhoto ?: current ?: available.firstOrNull()
    return WallpaperDraft(preview, preview?.takeIf { it != current && it in available })
}
