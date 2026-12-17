package ly.anoma.hex

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ly.anoma.hex.keyboard.DesignedKey
import ly.anoma.hex.keyboard.DesignedLayout
import ly.anoma.hex.keyboard.FlickMotion
import ly.anoma.hex.keyboard.KeyDesign
import ly.anoma.hex.keyboard.KeyboardLetters
import ly.anoma.hex.keyboard.KeyboardMetrics
import ly.anoma.hex.keyboard.LayoutFile
import ly.anoma.hex.keyboard.LayoutPreset
import ly.anoma.hex.keyboard.LetterFeedback
import ly.anoma.hex.keyboard.LocalCurrency
import ly.anoma.hex.speech.LetterCase
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.typing.TypingPreferences
import ly.anoma.hex.words.JsonRefusal
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutDesigner() {
    val context = LocalContext.current
    val typing = remember(context) { TypingPreferences(context) }
    val inherited = remember(context) {
        KeyDesign.prepare(context)
        val lang = typing.layout?.takeIf { !it.labs || typing.arabicLayout }
            ?: SpeechPreferences(context).spoken.layout ?: Spoken.English
        val arrangement = when {
            lang == Spoken.German && typing.compactGerman -> KeyboardLetters.COMPACT_GERMAN
            lang == Spoken.Hungarian && typing.hungarianQwerty -> KeyboardLetters.HUNGARIAN_QWERTY
            else -> lang.layoutCode
        }
        DesignedLayout.from(lang, arrangement)
    }
    var profile by rememberSaveable { mutableStateOf(Profiles.active) }
    var switchTo by remember { mutableStateOf<String?>(null) }
    var hasEdits by remember { mutableStateOf(false) }

    ConnectedChoices(KeyDesign.profiles, profile, profiles = true) { target ->
        if (profile != target) {
            if (hasEdits) switchTo = target else profile = target
        }
    }
    key(profile) { ProfileLayoutEditor(profile, inherited, typing) { hasEdits = it } }
    switchTo?.let { target ->
        AlertDialog(onDismissRequest = { switchTo = null }, title = { Text("Discard this draft?") },
            text = { Text("Switch to $target without saving the changes to $profile.") },
            confirmButton = { TextButton(onClick = { profile = target; switchTo = null }) { Text("Discard and switch") } },
            dismissButton = { TextButton(onClick = { switchTo = null }) { Text("Keep editing") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileLayoutEditor(profile: String, inherited: DesignedLayout, typing: TypingPreferences, changed: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(KeyDesign.saved(profile)) }
    var draft by rememberSaveable(stateSaver = Saver<DesignedLayout, String>(
        save = { LayoutFile.encode(it) }, restore = { LayoutFile.decode(it) })) {
        mutableStateOf(saved ?: inherited)
    }
    var selected by remember { mutableStateOf<Char?>(null) }
    var editing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val dirty = draft != (saved ?: inherited)
    SideEffect { changed(dirty || busy) }

    fun update(layout: DesignedLayout) {
        val problem = layout.problem()
        if (problem == null) draft = layout
        message = problem
    }

    fun apply(layout: DesignedLayout?) {
        try {
            KeyDesign.save(context, profile, layout)
            saved = layout
            draft = layout ?: inherited
            selected = null
            message = if (layout == null) "$profile uses Keyboard layout settings again." else "Layout saved for $profile."
        } catch (_: IOException) {
            message = "Could not save the layout."
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = context.contentResolver.openInputStream(uri)?.use(LayoutFile::read) ?: throw IOException()
                        LayoutFile.decode(text)
                    }
                }
                result.onSuccess {
                    update(it)
                    selected = null
                    message = "Imported into the $profile draft. Save to use it."
                }.onFailure {
                    message = when (it) {
                        is JsonRefusal -> "Invalid layout JSON."
                        is IllegalArgumentException -> it.message ?: "Invalid layout."
                        else -> "Could not read the layout file."
                    }
                }
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = exporting
        exporting = null
        if (uri != null && text != null) {
            busy = true
            scope.launch {
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                            ?: throw IOException()
                    }.isSuccess
                }
                message = if (written) "Layout exported." else "Could not export the layout."
                busy = false
            }
        }
    }

    val shown = if (preview && compare && dirty) saved ?: inherited else draft
    val modelNote = when {
        !shown.supportsTyping -> "Tap typing only. These letters have no suggestions or swipe model."
        !typing.swipe -> "${shown.language.label} suggestions. Swipe typing is off."
        else -> "${shown.language.label} suggestions and swipe typing in eligible fields."
    }
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip("Edit", !preview) { preview = false }
        ChoiceChip("Preview", preview) { preview = true }
    }

    if (preview) {
        if (dirty) ChoiceChip("Show saved layout", compare) { compare = !compare }
        LayoutPractice(shown, typing)
    } else {
        Text("Drag after a hold or tap two keys to swap.", style = MaterialTheme.typography.bodySmall)
        LayoutBoard(draft, typing, selected, { key ->
            val first = selected
            if (first == null || first == key) selected = if (first == null) key else null
            else { update(draft.swap(first, key)); selected = first }
        }, drag = { from, to -> update(draft.swap(from, to)); selected = from })
        FlowRow(Modifier.animateContentSize().fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            selected?.let { key ->
                FilledTonalButton(onClick = { editing = true }) { Text("Edit $key") }
                draft.rows.indices.forEach { row ->
                    val canMove = draft.move(key, row) != draft
                    TextButton(onClick = { update(draft.move(key, row)) }, enabled = canMove) { Text("Move to row ${row + 1}") }
                }
            }
            TextButton(onClick = { adding = true }) { Text("Add key") }
        }
    }
    Text(modelNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (!preview) {
        SettingsPanel {
            SectionTitle("Presets")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LayoutPreset.entries.forEach { preset ->
                    FilledTonalButton(onClick = { update(preset.layout()); selected = null }) { Text(preset.label) }
                }
            }
        }
        Card {
            Toggle("Custom flicks", "Requires Custom key flicks in Reach and gestures.", draft.flicksEnabled) {
                update(draft.copy(flicksEnabled = it))
            }
        }
    }

    SettingsPanel {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { apply(draft) }, enabled = !busy && (dirty || saved == null)) { Text("Save for $profile") }
            TextButton(onClick = { update(saved ?: inherited); selected = null }, enabled = dirty && !busy) { Text("Undo draft") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { open.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import") }
            TextButton(onClick = {
                exporting = LayoutFile.encode(draft)
                save.launch("hex-key-layout.json")
            }, enabled = !busy) { Text("Export draft") }
            TextButton(onClick = { reset = true }, enabled = !busy && saved != null) { Text("Reset $profile") }
        }
        message?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
        }
    }

    if (reset) AlertDialog(
        onDismissRequest = { reset = false },
        title = { Text("Reset $profile’s layout?") },
        text = { Text("This removes the saved layout and draft for $profile. Other profiles keep their layouts.") },
        confirmButton = { TextButton(onClick = { reset = false; apply(null) }) { Text("Reset layout") } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("Cancel") } },
    )
    val key = selected?.let(draft.keys::get)
    if (editing && key != null) {
        val removed = draft.copy(rows = draft.rows.map { it.filterNot { item -> item.key == key.key } })
        EditLayoutKey(key, close = { editing = false }, save = { changedKey ->
            update(draft.copy(rows = draft.rows.map { row -> row.map { if (it.key == key.key) changedKey else it } }))
            editing = false
        }, remove = if (removed.problem() != null) null else {{
            update(removed); selected = null; editing = false
        }})
    }
    if (adding) AddLayoutKey(draft, close = { adding = false }) { key, row ->
        update(draft.copy(rows = draft.rows.mapIndexed { index, items ->
            if (index == row) items + DesignedKey(key) else items
        }))
        selected = key
        adding = false
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LayoutBoard(
    layout: DesignedLayout,
    typing: TypingPreferences,
    selected: Char?,
    tap: (Char) -> Unit,
    hold: ((Char) -> Unit)? = null,
    flick: ((Char, String) -> Unit)? = null,
    shifted: Boolean = false,
    shift: (() -> Unit)? = null,
    delete: (() -> Unit)? = null,
    drag: ((Char, Char) -> Unit)? = null,
) {
    val rects = remember(layout) { mutableMapOf<Char, Rect>() }
    var over by remember(layout) { mutableStateOf<Char?>(null) }
    val onDrop by rememberUpdatedState(drag)
    val columns = KeyboardMetrics.designedColumns(layout.lines)
    val side = (columns - layout.lines[2].length) / 2f
    val onFlick by rememberUpdatedState(flick)
    val currency = remember(typing.localCurrency) { if (typing.localCurrency) LocalCurrency.local() else null }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth()) {
            for ((index, row) in layout.rows.withIndex()) {
                val spans = KeyboardMetrics.rowSpans(layout.lines[index], index, columns, side, layout)
                val end = if (index == 2) side else spans.start
                Row(Modifier.fillMaxWidth()) {
                    if (spans.start > 0f) {
                        if (index == 2) LayoutCap("⇧", null, Modifier.weight(spans.start).combinedClickable(
                            role = Role.Button, onClickLabel = "Shift", onClick = { shift?.invoke() }, enabled = shift != null), shifted)
                        else Spacer(Modifier.weight(spans.start))
                    }
                    row.forEachIndexed { position, item ->
                        val char = item.key
                        val text = (if (shifted) LetterCase.upper(char, layout.language.layoutCode) else char).toString()
                        val defaultHint = if (layout.hold(char) == null) {
                            val digit = if (typing.numberRow || layout.language == Spoken.Arabic) null else KeyboardLetters.digit(index, position)
                            digit ?: when {
                                typing.swiftKeyLayout -> LetterFeedback.swiftKeySymbol(char, index == 0, currency)
                                typing.letterSymbols -> LetterFeedback.letterSymbol(char, index == 0, currency)
                                else -> null
                            }
                        } else null
                        val hint = layout.hint(char) ?: defaultHint?.toString()
                        var mod = Modifier.weight(spans.widths[position]).semantics {
                            if (selected == char) this.selected = true
                        }.combinedClickable(role = Role.Button, onClick = { tap(char) },
                            onLongClickLabel = if (hold != null) "Hold options" else null,
                            onLongClick = hold?.let { action -> { action(char) } })
                        if (drag != null) mod = mod.onGloballyPositioned { rects[char] = it.boundsInRoot() }
                            .pointerInput(layout, char) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { over = char },
                                    onDragCancel = { over = null },
                                    onDragEnd = {
                                        over?.takeIf { it != char }?.let { onDrop?.invoke(char, it) }
                                        over = null
                                    },
                                ) { change, _ ->
                                    val origin = rects[char]?.topLeft ?: return@detectDragGesturesAfterLongPress
                                    over = rects.entries.firstOrNull { change.position + origin in it.value }?.key
                                }
                            }
                        if (flick != null) mod = mod.pointerInput(char) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val slop = viewConfiguration.touchSlop
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed) break
                                    val delta = change.position - down.position
                                    val elapsed = change.uptimeMillis - down.uptimeMillis
                                    if (elapsed > FlickMotion.QUICK_MS) break
                                    if (maxOf(abs(delta.x), abs(delta.y)) < slop && change.pressed) continue
                                    val direction = FlickMotion.direction(delta.x, delta.y, elapsed, slop, 26.dp.toPx()) ?: break
                                    change.consume()
                                    if (!change.pressed) { onFlick?.invoke(char, direction); break }
                                }
                            }
                        }
                        LayoutCap(text, hint, mod, (over ?: selected) == char)
                    }
                    if (end > 0f) {
                        if (index == 2) LayoutCap("⌫", null, Modifier.weight(end).combinedClickable(
                            role = Role.Button, onClickLabel = "Delete", onClick = { delete?.invoke() }, enabled = delete != null), false)
                        else Spacer(Modifier.weight(end))
                    }
                }
            }
        }
    }
}

@Composable
private fun LayoutCap(text: String, hint: String?, modifier: Modifier, selected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.height(48.dp).padding(horizontal = 2.dp, vertical = 3.dp)
        .background(if (selected) colors.primaryContainer else colors.surfaceContainerHigh, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center) {
        val ink = if (selected) colors.onPrimaryContainer else colors.onSurface
        Text(text, style = MaterialTheme.typography.titleMedium, color = ink,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (hint != null) Text(hint, Modifier.align(Alignment.TopEnd).padding(end = 2.dp),
            color = ink, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutPractice(layout: DesignedLayout, typing: TypingPreferences) {
    var sample by remember { mutableStateOf("") }
    var shifted by remember { mutableStateOf(false) }
    var options by remember(layout) { mutableStateOf(emptyList<String>()) }
    var hint by remember(layout) { mutableStateOf<String?>(null) }
    fun type(text: String) {
        sample = (sample + text).takeLast(240).trimStart { Character.isLowSurrogate(it) }
        shifted = false; options = emptyList(); hint = null
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(sample.ifEmpty { "Tap, hold or flick a key." }, Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyLarge, minLines = 2)
    }
    val currency = remember(typing.localCurrency) { if (typing.localCurrency) LocalCurrency.local() else null }
    LayoutBoard(layout, typing, null, tap = { char ->
        type((if (shifted) LetterCase.upper(char, layout.language.layoutCode) else char).toString())
    }, hold = { char ->
        val row = layout.lines.indexOfFirst { char in it }
        val digit = if (typing.numberRow || layout.language == Spoken.Arabic) null
        else KeyboardLetters.digit(row, layout.lines[row].indexOf(char))
        val cased = if (shifted) LetterCase.upper(char, layout.language.layoutCode) else char
        options = layout.hold(char) ?: LetterFeedback.holds(cased, layout.language.layoutCode, digit, typing.letterSymbols,
            topRow = row == 0, currency = currency, swiftKey = typing.swiftKeyLayout)
        hint = if (options.isEmpty()) "No hold options for $char." else null
    }, flick = { char, direction ->
        val action = layout.flick(char, direction)
        if (action != null) type(action)
        else hint = if (layout.flicksEnabled) "No $direction flick assigned to $char." else "Custom flicks are off for this layout."
    }, shifted = shifted, shift = { shifted = !shifted }, delete = {
        if (sample.isNotEmpty()) sample = sample.substring(0, sample.offsetByCodePoints(sample.length, -1))
    })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> FilledTonalButton(onClick = { type(option) }) { Text(option) } }
        TextButton(onClick = { type(" ") }) { Text("Space") }
        TextButton(onClick = { sample = ""; options = emptyList(); hint = null }) { Text("Clear") }
    }
    hint?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    Text("To test word swipes, save and use a text field.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun EditLayoutKey(key: DesignedKey, close: () -> Unit, save: (DesignedKey) -> Unit, remove: (() -> Unit)?) {
    var width by remember { mutableIntStateOf(key.width) }
    var customHold by remember { mutableStateOf(key.holds != null) }
    var holds by remember { mutableStateOf(key.holds.orEmpty().joinToString("\n")) }
    val flicks = remember { mutableStateMapOf<String, String>().apply { putAll(key.flicks) } }
    val options = holds.lines().filter { it.isNotBlank() }
    val valid = (!customHold || (options.size <= DesignedLayout.MAX_HOLDS && options.distinct().size == options.size &&
        options.all { DesignedLayout.action(it) })) && flicks.values.all { it.isEmpty() || DesignedLayout.action(it) }
    AlertDialog(onDismissRequest = close, title = { Text("Edit ${key.key}") }, text = {
        Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Relative width", Modifier.weight(1f))
                Text("$width%", style = MaterialTheme.typography.labelLarge)
            }
            Slider(width.toFloat(), { width = it.roundToInt() },
                valueRange = DesignedLayout.MIN_WIDTH.toFloat()..DesignedLayout.MAX_WIDTH.toFloat(),
                modifier = Modifier.semantics { contentDescription = "Key width" })
            Toggle("Custom hold", "One option per line. Leave blank to disable hold.", customHold) { customHold = it }
            if (customHold) OutlinedTextField(holds, { if (it.length <= 144) holds = it },
                label = { Text("Hold options") }, minLines = 2, maxLines = 4)
            for (direction in DesignedLayout.DIRECTIONS) {
                OutlinedTextField(flicks[direction].orEmpty(), { if (it.length <= 16) flicks[direction] = it },
                    label = { Text("Flick $direction") }, singleLine = true)
            }
            if (!valid) Text("Use short, visible text. Holds must have at most eight distinct options.", color = MaterialTheme.colorScheme.error)
            if (remove != null) TextButton(onClick = remove) { Text("Remove key") }
        }
    }, confirmButton = {
        TextButton(enabled = valid, onClick = { save(DesignedKey(key.key, width, options.takeIf { customHold },
            flicks.filterValues { it.isNotEmpty() })) }) { Text("Apply to draft") }
    }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLayoutKey(layout: DesignedLayout, close: () -> Unit, add: (Char, Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val mark = input.singleOrNull()?.takeIf { DesignedLayout.primary(it) && it !in layout.keys }
    AlertDialog(onDismissRequest = close, title = { Text("Add a key") }, text = {
        OutlinedTextField(input, { if (it.length <= 2) input = it }, label = { Text("One new lowercase letter or mark") }, singleLine = true)
    }, confirmButton = {
        FlowRow {
            layout.rows.forEachIndexed { index, row ->
                TextButton(onClick = { mark?.let { add(it, index) } }, enabled = mark != null && row.size < 12) {
                    Text("Row ${index + 1}")
                }
            }
        }
    }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
