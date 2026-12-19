package app.atmos.ui.wallpaper

internal data class WallpaperDraft(val previewId: String?, val applyId: String?)

internal fun wallpaperDraft(selected: String?, current: String?, available: List<String>, playlistChanged: Boolean = false): WallpaperDraft {
    val selectedPhoto = selected?.takeIf { it in available }
    val preview = selectedPhoto ?: current?.takeIf { !playlistChanged || it in available } ?: available.firstOrNull()
    return WallpaperDraft(preview, preview?.takeIf { (playlistChanged || it != current) && it in available })
}
