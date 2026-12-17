package ly.anoma.hex

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class Section(val name: String, val hint: String, val tags: String = "")

private const val REACH = "Reach and gestures"
internal const val APPEARANCE = "Appearance"
private val reach = Section(REACH, "One-handed mode, split keys and cursor control", "one hand split floating trackpad cursor space drag motor")
private val appearance = Section(APPEARANCE, "Colors, fonts, icons and key shapes", "solar icon style bold duotone outline linear broken system colors dark theme wallpaper reduce motion bigger keys font size haptics oled google sans flex system font typeface import ttf otf")

@Composable
internal fun StudioShortcutRows(open: (String) -> Unit) {
    Entry(appearance.name, "Colors, fonts, icons and key shapes", action = { open(appearance.name) })
    Rule()
    Entry(reach.name, "One hand, split layout and cursor control", action = { open(reach.name) })
}

private val sections = listOf(
    Section("Profiles", "Choose how each app types and learns", "shield incognito automatic rules private work chat code"),
    Section("Private data", "Dictionary, learning, clipboard and deletion", "forget reset erase memory words names shelf history swiftkey words personal dictionary"),
    Section("Layout designer", "Move keys and assign flicks and holds", "qwerty dvorak azerty colemak remap custom arrangement"),
    Section("Layers", "Program symbol, code and navigation keys", "esc arrow developer terminal tab math"),
    Section("Language tools", "Dictionaries and alternate spellings", "bilingual transliteration multilingual swipe names"),
    Section("Templates and tools", "Build shortcuts and text transformations", "snippets recipe date fields calculator macro edit"),
    Section("Voice editing", "Review speech and customize how it reads", "dictation commands spell pronunciation meeting"),
    Section("Long dictation", "Set recording and pause behavior", "voice continuous duration minutes"),
    Section("Speech models", "Manage offline voice packs", "whisper parakeet fast english model import faster english dictation pick the english model for this phone"),
    Section("Rewrite and translate", "Work on selected text on this device", "local ai language translation"),
    Section("Handwriting and images", "Recognize text locally and review the result", "ocr photo scan draw"),
    Section("Accessible typing", "Practice large targets and alternative input", "talkback scan switch dwell motor"),
    Section("Typing practice", "Compare accuracy on sample phrases", "test too many typos calibration speed"),
    Section("Backup and transfer", "Review, encrypt and restore your settings", "export import pack passphrase")
)

private val classic = listOf(
    Section("Keyboard", "Height, language, autocorrect and key feedback", "bigger keys popups keyboard layout height auto-capitalisation autocorrect spatial autocorrect swipe typing suggest swear words personal dictionary key pop-ups haptics key sounds click volume mute silent show microphone key mic key permission"),
    Section("Dictation", "Voice language, punctuation and vocabulary", "notes casual spanish verbatim style dictation language lowercase format lists spoken punctuation end with a period translate what i say clean up what i say custom vocabulary word replacements words file"),
    Section("Labs", "Fine controls for typing and interactions", "calculator suggestions calculate or convert hardware keyboard symbols on letter keys number row local currency emoji suggestions emoji search emoji favourites keyboard tools keyboard tools between words smart quotes delete swiped words letter by letter delete words when held hold delay hold space punctuation after autocorrect space after punctuation click when a hold opens tick while sliding closing quotes take the space swiftkey layout compact german layout hungarian qwerty layout arabic layout learn new words looser fast taps letters over the space bar as spaces whole word one key off adaptive touch clipboard history offer what i just copied password manager suggestions hex key on the left volume in the hex menu recent languages first custom height key colors keypress vibration strength test keyboard on home automatic listens for the language learn from my fixes dictate from quick settings speech recognizer for apps dictation sounds signature voice-only mode answer apps’ speech requests voice bar from the hex menu open as the voice bar"),
    Section("Privacy", "How Kern handles your data", "licences safety")
)

@Composable
internal fun StudioPage(name: String?, query: String, search: (String) -> Unit, open: (String) -> Unit, original: (String) -> Unit) {
    if (name == null) {
        OutlinedTextField(query, { search(it.take(100)) }, Modifier.fillMaxWidth(),
            label = { Text("Find a setting") }, placeholder = { Text("Try “bigger keys”") },
            singleLine = true, shape = RoundedCornerShape(20.dp))
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        fun Section.matches() = words.all { word -> "${this.name} $hint $tags".contains(word, ignoreCase = true) }
        val tools = (if (words.isEmpty()) sections else listOf(reach, appearance) + sections).filter { it.matches() }
        val settings = if (words.isEmpty()) emptyList() else classic.filter { it.matches() }
        if (tools.isEmpty() && settings.isEmpty()) Text("No matching settings. Try a shorter phrase.")
        if (tools.isNotEmpty()) Card {
            tools.forEachIndexed { i, section ->
                if (i > 0) Rule()
                Entry(section.name, section.hint, action = { open(section.name) })
            }
        }
        if (settings.isNotEmpty()) {
            Label(stringResource(R.string.home_keyboard_settings), weight = FontWeight.SemiBold,
                lines = Int.MAX_VALUE, mod = Modifier.padding(horizontal = 16.dp).semantics { heading() })
            Card {
                settings.forEachIndexed { i, section ->
                    if (i > 0) Rule()
                    Entry(section.name, section.hint, action = { original(section.name) })
                }
            }
        }
        return
    }
    if (name in listOf("Profiles", "Layout designer", REACH, "Layers", "Language tools", "Templates and tools")) {
        TryKeyboard()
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
        "Speech models" -> OfflineModels()
        "Rewrite and translate" -> RewriteStudio()
        "Handwriting and images" -> VisionStudio()
        "Accessible typing" -> AccessStudio()
        "Typing practice" -> PracticeStudio()
        "Backup and transfer" -> TransferStudio()
    }
}

@Composable
internal fun TryKeyboard() {
    var sample by remember { mutableStateOf("") }
    OutlinedTextField(sample, { sample = it.take(1000) }, Modifier.fillMaxWidth(), maxLines = 3,
        label = { Text("Try the keyboard") }, shape = RoundedCornerShape(18.dp))
}
