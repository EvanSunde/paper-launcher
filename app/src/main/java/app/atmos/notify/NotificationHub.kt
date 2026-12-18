package app.atmos.notify

import app.atmos.atmos

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** What kind of live thing a notification is, read from its category and structure (never per-app code). */
enum class LiveKind { Navigation, Call, Timer, Download, Delivery, Sports, Progress }

/** One of a notification's own buttons: its label and position in Notification.actions. */
@Immutable
data class NotifAction(val label: String, val index: Int, val semantic: Int = 0, val reply: Boolean = false)

/** Something in progress right now: a ride, a delivery, a timer, navigation, a call, a transfer. */
@Immutable
data class LiveItem(
    val key: String, val pkg: String, val title: String, val text: String,
    val progress: Float?, val chronometerBase: Long?, val intent: PendingIntent?, val postTime: Long,
    val kind: LiveKind = LiveKind.Progress,
    /** A countdown's end (timers), when the notification counts down to it. */
    val endsAt: Long? = null,
    /** The app's own short status ("2 min", "Turn left"), where the platform provides it. */
    val critical: String? = null,
    /** The notification's buttons that need no typing (Pause, Stop, Cancel...). */
    val actions: List<NotifAction> = emptyList(),
)

enum class AlertKind { MissedCall, Message }

/** A fresh missed call or message still in the shade, with what can be done from Home. */
@Immutable
data class AlertItem(
    val key: String, val pkg: String, val kind: AlertKind, val who: String, val text: String, val time: Long,
    val reply: NotifAction? = null, val markRead: NotifAction? = null, val call: NotifAction? = null,
    /** How many people this kind of alert is from (for private summaries). */
    val people: Int = 1,
)

/** A message or email that probably needs you, with what Atmos read in it. */
@Immutable
data class NeedItem(
    val key: String, val pkg: String, val sender: String, val text: String, val time: Long,
    val reason: String, val suggestedTime: Long?, val suggestedTimeText: String?, val score: Float,
    /** Still shown in the system shade (can open straight to the conversation). */
    val active: Boolean,
)

/** A one-time code from a fresh notification, shown with a copy chip for 10 minutes. */
@Immutable
data class CodeItem(val key: String, val pkg: String, val code: String, val time: Long)

@Immutable
data class MediaState(
    val pkg: String, val title: String, val artist: String, val art: ImageBitmap?, val playing: Boolean,
    val position: Long, val duration: Long, val updatedAt: Long,
    /** The artwork's main color, and a tiny blurred copy: the media card is tinted and lit by the album. */
    val artColor: androidx.compose.ui.graphics.Color? = null,
    val artBlur: ImageBitmap? = null,
)

@Immutable
data class DigestGroup(val label: String, val count: Int)

enum class NeedsSensitivity(val threshold: Float, val label: String) { Vips(0.8f, "VIPs only"), Balanced(0.5f, "Balanced"), Everything(0.25f, "Catch everything") }

/**
 * Atmos's notification intelligence. Fed by [AtmosNotificationListener]; everything stays on the phone.
 * Stored long-term: only small facts per app and sender (opened, dismissed, how fast). Message text is kept
 * only for items in Needs you, and only for 3 days.
 */
class NotificationHub(private val context: Context, private val scope: CoroutineScope) {
    private companion object {
        val DOWNLOAD = Regex("""\b(download(?:ed)?\s+(?:complete|completed|finished|successful)|downloaded|download complete)\b""", RegexOption.IGNORE_CASE)
        val FILE = Regex("""\b(?:files?|photos?|videos?|documents?|pdf)\s+(?:received|shared|transferred|sent to you)\b|\bquick share\b|\bnearby share\b|\breceived\s+\d+\s+files?\b""", RegexOption.IGNORE_CASE)
        val SIGNIN = Regex("""\b(sign[- ]?in|log[- ]?in|new device|verify|verification|security alert|2-step|two[- ]factor|2fa|authenticat\w*|confirm it'?s you)\b""", RegexOption.IGNORE_CASE)
    }

    private val file = File(context.filesDir, "notify.json")
    private val main = Handler(Looper.getMainLooper())

    private val _live = MutableStateFlow<List<LiveItem>>(emptyList())
    val live: StateFlow<List<LiveItem>> = _live
    private val _needs = MutableStateFlow<List<NeedItem>>(emptyList())
    val needs: StateFlow<List<NeedItem>> = _needs
    /** Fresh missed calls and messages that are still in the shade, newest first. */
    private val _alerts = MutableStateFlow<List<AlertItem>>(emptyList())
    val alerts: StateFlow<List<AlertItem>> = _alerts
    private val _codes = MutableStateFlow<List<CodeItem>>(emptyList())
    val codes: StateFlow<List<CodeItem>> = _codes
    private val _media = MutableStateFlow<MediaState?>(null)
    val media: StateFlow<MediaState?> = _media
    private val _digest = MutableStateFlow<List<DigestGroup>>(emptyList())
    val digest: StateFlow<List<DigestGroup>> = _digest
    /** Packages with unread notifications: the drawer's badge dots. */
    private val _badges = MutableStateFlow<Set<String>>(emptySet())
    val badges: StateFlow<Set<String>> = _badges
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected
    /** Apps with a notification in the last 10 minutes, newest first: a prediction signal. */
    private val _fresh = MutableStateFlow<Map<String, Long>>(emptyMap())
    val fresh: StateFlow<Map<String, Long>> = _fresh
    var receivedToday = 0
        private set

    var sensitivity = NeedsSensitivity.Balanced
    var vips: Set<String> = emptySet()

    private val active = LinkedHashMap<String, Info>()
    /** Messages waiting for a reaction: key -> info (with text). */
    private val pending = LinkedHashMap<String, NeedItem>()
    private val engagement = HashMap<String, FloatArray>() // id -> [opened, dismissed, ignored, sumReactSec]
    private var dayStamp = 0L
    private var listener: NotificationListenerService? = null
    private var controller: MediaController? = null
    private var ageJob: Job? = null

    private class Info(
        val sbn: StatusBarNotification, val title: String, val text: String, val sender: String,
        val isMessage: Boolean, val ongoing: Boolean,
    )

    init { scope.launch(Dispatchers.IO) { load(); publish() } }

    fun isAccessGranted(): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(ComponentName(context, AtmosNotificationListener::class.java).flattenToString())
    }

    fun accessIntent() = android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

    // ---- From the listener ---------------------------------------------------------------------

    fun onConnected(l: NotificationListenerService) {
        listener = l
        _connected.value = true
        active.clear()
        runCatching { l.activeNotifications }.getOrNull()?.forEach { add(it, fresh = false) }
        publish()
        attachMedia(l)
        ageJob?.cancel()
        ageJob = scope.launch { while (true) { delay(5 * 60_000L); age() } }
    }

    fun onDisconnected() {
        listener = null; _connected.value = false; ageJob?.cancel()
    }

    fun onPosted(sbn: StatusBarNotification) {
        if (add(sbn, fresh = true)) publish()
    }

    fun onRemoved(sbn: StatusBarNotification, reason: Int) {
        val info = active.remove(sbn.key) ?: return
        val id = senderId(info)
        val react = ((System.currentTimeMillis() - sbn.postTime) / 1000f).coerceAtMost(86_400f)
        when (reason) {
            NotificationListenerService.REASON_CLICK -> { bump(id, 0, react); bump(info.sbn.packageName, 0, react); pending.remove(sbn.key) }
            NotificationListenerService.REASON_CANCEL, NotificationListenerService.REASON_CANCEL_ALL -> {
                bump(id, 1); bump(info.sbn.packageName, 1)
                // Swiped away without opening: if it mattered, it becomes a loose end.
                pending[sbn.key]?.let { n -> if (n.score >= sensitivity.threshold) pending[sbn.key] = n.copy(reason = "Dismissed without opening", active = false) else pending.remove(sbn.key) }
            }
            else -> pending.remove(sbn.key) // read elsewhere, or the app cleared it
        }
        publish(); saveSoon()
    }

    // ---- Actions from the Station ---------------------------------------------------------------

    fun done(key: String) { pending.remove(key); publish(); saveSoon() }

    fun notImportant(key: String) {
        pending.remove(key)?.let { n -> bump("${n.pkg}:${n.sender}", 1); bump("${n.pkg}:${n.sender}", 1) }
        publish(); saveSoon()
    }

    /** Opens the conversation if its notification is still up, otherwise the app. */
    fun open(key: String, pkg: String): Boolean {
        active[key]?.sbn?.notification?.contentIntent?.let { pi ->
            runCatching { pi.send(); return true }
        }
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) ?: return false
        return runCatching { context.startActivity(launch); true }.getOrDefault(false)
    }

    /** Runs one of a notification's own buttons. */
    fun runAction(key: String, index: Int): Boolean {
        val a = active[key]?.sbn?.notification?.actions?.getOrNull(index) ?: return false
        return runCatching { a.actionIntent.send(); true }.getOrDefault(false)
    }

    /** Sends [text] through the notification's own reply box (RemoteInput), as Android's shade would. */
    fun reply(key: String, index: Int, text: String): Boolean {
        val a = active[key]?.sbn?.notification?.actions?.getOrNull(index) ?: return false
        val inputs = a.remoteInputs?.takeIf { it.isNotEmpty() } ?: return false
        val free = inputs.firstOrNull { it.allowFreeFormInput } ?: return false
        return runCatching {
            val intent = android.content.Intent()
            android.app.RemoteInput.addResultsToIntent(inputs, intent, android.os.Bundle().apply { putCharSequence(free.resultKey, text) })
            a.actionIntent.send(context, 0, intent)
            pending.remove(key); publish(); true
        }.getOrDefault(false)
    }

    /**
     * Clears a notification from the shade, as a swipe there would: only one the user could clear
     * themselves. Never ongoing ones (calls, navigation, timers) or a foreground service's.
     */
    fun clear(key: String): Boolean {
        val l = listener ?: return false
        val sbn = active[key]?.sbn ?: return false
        if (!canClear(sbn)) return false
        return runCatching { l.cancelNotification(key); true }.getOrDefault(false)
    }

    fun openLive(item: LiveItem) { runCatching { item.intent?.send() } ?: open(item.key, item.pkg) }

    fun media(): MediaController? = controller

    /** The app's notifications still in the shade, newest first: for its long-press menu. */
    fun latestFor(pkg: String, max: Int = 2): List<Triple<String, String, String>> =
        (runCatching { active.values.toList() }.getOrNull() ?: emptyList())
            .filter { it.sbn.packageName == pkg && !it.ongoing }
            .sortedByDescending { it.sbn.postTime }.take(max)
            .map { Triple(it.sbn.key, it.title.ifEmpty { it.sender }, it.text) }

    fun engagementFor(pkg: String): Float = engagement[pkg]?.let { (it[0] + 1f) / (it[0] + it[1] + it[2] + 2f) } ?: 0.5f

    /** Unfamiliar notifications are weak evidence, not automatic launcher suggestions. */
    fun predictionEngagementFor(pkg: String): Float = engagement[pkg]
        ?.let { (it[0] + 0.35f) / (it[0] + it[1] + it[2] + 2.0f) } ?: 0f

    fun exportFacts(): JSONObject = JSONObject().apply {
        put("engagement", JSONObject().apply { engagement.forEach { (k, v) -> put(k, JSONArray(v.map { it.toDouble() })) } })
        put("needs", pending.size)
    }

    fun resetLearning() { engagement.clear(); pending.clear(); publish(); saveSoon() }

    // ---- Internals -----------------------------------------------------------------------------

    private fun add(sbn: StatusBarNotification, fresh: Boolean): Boolean {
        if (sbn.packageName == context.packageName) return false
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        val ex = n.extras
        val rawMessages = if (android.os.Build.VERSION.SDK_INT >= 33) ex.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
            else @Suppress("DEPRECATION") ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        val messages = runCatching { Notification.MessagingStyle.Message.getMessagesFromBundleArray(rawMessages) }.getOrNull().orEmpty()
        val last = messages.lastOrNull()
        val title = (ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty()
        val text = (last?.text ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val sender = last?.senderPerson?.name?.toString() ?: title
        val isMessage = n.category == Notification.CATEGORY_MESSAGE || n.category == Notification.CATEGORY_EMAIL ||
            n.category == Notification.CATEGORY_MISSED_CALL || messages.isNotEmpty()
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val info = Info(sbn, title, text, sender, isMessage, ongoing)
        val isNew = active.put(sbn.key, info) == null
        if (fresh) {
            rollDay()
            if (isNew && !ongoing) receivedToday++
            if (isNew && !ongoing) {
                val now = System.currentTimeMillis()
                _fresh.value = (_fresh.value + (sbn.packageName to now)).filterValues { now - it < 600_000 }
            }
            if (!ongoing) {
                val facts = Extractor.read("$title $text")
                // What this notification is about, so Atmos can learn which apps it leads you to.
                if (isNew) {
                    val all = "$title $text"
                    val kinds = buildSet {
                        facts.kinds.forEach { k -> when (k) { "code" -> add("code"); "amount" -> add("payment"); "delivery" -> add("delivery"); "link" -> add("link") } }
                        when (n.category) {
                            Notification.CATEGORY_EMAIL -> add("email"); Notification.CATEGORY_MESSAGE -> add("message")
                            Notification.CATEGORY_MISSED_CALL -> add("call"); Notification.CATEGORY_EVENT, Notification.CATEGORY_REMINDER -> add("event")
                        }
                        if (DOWNLOAD.containsMatchIn(all)) add("download")
                        if (FILE.containsMatchIn(all)) add("file")
                        if (SIGNIN.containsMatchIn(all)) add("signin")
                    }
                    runCatching { context.atmos.usage.noteNotification(sbn.packageName, kinds) }
                }
                facts.code?.let { c -> _codes.value = (_codes.value.filter { it.key != sbn.key } + CodeItem(sbn.key, sbn.packageName, c, System.currentTimeMillis())).takeLast(3) }
                if (isMessage) consider(info, facts)
            }
        }
        return true
    }

    /** Scores a message for Needs you. It enters the list when dismissed unopened or left unread too long. */
    private fun consider(info: Info, facts: Extractor.Facts) {
        val id = senderId(info)
        val e = engagement[id]
        val senderScore = if (e == null) 0.35f else (e[0] + 0.5f) / (e[0] + e[1] + e[2] + 1.5f)
        var score = senderScore * 0.6f
        val reasons = mutableListOf<String>()
        if (facts.asks) { score += 0.25f; reasons += "asks something" }
        if (facts.time != null) { score += 0.2f; reasons += "mentions ${facts.timeText}" }
        if (facts.amount != null) { score += 0.15f; reasons += "payment ${facts.amount}" }
        if (info.sbn.notification.category == Notification.CATEGORY_MISSED_CALL) { score += 0.3f; reasons += "missed call" }
        if (info.sender in vips || id in vips) { score += 0.4f; reasons += "VIP" }
        if (senderScore > 0.6f) reasons += "you usually reply"
        pending[info.sbn.key] = NeedItem(
            info.sbn.key, info.sbn.packageName, info.sender.ifEmpty { info.title }, info.text.take(400),
            info.sbn.postTime, reasons.joinToString(" · ").ifEmpty { "Unread" },
            facts.time, facts.timeText, score.coerceIn(0f, 1f), active = true,
        )
        while (pending.size > 60) pending.remove(pending.keys.first())
        saveSoon()
    }

    /** Learned delay before an unread important message counts as forgotten: faster for people you answer fast. */
    private fun unreadDelay(n: NeedItem): Long {
        val e = engagement["${n.pkg}:${n.sender}"]
        val avgReact = if (e != null && e[0] > 0) e[3] / e[0] else 3600f
        return (avgReact * 3f * 1000f).toLong().coerceIn(30 * 60_000L, 4 * 3_600_000L)
    }

    private fun age() {
        val now = System.currentTimeMillis()
        pending.entries.removeAll { now - it.value.time > 3 * 86_400_000L }
        _codes.value = _codes.value.filter { now - it.time < 10 * 60_000L }
        _fresh.value = _fresh.value.filterValues { now - it < 600_000 }
        publish()
    }

    private fun publish() {
        val now = System.currentTimeMillis()
        val th = sensitivity.threshold
        _needs.value = pending.values.filter { n ->
            n.score >= th && (!n.active || now - n.time > unreadDelay(n))
        }.sortedByDescending { it.score * 0.6f + 0.4f * (1f - ((now - it.time) / 86_400_000f).coerceIn(0f, 1f)) }.take(8)

        _live.value = active.values.filter { it.ongoing }.mapNotNull { i ->
            val n = i.sbn.notification; val ex = n.extras
            val max = ex.getInt(Notification.EXTRA_PROGRESS_MAX); val prog = ex.getInt(Notification.EXTRA_PROGRESS)
            val indeterminate = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
            val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
            val liveCategory = n.category in setOf(Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_CALL, Notification.CATEGORY_STOPWATCH, Notification.CATEGORY_PROGRESS)
            val delivery = Extractor.read(i.title + " " + i.text).delivery
            if (n.category == Notification.CATEGORY_TRANSPORT) return@mapNotNull null // media is its own tile
            if (!(max > 0 || indeterminate || chrono || liveCategory || delivery || SPORTS.containsMatchIn(i.title + " " + i.text))) return@mapNotNull null
            val countDown = chrono && ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
            val kind = classifyLive(n.category, i.sbn.packageName, i.title + " " + i.text, max > 0 || indeterminate, chrono, delivery)
            LiveItem(
                i.sbn.key, i.sbn.packageName, i.title.ifEmpty { appLabel(i.sbn.packageName) }, i.text,
                if (max > 0) prog.toFloat() / max else null, if (chrono) n.`when` else null, n.contentIntent, i.sbn.postTime,
                kind = kind,
                endsAt = if (countDown && n.`when` > now) n.`when` else null,
                critical = criticalText(n),
                actions = n.actions.orEmpty().withIndex().filter { (_, a) -> a.remoteInputs.isNullOrEmpty() && !a.title.isNullOrBlank() }
                    .map { (ix, a) -> NotifAction(a.title.toString(), ix, a.semanticAction) }.take(3),
            )
        }.sortedByDescending { it.postTime }.take(4)

        // Fresh missed calls and messages that can be answered from Home.
        val recent = active.values.filter { i ->
            !i.ongoing && now - i.sbn.postTime < 3 * 3_600_000L &&
                (i.sbn.notification.category == Notification.CATEGORY_MISSED_CALL || (i.isMessage && i.sbn.notification.category != Notification.CATEGORY_EMAIL))
        }.sortedByDescending { it.sbn.postTime }
        val people = recent.map { it.sender.ifEmpty { it.title } }.distinct().size.coerceAtLeast(1)
        _alerts.value = recent.take(4).map { i ->
            val n = i.sbn.notification
            val acts = n.actions.orEmpty().withIndex().toList()
            fun sem(s: Int) = acts.firstOrNull { it.value.semanticAction == s }?.let { NotifAction(it.value.title?.toString().orEmpty(), it.index, s) }
            val reply = acts.firstOrNull { (_, a) -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
                ?.let { NotifAction(it.value.title?.toString() ?: "Reply", it.index, it.value.semanticAction, reply = true) }
            AlertItem(
                i.sbn.key, i.sbn.packageName,
                if (n.category == Notification.CATEGORY_MISSED_CALL) AlertKind.MissedCall else AlertKind.Message,
                i.sender.ifEmpty { i.title.ifEmpty { appLabel(i.sbn.packageName) } }, i.text.take(200), i.sbn.postTime,
                reply = reply, markRead = sem(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ),
                call = sem(Notification.Action.SEMANTIC_ACTION_CALL), people = people,
            )
        }

        // Catch-up: unread, non-ongoing notifications grouped by person or app.
        val unread = active.values.filter { !it.ongoing }
        _badges.value = unread.map { it.sbn.packageName }.toSet()
        _digest.value = unread.groupBy { if (it.isMessage) it.sender.ifEmpty { appLabel(it.sbn.packageName) } else appLabel(it.sbn.packageName) }
            .map { (k, v) -> DigestGroup(k, v.size) }.sortedByDescending { it.count }.take(6)
    }

    /** The platform's short critical text (Android 16+), or the app's sub-text as a fallback. */
    private fun criticalText(n: Notification): String? {
        if (android.os.Build.VERSION.SDK_INT >= 36) runCatching { n.shortCriticalText?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    /**
     * What the catch-up summary may read: recent unread lines, newest first, with codes masked.
     * Built on demand and never stored.
     */
    fun digestLines(max: Int = 30): List<String> = (runCatching { active.values.toList() }.getOrNull() ?: emptyList()).filter { !it.ongoing }
        .sortedByDescending { it.sbn.postTime }.take(max).map { i ->
            val who = if (i.isMessage) i.sender.ifEmpty { appLabel(i.sbn.packageName) } else appLabel(i.sbn.packageName)
            "$who: ${i.title} — ${i.text}".replace(Regex("\\b\\d{4,8}\\b"), "••••").take(240)
        }

    private fun senderId(i: Info) = "${i.sbn.packageName}:${i.sender}"

    private fun bump(id: String, slot: Int, reactSec: Float = 0f) {
        val a = engagement.getOrPut(id) { FloatArray(4) }
        // Gentle decay keeps old habits from dominating.
        for (k in 0..2) a[k] *= 0.98f
        a[slot] += 1f
        if (slot == 0) a[3] += reactSec
    }

    private fun rollDay() {
        val d = System.currentTimeMillis() / 86_400_000L
        if (d != dayStamp) { dayStamp = d; receivedToday = 0 }
    }

    private val labels = HashMap<String, String>()
    fun appLabel(pkg: String): String = labels.getOrPut(pkg) {
        runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg.substringAfterLast('.'))
    }

    // ---- Media ---------------------------------------------------------------------------------

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pickController(list.orEmpty()) }
    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = updateMedia()
        override fun onSessionDestroyed() { controller = null; _media.value = null }
    }

    private fun attachMedia(l: NotificationListenerService) {
        val msm = context.getSystemService(MediaSessionManager::class.java) ?: return
        val comp = ComponentName(context, AtmosNotificationListener::class.java)
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsListener, comp, main)
            pickController(msm.getActiveSessions(comp))
        }
    }

    private fun pickController(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(mediaCallback)
        controller = best
        best?.registerCallback(mediaCallback, main)
        updateMedia()
    }

    private var artKey: String? = null
    private var artCache: ImageBitmap? = null
    private var artColor: androidx.compose.ui.graphics.Color? = null
    private var artBlur: ImageBitmap? = null

    private fun updateMedia() {
        val c = controller ?: run { _media.value = null; return }
        val md = c.metadata
        val st = c.playbackState
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (title.isEmpty() && st == null) { _media.value = null; return }
        val key = "${c.packageName}:$title"
        if (key != artKey) {
            artKey = key
            val bmp = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            artCache = bmp?.let { Bitmap.createScaledBitmap(it, 256, (256f * it.height / it.width).toInt().coerceAtLeast(1), true).asImageBitmap() }
            artColor = bmp?.let { b -> runCatching { androidx.compose.ui.graphics.Color(android.app.WallpaperColors.fromBitmap(b).primaryColor.toArgb()) }.getOrNull() }
            artBlur = bmp?.let { b -> app.atmos.wallpaper.SceneAnalyzer.boxBlur(Bitmap.createScaledBitmap(b, 24, 24, true), radius = 3, passes = 3).asImageBitmap() }
        }
        _media.value = MediaState(
            c.packageName, title, md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty(),
            artCache, st?.state == PlaybackState.STATE_PLAYING, st?.position ?: 0L, md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            st?.lastPositionUpdateTime ?: 0L, artColor, artBlur,
        )
    }

    // ---- Persistence ---------------------------------------------------------------------------

    private var saveJob: Job? = null
    private fun saveSoon() { saveJob?.cancel(); saveJob = scope.launch(Dispatchers.IO) { delay(3000); save() } }

    @Synchronized
    private fun save() {
        val o = JSONObject()
        o.put("engagement", JSONObject().apply { engagement.forEach { (k, v) -> put(k, JSONArray(v.map { it.toDouble() })) } })
        o.put("pending", JSONArray(pending.values.filter { !it.active }.map {
            JSONObject().put("k", it.key).put("p", it.pkg).put("s", it.sender).put("t", it.text).put("time", it.time)
                .put("r", it.reason).put("sug", it.suggestedTime ?: 0L).put("sugT", it.suggestedTimeText).put("score", it.score.toDouble())
        }))
        runCatching { file.writeText(o.toString()) }
    }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(file.readText())
            o.optJSONObject("engagement")?.let { e -> e.keys().forEach { k -> val a = e.getJSONArray(k); engagement[k] = FloatArray(4) { i -> a.optDouble(i, 0.0).toFloat() } } }
            o.optJSONArray("pending")?.let { a ->
                for (i in 0 until a.length()) {
                    val j = a.getJSONObject(i)
                    pending[j.getString("k")] = NeedItem(
                        j.getString("k"), j.getString("p"), j.getString("s"), j.getString("t"), j.getLong("time"), j.getString("r"),
                        j.optLong("sug").takeIf { it > 0 }, j.optString("sugT").ifEmpty { null }, j.getDouble("score").toFloat(), active = false,
                    )
                }
            }
        }
    }

    @androidx.annotation.VisibleForTesting
    fun setForPreview(live: List<LiveItem>, needs: List<NeedItem>, media: MediaState?, digest: List<DigestGroup>, codes: List<CodeItem> = emptyList(), alerts: List<AlertItem> = emptyList()) {
        _alerts.value = alerts
        _live.value = live; _needs.value = needs; _media.value = media; _digest.value = digest; _codes.value = codes; _connected.value = true
    }
}

private val SPORTS = Regex("""\b\d{1,3}\s*[-–:]\s*\d{1,3}\b.*\b(live|ft|ht|full[- ]time|half[- ]time|innings|overs?|wkts?|quarter|q[1-4]|set|inning|period)\b|\b(live|ft|ht)\b.*\b\d{1,3}\s*[-–:]\s*\d{1,3}\b|\b\d{1,3}/\d{1,2}\s*\(\d{1,2}(?:\.\d)?\s*ov""", RegexOption.IGNORE_CASE)
private val DOWNLOADING = Regex("""\b(download|downloading|uploading|upload|transferring|installing|updating)\b""", RegexOption.IGNORE_CASE)
private val TIMER = Regex("""\b(timer|countdown|stopwatch)\b""", RegexOption.IGNORE_CASE)

/** Pure classification from standard notification facts; tested without a device. */
/** Whether Atmos may clear [sbn] for the user: clearable, not ongoing, not a foreground service. */
internal fun canClear(sbn: StatusBarNotification): Boolean {
    val flags = sbn.notification?.flags ?: return false
    return sbn.isClearable && !sbn.isOngoing &&
        flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_NO_CLEAR) == 0
}

internal fun classifyLive(category: String?, pkg: String, text: String, hasProgress: Boolean, chrono: Boolean, delivery: Boolean): LiveKind = when {
    category == Notification.CATEGORY_NAVIGATION -> LiveKind.Navigation
    category == Notification.CATEGORY_CALL -> LiveKind.Call
    category == Notification.CATEGORY_STOPWATCH || TIMER.containsMatchIn(text) || (chrono && pkg.contains("clock", ignoreCase = true)) -> LiveKind.Timer
    delivery -> LiveKind.Delivery
    SPORTS.containsMatchIn(text) -> LiveKind.Sports
    hasProgress && (category == Notification.CATEGORY_PROGRESS || DOWNLOADING.containsMatchIn(text)) -> LiveKind.Download
    else -> LiveKind.Progress
}

class AtmosNotificationListener : NotificationListenerService() {
    private val hub get() = (applicationContext as app.atmos.AtmosApp).notifications

    override fun onListenerConnected() { hub.onConnected(this) }

    override fun onListenerDisconnected() {
        hub.onDisconnected()
        // Realme's battery manager can stop the listener: ask Android to bring it back.
        runCatching { requestRebind(ComponentName(this, AtmosNotificationListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) { hub.onPosted(sbn) }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) { hub.onRemoved(sbn, reason) }
}
