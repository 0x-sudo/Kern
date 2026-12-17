package ly.anoma.hex

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.security.GeneralSecurityException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ly.anoma.hex.keyboard.formatStudioColor

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TransferStudio() {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val repository = remember(context) { transferRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()

    // Secrets, previews, temporary URI grants and undo deliberately do not survive leaving this page.
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var pack by remember { mutableStateOf(false) }
    var exportPersonal by remember { mutableStateOf(false) }
    var restorePersonal by remember { mutableStateOf(false) }
    var exportCustom by remember { mutableStateOf(false) }
    var restoreCustom by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var excluded by remember { mutableStateOf(emptySet<String>()) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<List<TransferChange>?>(null) }
    var undo by remember { mutableStateOf(emptyList<TransferChange>()) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }

    fun runTransfer(block: suspend () -> Unit) {
        busy = true
        status = null
        scope.launch {
            try {
                block()
            } catch (failure: TransferInvalid) {
                status = when (failure.problem) {
                    TransferProblem.TooLarge -> R.string.transfer_too_large
                    TransferProblem.Version -> R.string.transfer_version
                    TransferProblem.Format -> R.string.transfer_format
                    TransferProblem.Password -> R.string.transfer_unlock_error
                }
            } catch (_: ActivityNotFoundException) {
                pendingExport = null
                status = R.string.transfer_picker_error
            } catch (_: IOException) {
                status = R.string.transfer_io_error
            } catch (_: SecurityException) {
                pendingExport = null
                status = R.string.transfer_io_error
            } catch (_: GeneralSecurityException) {
                status = R.string.transfer_crypto_error
            } finally {
                busy = false
            }
        }
    }

    fun clearPassword() {
        password = ""
        confirmation = ""
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val bytes = pendingExport
        pendingExport = null
        if (uri != null && bytes == null) status = R.string.transfer_export_expired
        if (uri != null && bytes != null) runTransfer {
            withContext(Dispatchers.IO) {
                if (uri.scheme != "content") throw IOException()
                val output = resolver.openOutputStream(uri, "wt") ?: throw IOException()
                output.use { it.write(bytes) }
            }
            exportPersonal = false
            exportCustom = false
            status = R.string.transfer_export_saved
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            source = uri
            status = null
        }
    }

    fun apply(changes: List<TransferChange>, undoing: Boolean) = runTransfer {
        when (withContext(Dispatchers.IO) { repository.apply(changes) }) {
            TransferWrite.Saved -> {
                undo = if (undoing) emptyList() else changes.map(TransferChange::reverse)
                preview = null
                status = if (undoing) R.string.transfer_undone else R.string.transfer_restored
            }
            TransferWrite.Stale -> {
                if (undoing) undo = emptyList() else preview = null
                status = R.string.transfer_stale
            }
            TransferWrite.RolledBack -> status = R.string.transfer_rolled_back
            TransferWrite.RollbackFailed -> {
                preview = null
                undo = emptyList()
                status = R.string.transfer_rollback_failed
            }
        }
    }

    Label(stringResource(R.string.transfer_intro), muted = true, size = 14, lines = Int.MAX_VALUE)
    status?.let {
        Label(stringResource(it), lines = Int.MAX_VALUE,
            mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }

    val planned = preview
    val document = source
    when {
        busy || pendingExport != null -> Label(stringResource(R.string.transfer_working), muted = true,
            mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        planned != null -> {
            val hasPersonal = planned.any { it.field.personal }
            val hasCustom = planned.any { it.field.design != null }
            val visible = planned.filter { (restorePersonal || !it.field.personal) && (restoreCustom || it.field.design == null) }
            val selected = visible.filter { it.field.id !in excluded }
            Label(stringResource(R.string.transfer_preview), lines = Int.MAX_VALUE)
            if (hasPersonal || hasCustom) Card {
                if (hasPersonal) {
                    Toggle(stringResource(R.string.transfer_restore_personal),
                        stringResource(R.string.transfer_personal_note), restorePersonal) { restorePersonal = it }
                }
                if (hasCustom) {
                    if (hasPersonal) Rule()
                    Toggle(stringResource(R.string.transfer_restore_custom), stringResource(R.string.transfer_custom_note),
                        restoreCustom) {
                        restoreCustom = it
                        expanded = emptySet()
                    }
                }
            }
            if (visible.isEmpty()) Label(stringResource(R.string.transfer_no_changes), muted = true, lines = Int.MAX_VALUE)
            else Card {
                visible.forEachIndexed { index, change ->
                    if (index > 0) Rule()
                    val field = change.field
                    val details = stringResource(
                        if (change.before != null) R.string.transfer_conflict else R.string.transfer_change,
                        transferValue(field, change.before), transferValue(field, change.after),
                    )
                    Toggle(field.label, details, field.id !in excluded) { checked ->
                        excluded = if (checked) excluded - field.id else excluded + field.id
                    }
                    if (field.design != null) {
                        Rule()
                        val shown = field.id in expanded
                        Entry(stringResource(if (shown) R.string.transfer_hide_design else R.string.transfer_show_design, field.label),
                            action = {
                                expanded = if (shown) expanded - field.id else expanded + field.id
                            })
                        if (shown) {
                            Rule()
                            Entry(stringResource(R.string.transfer_design_current),
                                transferDesignDescription(field.design, change.before))
                            Rule()
                            Entry(stringResource(R.string.transfer_design_in_file),
                                transferDesignDescription(field.design, change.after))
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = selected.isNotEmpty(), onClick = { apply(selected, undoing = false) }) {
                    Text(stringResource(R.string.transfer_apply, selected.size))
                }
                TextButton(onClick = { preview = null }) { Text(stringResource(R.string.transfer_cancel)) }
            }
        }
        document != null -> {
            SettingsPanel {
                TransferPassword(password, R.string.transfer_password) { password = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = password.length >= TransferCodec.MIN_PASSWORD, onClick = {
                        val secret = password.toCharArray()
                        clearPassword()
                        runTransfer {
                            val changes = try {
                                withContext(Dispatchers.IO) {
                                    if (document.scheme != "content") throw IOException()
                                    val input = resolver.openInputStream(document) ?: throw IOException()
                                    val encrypted = input.use(TransferCodec::read)
                                    repository.preview(TransferCodec.open(encrypted, secret))
                                }
                            } finally {
                                secret.fill('\u0000')
                            }
                            source = null
                            restorePersonal = false
                            restoreCustom = false
                            expanded = emptySet()
                            excluded = emptySet()
                            preview = changes
                        }
                    }) { Text(stringResource(R.string.transfer_unlock)) }
                    TextButton(onClick = { source = null; status = null; clearPassword() }) {
                        Text(stringResource(R.string.transfer_cancel))
                    }
                }
            }
        }
        else -> {
            OutlinedButton(onClick = {
                clearPassword()
                status = null
                try {
                    open.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    status = R.string.transfer_picker_error
                }
            }) { Text(stringResource(R.string.transfer_open)) }
            if (undo.isNotEmpty()) Card {
                Entry(stringResource(R.string.transfer_undo), stringResource(R.string.transfer_undo_note),
                    action = { apply(undo, undoing = true) })
            }
            Card {
                Toggle(stringResource(R.string.transfer_pack), stringResource(R.string.transfer_pack_note),
                    pack) { pack = it; exportPersonal = false; exportCustom = false }
                if (pack) {
                    Rule()
                    Toggle(stringResource(R.string.transfer_export_custom), stringResource(R.string.transfer_custom_note),
                        exportCustom) { exportCustom = it }
                } else {
                    Rule()
                    Toggle(stringResource(R.string.transfer_export_personal),
                        stringResource(R.string.transfer_personal_note), exportPersonal) { exportPersonal = it }
                }
            }
            SettingsPanel {
                val matches = password == confirmation
                val canExport = matches && password.length >= TransferCodec.MIN_PASSWORD && password.isNotBlank()
                TransferPassword(password, R.string.transfer_password,
                    hint = stringResource(R.string.transfer_password_help, TransferCodec.MIN_PASSWORD)) { password = it }
                val mismatch = confirmation.isNotEmpty() && !matches
                TransferPassword(confirmation, R.string.transfer_confirm_password,
                    hint = if (mismatch) stringResource(R.string.transfer_mismatch) else null,
                    error = mismatch) { confirmation = it }
                Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = canExport, onClick = {
                    val secret = password.toCharArray()
                    clearPassword()
                    val kind = if (pack) TransferKind.Pack else TransferKind.Backup
                    val includePersonal = !pack && exportPersonal
                    val includeCustom = pack && exportCustom
                    runTransfer {
                        pendingExport = try {
                            withContext(Dispatchers.IO) {
                                TransferCodec.seal(repository.capture(kind, includePersonal, includeCustom), secret)
                            }
                        } finally {
                            secret.fill('\u0000')
                        }
                        save.launch(if (kind == TransferKind.Pack) "hex-keyboard.hexpack" else "hex-settings.hexbackup")
                    }
                }) { Text(stringResource(R.string.transfer_export)) }
            }
        }
    }
}

@Composable
private fun TransferPassword(
    value: String, label: Int, hint: String? = null, error: Boolean = false, change: (String) -> Unit,
) {
    OutlinedTextField(value, { if (it.length <= TransferCodec.MAX_PASSWORD) change(it) },
        modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true,
        isError = error, supportingText = if (hint == null) null else ({ Text(hint) }),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
}

@Composable
private fun transferValue(field: TransferField, value: Any?): String = when (value) {
    null -> stringResource(R.string.transfer_default)
    true -> stringResource(R.string.transfer_on)
    false -> stringResource(R.string.transfer_off)
    is String -> when {
        field.design != null -> stringResource(R.string.transfer_custom_value)
        field.key == "signatureText" -> stringResource(R.string.transfer_private_text)
        field.personal -> stringResource(R.string.transfer_entries,
            if (value.isEmpty()) 0 else value.count { it == '\n' } + 1)
        !field.valid(value) -> stringResource(R.string.transfer_existing)
        value.isEmpty() -> stringResource(R.string.transfer_none)
        else -> value.replace('_', ' ')
    }
    is Int -> value.toString()
    else -> stringResource(R.string.transfer_existing)
}

@Composable
private fun transferDesignDescription(design: TransferDesign, value: Any?): String {
    if (value !is String) return stringResource(R.string.transfer_default)
    return remember(design, value) {
        when (design) {
            TransferDesign.Layout -> transferLayout(value)?.let { layout ->
                buildString {
                    appendLine("${layout.language.label} · Flicks ${if (layout.flicksEnabled) "on" else "off"}")
                    layout.rows.forEachIndexed { index, row ->
                        appendLine("Row ${index + 1}: ${row.joinToString(" ") { it.key.toString() }}")
                        for (key in row) {
                            append("  ${key.key}: ${key.width}%")
                            val holds = key.holds
                            if (holds != null) {
                                val options = if (holds.isEmpty()) "none" else holds.joinToString(" · ")
                                append("; hold: $options")
                            }
                            for ((direction, text) in key.flicks) append("; flick $direction: $text")
                            appendLine()
                        }
                    }
                }.trimEnd()
            }
            TransferDesign.Theme -> transferTheme(value)?.let { style ->
                buildString {
                    appendLine("${style.palette.label} · ${if (style.enabled) "On" else "Off"}")
                    appendLine("${style.shape.name}; radius ${style.radius}; border ${style.border}")
                    appendLine("Label size ${style.labelPercent}%; weight ${style.weight}")
                    appendLine("Hints ${if (style.hints) "on" else "off"}; hint size ${style.hintPercent}%; bold ${style.boldHints}")
                    appendLine("Strip size ${style.stripSize}; reduced motion ${style.reducedMotion}")
                    appendLine("Silent touch ${style.silent}; vibration strength ${style.intensity}")
                    for ((role, color) in style.colors) appendLine("${role.label}: ${formatStudioColor(color)}")
                    for ((cue, pulse) in style.patterns) appendLine("${cue.label}: ${pulse.label}")
                }.trimEnd()
            }
        }
    } ?: stringResource(R.string.transfer_existing)
}
