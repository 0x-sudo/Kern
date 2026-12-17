package ly.anoma.hex

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.SpokenText
import ly.anoma.hex.speech.WordReplacements

@Composable internal fun VoiceStudio() {
    val context = LocalContext.current
    var profile by remember {
        mutableStateOf(TypingProfile.from(Profiles.active)?.takeUnless { it == TypingProfile.Private } ?: TypingProfile.Chat)
    }
    if (Profiles.shielded) {
        Entry(stringResource(R.string.voice_studio), stringResource(R.string.voice_studio_private))
        return
    }
    Card {
        Entry(stringResource(R.string.voice_studio), stringResource(R.string.voice_studio_detail))
        TypingProfile.entries.filter { it != TypingProfile.Private }.forEach { choice ->
            Entry(stringResource(R.string.voice_studio_profile, choice.name),
                value = if (profile == choice) "✓" else "", action = { profile = choice })
        }
    }
    key(profile) {
        val store = remember(context) { VoiceStudioStore(context, profile.name) }
        val speech = remember(context) { SpeechPreferences(context) }
        var style by remember { mutableStateOf(store.style) }
        var review by remember { mutableStateOf(store.review) }
        var translate by remember { mutableStateOf(store.translate) }
        var cards by remember { mutableStateOf(store.cards) }
        var heard by remember { mutableStateOf("") }
        var written by remember { mutableStateOf("") }
        var example by remember { mutableStateOf("") }

        Card {
            Toggle(stringResource(R.string.voice_studio_review), stringResource(R.string.voice_studio_review_detail),
                review) { review = it; store.review = it }
            Rule()
            Toggle(stringResource(R.string.voice_studio_translate), stringResource(R.string.voice_studio_translate_detail),
                translate, noteLines = 5) { translate = it; store.translate = it }
        }
        Card {
            Entry(stringResource(R.string.voice_studio_styles))
            VoiceStyle.entries.forEach { choice ->
                Entry(stringResource(choice.title), stringResource(choice.detail),
                    value = if (style.style == choice) "✓" else "", action = {
                        style = style.copy(style = choice); store.style = style
                    })
            }
            if (style.style == VoiceStyle.Custom) {
                Toggle(stringResource(R.string.voice_studio_custom_polish), null, style.customPolish) {
                    style = style.copy(customPolish = it); store.style = style
                }
                Toggle(stringResource(R.string.voice_studio_custom_lists), null, style.customLists) {
                    style = style.copy(customLists = it); store.style = style
                }
            }
        }
        Card {
            Entry(stringResource(R.string.voice_studio_cards), stringResource(R.string.voice_studio_cards_detail))
            cards.forEach { card ->
                Entry(stringResource(R.string.voice_studio_remove_card, card.heard), card.write, value = "×",
                    action = { cards = store.cards - card; store.cards = cards })
            }
            val draft = WordReplacements.cleaned(heard, written)
            val problem = WordReplacements.problem(draft, cards)
            Column(Modifier.padding(horizontal = 16.dp)) {
                StudioInput(heard, stringResource(R.string.voice_studio_heard), singleLine = true) { heard = it.take(256) }
                StudioInput(written, stringResource(R.string.voice_studio_written), singleLine = true) { written = it.take(512) }
                if (problem == null) Action(stringResource(R.string.voice_studio_add_card)) {
                    val latest = store.cards
                    if (WordReplacements.problem(draft, latest) == null) {
                        cards = latest + draft; store.cards = cards; heard = ""; written = ""
                    }
                } else if (heard.isNotBlank() && written.isNotBlank()) {
                    Label(stringResource(when (problem) {
                        WordReplacements.Problem.Duplicate -> R.string.voice_studio_duplicate_card
                        WordReplacements.Problem.Full -> R.string.voice_studio_full_cards
                        else -> R.string.voice_studio_invalid_card
                    }), size = 13, muted = true, lines = 3)
                }
                StudioInput(example, stringResource(R.string.voice_studio_example)) { example = it.take(1200) }
                if (example.isNotBlank()) {
                    val previewCards = if (problem == null) cards + draft else cards
                    val options = style.options(speech.options(null)).copy(translate = false)
                    val preview = WordReplacements.apply(previewCards, SpokenText.format(example, options))
                    Label(stringResource(R.string.voice_studio_preview), muted = true, mod = Modifier.padding(top = 8.dp))
                    Label(preview, lines = Int.MAX_VALUE, mod = Modifier.padding(bottom = 16.dp))
                }
            }
        }
    }
}

@Composable private fun StudioInput(value: String, label: String, singleLine: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Label(label) }, singleLine = singleLine, maxLines = 4,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
}
