package ly.anoma.hex

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RewriteStudio() {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(LocalRewrite.installed(context)) }
    var modelInfo by remember { mutableStateOf(false) }
    var packBusy by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var choosingEdit by remember { mutableStateOf(false) }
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

    Text(stringResource(R.string.rewrite_intro), style = MaterialTheme.typography.bodyMedium)
    val enabled = installed && LocalRewrite.enabled(context)
    SettingsPanel {
        StudioPanelTitle("Local model")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                Button(
                    enabled = !packBusy, shapes = ButtonDefaults.shapesFor(40.dp),
                    onClick = { pick.launch(arrayOf("*/*")) },
                ) {
                    Text(stringResource(R.string.rewrite_import))
                }
            }
            TextButton(onClick = { modelInfo = true }) { Text(stringResource(R.string.rewrite_pack_info)) }
        }
        if (packBusy) {
            Text(stringResource(R.string.rewrite_pack_working), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (installed && !enabled) Text("Enable Qwen in Languages & models.")
    }
    if (enabled) {
        SettingsPanel {
            OutlinedTextField(
                value = source,
                onValueChange = { source = it; draft = null; status = null },
                readOnly = working,
                label = { Text(stringResource(R.string.rewrite_source)) },
                shape = MaterialTheme.shapes.large,
                supportingText = {
                    Text(stringResource(R.string.rewrite_length, source.length, REWRITE_TEXT_LIMIT))
                },
                isError = source.length > REWRITE_TEXT_LIMIT,
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { choosingEdit = true }, enabled = !working, shapes = ButtonDefaults.shapesFor(40.dp),
                ) { Text(stringResource(edit.label)) }
                Button(
                    shapes = ButtonDefaults.shapesFor(40.dp),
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
        }
        draft?.let { RewriteComparison(source, it) }
    }
    status?.let {
        SettingsPanel {
            Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
    if (choosingEdit) {
        ModalBottomSheet(
            onDismissRequest = { choosingEdit = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle("Choose an edit")
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((group, edits) in listOf("Rewrite" to Edit.entries.take(3), "Translate" to Edit.entries.drop(3))) {
                        SectionTitle(group)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (item in edits) {
                                ChoiceChip(text = stringResource(item.label), selected = edit == item) {
                                    edit = item
                                    draft = null
                                    status = null
                                    choosingEdit = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (modelInfo) {
        ModalBottomSheet(
            onDismissRequest = { modelInfo = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle(stringResource(R.string.rewrite_pack_info))
                Text(stringResource(R.string.rewrite_pack_about))
                SelectionContainer {
                    SettingsPanel {
                        Text(REWRITE_PACK_URL)
                        Text(stringResource(R.string.rewrite_pack_hash, REWRITE_PACK_SHA256))
                    }
                }
                TextButton(onClick = { modelInfo = false }) { Text(stringResource(android.R.string.ok)) }
            }
        }
    }
}

@Composable
internal fun RewriteComparison(source: String, draft: String) {
    val (before, after) = remember(source, draft) { RewriteReview.diff(source, draft) }
    val warnings = remember(source, draft) { RewriteReview.warnings(source, draft) }
    val palette = MaterialTheme.colorScheme
    if (warnings.isNotEmpty()) {
        SettingsPanel {
            Text(
                stringResource(R.string.rewrite_review_warning),
                style = MaterialTheme.typography.titleMedium,
                color = palette.error,
            )
            for (warning in warnings) {
                Text(stringResource(when (warning) {
                    RewriteReview.Warning.Numbers -> R.string.rewrite_check_numbers
                    RewriteReview.Warning.Links -> R.string.rewrite_check_links
                    RewriteReview.Warning.Names -> R.string.rewrite_check_names
                    RewriteReview.Warning.Negation -> R.string.rewrite_check_negation
                }))
            }
        }
    }
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsPanel {
                StudioPanelTitle(stringResource(R.string.rewrite_original))
                val removed = SpanStyle(
                    background = palette.errorContainer, color = palette.onErrorContainer,
                    textDecoration = TextDecoration.LineThrough,
                )
                Text(buildAnnotatedString {
                    for (part in before) if (part.changed) withStyle(removed) { append(part.text) } else append(part.text)
                })
            }
            SettingsPanel {
                StudioPanelTitle(stringResource(R.string.rewrite_draft))
                val added = SpanStyle(
                    background = palette.primaryContainer, color = palette.onPrimaryContainer,
                    textDecoration = TextDecoration.Underline,
                )
                Text(buildAnnotatedString {
                    for (part in after) if (part.changed) withStyle(added) { append(part.text) } else append(part.text)
                })
            }
        }
    }
}
