package ly.anoma.hex

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class Section(val name: String, val hint: String, val tags: String = "")

internal const val REACH = "Reach and gestures"
internal const val APPEARANCE = "Appearance"
private val reach = Section(REACH, "One-handed mode, split keys and cursor control", "one hand split floating trackpad cursor space drag motor")
private val appearance = Section(APPEARANCE, "Colors, fonts, icons and key shapes", "solar icon style bold duotone outline linear broken system colors dark theme wallpaper reduce motion bigger keys font size haptics oled google sans flex system font typeface import ttf otf")

private val sections = listOf(
    Section("Profiles", "Choose how each app types and learns", "shield incognito automatic rules private work chat code"),
    Section("Private data", "Dictionary, learning, clipboard and deletion", "forget reset erase memory words names shelf history swiftkey words personal dictionary"),
    Section("Layout designer", "Move keys and assign flicks and holds", "qwerty dvorak azerty colemak remap custom arrangement"),
    Section("Layers", "Program symbol, code and navigation keys", "esc arrow developer terminal tab math"),
    Section("Language tools", "Dictionaries and alternate spellings", "bilingual transliteration multilingual swipe names"),
    Section("Templates and tools", "Build shortcuts and text transformations", "snippets recipe date fields calculator macro edit"),
    Section("Voice editing", "Review speech and customize how it reads", "dictation commands spell pronunciation meeting"),
    Section("Long dictation", "Set recording and pause behavior", "voice continuous duration minutes"),
    Section(PACKS, "Manage dictionaries and offline models", "download packs dictionaries dictionary languages german portuguese french norwegian spanish italian qwen whisper parakeet fast english model import faster english dictation pick the english model for this phone"),
    Section("Rewrite and translate", "Work on selected text on this device", "local ai language translation"),
    Section("Handwriting and images", "Recognize text locally and review the result", "ocr photo scan draw"),
    Section("Accessible typing", "Practice large targets and alternative input", "talkback scan switch dwell motor"),
    Section("Typing practice", "Compare accuracy on sample phrases", "test too many typos calibration speed"),
    Section("Backup and transfer", "Review, encrypt and restore your settings", "export import pack passphrase")
)

private val classic = listOf(
    Section("Keyboard", "Height, language, autocorrect and key feedback", "bigger keys popups keyboard layout height auto-capitalisation autocorrect spatial autocorrect swipe typing suggest swear words personal dictionary key pop-ups haptics key sounds click volume mute silent show microphone key mic key permission"),
    Section("Dictation", "Voice language, punctuation and vocabulary", "notes casual spanish verbatim style dictation language lowercase format lists spoken punctuation end with a period translate what i say clean up what i say custom vocabulary word replacements words file"),
    Section("Labs", "Advanced settings"),
    Section("Privacy", "How Kern handles your data", "licences safety")
)

@Composable
internal fun StudioPage(name: String?, query: String, search: (String) -> Unit, open: (String) -> Unit, original: (Page) -> Unit) {
    if (name == null) {
        OutlinedTextField(query, { search(it.take(100)) }, Modifier.fillMaxWidth(),
            leadingIcon = { Icon(painterResource(LocalIcons.current.actionSearch), null) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { search("") }) { Icon(painterResource(LocalIcons.current.cancel), "Clear search") }
            }),
            label = { Text("Find a setting") }, singleLine = true, shape = RoundedCornerShape(24.dp))
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        fun matches(text: String) = words.all { text.contains(it, ignoreCase = true) }
        val tools = (if (words.isEmpty()) sections else listOf(reach, appearance) + sections)
            .filter { matches("${it.name} ${it.hint} ${it.tags}") }
        val settings = if (words.isEmpty()) emptyList() else classic.filter { matches("${it.name} ${it.hint} ${it.tags}") }
        val labs = if (words.isEmpty()) emptyList() else Page.entries.filter {
            it.keywords.isNotEmpty() && matches("Labs ${stringResource(it.title)} ${it.keywords}")
        }
        if (tools.isEmpty() && settings.isEmpty() && labs.isEmpty()) Text("No matches")
        if (settings.isNotEmpty() || labs.isNotEmpty()) {
            SectionTitle("Settings")
            Card {
                settings.forEachIndexed { i, section ->
                    if (i > 0) Rule()
                    Entry(section.name, action = { original(Page.valueOf(section.name)) })
                }
                labs.forEachIndexed { i, lab ->
                    if (i > 0 || settings.isNotEmpty()) Rule()
                    Entry(stringResource(lab.title), action = { original(lab) })
                }
            }
        }
        val icons = LocalIcons.current
        for ((group, entries) in tools.groupBy { section ->
            when (section.name) {
                "Profiles", "Private data", "Backup and transfer" -> "My data"
                "Voice editing", "Long dictation", PACKS, "Rewrite and translate", "Handwriting and images" -> "Voice & text"
                else -> "Typing"
            }
        }) {
            SectionTitle(group)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                entries.forEachIndexed { i, section ->
                    val icon = when (section.name) {
                        "Profiles" -> icons.settings
                        "Private data" -> icons.lock
                        "Backup and transfer" -> icons.download
                        "Layers", "Templates and tools" -> icons.tools
                        "Language tools", PACKS -> icons.packs
                        "Voice editing", "Long dictation" -> icons.mic
                        "Rewrite and translate" -> icons.stars
                        "Handwriting and images" -> icons.clipboard
                        "Accessible typing", REACH -> icons.reach
                        APPEARANCE -> icons.palette
                        else -> icons.keyboard
                    }
                    SettingsLink(section.name, icon, i, entries.size) { open(section.name) }
                }
            }
        }
        return
    }
    when (name) {
        "Profiles" -> ProfileSettings()
        "Private data" -> PrivateDataSettings()
        "Layout designer" -> LayoutDesigner()
        REACH -> ReachSettings()
        "Layers" -> LayerStudio()
        "Language tools" -> LanguageStudio()
        "Templates and tools" -> RecipeStudio()
        "Voice editing" -> VoiceStudio()
        "Long dictation" -> LongVoiceSettings()
        "Rewrite and translate" -> RewriteStudio()
        "Handwriting and images" -> VisionStudio()
        "Accessible typing" -> AccessStudio()
        "Typing practice" -> PracticeStudio()
        "Backup and transfer" -> TransferStudio()
    }
    if (name in listOf("Profiles", "Layout designer", REACH, "Layers", "Language tools", "Templates and tools")) {
        TryKeyboard()
    }
}

@Composable
internal fun TryKeyboard() {
    var sample by remember { mutableStateOf("") }
    OutlinedTextField(sample, { sample = it.take(1000) }, Modifier.fillMaxWidth(), maxLines = 3,
        label = { Text("Try the keyboard") }, shape = RoundedCornerShape(18.dp))
}
