package app.atmos.data

/**
 * How symbols are coloured. Auto/Wallpaper/White/Black override the symbol in Line mode only (original
 * artwork is never recoloured by them). Duotone and Luminous are explicit looks: Duotone paints the
 * symbol, or a full-colour icon, in two tones from the wallpaper; Luminous makes it a light source.
 */
enum class IconInkStyle {
    Auto, Wallpaper, White, Black, Duotone, Luminous;

    internal val isFixed: Boolean get() = this == White || this == Black

    /** Retain the original wallpaper-colored rendering for bare symbols in Auto. */
    internal fun resolved(base: IconBaseStyle): IconInkStyle =
        if (this == Auto && base == IconBaseStyle.None) Wallpaper else this
}

internal fun clearDrawerLens(base: IconBaseStyle, contrastBacking: Boolean): Boolean =
    base == IconBaseStyle.Lens && !contrastBacking
