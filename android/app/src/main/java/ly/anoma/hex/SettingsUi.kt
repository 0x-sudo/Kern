package ly.anoma.hex

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ly.anoma.hex.keyboard.systemColors
import ly.anoma.hex.speech.SpeechPhase

private val LocalSettingsColors = staticCompositionLocalOf<ColorScheme?> { null }

@Composable
internal fun ExpressiveSettingsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = isSystemInDarkTheme()
    val colors = remember(context, configuration, dark) { systemColors(context, dark) }
    CompositionLocalProvider(LocalSettingsColors provides colors, LocalContentColor provides colors.onSurface) {
        KernMaterialTheme(colors, content)
    }
}

@Composable
internal fun Label(text: String, size: Int = 16, weight: FontWeight = FontWeight.Normal,
                   muted: Boolean = false, inverted: Boolean = false, lines: Int = 1, mod: Modifier = Modifier,
                   align: TextAlign = TextAlign.Unspecified) {
    val colors = LocalSettingsColors.current
    val color = when {
        inverted -> colors?.onPrimary ?: colorResource(R.color.page)
        colors != null -> if (muted) colors.onSurfaceVariant else colors.onSurface
        else -> colorResource(if (muted) R.color.quiet else R.color.ink)
    }
    BasicText(text, mod, style = TextStyle(fontFamily = appFontFamily, fontWeight = weight, fontSize = size.sp,
        lineHeight = (size + 5).sp, color = color, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SettingsHeading(text: String, mod: Modifier = Modifier) {
    Text(text, mod.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Bold)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsLink(title: String, hint: String, icon: Int, index: Int, count: Int, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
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
        supportingContent = { Text(hint) },
        trailingContent = {
            Icon(painterResource(LocalIcons.current.back), null, Modifier.size(18.dp).graphicsLayer {
                scaleX = if (rtl) 1f else -1f
            })
        },
    ) { Text(title, fontWeight = FontWeight.SemiBold) }
}
@Composable
internal fun SettingsMark() {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.primary, contentColor = colors.onPrimary, shape = MaterialShapes.Cookie12Sided.toShape()) {
        Icon(painterResource(R.drawable.kern_mark), null, Modifier.padding(12.dp).size(24.dp))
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
internal fun Action(text: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) { Label(text, weight = FontWeight.Medium, size = 15) }
}

@Composable
internal fun Card(mod: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalSettingsColors.current
    Column(mod.fillMaxWidth().clip(RoundedCornerShape(if (colors == null) 14.dp else 26.dp))
        .background(colors?.surfaceContainer ?: colorResource(R.color.sheet)), content = content)
}

@Composable
internal fun Rule() {
    val colors = LocalSettingsColors.current
    val line = Modifier.fillMaxWidth()
    Spacer(if (colors == null) line.padding(start = 16.dp).height(1.dp).background(colorResource(R.color.rule))
        else line.height(2.dp).background(colors.background))
}

@Composable
private fun RowScope.RowTitle(title: String, note: String?, noteLines: Int, titleLines: Int) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Label(title, weight = FontWeight.SemiBold, lines = titleLines)
        if (note != null) Label(note, size = 14, muted = true, lines = noteLines)
    }
}

@Composable
internal fun Entry(title: String, note: String? = null, value: String = "›", action: (() -> Unit)? = null,
                   titleLines: Int = Int.MAX_VALUE, noteLines: Int = Int.MAX_VALUE, selected: Boolean? = null,
                   sample: (@Composable () -> Unit)? = null) {
    val colors = LocalSettingsColors.current
    val interaction = when {
        action == null -> Modifier
        selected != null -> Modifier.selectable(selected, role = Role.RadioButton, onClick = action)
        else -> Modifier.clickable(role = Role.Button, onClick = action)
    }
    val row = if (selected == true && colors != null) Modifier.background(colors.primaryContainer) else Modifier
    Row(Modifier.fillMaxWidth().then(row).then(interaction).heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RowTitle(title, note, noteLines, titleLines)
        sample?.invoke()
        if (selected == true) {
            Icon(painterResource(LocalIcons.current.check), null, Modifier.size(20.dp),
                tint = colors?.onPrimaryContainer ?: colorResource(R.color.ink))
        } else if (sample != null) {
            Spacer(Modifier.size(20.dp))
        } else if (selected == null && action != null && value.isNotEmpty()) {
            val trailing = if (value == "›" || value == "↗") Modifier.clearAndSetSemantics {} else Modifier.weight(0.65f)
            Label(value, muted = true, size = if (value == "›") 24 else 14, lines = Int.MAX_VALUE, mod = trailing, align = TextAlign.End)
        }
    }
}

@Composable
internal fun Toggle(title: String, note: String?, on: Boolean, enabled: Boolean = true,
                    noteLines: Int = Int.MAX_VALUE, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RowTitle(title, note, noteLines, Int.MAX_VALUE)
        if (LocalSettingsColors.current != null) {
            Switch(checked = on, onCheckedChange = null, enabled = enabled, thumbContent = if (on) ({
                Icon(painterResource(LocalIcons.current.check), null, Modifier.size(16.dp))
            }) else null)
        } else {
            Box(Modifier.size(38.dp, 23.dp).background(colorResource(if (on) R.color.ink else R.color.modifier), RoundedCornerShape(50))
                .padding(3.dp), contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
                Spacer(Modifier.size(17.dp).background(colorResource(if (on) R.color.page else R.color.key), RoundedCornerShape(50)))
            }
        }
    }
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
    val ink = MaterialTheme.colorScheme.onSurface
    Card(mod) {
        BasicTextField(value = practice, onValueChange = change, maxLines = 4,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            textStyle = TextStyle(color = ink, fontFamily = appFontFamily, fontSize = 16.sp),
            cursorBrush = SolidColor(ink), decorationBox = { field ->
                Box { if (practice.isEmpty()) Label(stringResource(R.string.settings_test_keyboard), muted = true); field() }
            })
    }
}

@Composable
internal fun HomeDictationBar(phase: SpeechPhase, dictate: () -> Unit, cancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.primary, contentColor = colors.onPrimary, shape = RoundedCornerShape(24.dp)) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight().clickable(phase != SpeechPhase.Transcribing,
                role = Role.Button, onClick = dictate).heightIn(min = 52.dp).padding(12.dp),
                contentAlignment = Alignment.Center) {
                Text(stringResource(when (phase) {
                    SpeechPhase.Idle -> R.string.home_dictate
                    SpeechPhase.Transcribing -> R.string.home_transcribing
                    else -> R.string.home_finish
                }), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            if (phase != SpeechPhase.Idle) {
                Box(Modifier.weight(0.55f).fillMaxHeight().clickable(role = Role.Button, onClick = cancel).padding(12.dp),
                    contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.home_cancel), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
