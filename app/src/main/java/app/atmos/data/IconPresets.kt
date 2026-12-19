package app.atmos.data

/**
 * Icon looks as one choice. Each preset only sets the existing axes (artwork, base, colour, glow), so
 * anything can still be fine-tuned afterwards; touching an axis simply makes the look "Custom".
 */
enum class IconPreset(val label: String, val blurb: String) {
    Original("Original", "The apps' own icons, no glass."),
    WallpaperGlass("Wallpaper glass", "Line symbols in clear lenses, coloured by the wallpaper."),
    BrandGlass("Brand glass", "The apps' own icons on frosted glass, glowing in their colour."),
    Adaptive("Adaptive", "Line symbols that pick light or dark ink for what is behind them."),
    ;

    fun apply(s: AtmosSettings): AtmosSettings = when (this) {
        Original -> s.copy(
            iconStyle = IconStyle.Original, glowSource = GlowSource.Off,
            dockIconBaseStyle = IconBaseStyle.None, drawerIconBaseStyle = IconBaseStyle.None,
            dockIconInk = IconInkStyle.Auto, drawerIconInk = IconInkStyle.Auto,
        )
        WallpaperGlass -> s.copy(
            iconStyle = IconStyle.Line, glowSource = GlowSource.Wallpaper,
            dockIconBaseStyle = IconBaseStyle.Lens, drawerIconBaseStyle = IconBaseStyle.Lens,
            dockIconInk = IconInkStyle.Wallpaper, drawerIconInk = IconInkStyle.Wallpaper,
        )
        BrandGlass -> s.copy(
            iconStyle = IconStyle.Original, glowSource = GlowSource.App,
            dockIconBaseStyle = IconBaseStyle.Frosted, drawerIconBaseStyle = IconBaseStyle.Frosted,
            dockIconInk = IconInkStyle.Auto, drawerIconInk = IconInkStyle.Auto,
        )
        Adaptive -> s.copy(
            iconStyle = IconStyle.Line, glowSource = GlowSource.Wallpaper,
            dockIconBaseStyle = IconBaseStyle.Frosted, drawerIconBaseStyle = IconBaseStyle.Lens,
            dockIconInk = IconInkStyle.Auto, drawerIconInk = IconInkStyle.Auto,
        )
    }

    companion object {
        /** The preset these settings match exactly, or null for a custom mix. */
        fun of(s: AtmosSettings): IconPreset? = entries.firstOrNull { p ->
            val a = p.apply(s)
            a.iconStyle == s.iconStyle && a.glowSource == s.glowSource &&
                a.dockIconBaseStyle == s.dockIconBaseStyle && a.drawerIconBaseStyle == s.drawerIconBaseStyle &&
                a.dockIconInk == s.dockIconInk && a.drawerIconInk == s.drawerIconInk
        }
    }
}
