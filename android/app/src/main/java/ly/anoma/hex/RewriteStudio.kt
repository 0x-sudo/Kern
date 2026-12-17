package ly.anoma.hex

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ly.anoma.hex.keyboard.LocalRewrite
import ly.anoma.hex.keyboard.REWRITE_PACK_SHA256
import ly.anoma.hex.keyboard.REWRITE_PACK_URL
import ly.anoma.hex.keyboard.REWRITE_TEXT_LIMIT
import ly.anoma.hex.keyboard.RewriteReview

private enum class Edit(val label: Int, val instruction: String) {
    Shorter(R.string.rewrite_shorter, "Rewrite this in fewer words in the same language."),
    Clearer(R.string.rewrite_clearer, "Rewrite this more clearly in the same language."),
    Formal(R.string.rewrite_formal, "Rewrite this in a more formal tone in the same language."),
    EnglishSpanish(R.string.rewrite_en_es, "Translate from English to Spanish."),
    SpanishEnglish(R.string.rewrite_es_en, "Translate from Spanish to English."),
    EnglishFrench(R.string.rewrite_en_fr, "Translate from English to French."),
    FrenchEnglish(R.string.rewrite_fr_en, "Translate from French to English."),
}

@Composable
internal fun RewriteStudio() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(LocalRewrite.installed(context)) }
    var modelInfo by remember { mutableStateOf(false) }
    var packBusy by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(Edit.Shorter) }
    var source by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<Int?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            packBusy = true
            scope.launch {
                status = if (LocalRewrite.install(context, uri)) R.string.rewrite_imported else R.string.rewrite_import_failed
                installed = LocalRewrite.installed(context)
                packBusy = false
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.rewrite_intro))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (installed) {
                TextButton(enabled = !packBusy && !working, onClick = {
                    packBusy = true
                    scope.launch {
                        status = if (LocalRewrite.remove(context)) null else R.string.rewrite_remove_failed
                        installed = LocalRewrite.installed(context)
                        draft = null
                        packBusy = false
                    }
                }) { Text(stringResource(R.string.rewrite_remove)) }
            } else {
                Button(enabled = !packBusy, onClick = { pick.launch(arrayOf("*/*")) }) {
                    Text(stringResource(R.string.rewrite_import))
                }
            }
            TextButton(onClick = { modelInfo = true }) { Text(stringResource(R.string.rewrite_pack_info)) }
        }
        if (packBusy) Text(stringResource(R.string.rewrite_pack_working))
        if (installed && !LocalRewrite.enabled(context)) Text("Enable Qwen in Languages & models.")
        if (installed && LocalRewrite.enabled(context)) {
            OutlinedTextField(
                value = source,
                onValueChange = { source = it; draft = null; status = null },
                readOnly = working,
                label = { Text(stringResource(R.string.rewrite_source)) },
                supportingText = {
                    Text(stringResource(R.string.rewrite_length, source.length, REWRITE_TEXT_LIMIT))
                },
                isError = source.length > REWRITE_TEXT_LIMIT,
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    TextButton(enabled = !working, onClick = { menu = true }) { Text(stringResource(edit.label)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Edit.entries.forEach { item ->
                            DropdownMenuItem(text = { Text(stringResource(item.label)) }, onClick = {
                                edit = item
                                draft = null
                                status = null
                                menu = false
                            })
                        }
                    }
                }
                Button(
                    enabled = !working && !packBusy && source.isNotBlank() && source.length <= REWRITE_TEXT_LIMIT,
                    onClick = {
                        working = true
                        draft = null
                        status = null
                        val input = source
                        val instruction = edit.instruction
                        scope.launch {
                            draft = LocalRewrite.run(context, instruction, input)
                            if (draft == null) status = R.string.rewrite_try_failed
                            working = false
                        }
                    },
                ) { Text(stringResource(if (working) R.string.rewrite_working else R.string.rewrite_try)) }
            }
            draft?.let { RewriteComparison(source, it) }
        }
        status?.let { Text(stringResource(it)) }
    }
    if (modelInfo) {
        AlertDialog(
            onDismissRequest = { modelInfo = false },
            title = { Text(stringResource(R.string.rewrite_pack_info)) },
            text = {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.rewrite_pack_about))
                        Text(REWRITE_PACK_URL)
                        Text(stringResource(R.string.rewrite_pack_hash, REWRITE_PACK_SHA256))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { modelInfo = false }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}

@Composable
internal fun RewriteComparison(source: String, draft: String) {
    val (before, after) = remember(source, draft) { RewriteReview.diff(source, draft) }
    val warnings = remember(source, draft) { RewriteReview.warnings(source, draft) }
    val palette = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (warnings.isNotEmpty()) {
            Text(stringResource(R.string.rewrite_review_warning), color = palette.error)
            for (warning in warnings) {
                Text(stringResource(when (warning) {
                    RewriteReview.Warning.Numbers -> R.string.rewrite_check_numbers
                    RewriteReview.Warning.Links -> R.string.rewrite_check_links
                    RewriteReview.Warning.Names -> R.string.rewrite_check_names
                    RewriteReview.Warning.Negation -> R.string.rewrite_check_negation
                }))
            }
        }
        SelectionContainer {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rewrite_original), style = MaterialTheme.typography.labelLarge)
                    val removed = SpanStyle(background = palette.errorContainer, color = palette.onErrorContainer,
                        textDecoration = TextDecoration.LineThrough)
                    Text(buildAnnotatedString {
                        for (part in before) if (part.changed) withStyle(removed) { append(part.text) } else append(part.text)
                    })
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rewrite_draft), style = MaterialTheme.typography.labelLarge)
                    val added = SpanStyle(background = palette.primaryContainer, color = palette.onPrimaryContainer,
                        textDecoration = TextDecoration.Underline)
                    Text(buildAnnotatedString {
                        for (part in after) if (part.changed) withStyle(added) { append(part.text) } else append(part.text)
                    })
                }
            }
        }
    }
}
