package app.atmos.search

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.compose.runtime.Immutable

/**
 * Names and numbers of the phone's contacts, for "call mom" and "text Sam". Read only with the contacts
 * permission, kept in memory only, refreshed at most every few minutes.
 */
class ContactIndex(private val context: Context) {
    @Immutable
    data class Contact(val name: String, val number: String, val starred: Boolean, val timesContacted: Int)

    @Volatile private var cached: List<Contact> = emptyList()
    @Volatile private var loadedAt = 0L

    fun granted(): Boolean = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    fun canCall(): Boolean = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Call off the main thread. */
    fun refresh(force: Boolean = false) {
        if (!granted()) { cached = emptyList(); return }
        val now = System.currentTimeMillis()
        if (!force && now - loadedAt < 5 * 60_000L && cached.isNotEmpty()) return
        val out = LinkedHashMap<String, Contact>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.STARRED,
                    ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                ),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0)?.trim().orEmpty()
                    val number = c.getString(1)?.trim().orEmpty()
                    if (name.isEmpty() || number.isEmpty()) continue
                    val primary = c.getInt(3) == 1
                    // One number per name: the primary one when marked.
                    if (name !in out || primary) out[name] = Contact(name, number, c.getInt(2) == 1, 0)
                }
            }
        }
        cached = out.values.toList()
        loadedAt = now
    }

    /** Best matches for [who], starred contacts first among equals. */
    fun find(who: String, max: Int = 3): List<Contact> {
        val q = who.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return cached.mapNotNull { c ->
            val s = SearchEngine.matchScore(q, c.name.lowercase())
            if (s >= 70) c to s + (if (c.starred) 5 else 0) else null
        }.sortedByDescending { it.second }.take(max).map { it.first }
    }
}
