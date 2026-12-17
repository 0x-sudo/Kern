package ly.anoma.hex

import android.content.res.Configuration
import android.os.VibratorManager
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.material3.Text
import ly.anoma.hex.keyboard.*
import ly.anoma.hex.typing.TypingPreferences
import kotlin.math.roundToInt

internal enum class AppearancePanel(val title: String) {
    Colors("Colors"), Font("Font"), Icons("Icons"), Keys("Keys and labels"),
    Feedback("Sound and touch"), Profile("Profile"), Preview("Preview")
}

@Composable
internal fun ThemeStudio(panel: AppearancePanel?, revision: Int, open: (AppearancePanel) -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val typing = remember(context) { TypingPreferences(context) }
    var profile by rememberSaveable { mutableStateOf(Profiles.active) }
    var style by remember(context, profile) { mutableStateOf(StudioTheme.style(context, profile)) }
    val original = remember(context, profile) { style }
    val wallpaper by StudioTheme.wallpaper.collectAsState()
    var appFont by remember(typing) { mutableStateOf(StudioTheme.forKeyboard(context).font) }
    val icons = LocalIcons.current
    val keyColor = typing.drawnKeyColor
    fun store(next: StudioStyle) {
        StudioTheme.save(context, profile, next)
        style = next
    }
    fun save(next: StudioStyle) = store(next.copy(enabled = true))

    var lighting by rememberSaveable(panel) { mutableStateOf(StudioLighting.Phone) }
    var state by rememberSaveable(panel) { mutableStateOf(StudioPreview.Keys) }
    val dark = when (lighting) {
        StudioLighting.Phone -> configuration.studioDark()
        StudioLighting.Light -> false
        StudioLighting.Dark, StudioLighting.Oled -> true
    }
    val previewContext = remember(context, configuration, dark) {
        context.createConfigurationContext(Configuration(configuration).apply {
            val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        })
    }
    val paused = !style.enabled && style != StudioStyle()
    val current = if (paused) StudioStyle() else style
    val preview = current.copy(enabled = true, font = appFont, icons = icons,
        palette = if (lighting == StudioLighting.Oled) StudioPalette.Oled else current.palette)
    val paints = remember(previewContext, keyColor, preview, wallpaper) { KeyPaints(previewContext, keyColor, preview) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (panel != AppearancePanel.Feedback) StudioKeyboardPreview(paints, state, typing.voiceButton)
        if (panel == null) {
            Card {
                Entry("Profile", value = profile, action = { open(AppearancePanel.Profile) })
                Rule()
                Entry("Colors", value = current.palette.label, action = { open(AppearancePanel.Colors) })
                Rule()
                Entry("Font", value = appFont.label, action = { open(AppearancePanel.Font) })
                Rule()
                Entry("Icons", value = icons.label, action = { open(AppearancePanel.Icons) })
                Rule()
                Entry("Keys and labels", value = current.shape.name, action = { open(AppearancePanel.Keys) })
                Rule()
                Entry("Sound and touch", action = { open(AppearancePanel.Feedback) })
            }
            Card { Entry("Preview", "Try typing and test different lighting", action = { open(AppearancePanel.Preview) }) }
            if (original != style) TextButton(onClick = { store(original) }) { Text("Undo changes for $profile") }
            return@Column
        }
        if (panel == AppearancePanel.Profile) {
            StudioChoices("Edit profile", profile, TypingProfile.entries.map { it.name }, { it }) { profile = it }
            Label("Colors, keys and feedback are saved separately for each profile.", muted = true, lines = Int.MAX_VALUE)
            if (style != StudioStyle()) {
                Card { Toggle("Use saved theme", null, style.enabled) { store(style.copy(enabled = it)) } }
                TextButton(onClick = { store(StudioStyle()) }) { Text("Reset $profile theme to defaults") }
            }
            return@Column
        }
        if (panel == AppearancePanel.Preview) {
            TryKeyboard()
            StudioChoices("Preview lighting", lighting, StudioLighting.entries, { it.label }) { lighting = it }
            StudioChoices("Preview state", state, StudioPreview.entries, { it.label }) { state = it }
            Label("These controls only change the preview.", muted = true, lines = Int.MAX_VALUE)
            return@Column
        }
        if (panel == AppearancePanel.Feedback) {
            Card {
                KeyClickRows(typing, revision)
                Rule()
                Toggle(stringResource(R.string.settings_haptics), null, typing.haptics) { typing.haptics = it }
            }
            Label("Feedback for $profile", muted = true, size = 14)
        }
        if (paused && panel != AppearancePanel.Font && panel != AppearancePanel.Icons) {
            Card { Toggle("Use saved theme for $profile", "Turn on to edit this profile.", false) { store(style.copy(enabled = true)) } }
            return@Column
        }
        when (panel) {
            AppearancePanel.Icons -> {
                Card(Modifier.selectableGroup()) {
                    SolarStyle.entries.forEachIndexed { index, style ->
                        if (index > 0) Rule()
                        Entry(style.label, selected = style == icons, action = { typing.icons = style }, sample = {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (icon in listOf(style.delete, style.enter, style.mic)) {
                                    Icon(painterResource(icon), null, Modifier.size(22.dp))
                                }
                            }
                        })
                    }
                }
                Label("Solar Icons by 480 Design · CC BY 4.0", muted = true, size = 13, lines = Int.MAX_VALUE)
            }
            AppearancePanel.Font -> {
                val imported = KeyboardFontFile.face(context) != null
                val choices = StudioFont.entries.filter { imported || it != StudioFont.Imported }
                fun select(font: StudioFont) {
                    typing.appFont = font
                    appFont = font
                }
                StudioChoices("Keyboard font · All profiles", appFont, choices, { it.label }) { select(it) }
                FontImport(imported, select = { select(StudioFont.Imported) }, reset = {
                    if (appFont == StudioFont.Imported) select(StudioFont.GoogleSansFlex)
                })
                if (appFont == StudioFont.Imported)
                    Label("Settings use Google Sans Flex so you can always read the controls.", size = 14, muted = true, lines = Int.MAX_VALUE)
            }
            AppearancePanel.Colors -> {
                val systemSwatch = MaterialTheme.colorScheme.primary.toArgb()
                StudioChoices("Keyboard colors for $profile", style.palette, StudioPalette.entries, { it.label }, swatch = {
                    if (it == StudioPalette.System) systemSwatch
                    else expressivePalette(it, dark, wallpaper)?.primary
                }) { save(style.copy(palette = it)) }
                when (style.palette) {
                    StudioPalette.System -> Label(if (keyColor == KeyColor.Automatic)
                        "Matches Android’s colors and light or dark mode."
                        else "Choose Automatic under Labs → Key colors to follow Android.",
                        muted = true, size = 14, lines = Int.MAX_VALUE)
                    StudioPalette.Wallpaper -> Label(if (wallpaper == null) "Wallpaper colors unavailable. Using Lagoon."
                        else "Uses the wallpaper color supplied by Android.", muted = true, size = 14, lines = Int.MAX_VALUE)
                    StudioPalette.Custom -> StudioColorEditor(profile, style, paints, ::save)
                    else -> Unit
                }
            }
            AppearancePanel.Keys -> {
                StudioChoices("Shape", style.shape, StudioShape.entries, { it.name }) { save(style.copy(shape = it)) }
                if (style.shape == StudioShape.Rounded)
                    StudioSlider("Corner radius", style.radius, 0..24, unit = " dp", update = { style = style.copy(enabled = true, radius = it) }, finish = { save(style) })
                StudioSlider("Key border", style.border, 0..3, unit = " dp", update = { style = style.copy(enabled = true, border = it) }, finish = { save(style) })
                StudioChoices("Label weight", style.weight, listOf(0, 400, 500, 600, 700), {
                    when (it) { 0 -> "Default"; 400 -> "Regular"; 500 -> "Medium"; 600 -> "Semibold"; else -> "Bold" }
                }) { save(style.copy(weight = it)) }
                StudioSlider("Label size", style.labelPercent, 80..130, unit = "%", update = { style = style.copy(enabled = true, labelPercent = it) }, finish = { save(style) })
                Card {
                    Toggle("Corner hints", "Hide the corner label while keeping its hold action.", style.hints) { save(style.copy(hints = it)) }
                    if (style.hints) {
                        Rule()
                        Toggle("Bold hints", null, style.boldHints) { save(style.copy(boldHints = it)) }
                    }
                }
                if (style.hints)
                    StudioSlider("Hint size", style.hintPercent, 80..140, unit = "%", update = { style = style.copy(enabled = true, hintPercent = it) }, finish = { save(style) })
                StudioSlider("Suggestion size", style.stripSize, 12..20, unit = " dp", update = { style = style.copy(enabled = true, stripSize = it) }, finish = { save(style) })
                Card {
                    Toggle("Reduce motion", "Keep suggestions steady and skip the swipe fade.", style.reducedMotion) {
                        save(style.copy(reducedMotion = it))
                    }
                }
            }
            AppearancePanel.Feedback -> StudioHaptics(profile, style, typing, { style = it.copy(enabled = true) }, ::save)
            else -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> StudioChoices(title: String, selected: T, options: List<T>, label: (T) -> String,
                              swatch: (T) -> Int? = { null }, pick: (T) -> Unit) {
    Column {
        Label(title, size = 13, muted = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                val color = swatch(option)
                ToggleButton(checked = option == selected, onCheckedChange = { pick(option) },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    if (color != null) {
                        Box(Modifier.size(16.dp).background(Color(color), CircleShape))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(label(option), fontFamily = (option as? StudioFont)?.family())
                }
            }
        }
    }
}

@Composable
private fun StudioSlider(title: String, value: Int, range: IntRange, unit: String, update: (Int) -> Unit, finish: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Label(title, size = 14)
            Label("$value$unit", size = 14, muted = true)
        }
        Slider(value.toFloat(), { update(it.roundToInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = if (range.last - range.first <= 10) range.last - range.first - 1 else 0,
            modifier = Modifier.semantics { contentDescription = title }, onValueChangeFinished = finish)
    }
}

@Composable
private fun StudioColorEditor(profile: String, style: StudioStyle, paints: KeyPaints, save: (StudioStyle) -> Unit) {
    var role by rememberSaveable(profile) { mutableStateOf(StudioColor.Background) }
    val color = paints.swatch(role)
    var draft by rememberSaveable(profile, role, color) { mutableStateOf(formatStudioColor(color)) }
    val parsed = parseStudioColor(draft)
    StudioChoices("Color to edit", role, StudioColor.entries, { it.label }) { role = it }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).background(Color(parsed ?: color), RoundedCornerShape(8.dp))
            .border(1.dp, Color(studioInk(parsed ?: color)), RoundedCornerShape(8.dp)))
        OutlinedTextField(draft, { if (it.length <= 16) draft = it }, modifier = Modifier.weight(1f),
            label = { Text(role.label) }, singleLine = true, isError = parsed == null,
            supportingText = { Text(if (parsed == null) "Enter 6 hex digits, for example #3C5274." else "Hex color · #RRGGBB") })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            enabled = parsed != null && parsed != style.colors[role],
            onClick = { if (parsed != null) save(style.copy(colors = style.colors + (role to parsed))) },
        ) { Text("Apply color") }
        TextButton(
            enabled = role in style.colors,
            onClick = { save(style.copy(colors = style.colors - role)) },
        ) { Text("Use default") }
    }
}

@Composable
private fun StudioHaptics(profile: String, style: StudioStyle, typing: TypingPreferences, draft: (StudioStyle) -> Unit, save: (StudioStyle) -> Unit) {
    val context = LocalContext.current
    val vibrator = remember(context) { context.getSystemService(VibratorManager::class.java)?.defaultVibrator }
    val available = remember(vibrator) { vibrator?.hasVibrator() == true }
    val amplitude = remember(vibrator) { vibrator?.hasAmplitudeControl() == true }
    var cue by rememberSaveable(profile) { mutableStateOf(StudioCue.Letter) }
    val pulse = style.patterns[cue] ?: StudioPulse.System
    Card {
        Toggle("Silent profile", "Turns off keyboard clicks and vibrations for $profile.", style.silent) { save(style.copy(silent = it)) }
        Rule()
        Toggle("Custom vibration intensity", "Uses the system’s level when off.", style.intensity != 0, enabled = amplitude) {
            save(style.copy(intensity = if (it) 50 else 0))
        }
    }
    if (style.intensity != 0 && amplitude)
        StudioSlider("Vibration intensity", style.intensity, 5..100, unit = "%", update = { draft(style.copy(intensity = it)) }, finish = { save(style) })
    StudioChoices("Feedback cue", cue, StudioCue.entries, { it.label }) { cue = it }
    StudioChoices("Pattern", pulse, StudioPulse.entries, { it.label }) {
        val next = if (it == StudioPulse.System) style.patterns - cue else style.patterns + (cue to it)
        save(style.copy(patterns = next))
    }
    TextButton(onClick = { save(style.copy(patterns = distinctStudioPulses)) }) { Text("Use distinct cues") }
    val canPreview = available && typing.haptics && !style.silent && pulse != StudioPulse.Off
    TextButton(enabled = canPreview, onClick = {
        previewStudioTap(context, typing.haptics, style, cue, typing.vibrationPercent)
    }) { Text("Feel ${cue.label.lowercase()}") }
    Label(when {
        !available -> "This device does not report a vibrator."
        !typing.haptics -> "Turn on Kern’s Haptics setting to feel a preview."
        style.silent -> "The silent profile is on."
        !amplitude -> "This device uses short system pulses. Intensity and double pulses may feel the same as a single pulse."
        else -> "Follows Android’s touch vibration and Do Not Disturb settings."
    }, muted = true, size = 13, lines = Int.MAX_VALUE)
}

private enum class StudioLighting(val label: String) { Phone("Follow phone"), Light("Light"), Dark("Dark"), Oled("OLED") }
private enum class StudioPreview(val label: String) {
    Keys("Keys"), Pressed("Pressed"), Disabled("Disabled"), Popup("Popup"), Swipe("Swipe")
}

@Composable
private fun StudioKeyboardPreview(paints: KeyPaints, state: StudioPreview, voiceButton: Boolean) {
    val style = paints.studio
    val outline = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().background(Color(paints.background), outline).border(1.dp, Color(paints.stripRule), outline)
        .clearAndSetSemantics { contentDescription = "${state.label} keyboard preview" }) {
        Column(Modifier.fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().background(Color(paints.strip)).height(34.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                listOf("the", "theme", "there").forEachIndexed { i, word ->
                    if (i > 0) Spacer(Modifier.size(1.dp, 16.dp).background(Color(paints.stripRule)))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        StudioPreviewText(word, paints.stripInk, style, style.stripSize, 450)
                    }
                }
                if (voiceButton) {
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        if (paints.grouped) Icon(painterResource(R.drawable.toolbar_mic_face), null,
                            Modifier.fillMaxSize(), tint = Color(paints.accent))
                        Icon(painterResource(style.icons.mic), null,
                            Modifier.size(16.dp), tint = Color(if (paints.grouped) paints.onAccent else paints.stripInk))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                "qwertyuiop".forEachIndexed { i, c ->
                    StudioPreviewKey(c.toString(), Modifier.weight(1f), paints,
                        hint = if (style.hints) ((i + 1) % 10).toString() else null,
                        pressed = c == 'e' && state == StudioPreview.Pressed,
                        disabled = c == 'e' && state == StudioPreview.Disabled, left = i == 0, right = i == 9)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                "asdfghjkl".forEachIndexed { i, c ->
                    StudioPreviewKey(c.toString(), Modifier.weight(1f), paints, left = i == 0, right = i == 8)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                StudioPreviewKey("", Modifier.weight(1.5f), paints, icon = style.icons.shift, fill = paints.modifier, ink = paints.modifierInk, left = true)
                "zxcvbnm".forEach { StudioPreviewKey(it.toString(), Modifier.weight(1f), paints) }
                StudioPreviewKey("", Modifier.weight(1.5f), paints, icon = style.icons.delete, fill = paints.modifier, ink = paints.modifierInk, right = true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                StudioPreviewKey("?123", Modifier.weight(1.6f), paints, fill = paints.modifier, ink = paints.modifierInk,
                    small = true, left = true)
                StudioPreviewKey(",", Modifier.weight(1f), paints, fill = paints.modifier, ink = paints.modifierInk)
                StudioPreviewKey("English", Modifier.weight(4.8f), paints, fill = paints.spaceFill, ink = paints.spaceInk,
                    space = true, small = true)
                StudioPreviewKey(".", Modifier.weight(1f), paints, fill = paints.modifier, ink = paints.modifierInk)
                val action = paints.action(EditorInfo.IME_ACTION_NONE)
                StudioPreviewKey("", Modifier.weight(1.6f), paints, icon = style.icons.enter, fill = action ?: paints.modifier,
                    ink = if (action != null) paints.actionInk else paints.modifierInk, right = true)
            }
        }
        if (state == StudioPreview.Popup) {
            val shape = RoundedCornerShape(style.radius(10f).dp)
            Row(Modifier.align(Alignment.TopStart).padding(start = 66.dp, top = 23.dp)
                .background(Color(paints.popup), shape).border(style.border.coerceAtLeast(1).dp, Color(paints.popupRim), shape)
                .padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (label in listOf("e", "é", "è", "ê")) {
                    val fill = if (label == "é") paints.choice else paints.popup
                    Box(Modifier.size(30.dp).background(Color(fill), shape), contentAlignment = Alignment.Center) {
                        StudioPreviewText(label, if (label == "é") paints.choiceInk else paints.popupInk, style, 20, 500)
                    }
                }
            }
        }
        if (state == StudioPreview.Swipe) Canvas(Modifier.matchParentSize()) {
            val path = Path().apply {
                moveTo(size.width * .43f, 62.dp.toPx())
                quadraticTo(size.width * .17f, 61.dp.toPx(), size.width * .28f, 103.dp.toPx())
                quadraticTo(size.width * .53f, 132.dp.toPx(), size.width * .64f, 146.dp.toPx())
                lineTo(size.width * .53f, 62.dp.toPx())
                quadraticTo(size.width * .42f, 36.dp.toPx(), size.width * .23f, 62.dp.toPx())
            }
            val ink = paints.ink
            val fallback = (ink and 0xFFFFFF) or ((if (studioInk(ink) == android.graphics.Color.BLACK) 0x80 else 0x66) shl 24)
            val trail = Color(paints.swipeColor ?: fallback)
            drawPath(path, trail, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(trail, 4.dp.toPx(), Offset(size.width * .23f, 62.dp.toPx()))
        }
    }
}

@Composable
private fun StudioPreviewKey(
    label: String, modifier: Modifier, paints: KeyPaints, hint: String? = null,
    fill: Int = paints.key, ink: Int = paints.ink, space: Boolean = false,
    small: Boolean = false, pressed: Boolean = false, disabled: Boolean = false,
    left: Boolean = false, right: Boolean = false, icon: Int? = null,
) {
    val style = paints.studio
    val faceFill = when {
        pressed -> paints.pressed
        disabled -> paints.disabled
        else -> fill
    }
    val labelInk = when {
        pressed -> paints.pressedInk
        disabled -> paints.disabledInk
        else -> ink
    }
    val shape = if (paints.grouped) {
        val radii = FloatArray(8)
        groupedRadii(radii, 21f, 1f, left, right, space, if (pressed) 1f else 0f)
        RoundedCornerShape(topStart = radii[0].dp, topEnd = radii[2].dp, bottomEnd = radii[4].dp, bottomStart = radii[6].dp)
    } else {
        RoundedCornerShape(style.radius(7f).dp)
    }
    var face = modifier.height(42.dp).background(Color(faceFill), shape)
    if (style.border > 0) face = face.border(style.border.dp, Color(paints.border), shape)
    Box(face, contentAlignment = Alignment.Center) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = Color(labelInk))
        else StudioPreviewText(label, labelInk, style, ((if (small) 13 else 23) * style.labelPercent / 100f).roundToInt(),
            if (small || paints.expressive) 500 else 400)
        if (hint != null) Box(Modifier.align(Alignment.TopEnd).padding(top = 1.dp, end = 3.dp)) {
            val hintInk = if (disabled || pressed && paints.expressive) labelInk else paints.quiet
            StudioPreviewText(hint, hintInk, style,
                (9 * style.hintPercent / 100f).roundToInt(), if (style.boldHints) 700 else 500, isHint = true)
        }
    }
}

@Composable
private fun StudioPreviewText(label: String, ink: Int, style: StudioStyle, size: Int, defaultWeight: Int, isHint: Boolean = false) {
    val font = if (style.font == StudioFont.Imported) {
        val face = KeyboardFontFile.face(LocalContext.current)
        remember(face) { face?.let { FontFamily(it) } } ?: appFontFamily
    } else style.font.family()
    val weight = if (isHint || style.weight == 0) defaultWeight else style.weight
    // Match the keyboard’s dp labels inside the fixed-size preview.
    val fontSize = with(LocalDensity.current) { size.dp.toSp() }
    Text(label, color = Color(ink), maxLines = 1, overflow = TextOverflow.Clip,
        style = TextStyle(fontFamily = font, fontWeight = FontWeight(weight), fontSize = fontSize, lineHeight = 1.em))
}
