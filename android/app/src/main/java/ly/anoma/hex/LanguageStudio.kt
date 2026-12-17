package ly.anoma.hex

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import ly.anoma.hex.typing.ExtraWords
import ly.anoma.hex.typing.PrivateSwipeIndex
import ly.anoma.hex.typing.Romanized

@Composable
internal fun LanguageStudio() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf(Profiles.active.takeUnless { it == "Private" } ?: "Chat") }
    var options by remember(context, profile) { mutableStateOf(ExtraWords.settings(context, profile)) }
    var draft by remember { mutableStateOf("") }
    fun save(updated: ExtraWords.Settings) {
        ExtraWords.save(context, updated, profile)
        options = updated
    }

    Label(stringResource(R.string.language_studio_secondary), weight = FontWeight.Medium)
    Card {
        Entry(stringResource(R.string.language_studio_off), stringResource(R.string.language_studio_secondary_note),
            value = if (options.secondary.isEmpty()) "✓" else "",
            action = { save(options.copy(secondary = "", contextRerank = false)) },
            noteLines = 3)
        for (code in ExtraWords.languages) {
            Rule()
            Entry(stringResource(studioLanguage(code)), value = if (options.secondary == code) "✓" else "",
                action = { save(options.copy(secondary = code, contextRerank = code != "pl" && options.contextRerank)) })
        }
        Rule()
        Toggle(stringResource(R.string.language_studio_context), stringResource(R.string.language_studio_context_note),
            on = options.contextRerank, enabled = options.secondary.isNotEmpty() && options.secondary != "pl", noteLines = 4) {
            save(options.copy(contextRerank = it))
        }
    }

    Label(stringResource(R.string.language_studio_transliteration), weight = FontWeight.Medium)
    Card {
        Entry(stringResource(R.string.language_studio_off), stringResource(R.string.language_studio_transliteration_note),
            value = if (options.transliteration.isEmpty()) "✓" else "",
            action = { save(options.copy(transliteration = "")) }, noteLines = 3)
        for (code in Romanized.languages) {
            Rule()
            Entry(stringResource(studioLanguage(code)), value = if (options.transliteration == code) "✓" else "",
                action = { save(options.copy(transliteration = code)) })
        }
    }

    Label(stringResource(R.string.language_studio_swipe), weight = FontWeight.Medium)
    Card {
        for (name in listOf("Chat", "Work", "Code")) {
            Entry(name, value = if (name == profile) "✓" else "", action = { draft = ""; profile = name })
        }
    }
    Label(stringResource(R.string.language_studio_swipe_note, PrivateSwipeIndex.LIMIT), size = 13, muted = true, lines = Int.MAX_VALUE)
    OutlinedTextField(draft, { if (it.length <= 64) draft = it }, modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.language_studio_swipe_word)) }, singleLine = true)
    val word = PrivateSwipeIndex.word(draft)
    val key = word?.let { PrivateSwipeIndex.key(it) }
    val names = options.names.filterNot { PrivateSwipeIndex.key(it) == key }.toSet()
    val blocked = options.blocked.filterNot { PrivateSwipeIndex.key(it) == key }.toSet()
    Card {
        Entry(stringResource(R.string.language_studio_add_name), value = "",
            action = word?.takeIf { names.size < PrivateSwipeIndex.LIMIT }?.let {
                { save(options.copy(names = names + it, blocked = blocked)); draft = "" }
            })
        Rule()
        Entry(stringResource(R.string.language_studio_block_word), value = "",
            action = word?.takeIf { blocked.size < PrivateSwipeIndex.LIMIT }?.let {
                { save(options.copy(names = names, blocked = blocked + it)); draft = "" }
            })
        for (name in options.names.sorted()) {
            Rule()
            Entry(name, stringResource(R.string.language_studio_allowed), value = stringResource(R.string.language_studio_remove),
                action = { save(options.copy(names = options.names - name)) })
        }
        for (name in options.blocked.sorted()) {
            Rule()
            Entry(name, stringResource(R.string.language_studio_blocked), value = stringResource(R.string.language_studio_remove),
                action = { save(options.copy(blocked = options.blocked - name)) })
        }
    }
}

private fun studioLanguage(code: String): Int = when (code) {
    "en" -> R.string.language_studio_en
    "es" -> R.string.language_studio_es
    "fr" -> R.string.language_studio_fr
    "de" -> R.string.language_studio_de
    "it" -> R.string.language_studio_it
    "nb" -> R.string.language_studio_nb
    "pl" -> R.string.language_studio_pl
    "pt" -> R.string.language_studio_pt
    "hi" -> R.string.language_studio_hi
    "bn" -> R.string.language_studio_bn
    "ru" -> R.string.language_studio_ru
    else -> error("Unsupported Language Studio language")
}
