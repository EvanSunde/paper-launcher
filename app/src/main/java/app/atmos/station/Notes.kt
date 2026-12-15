package app.atmos.station

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A quick note. Lines starting with "[ ]" or "[x]" are checklist items. */
@Immutable
data class Note(val id: Long, val text: String, val pinned: Boolean = false, val updated: Long = System.currentTimeMillis())

class Notes(context: Context) {
    private val file = File(context.filesDir, "notes.json")
    private val _items = MutableStateFlow<List<Note>>(emptyList())
    val items: StateFlow<List<Note>> = _items

    init { load() }

    fun add(text: String) { if (text.isBlank()) return; set(_items.value + Note(System.currentTimeMillis(), text.trim())) }
    fun update(id: Long, text: String) = set(_items.value.map { if (it.id == id) it.copy(text = text, updated = System.currentTimeMillis()) else it }.filter { it.text.isNotBlank() })
    fun togglePin(id: Long) = set(_items.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it })
    fun delete(id: Long) = set(_items.value.filter { it.id != id })

    /** Ticks or unticks checklist line [line] of note [id]. */
    fun toggleLine(id: Long, line: Int) = set(_items.value.map { n ->
        if (n.id != id) n else {
            val lines = n.text.lines().toMutableList()
            lines.getOrNull(line)?.let { l ->
                lines[line] = when { l.startsWith("[ ]") -> "[x]" + l.drop(3); l.startsWith("[x]") -> "[ ]" + l.drop(3); else -> l }
            }
            n.copy(text = lines.joinToString("\n"), updated = System.currentTimeMillis())
        }
    })

    private fun set(list: List<Note>) {
        _items.value = list.sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updated })
        runCatching { file.writeText(JSONArray(_items.value.map { JSONObject().put("id", it.id).put("t", it.text).put("p", it.pinned).put("u", it.updated) }).toString()) }
    }

    private fun load() = runCatching {
        if (!file.exists()) return@runCatching
        val a = JSONArray(file.readText())
        _items.value = (0 until a.length()).map { a.getJSONObject(it) }.map { Note(it.getLong("id"), it.getString("t"), it.optBoolean("p"), it.optLong("u")) }
    }
}
