package ly.anoma.hex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
    SectionTitle("Profile")
    ConnectedChoices(listOf("Chat", "Work", "Code"), profile.name, profiles = true) {
        profile = TypingProfile.valueOf(it)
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
            Toggle(stringResource(R.string.voice_studio_review), null,
                review) { review = it; store.review = it }
            Rule()
            Toggle(stringResource(R.string.voice_studio_translate), stringResource(R.string.voice_studio_translate_detail),
                translate) { translate = it; store.translate = it }
        }
        SectionTitle(stringResource(R.string.voice_studio_styles))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceStyle.entries.forEach { choice ->
                ChoiceChip(stringResource(choice.title), style.style == choice) {
                    style = style.copy(style = choice); store.style = style
                }
            }
        }
        if (style.style != VoiceStyle.Custom) {
            Label(stringResource(style.style.detail), muted = true, size = 14)
        } else {
            Card {
                Toggle(stringResource(R.string.voice_studio_custom_polish), null, style.customPolish) {
                    style = style.copy(customPolish = it); store.style = style
                }
                Rule()
                Toggle(stringResource(R.string.voice_studio_custom_lists), null, style.customLists) {
                    style = style.copy(customLists = it); store.style = style
                }
            }
        }
        SectionTitle(stringResource(R.string.voice_studio_cards))
        if (cards.isNotEmpty()) Card {
            cards.forEach { card ->
                Entry(stringResource(R.string.voice_studio_remove_card, card.heard), card.write, value = "×",
                    action = { cards = store.cards - card; store.cards = cards })
            }
        }
        SettingsPanel {
            val draft = WordReplacements.cleaned(heard, written)
            val problem = WordReplacements.problem(draft, cards)
            if (cards.isEmpty()) Label(stringResource(R.string.voice_studio_cards_detail), size = 14, muted = true)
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

@Composable private fun StudioInput(value: String, label: String, singleLine: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = singleLine, maxLines = 4,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp))
}
