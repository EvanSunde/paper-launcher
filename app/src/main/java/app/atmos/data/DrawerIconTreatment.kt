package app.atmos.data

/** Overrides the symbol in Line mode only. Original icon artwork is never recolored. */
enum class IconInkStyle {
    Auto, Wallpaper, White, Black;

    internal val isFixed: Boolean get() = this == White || this == Black

    /** Retain the original wallpaper-colored rendering for bare symbols in Auto. */
    internal fun resolved(base: IconBaseStyle): IconInkStyle =
        if (this == Auto && base == IconBaseStyle.None) Wallpaper else this
}

internal fun clearDrawerLens(base: IconBaseStyle, contrastBacking: Boolean): Boolean =
    base == IconBaseStyle.Lens && !contrastBacking
