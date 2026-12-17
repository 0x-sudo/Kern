package ly.anoma.hex

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun StudioBanner(open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF183D35))
        .clickable(role = Role.Button, onClick = open).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("Keyboard studio", color = Color(0xFFDDFFB4), fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text("Profiles, layouts, gestures and private data", color = Color.White, fontSize = 14.sp)
        }
        Text("›", color = Color.White, fontSize = 28.sp)
    }
}

private data class Section(val name: String, val hint: String, val tags: String = "", val voice: Boolean = false)

private val sections = listOf(
    Section("Profiles", "Choose how each app types and learns", "shield incognito automatic rules private work chat code"),
    Section("Private data", "Dictionary, learning, clipboard and deletion", "forget reset erase memory words names shelf history swiftkey words personal dictionary"),
    Section("Layout designer", "Move keys and assign flicks and holds", "qwerty dvorak azerty colemak remap custom arrangement"),
    Section("Reach and gestures", "Adjust fit, selection and thumb reach", "one hand split floating trackpad cursor space drag motor"),
    Section("Appearance", "Colors, key shapes, labels and vibration", "dark theme high contrast bigger keys font size haptics oled"),
    Section("Layers", "Program symbol, code and navigation keys", "esc arrow developer terminal tab math"),
    Section("Language tools", "Dictionaries and alternate spellings", "bilingual transliteration multilingual swipe names"),
    Section("Templates and tools", "Build shortcuts and text transformations", "snippets recipe date fields calculator macro edit"),
    Section("Voice editing", "Review speech and customize how it reads", "dictation commands spell pronunciation meeting", true),
    Section("Long dictation", "Set recording and pause behavior", "voice continuous duration minutes", true),
    Section("Speech models", "Manage offline voice packs", "whisper parakeet fast english model import faster english dictation pick the english model for this phone", true),
    Section("Rewrite and translate", "Work on selected text on this device", "local ai language translation"),
    Section("Handwriting and images", "Recognize text locally and review the result", "ocr photo scan draw"),
    Section("Accessible typing", "Practice large targets and alternative input", "talkback scan switch dwell motor"),
    Section("Typing practice", "Compare accuracy on sample phrases", "test too many typos calibration speed"),
    Section("Backup and transfer", "Review, encrypt and restore your settings", "export import pack passphrase")
).filter { BuildConfig.VOICE || !it.voice }

private val classic = listOf(
    Section("Keyboard", "Height, language, autocorrect and key feedback", "bigger keys popups keyboard layout height auto-capitalisation autocorrect spatial autocorrect swipe typing suggest swear words personal dictionary key pop-ups haptics"),
    Section("Dictation", "Voice language, punctuation and vocabulary", "notes casual spanish verbatim style dictation language lowercase format lists spoken punctuation end with a period translate what i say clean up what i say custom vocabulary word replacements words file", true),
    Section("Labs", "Fine controls for typing and interactions", "calculator suggestions calculate or convert hardware keyboard symbols on letter keys number row local currency emoji suggestions emoji search emoji favourites keyboard tools keyboard tools between words smart quotes delete swiped words letter by letter delete words when held hold delay hold space punctuation after autocorrect space after punctuation click when a hold opens tick while sliding closing quotes take the space swiftkey layout compact german layout hungarian qwerty layout arabic layout learn new words looser fast taps letters over the space bar as spaces whole word one key off adaptive touch clipboard history offer what i just copied password manager suggestions hex key on the left volume in the hex menu recent languages first custom height key colors key click volume keypress vibration strength test keyboard on home" +
        if (BuildConfig.VOICE) " automatic listens for the language learn from my fixes dictate from quick settings speech recognizer for apps dictation sounds signature voice-only mode answer apps’ speech requests voice bar from the hex menu open as the voice bar" else ""),
    Section("Privacy", "How this edition handles your data", "licences safety")
).filter { BuildConfig.VOICE || !it.voice }

@Composable
internal fun StudioPage(name: String?, open: (String) -> Unit, original: (String) -> Unit) {
    if (name == null) {
        var query by remember { mutableStateOf("") }
        OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(),
            label = { Text("Find a setting") }, placeholder = { Text("Try “bigger keys”") },
            singleLine = true, shape = RoundedCornerShape(20.dp))
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        fun Section.matches() = words.all { word -> "${this.name} $hint $tags".contains(word, ignoreCase = true) }
        val tools = sections.filter { it.matches() }
        val settings = classic.filter { it.matches() }
        if (tools.isEmpty() && settings.isEmpty()) Text("No matching settings. Try a shorter phrase.")
        if (tools.isNotEmpty()) Card {
            tools.forEachIndexed { i, section ->
                if (i > 0) Rule()
                Entry(section.name, section.hint, action = { open(section.name) }, noteLines = 2, titleLines = 2)
            }
        }
        if (settings.isNotEmpty()) {
            Label("Keyboard settings", weight = FontWeight.SemiBold)
            Card {
                settings.forEachIndexed { i, section ->
                    if (i > 0) Rule()
                    Entry(section.name, section.hint, action = { original(section.name) }, noteLines = 2)
                }
            }
        }
        return
    }
    if (name in listOf("Profiles", "Layout designer", "Reach and gestures", "Appearance", "Layers", "Language tools", "Templates and tools")) {
        var sample by remember(name) { mutableStateOf("") }
        OutlinedTextField(sample, { sample = it.take(1000) }, Modifier.fillMaxWidth(), maxLines = 3,
            label = { Text("Try the keyboard") }, shape = RoundedCornerShape(18.dp))
    }
    when (name) {
        "Profiles" -> ProfileSettings()
        "Private data" -> PrivateDataSettings()
        "Layout designer" -> LayoutDesigner()
        "Reach and gestures" -> ReachSettings()
        "Appearance" -> ThemeStudio()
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