@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ly.anoma.hex

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ly.anoma.hex.keyboard.systemColors
import ly.anoma.hex.speech.SpeechPhase

@Composable
internal fun ExpressiveSettingsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = isSystemInDarkTheme()
    val colors = remember(context, configuration, dark) { systemColors(context, dark) }
    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
        KernMaterialTheme(colors, content)
    }
}

@Composable
internal fun Label(text: String, size: Int = 16, weight: FontWeight = FontWeight.Normal,
                   muted: Boolean = false, inverted: Boolean = false, lines: Int = Int.MAX_VALUE, mod: Modifier = Modifier,
                   align: TextAlign = TextAlign.Unspecified) {
    val colors = MaterialTheme.colorScheme
    Text(text, mod, fontWeight = weight, fontSize = size.sp, lineHeight = (size + 5).sp,
        color = if (inverted) colors.onPrimary else if (muted) colors.onSurfaceVariant else colors.onSurface,
        textAlign = align, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SettingsHeading(text: String, mod: Modifier = Modifier) {
    Text(text, mod.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Bold)
}

@Composable
internal fun SettingsLink(title: String, icon: Int, index: Int, count: Int, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SegmentedListItem(
        onClick = open,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = ListItemDefaults.segmentedColors(containerColor = colors.surfaceContainer),
        leadingContent = {
            val accent = index % 3
            Surface(shape = when (accent) {
                0 -> MaterialShapes.Cookie12Sided.toShape()
                1 -> RoundedCornerShape(14.dp)
                else -> CircleShape
            }, color = when (accent) {
                0 -> colors.primaryContainer
                1 -> colors.tertiaryContainer
                else -> colors.secondaryContainer
            }) { Icon(painterResource(icon), null, Modifier.padding(10.dp).size(24.dp)) }
        },
        trailingContent = { ForwardIcon() },
    ) { Text(title, fontWeight = FontWeight.SemiBold) }
}
@Composable
internal fun SettingsMark() {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.primary, contentColor = colors.onPrimary, shape = MaterialShapes.Cookie12Sided.toShape()) {
        Icon(painterResource(R.drawable.kern_mark), null, Modifier.padding(9.dp).size(32.dp))
    }
}

@Composable
internal fun SettingsBackButton(back: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    FilledTonalIconButton(onClick = back) {
        Icon(painterResource(LocalIcons.current.back), stringResource(R.string.back),
            Modifier.size(24.dp).graphicsLayer { scaleX = if (rtl) -1f else 1f }, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, Modifier.padding(start = 12.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold)
}

@Composable
internal fun ChoiceChip(text: String, selected: Boolean, enabled: Boolean = true, choose: () -> Unit) {
    ToggleButton(checked = selected, onCheckedChange = { choose() }, enabled = enabled,
        colors = ToggleButtonDefaults.toggleButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Text(text)
    }
}

@Composable
internal fun ConnectedChoices(labels: List<String>, current: String, profiles: Boolean = false, choose: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val icons = LocalIcons.current
    val config = LocalConfiguration.current
    val width = (config.screenWidthDp.coerceAtMost(520) - 48) / config.fontScale
    val stack = width / labels.size < (labels.maxOf { it.length } * 8 + 20)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(),
        maxItemsInEachRow = if (stack) 1 else labels.size,
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        labels.forEachIndexed { index, label ->
            val selected = label == current
            ToggleButton(checked = selected, onCheckedChange = { choose(label) },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                shapes = when {
                    stack -> ToggleButtonDefaults.shapesFor(52.dp)
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.toggleButtonColors(containerColor = colors.surfaceContainerHigh),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 12.dp)) {
                if (profiles) {
                    val icon = when (label) {
                        "Chat" -> icons.chat
                        "Work" -> icons.work
                        "Code" -> icons.code
                        else -> icons.lock
                    }
                    if (stack) {
                        Icon(painterResource(icon), null, Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp))
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(painterResource(icon), null, Modifier.size(28.dp))
                            Text(label, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (!profiles || stack) {
                    if (selected) {
                        Icon(painterResource(icons.check), null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(label, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun SettingsPanel(content: @Composable ColumnScope.() -> Unit) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun Action(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapesFor(40.dp),
        colors = ButtonDefaults.filledTonalButtonColors(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) { Text(text) }
}

@Composable
internal fun Card(mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(mod.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(MaterialTheme.colorScheme.surfaceContainer), content = content)
}

@Composable
internal fun Rule() {
    Spacer(Modifier.fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.surface))
}

@Composable
private fun ForwardIcon() {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Icon(painterResource(LocalIcons.current.back), null, Modifier.size(18.dp).graphicsLayer {
        scaleX = if (rtl) 1f else -1f
    })
}

@Composable
internal fun Entry(title: String, note: String? = null, value: String = "›", action: (() -> Unit)? = null,
                   titleLines: Int = Int.MAX_VALUE, noteLines: Int = Int.MAX_VALUE, selected: Boolean? = null,
                   sample: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val headline: @Composable () -> Unit = {
        Text(title, fontWeight = FontWeight.SemiBold, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
    }
    val symbol = value in listOf("↗", "×", "−", "+")
    val showValue = selected == null && value.isNotEmpty() && value != "›" && !symbol
    val detail: @Composable (() -> Unit)? = if (note == null && !showValue) null else ({
        Column {
            if (showValue)
                Text(value, color = colors.primary, fontWeight = FontWeight.Medium)
            if (note != null) Text(note, maxLines = noteLines, overflow = TextOverflow.Ellipsis)
        }
    })
    // The card clips both outer edges. Interior rows use the short corners.
    val shapes = ListItemDefaults.segmentedShapes(1, 3)
    val rowColors = ListItemDefaults.segmentedColors(containerColor = colors.surfaceContainer,
        selectedContainerColor = colors.primaryContainer)
    when {
        action == null -> Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            headline()
            if (note != null) Text(note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        selected != null -> SegmentedListItem(selected = selected, onClick = action, shapes = shapes,
            colors = rowColors, supportingContent = detail, content = headline, trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    sample?.invoke()
                    RadioButton(selected, onClick = null)
                }
            })
        else -> SegmentedListItem(onClick = action, shapes = shapes, colors = rowColors,
            supportingContent = detail, content = headline, trailingContent = if (value.isEmpty()) null else ({
                if (symbol) Text(value, Modifier.clearAndSetSemantics {})
                else ForwardIcon()
            }))
    }
}

@Composable
internal fun Toggle(title: String, note: String?, on: Boolean, enabled: Boolean = true,
                    noteLines: Int = Int.MAX_VALUE, change: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    SegmentedListItem(checked = on, onCheckedChange = change, enabled = enabled,
        modifier = Modifier.semantics { role = Role.Switch },
        shapes = ListItemDefaults.segmentedShapes(1, 3),
        colors = ListItemDefaults.segmentedColors(containerColor = colors.surfaceContainer,
            selectedContainerColor = colors.surfaceContainer, selectedContentColor = colors.onSurface,
            selectedSupportingContentColor = colors.onSurfaceVariant),
        supportingContent = if (note == null) null else ({
            Text(note, maxLines = noteLines, overflow = TextOverflow.Ellipsis)
        }),
        trailingContent = {
            Switch(checked = on, onCheckedChange = null, enabled = enabled, thumbContent = if (on) ({
                Icon(painterResource(LocalIcons.current.check), null, Modifier.size(16.dp))
            }) else null)
        }) { Text(title, fontWeight = FontWeight.SemiBold) }
}

/** Plain text as paragraphs: hard-wrapped lines joined so they wrap to the screen, and a short first line
 * with no closing punctuation (the policy's section names) set as a heading. */
@Composable internal fun Document(text: String) {
    for (block in text.trim().split(Regex("\\n\\s*\\n"))) {
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) continue
        val titled = lines.size > 1 && lines[0].length <= 40 && lines[0].last() !in ".,:;!?)"
        if (titled) Column { Label(lines[0], size = 15, weight = FontWeight.SemiBold); Label(reflow(lines.drop(1)), size = 14, lines = Int.MAX_VALUE) }
        else Label(reflow(lines), size = 14, lines = Int.MAX_VALUE)
    }
}
/** Joins a line to the next unless it ends a sentence or a list entry, or ends with an address. */
private fun reflow(lines: List<String>) = buildString {
    for ((i, line) in lines.withIndex()) {
        append(line)
        if (i == lines.lastIndex) break
        val ends = line.last() in ".:;!?)" || line.substringAfterLast(' ').startsWith("http")
        append(if (ends) "\n" else " ")
    }
}

/** The Test keyboard… field: Keyboard's practice field, or Home's with Labs › Keyboard › Test keyboard on Home. */
@Composable
internal fun PracticeCard(practice: String, mod: Modifier = Modifier, change: (String) -> Unit) {
    OutlinedTextField(value = practice, onValueChange = change, maxLines = 4,
        modifier = mod.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        label = { Text(stringResource(R.string.settings_test_keyboard)) })
}

@Composable
internal fun HomeDictationBar(phase: SpeechPhase, dictate: () -> Unit, cancel: () -> Unit, quick: Boolean = false) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = dictate, enabled = phase != SpeechPhase.Transcribing,
            shapes = ButtonDefaults.shapesFor(56.dp), modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Icon(painterResource(LocalIcons.current.mic), null, Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(when (phase) {
                SpeechPhase.Idle -> R.string.home_dictate
                SpeechPhase.Transcribing -> R.string.home_transcribing
                else -> R.string.home_finish
            }), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (quick || phase != SpeechPhase.Idle) {
            Button(onClick = cancel, shapes = ButtonDefaults.shapesFor(56.dp),
                colors = ButtonDefaults.filledTonalButtonColors(), modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(if (phase == SpeechPhase.Idle) R.string.quick_close else R.string.home_cancel))
            }
        }
    }
}
