package ly.anoma.hex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ly.anoma.hex.typing.ExtraWords
import ly.anoma.hex.typing.PrivateSwipeIndex
import ly.anoma.hex.typing.Romanized

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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

    val dictionaries = (listOf("") + ExtraWords.languages).associateWith { stringResource(studioLanguage(it)) }
    val scripts = (listOf("") + Romanized.languages).associateWith { stringResource(studioLanguage(it)) }
    Card {
        SettingsChoices(stringResource(R.string.language_studio_secondary), options.secondary, dictionaries) { code ->
            save(options.copy(secondary = code, contextRerank = code.isNotEmpty() && code != "pl" && options.contextRerank))
        }
        Rule()
        Toggle(stringResource(R.string.language_studio_context), stringResource(R.string.language_studio_context_note),
            on = options.contextRerank, enabled = options.secondary.isNotEmpty() && options.secondary != "pl") {
            save(options.copy(contextRerank = it))
        }
        Rule()
        SettingsChoices(stringResource(R.string.language_studio_transliteration), options.transliteration, scripts) {
            save(options.copy(transliteration = it))
        }
    }

    SectionTitle(stringResource(R.string.language_studio_swipe))
    Label(stringResource(R.string.language_studio_swipe_note, PrivateSwipeIndex.LIMIT),
        muted = true, lines = Int.MAX_VALUE)
    val word = PrivateSwipeIndex.word(draft)
    val key = word?.let { PrivateSwipeIndex.key(it) }
    val names = options.names.filterNot { PrivateSwipeIndex.key(it) == key }.toSet()
    val blocked = options.blocked.filterNot { PrivateSwipeIndex.key(it) == key }.toSet()
    ConnectedChoices(listOf("Chat", "Work", "Code"), profile, profiles = true) { draft = ""; profile = it }
    SettingsPanel {
        OutlinedTextField(draft, { if (it.length <= 64) draft = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.language_studio_swipe_word)) }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = word != null && names.size < PrivateSwipeIndex.LIMIT, onClick = {
                word?.let { save(options.copy(names = names + it, blocked = blocked)); draft = "" }
            }) { Text(stringResource(R.string.language_studio_add_name)) }
            OutlinedButton(enabled = word != null && blocked.size < PrivateSwipeIndex.LIMIT, onClick = {
                word?.let { save(options.copy(names = names, blocked = blocked + it)); draft = "" }
            }) { Text(stringResource(R.string.language_studio_block_word)) }
        }
    }
    if (options.names.isNotEmpty() || options.blocked.isNotEmpty()) Card {
        val rules = options.names.sorted().map { it to true } + options.blocked.sorted().map { it to false }
        rules.forEachIndexed { index, (name, allowed) ->
            if (index > 0) Rule()
            Entry(name, stringResource(if (allowed) R.string.language_studio_allowed else R.string.language_studio_blocked),
                value = stringResource(R.string.language_studio_remove), action = {
                    save(if (allowed) options.copy(names = options.names - name) else options.copy(blocked = options.blocked - name))
                })
        }
    }
}

private fun studioLanguage(code: String): Int = when (code) {
    "" -> R.string.language_studio_off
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
