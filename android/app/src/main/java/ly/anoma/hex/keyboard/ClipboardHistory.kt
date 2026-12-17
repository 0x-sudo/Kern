package ly.anoma.hex.keyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.PersistableBundle
import android.util.AtomicFile
import ly.anoma.hex.PrivateDataProfiles
import ly.anoma.hex.Profiles
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A text Labs › Keyboard › Clipboard history keeps: what was copied, when Android says it was, and whether it is pinned. */
internal data class CopiedText(val text: String, val copiedAt: Long, val pinned: Boolean = false)

/** Clipboard history's rules, without Android: what is kept, in which order and for how long. */
internal object ClipboardRules {
    /** Unpinned texts kept, newest first; pinned ones have their own limit. */
    const val RECENT = 20
    const val PINNED = 20
    /** An unpinned text goes an hour after it was copied, as Android 13's own clipboard and Gboard's history. */
    const val LIFETIME_MS = 60 * 60 * 1000L
    const val MAX_LENGTH = 10_000
    /** ClipDescription.EXTRA_IS_SENSITIVE from Android 13; password managers set the same key below it. */
    const val SENSITIVE = "android.content.extra.IS_SENSITIVE"
    /** On Hex's own copies (Home's Copy, the Quick Settings tile, Diagnostics), so a dictation never joins the history. */
    const val OWN = "ly.anoma.hex.extra.OWN_COPY"

    private val shortDigits = """\p{Nd}(?:[\p{Zs}\p{Pd}\t]*\p{Nd}){3,7}"""
    private val numericCode = Regex(shortDigits)
    private val codeInMessage = Regex("""(?<![\p{L}\p{N}])$shortDigits(?![\p{L}\p{N}])""")
    private val formatting = Regex("""\p{Cf}""")
    private val verification = Regex(
        """\b(?:otp|mfa code|2fa code|one[\s\p{Pd}]+time[\s\p{Pd}]+(?:code|password|passcode|pin)|""" +
            """(?:verification|authentication|security|confirmation|login|log[\s\p{Pd}]+in|sign[\s\p{Pd}]+in|""" +
            """access|temporary|activation|reset)[\s\p{Pd}]+(?:code|passcode|pin)|""" +
            """(?:sms|text message)[\s\p{Pd}]+code)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val codeMessage = Regex(
        """\b(?:your\b[^\r\n:.!?]{0,48}\b(?:code|passcode|pin)\b|""" +
            """(?:code|passcode|pin)\s*:|(?:do not|don['’]t|never)\s+share\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val originBoundCode = Regex("""(?m)^@[A-Za-z0-9.-]+\.[A-Za-z]+[ \t]+#[A-Za-z0-9]{4,12}(?:[ \t]|$)""")

    /** shortcut: SMS cues are English; expand them if locale-specific messages are found in history. */
    fun apparentCode(text: String): Boolean {
        val normalized = text.replace(formatting, "").trim()
        return numericCode.matches(normalized) || verification.containsMatchIn(normalized) || originBoundCode.containsMatchIn(normalized) ||
            (codeInMessage.containsMatchIn(normalized) && codeMessage.containsMatchIn(normalized))
    }

    /** Whether a copy is kept: text only, never one marked sensitive or Hex's own, none copied while a password field
     * or a field that asks not to be learned from is open, and no apparent temporary codes. */
    fun keeps(text: String?, isText: Boolean, sensitive: Boolean, own: Boolean, secureField: Boolean, noLearning: Boolean) =
        isText && !sensitive && !own && !secureField && !noLearning &&
            text != null && text.isNotBlank() && text.length <= MAX_LENGTH && !apparentCode(text)

    /** A clip's description marks it sensitive: the Android 13 constant and the literal key password managers set below
     * it are the same key. [extra] reads one boolean of the description's extras. */
    fun sensitive(extra: (String) -> Boolean) = extra(SENSITIVE)
    /** A clip is one of Hex's own copies ([hexClip]). */
    fun own(extra: (String) -> Boolean) = extra(OWN)

    /** [text] copied at [at]: a text kept already moves to the top and keeps its pin. */
    fun add(items: List<CopiedText>, text: String, at: Long): List<CopiedText> {
        val pinned = items.any { it.text == text && it.pinned }
        return ordered(listOf(CopiedText(text, at, pinned)) + items.filter { it.text != text })
    }

    /** What is still kept at [now]: pinned first, then the newest. An unpinned text an hour old goes, and so does one
     * dated after [now] by a clock set back, rather than staying for longer than an hour. */
    fun current(items: List<CopiedText>, now: Long): List<CopiedText> =
        ordered(items.filter { it.pinned || now - it.copiedAt in 0 until LIFETIME_MS })

    /** When the next unpinned text kept at [now] expires, or null when none will (nothing kept, or every text pinned):
     * the keyboard sets its timer for that moment, and none at all when this is null. */
    fun nextExpiry(items: List<CopiedText>, now: Long): Long? =
        current(items, now).filter { !it.pinned }.minOfOrNull { it.copiedAt + LIFETIME_MS }

    private fun ordered(items: List<CopiedText>): List<CopiedText> {
        val (pinned, recent) = items.partition { it.pinned }
        return pinned.sortedByDescending { it.copiedAt }.take(PINNED) + recent.sortedByDescending { it.copiedAt }.take(RECENT)
    }

    fun pin(items: List<CopiedText>, item: CopiedText, on: Boolean) =
        ordered(items.map { if (it == item) it.copy(pinned = on) else it })
    fun delete(items: List<CopiedText>, text: String) = items.filter { it.text != text }
    /** Clear: every unpinned text goes, pinned ones stay. */
    fun clear(items: List<CopiedText>) = items.filter { it.pinned }

    /** How a kept text reads in the panel: its own lines, each trimmed, without the blank ones. */
    fun preview(text: String) = text.lines().map(String::trim).filter(String::isNotEmpty).joinToString("\n")
}

/** Whether Hex listens for copies at all: only while the lab is on. Off, the listener is never added and the
 * clipboard is never read, as before the lab existed; turning it off removes the listener and deletes every text. */
internal class ClipboardKeeper(private val enabled: () -> Boolean, private val listen: (Boolean) -> Unit,
                               private val read: () -> Unit, private val forget: () -> Unit) {
    var listening = false
        private set
    /** The lab's setting, as Hex starts or as it changes. */
    fun sync() {
        val on = enabled()
        if (on == listening) return
        listening = on
        listen(on)
        if (!on) forget()
    }
    /** Android announced a copy, or the keyboard opened on one it may have missed. */
    fun copied() { if (listening && enabled()) read() }
    /** The keyboard is going away: the listener goes, what was kept stays. */
    fun stop() { if (listening) { listening = false; listen(false) } }
}

/** A copy Hex makes itself (a dictation, a diagnostics report), marked so Clipboard history never keeps it. */
internal fun hexClip(label: CharSequence, text: CharSequence): ClipData = ClipData.newPlainText(label, text).apply {
    description.extras = PersistableBundle().apply { putBoolean(ClipboardRules.OWN, true) }
}

/** Coalesces clipboard-history snapshots and full-wipe deletes onto one background thread so
 * `AtomicFile.finishWrite` (`fsync`) never blocks the IME main thread, and `deleteAll` always
 * orders after or supersedes any queued write. */
internal class ClipboardPersistence<T>(
    private val executor: Executor,
    private val write: (File, T) -> Unit,
    private val remove: (File) -> Unit = { AtomicFile(it).delete() },
) {
    private sealed interface Action<out T> {
        val file: File
        data class Write<T>(override val file: File, val snapshot: T) : Action<T>
        data class Delete(override val file: File) : Action<Nothing>
    }

    private val lock = Any()
    private val pending = LinkedHashMap<File, Action<T>>()
    private var running = false

    fun save(file: File, snapshot: T) = enqueue(Action.Write(file, snapshot))
    fun delete(file: File) = enqueue(Action.Delete(file))

    private fun enqueue(action: Action<T>) {
        val start: Boolean
        synchronized(lock) {
            pending[action.file] = action
            start = !running
            if (start) running = true
        }
        if (start) executor.execute(::drain)
    }

    private fun drain() {
        try {
            while (true) {
                val next = synchronized(lock) {
                    val file = pending.keys.firstOrNull() ?: run { running = false; return }
                    pending.remove(file) ?: error("Missing queued clipboard operation")
                }
                runCatching {
                    when (next) {
                        is Action.Write -> write(next.file, next.snapshot)
                        is Action.Delete -> remove(next.file)
                    }
                }
            }
        } catch (t: Throwable) {
            synchronized(lock) { running = false }
            throw t
        }
    }
}

/** Opt-in history, with separate files for each profile. Older unscoped data is never shown in the keyboard. */
internal object ClipboardHistory {
    private const val FILE = "clipboard-history.json"
    private data class Snapshot(val seen: Long, val items: List<CopiedText>)
    private val loaded = HashMap<String, Snapshot>()
    private val offered = HashMap<String, Long>()
    private var captureFloor = System.currentTimeMillis()
    private var capturingProfile: String? = null
    private var legacyErased = false
    private val changes = MutableStateFlow(0L)
    val revision = changes.asStateFlow()

    private val persistence = ClipboardPersistence<Snapshot>(
        executor = Executors.newSingleThreadExecutor { Thread(it, "Hex clipboard history").apply { isDaemon = true } },
        write = ::writeSnapshot,
    )

    /** Told after each change, so the keyboard sets its timer for the next expiry again. */
    @Volatile var changed: (() -> Unit)? = null

    private fun targetFile(context: Context, profile: String? = null) =
        File(context.applicationContext.noBackupFilesDir, if (profile == null) FILE else "clipboard-$profile.json")

    /** Purge profiles even when they are not active. */
    @Synchronized fun purge(context: Context, now: Long = System.currentTimeMillis()): Long? =
        PrivateDataProfiles.mapNotNull { ClipboardRules.nextExpiry(inspect(context, it, now), now) }.minOrNull()

    @Synchronized fun items(context: Context, now: Long = System.currentTimeMillis()): List<CopiedText> =
        if (Profiles.shielded) emptyList() else inspect(context, Profiles.active, now)

    @Synchronized fun inspect(context: Context, profile: String, now: Long = System.currentTimeMillis()): List<CopiedText> {
        val all = snapshot(context, profile)
        val current = ClipboardRules.current(all.items, now)
        if (current != all.items) write(context, profile, all.copy(items = current))
        return current
    }

    /** Refresh when changing profile or shield, before a clipboard callback can replay the primary clip. */
    @Synchronized fun profileChanged() {
        capturingProfile = Profiles.active
        captureFloor = System.currentTimeMillis()
        changed?.invoke()
    }

    /** Turning history on also excludes any earlier primary clip. */
    @Synchronized fun begin(context: Context) {
        profileChanged()
        purge(context)
    }

    /** The primary clip changed, or the keyboard opened on one it may have missed. The clip itself is asked for only
     * once its description allows keeping it. */
    @Synchronized fun copied(context: Context, description: ClipDescription?, clip: () -> ClipData?,
                             secureField: Boolean, noLearning: Boolean) {
        if (description == null || Profiles.shielded) return
        val profile = Profiles.active
        if (capturingProfile != profile) profileChanged()
        val at = description.timestamp
        val now = System.currentTimeMillis()
        if (at <= captureFloor || now - at !in 0 until ClipboardRules.LIFETIME_MS) return
        val items = inspect(context, profile, now)
        val snapshot = snapshot(context, profile)
        if (at <= snapshot.seen) return
        val extras = description.extras
        val isText = description.hasMimeType("text/*")
        val sensitive = ClipboardRules.sensitive { extras?.getBoolean(it) == true }
        val own = ClipboardRules.own { extras?.getBoolean(it) == true }
        // The first item's own text only: coerceToText would open a content: address.
        val text = if (ClipboardRules.keeps("-", isText, sensitive, own, secureField, noLearning))
            clip()?.takeIf { copy ->
                val actual = copy.description
                copy.itemCount > 0 && actual.timestamp == at && actual.hasMimeType("text/*") &&
                    !ClipboardRules.sensitive { actual.extras?.getBoolean(it) == true } &&
                    !ClipboardRules.own { actual.extras?.getBoolean(it) == true }
            }?.getItemAt(0)?.text?.toString() else null
        if (Profiles.shielded || profile != Profiles.active) return
        val next = if (ClipboardRules.keeps(text, isText, sensitive, own, secureField, noLearning))
            ClipboardRules.add(items, text!!, at) else items
        write(context, profile, Snapshot(at, next))
        if (items != next) changed?.invoke()
    }

    /** Labs › Keyboard › Offer what I just copied: the newest copy already tapped, dismissed or typed past, in memory
     * only (a copy is offered for 2 minutes, so a restarted process at most offers it once more). */
    /** The copy the strip may offer now ([JustCopied.fresh]). */
    @Synchronized fun fresh(context: Context, now: Long = System.currentTimeMillis()): CopiedText? {
        val profile = Profiles.active
        return if (Profiles.shielded) null else JustCopied.fresh(inspect(context, profile, now), now, offered[profile] ?: 0)
    }
    /** The copy made at [copiedAt] was tapped, dismissed or typed past: it is never offered again. */
    @Synchronized fun offered(copiedAt: Long) {
        val profile = Profiles.active
        offered[profile] = maxOf(offered[profile] ?: 0, copiedAt)
    }

    /** The confirmation applies to the exact clip and profile displayed, even if a copy arrived meanwhile. */
    @Synchronized fun pin(context: Context, profile: String, item: CopiedText, on: Boolean) {
        if (Profiles.shielded || Profiles.active != profile) return
        val current = inspect(context, profile)
        val next = ClipboardRules.pin(current, item, on)
        if (next != current) update(context, profile, next)
    }
    @Synchronized fun delete(context: Context, text: String, profile: String = Profiles.active) =
        update(context, profile, ClipboardRules.delete(inspect(context, profile), text))
    @Synchronized fun clearUnpinned(context: Context) {
        if (Profiles.shielded) return
        val profile = Profiles.active
        update(context, profile, ClipboardRules.clear(inspect(context, profile)))
    }

    @Synchronized fun clearProfile(context: Context, profile: String) {
        loaded[profile] = Snapshot(System.currentTimeMillis(), emptyList())
        offered.remove(profile)
        persistence.delete(targetFile(context, profile))
        publish()
    }

    @Synchronized fun legacyCount(context: Context): Int = if (legacyErased) 0 else read(targetFile(context)).items.size
    @Synchronized fun eraseLegacy(context: Context) {
        legacyErased = true
        persistence.delete(targetFile(context))
        changes.value++
    }

    /** The lab turned off: every text goes, from memory and from the phone. */
    @Synchronized fun deleteAll(context: Context) {
        PrivateDataProfiles.forEach { clearProfile(context, it) }
        eraseLegacy(context)
    }

    private fun update(context: Context, profile: String, items: List<CopiedText>) {
        write(context, profile, snapshot(context, profile).copy(items = items))
        changed?.invoke()
    }

    private fun publish() {
        changes.value++
        changed?.invoke()
    }

    private fun snapshot(context: Context, profile: String) = loaded.getOrPut(profile) { read(targetFile(context, profile)) }

    private fun read(target: File): Snapshot = runCatching {
        val json = JSONObject(String(AtomicFile(target).readFully()))
        val list = json.getJSONArray("items")
        val items = List(list.length()) { i ->
            list.getJSONObject(i).let { CopiedText(it.getString("text"), it.getLong("at"), it.optBoolean("pinned")) }
        }
        Snapshot(json.optLong("seen"), items)
    }.getOrDefault(Snapshot(0, emptyList()))

    private fun write(context: Context, profile: String, snapshot: Snapshot) {
        if (loaded[profile]?.items != snapshot.items) changes.value++
        loaded[profile] = snapshot
        persistence.save(targetFile(context, profile), snapshot)
    }

    private fun writeSnapshot(target: File, snapshot: Snapshot) {
        val json = JSONObject().put("seen", snapshot.seen).put("items", JSONArray().apply {
            snapshot.items.forEach { put(JSONObject().put("text", it.text).put("at", it.copiedAt).put("pinned", it.pinned)) }
        })
        val bytes = json.toString().toByteArray()
        val f = AtomicFile(target)
        runCatching {
            val out = f.startWrite()
            try {
                out.write(bytes)
                f.finishWrite(out)
            } catch (t: Throwable) {
                f.failWrite(out)
                throw t
            }
        }
    }
}
