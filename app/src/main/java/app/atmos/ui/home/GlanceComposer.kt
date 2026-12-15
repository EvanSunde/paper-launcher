package app.atmos.ui.home

import app.atmos.data.ChipKind
import app.atmos.data.GlanceState
import app.atmos.data.StatusChip
import app.atmos.notify.CodeItem
import app.atmos.notify.LiveItem
import app.atmos.notify.MediaState
import app.atmos.station.Event

/**
 * The Home glance on one priority ladder: something live, then something imminent (an event within
 * 30 minutes, tonight's alarm), then what needs you, then context. Chips carry the rest, most useful first.
 */
object GlanceComposer {
    fun compose(
        status: GlanceState, live: List<LiveItem>, needs: Int, media: MediaState?, code: CodeItem?,
        events: List<Event>, context: String?, now: Long = System.currentTimeMillis(),
    ): GlanceState {
        val soon = events.firstOrNull { !it.allDay && it.begin - now in 0..30 * 60_000L }
        val ongoing = events.firstOrNull { !it.allDay && it.begin <= now && it.end > now }
        val l = live.firstOrNull()
        val (line, kind) = when {
            l != null -> (l.title + (l.progress?.let { " · ${(it * 100).toInt()}%" } ?: l.text.takeIf { it.isNotBlank() && it.length < 40 }?.let { " · $it" } ?: "")) to ChipKind.Live
            soon != null -> "${soon.title} in ${((soon.begin - now) / 60_000).coerceAtLeast(1)} min" to ChipKind.Event
            status.line != null -> status.line to status.lineKind
            ongoing != null -> "${ongoing.title} · now" to ChipKind.Event
            context != null -> context to ChipKind.Context
            else -> null to null
        }
        val chips = buildList {
            code?.let { add(StatusChip(ChipKind.Code, "Code ${it.code}", value = it.code)) }
            if (needs > 0) add(StatusChip(ChipKind.Needs, if (needs == 1) "1 needs you" else "$needs need you", warning = true))
            media?.takeIf { it.title.isNotBlank() }?.let { add(StatusChip(ChipKind.Media, it.title.take(24) + if (it.playing) "" else " (paused)")) }
            addAll(status.chips)
        }.take(5)
        return GlanceState(line, kind, chips)
    }
}
