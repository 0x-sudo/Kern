package ly.anoma.hex

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import ly.anoma.hex.keyboard.KeyDesign
import ly.anoma.hex.keyboard.LayoutFile
import ly.anoma.hex.keyboard.StudioStyle
import ly.anoma.hex.keyboard.StudioTheme

internal data class TransferChange(val field: TransferField, val before: Any?, val after: Any?) {
    fun reverse() = copy(before = after, after = before)
}

internal enum class TransferWrite { Saved, Stale, RolledBack, RollbackFailed }

/** Saves only reviewed keys. Compare current values again at apply/undo, and compensate if a store cannot save. */
internal class TransferRepository(
    private val read: (String, Set<String>) -> Map<String, *>,
    private val normalise: (TransferField, Any?) -> Any? = { _, value -> value },
    private val guard: (List<TransferChange>, () -> TransferWrite) -> TransferWrite = { _, run -> run() },
    private val commit: (String, Map<String, Any?>) -> Boolean,
) {
    fun capture(kind: TransferKind, personal: Boolean, custom: Boolean = false): TransferFile = synchronized(lock) {
        val eligible = transferFields.values.filter {
            (kind == TransferKind.Backup || it.pack) && (personal || !it.personal) &&
                (it.design == null || kind == TransferKind.Pack && custom)
        }
        val stores = snapshots(eligible)
        val values = buildMap {
            for (field in eligible) {
                val value = stores.getValue(field.store)[field.key]
                if (field.design == null || value != null) put(field.id, value)
            }
        }
        TransferFile(kind, values)
    }

    fun preview(file: TransferFile): List<TransferChange> = synchronized(lock) {
        val fields = transferFields.values.filter { it.id in file.values }
        val stores = snapshots(fields)
        fields.mapNotNull { field ->
            val before = stores.getValue(field.store)[field.key]
            val after = normalise(field, file.values[field.id])
            if (before == after) null else TransferChange(field, before, after)
        }
    }

    fun apply(changes: List<TransferChange>): TransferWrite = synchronized(lock) {
        guard(changes) { applyChanges(changes) }
    }

    private fun applyChanges(changes: List<TransferChange>): TransferWrite {
        // Layouts are separate atomic files, so a read failure in one cannot prevent compensating another.
        val batches = changes.groupBy { (field) ->
            val file = if (field.design == TransferDesign.Layout) field.key else null
            field.store to file
        }
        val originals = snapshots(changes.map { it.field })
        if (changes.any { originals.getValue(it.field.store)[it.field.key] != it.before }) return TransferWrite.Stale

        val attempted = mutableListOf<Triple<String, Map<String, Any?>, Map<String, Any?>>>()
        for ((location, batch) in batches) {
            val store = location.first
            val original = originals.getValue(store)
            val writes = batch.associate { it.field.key to it.after }.toMutableMap()
            // The words editor uses this counter to reload. Invalidate its old, independent Undo snapshot.
            if (store == "speech" && wordsKeys.any { it in writes }) {
                writes["wordsUndo"] = null
                writes["wordsImports"] = ((original["wordsImports"] as? Int) ?: 0) + 1
            }
            val before = writes.keys.associateWith { original[it] }
            val current = readDuringWrite(store, before.keys)
            val stale = current == null || before.any { (key, value) -> current[key] != value }
            if (!stale) {
                attempted += Triple(store, before, writes)
                if (save(store, writes)) continue
            }
            if (attempted.isEmpty()) return TransferWrite.Stale
            var complete = true
            for ((done, old, written) in attempted.asReversed()) {
                val current = readDuringWrite(done, old.keys)
                if (current == null) {
                    complete = false
                    continue
                }
                // Keep unrelated edits that landed while writing or compensating.
                val rollback = old.filterKeys { current[it] == written[it] }
                if (rollback.isNotEmpty() && !save(done, rollback)) complete = false
                if (old.keys.any { it !in rollback && current[it] != old[it] }) complete = false
            }
            return if (complete) TransferWrite.RolledBack else TransferWrite.RollbackFailed
        }
        return TransferWrite.Saved
    }

    private fun readDuringWrite(store: String, keys: Set<String>): Map<String, *>? = try {
        read(store, keys)
    } catch (_: TransferInvalid) {
        null
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun snapshots(fields: List<TransferField>) =
        fields.groupBy(TransferField::store, TransferField::key).mapValues { (store, keys) -> read(store, keys.toSet()) }

    private fun save(store: String, values: Map<String, Any?>): Boolean =
        try { commit(store, values) } catch (_: IOException) { false }
        catch (_: SecurityException) { false } catch (_: TransferInvalid) { false }

    private companion object {
        val lock = Any()
        val wordsKeys = setOf("customVocabulary", "vocabularyTerms", "wordReplacements")
    }
}

internal fun transferRepository(context: Context): TransferRepository {
    fun prefs(store: String) = context.getSharedPreferences(store, Context.MODE_PRIVATE)
    val layoutStore = TransferDesign.Layout.store
    val themeStore = TransferDesign.Theme.store

    // Match KeyDesign's fixed file names. Read actual files even if the keyboard has not populated its cache.
    fun layout(profile: String): String? = synchronized(KeyDesign) {
        val target = AtomicFile(File(context.filesDir, "key-layout-$profile.json"))
        val text = try {
            target.openRead().use(LayoutFile::read)
        } catch (missing: FileNotFoundException) {
            if (target.baseFile.exists()) throw missing
            return@synchronized null
        } catch (_: IllegalArgumentException) {
            throw TransferInvalid(TransferProblem.Format)
        }
        if (text == "null") null else LayoutFile.encode(checkedLayout(text))
    }

    fun themes(profiles: Set<String>): Map<String, String> = synchronized(StudioTheme) {
        val stored = prefs(themeStore).all
        profiles.mapNotNull { profile ->
            val raw = stored[profile] ?: return@mapNotNull null
            val style = checkedTheme(raw)
            if (style == StudioStyle()) null else profile to style.encode()
        }.toMap()
    }

    return TransferRepository(
        read = { store, keys ->
            when (store) {
                layoutStore -> keys.associateWith(::layout)
                themeStore -> themes(keys)
                else -> prefs(store).all
            }
        },
        normalise = { field, value ->
            when (field.design) {
                TransferDesign.Layout -> LayoutFile.encode(checkedLayout(value))
                TransferDesign.Theme -> checkedTheme(value).encode()
                null -> value
            }
        },
        guard = { changes, run ->
            // The owners use these same locks. Keep the stale check, write and compensation together.
            val saveThemes = { if (changes.any { it.field.design == TransferDesign.Theme }) synchronized(StudioTheme, run) else run() }
            if (changes.any { it.field.design == TransferDesign.Layout }) synchronized(KeyDesign, saveThemes) else saveThemes()
        },
    ) { store, values ->
        if (store == layoutStore) {
            for ((profile, value) in values) KeyDesign.save(context, profile, value?.let(::checkedLayout))
            true
        } else {
            val edit = prefs(store).edit()
            for ((key, value) in values) {
                when (value) {
                    null -> edit.remove(key)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is String -> edit.putString(key, value)
                    else -> throw IOException("Unexpected transfer preference type")
                }
            }
            if (!edit.commit()) false else {
                if (store == themeStore) for ((profile, value) in values) {
                    // Refresh the live theme cache through its owner. It writes the same canonical value.
                    StudioTheme.save(context, profile, value?.let(::checkedTheme) ?: StudioStyle())
                }
                true
            }
        }
    }
}

private fun checkedLayout(value: Any?) =
    (value as? String)?.let(::transferLayout) ?: throw TransferInvalid(TransferProblem.Format)

private fun checkedTheme(value: Any?) =
    (value as? String)?.let(::transferTheme) ?: throw TransferInvalid(TransferProblem.Format)
