package app.atmos.wallpaper

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the current wallpaper *means*: concept scores from the optional image-understanding model
 * (MobileCLIP). The visual composition engine reads these as soft tendencies, never as templates, and
 * works without them (scores empty) when the model isn't installed.
 *
 * Scores are 0..1, relative within the photo (softmax over [SceneConcepts.ALL], then rescaled so the
 * strongest concept is 1). Keys are the stable ids in [SceneConcepts].
 */
data class SceneSemantics(
    val wallpaperId: String,
    val concepts: Map<String, Float>,
) {
    fun score(id: String): Float = concepts[id] ?: 0f
}

/** The fixed vocabulary shared by the image model (which scores it) and the design engine (which reads it). */
object SceneConcepts {
    // Medium and style
    const val PHOTO = "photo"; const val ILLUSTRATION = "illustration"; const val ANIME = "anime"
    const val WATERCOLOR = "watercolor"; const val PIXEL = "pixel_art"; const val ABSTRACT = "abstract"
    const val GRAPHIC = "graphic"; const val CINEMATIC = "cinematic"; const val FILM = "vintage_film"
    const val MINIMAL = "minimal"; const val MONOCHROME = "monochrome"; const val PASTEL = "pastel"
    const val NEON = "neon"; const val DARK_FANTASY = "dark_fantasy"; const val CYBERPUNK = "cyberpunk"
    // Subject and place
    const val PORTRAIT = "portrait"; const val LANDSCAPE = "landscape"; const val MOUNTAIN = "mountain"
    const val OCEAN = "ocean"; const val BEACH = "beach"; const val FOREST = "forest"; const val CITY = "city"
    const val ARCHITECTURE = "architecture"; const val INTERIOR = "interior"; const val SKY = "sky"
    const val SPACE = "space"; const val FLOWERS = "flowers"; const val ANIMAL = "animal"; const val CAR = "car"
    const val SNOW = "snow"; const val DESERT = "desert"; const val WATER = "water"
    // Light, time and mood
    const val NIGHT = "night"; const val SUNSET = "sunset"; const val FOG = "fog"; const val RAIN = "rain"
    const val GOLDEN = "golden_hour"; const val BRIGHT = "bright"; const val DARK = "dark"
    const val CALM = "calm"; const val ENERGETIC = "energetic"; const val DREAMLIKE = "dreamlike"
    const val MOODY = "moody"; const val COZY = "cozy"

    val ALL = listOf(
        PHOTO, ILLUSTRATION, ANIME, WATERCOLOR, PIXEL, ABSTRACT, GRAPHIC, CINEMATIC, FILM, MINIMAL, MONOCHROME,
        PASTEL, NEON, DARK_FANTASY, CYBERPUNK, PORTRAIT, LANDSCAPE, MOUNTAIN, OCEAN, BEACH, FOREST, CITY,
        ARCHITECTURE, INTERIOR, SKY, SPACE, FLOWERS, ANIMAL, CAR, SNOW, DESERT, WATER, NIGHT, SUNSET, FOG, RAIN,
        GOLDEN, BRIGHT, DARK, CALM, ENERGETIC, DREAMLIKE, MOODY, COZY,
    )

    /** Concepts compete only within their group: a photo is one medium, shows some things, in some light. */
    val GROUPS: List<List<String>> = listOf(ALL.subList(0, 15), ALL.subList(15, 32), ALL.subList(32, ALL.size))
}

/** The current wallpaper's semantics, published by the image model and read by the design engine. */
object SceneSemanticsHub {
    private val _current = MutableStateFlow<SceneSemantics?>(null)
    val current: StateFlow<SceneSemantics?> = _current.asStateFlow()
    fun publish(s: SceneSemantics?) { _current.value = s }
}
