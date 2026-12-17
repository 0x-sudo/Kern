package ly.anoma.hex

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ly.anoma.hex.typing.ExtraWords
import ly.anoma.hex.keyboard.ClipboardHistory
import ly.anoma.hex.keyboard.RecentEmoji
import ly.anoma.hex.keyboard.Shelf
import ly.anoma.hex.speech.DictationFixStore
import ly.anoma.hex.speech.DictationFixes
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.typing.AdaptiveTouchStore
import ly.anoma.hex.typing.ImportedWords
import ly.anoma.hex.typing.PersonalDictionary
import ly.anoma.hex.typing.TypingPreferences
import ly.anoma.hex.words.WordsStore

internal val PrivateDataProfiles = TypingProfile.entries.map { it.name }

@Composable
internal fun PrivateDataSettings() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(Profiles.active) }
    SectionTitle("Profile")
    ConnectedChoices(PrivateDataProfiles, profile, profiles = true) { profile = it }

    key(profile) { ProfileData(context, profile) }
    DeviceData(context)
}

@Composable
private fun ProfileData(context: Context, profile: String) {
    val dictionary = remember(context) { PersonalDictionary.preferences(context) }
    val emoji = remember(context) { RecentEmoji.preferences(context) }
    val typing = remember(context) { context.getSharedPreferences("typing", Context.MODE_PRIVATE) }
    val dictionaryRevision = dataRevision(dictionary)
    val emojiRevision = dataRevision(emoji)
    val typingRevision = dataRevision(typing)
    val clipRevision by ClipboardHistory.revision.collectAsState()
    val shelfRevision by Shelf.revision.collectAsState()
    val entries = remember(dictionaryRevision) { PersonalDictionary.entries(context, profile) }
    val recents = remember(emojiRevision) { RecentEmoji.inspect(context, profile) }
    val pins = remember(emojiRevision) { RecentEmoji.inspectPins(context, profile) }
    val clips = remember(clipRevision) { ClipboardHistory.inspect(context, profile) }
    val shelf = remember(shelfRevision) { Shelf.inspect(context, profile) }
    val swipeRevision = dataRevision(remember(context) { context.getSharedPreferences("language_studio", Context.MODE_PRIVATE) })
    val swipe = remember(swipeRevision) { ExtraWords.settings(context, profile) }
    val rejected = remember(typingRevision) { rejectedCorrections(typing, profile) }

    DictionaryEditor(context, profile)
    for (learned in listOf(false, true)) key(learned) {
        val rows = entries.filter { it.learned == learned }.map { entry ->
            val title = entry.shortcut?.let { "$it → ${entry.word}" } ?: entry.word
            DataItem(title, entry.language) { PersonalDictionary.delete(context, profile, entry) }
        }
        DataCategory(if (learned) "Learned words" else "Private words and shortcuts", "Kept until erased.", rows) {
            PersonalDictionary.clear(context, profile, learned)
        }
    }
    DataCategory("Swipe words", "Approved and blocked words until erased.", (swipe.names + swipe.blocked).map { item ->
        DataItem(item, if (item in swipe.names) "Approved" else "Blocked") {
            ExtraWords.save(context, swipe.copy(names = swipe.names - item, blocked = swipe.blocked - item), profile)
        }
    }) { ExtraWords.save(context, swipe.copy(names = emptySet(), blocked = emptySet()), profile) }
    DataCategory("Recent emoji", "Up to 50 selections.", recents.map { emoji ->
        DataItem(emoji) { RecentEmoji.delete(context, profile, emoji) }
    }) { RecentEmoji.clear(context, profile) }
    DataCategory("Pinned emoji", "Kept until erased or replaced by newer pins.", pins.map { emoji ->
        DataItem(emoji) { RecentEmoji.deletePin(context, profile, emoji) }
    }) { RecentEmoji.clearPins(context, profile) }
    DataCategory("Session shelf", "Items you added. Clears on screen off or when Kern exits.", shelf.map { text ->
        DataItem(text) { Shelf.delete(profile, text) }
    }) { Shelf.clear(profile) }
    DataCategory("Clipboard history", "Recent text lasts one hour. Pins stay until erased.", clips.map { clip ->
        DataItem(clip.text, if (clip.pinned) "Pinned" else null) { ClipboardHistory.delete(context, clip.text, profile) }
    }) { ClipboardHistory.clearProfile(context, profile) }
    DataCategory("Rejected corrections", "Kept until erased. Kern stores fingerprints, not the original words.",
        rejected.entries.map { (key, count) ->
            DataItem(key.substringAfter('.'), "$count recorded") { typing.edit().remove(key).apply() }
        }) { eraseRejections(typing, profile) }
    val count = entries.size + recents.size + pins.size + shelf.size + clips.size + rejected.size + swipe.names.size + swipe.blocked.size
    if (count > 0) {
        var confirm by remember { mutableStateOf(false) }
        OutlinedButton(onClick = { confirm = true }) { Text("Erase all $profile data") }
        if (confirm) EraseConfirmation(
            title = "Erase all $profile data?",
            label = "Erase $profile",
            dismiss = { confirm = false },
            detail = "Deletes this profile’s dictionary, swipe words, emoji, shelf, clipboard history and rejected corrections.",
        ) {
            PersonalDictionary.clear(context, profile)
            RecentEmoji.clear(context, profile)
            RecentEmoji.clearPins(context, profile)
            Shelf.clear(profile)
            ClipboardHistory.clearProfile(context, profile)
            ExtraWords.save(context, swipe.copy(names = emptySet(), blocked = emptySet()), profile)
            eraseRejections(typing, profile)
            confirm = false
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DictionaryEditor(context: Context, profile: String) {
    val scope = rememberCoroutineScope()
    var word by remember { mutableStateOf("") }
    var shortcut by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val importedPrefs = remember(context) { context.getSharedPreferences("typing", Context.MODE_PRIVATE) }
    val importedRevision = dataRevision(importedPrefs)

    fun copy(fromAndroid: Boolean) {
        if (importing) return
        importing = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                if (fromAndroid) PersonalDictionary.importAndroid(context, profile)
                else PersonalDictionary.importSwiftKey(context, profile)
            }
            status = if (copied == null && fromAndroid) "Import did not complete. Android may restrict access to its dictionary."
            else if (copied == null) "Import did not complete."
            else if (copied == 0) "No new entries copied."
            else "Copied $copied entries to $profile."
            importing = false
        }
    }

    SectionTitle("Add to $profile")
    SettingsPanel {
        DataField(word, "Word or phrase") { word = it.take(1_001); status = "" }
        DataField(shortcut, "Shortcut (optional)") { shortcut = it.take(65); status = "" }
        Button(shapes = ButtonDefaults.shapesFor(40.dp), onClick = {
            if (PersonalDictionary.put(context, profile, word, shortcut)) {
                word = ""; shortcut = ""; status = "Saved to $profile."
            } else status = "Enter a supported word or shortcut. The profile can store up to 5,000 entries."
        }) { Text("Save entry") }
        if (status.isNotEmpty()) {
            Label(status, lines = Int.MAX_VALUE, mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    Card {
        Entry("Copy from Android dictionary", "Copies to $profile without changing Android’s dictionary.",
            action = if (importing) null else ({ copy(true) }))
        if (remember(importedRevision) { ImportedWords.count(context) } > 0) {
            Rule()
            Entry("Copy saved SwiftKey words", action = if (importing) null else ({ copy(false) }))
        }
    }
}

@Composable
private fun DeviceData(context: Context) {
    val typing = remember(context) { context.getSharedPreferences("typing", Context.MODE_PRIVATE) }
    val speech = remember(context) { context.getSharedPreferences("speech", Context.MODE_PRIVATE) }
    val touch = remember(context) { context.getSharedPreferences(AdaptiveTouchStore.FILE, Context.MODE_PRIVATE) }
    val typingRevision = dataRevision(typing)
    val speechRevision = dataRevision(speech)
    val touchRevision = dataRevision(touch)
    val clipRevision by ClipboardHistory.revision.collectAsState()
    var emojiRevision by remember { mutableIntStateOf(0) }

    SectionTitle("Shared across profiles")
    Label("Erasing a profile keeps these items and Android’s clipboard and dictionary.", muted = true, lines = Int.MAX_VALUE)
    val touchPresent = remember(touchRevision) { AdaptiveTouchStore.stored(context) }
    DataCategory("Touch averages", "Average tap positions only. Kept until erased.",
        if (touchPresent) listOf(DataItem("Touch model")) else emptyList()) { AdaptiveTouchStore.clear(context) }
    val fastGain = remember(typingRevision) { typing.contains(TypingPreferences.FAST_TAPS_GAIN) }
    DataCategory("Fast taps calibration", "Kept until erased.", if (fastGain) listOf(DataItem("One timing calibration")) else emptyList()) {
        TypingPreferences(context).forgetFastTapsGain()
    }

    val records = remember(speechRevision) { DictationFixes.decode(speech.getString(VOICE_FIXES, null).orEmpty()) }
    DataCategory("Learned voice pairs", "Up to ${DictationFixes.maxRecords} recorded pairs, including pairs still below the learning threshold.",
        records.map { record ->
            DataItem("${record.heard} → ${record.meant}", "${record.count} recorded") {
                val remaining = DictationFixes.decode(speech.getString(VOICE_FIXES, null).orEmpty()).filterNot { it.id == record.id }
                speech.edit().putString(VOICE_FIXES, DictationFixes.encode(remaining)).apply()
                DictationFixStore(context).disable(record.id, false)
            }
        }) { DictationFixStore(context).clear() }

    val options = remember(context) { SpeechPreferences(context) }
    val vocabulary = remember(speechRevision) { options.vocabularyTerms.map { term ->
        DataItem(term) { options.vocabularyTerms = options.vocabularyTerms - term; WordsStore(context).edited() }
    } }
    DataCategory("Custom voice vocabulary", "Words you added. Kept until erased.", vocabulary) {
        options.vocabularyTerms = emptyList()
        WordsStore(context).edited()
    }
    val replacements = remember(speechRevision) { options.wordReplacements.map { replacement ->
        DataItem("${replacement.heard} → ${replacement.write}") {
            options.wordReplacements = options.wordReplacements - replacement
            WordsStore(context).edited()
        }
    } }
    DataCategory("Voice replacements", "Replacements you added. Kept until erased.", replacements) {
        options.wordReplacements = emptyList()
        WordsStore(context).edited()
    }
    val languageCount = remember(speechRevision) { options.recentLanguages.size }
    DataCategory("Recent voice languages", "Used for the language menu.", count = languageCount) { options.recentLanguages = emptyList() }

    val oldClips = remember(clipRevision) { ClipboardHistory.legacyCount(context) }
    DataCategory("Old clipboard history", "From before profile separation. Hidden from the keyboard.", count = oldClips) {
        ClipboardHistory.eraseLegacy(context)
    }
    val oldEmoji = remember(typingRevision, emojiRevision) {
        RecentEmoji.legacyRecents(context).size + TypingPreferences(context).pinnedEmoji.size
    }
    DataCategory("Old emoji data", "From before profile separation.", count = oldEmoji) {
        RecentEmoji.eraseLegacy(context)
        typing.edit().remove(TypingPreferences.PINNED_EMOJI).apply()
        emojiRevision++
    }
    val imported = remember(typingRevision) { ImportedWords.count(context) }
    DataCategory("Saved SwiftKey import", "A local copy. Erasing this does not remove entries already copied to a profile.", count = imported) {
        ImportedWords.clear(context)
    }
    Card {
        Entry("Android personal dictionary", "Kern can copy entries only when you ask. Use Android settings to inspect or erase the system dictionary.",
            value = "↗", action = {
                try { context.startActivity(Intent(Settings.ACTION_USER_DICTIONARY_SETTINGS)) }
                catch (_: ActivityNotFoundException) { }
            })
    }
}

private const val VOICE_FIXES = "dictationFixes"
private val correctionHash = Regex("[A-Za-z0-9+/]{43}=")

private fun rejectedCorrections(prefs: SharedPreferences, profile: String): Map<String, *> {
    val prefix = if (profile == "Chat") "" else "$profile."
    return prefs.all.filter { (key, value) -> value is Int && key.startsWith(prefix) &&
        correctionHash.matches(key.removePrefix(prefix)) }
}

private fun eraseRejections(prefs: SharedPreferences, profile: String) {
    val edit = prefs.edit()
    rejectedCorrections(prefs, profile).keys.forEach { edit.remove(it) }
    edit.apply()
}

private data class DataItem(val title: String, val note: String? = null, val delete: (() -> Unit)? = null)

@Composable
private fun DataCategory(title: String, retention: String, items: List<DataItem> = emptyList(),
                         count: Int = items.size, clear: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var shown by remember { mutableIntStateOf(25) }
    Card {
        Entry("$title ($count)", if (expanded) retention else null, value = if (expanded) "−" else "+", action = {
            expanded = !expanded
            confirming = false
            shown = 25
        })
        if (expanded) {
            for (item in items.take(shown)) {
                Rule()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label(item.title + (item.note?.let { "\n$it" } ?: ""), size = 14,
                        lines = 6, mod = Modifier.weight(1f))
                    item.delete?.let { erase -> TextButton(onClick = erase) { Text("Erase") } }
                }
            }
            if (items.size > shown || count > 0) {
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (items.size > shown) TextButton(onClick = { shown += 25 }) { Text("Show 25 more") }
                    if (count > 0) TextButton(onClick = { confirming = true }) { Text("Erase all") }
                }
            }
        }
    }
    if (confirming && count > 0) EraseConfirmation(
        title = "Erase $title?", label = "Erase all", dismiss = { confirming = false },
    ) {
        clear()
        confirming = false
    }
}

@Composable
private fun dataRevision(prefs: SharedPreferences): Int {
    var revision by remember(prefs) { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return revision
}

@Composable
private fun EraseConfirmation(
    title: String,
    label: String,
    dismiss: () -> Unit,
    detail: String? = null,
    erase: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = if (detail == null) null else ({ Text(detail) }),
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = erase) { Text(label) } },
    )
}

@Composable
private fun DataField(value: String, hint: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(),
        label = { Text(hint) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
}
