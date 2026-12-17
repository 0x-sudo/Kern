package ly.anoma.hex

import android.content.res.Configuration
import android.os.VibratorManager
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import ly.anoma.hex.keyboard.*
import ly.anoma.hex.typing.TypingPreferences
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ThemeStudio() {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val typing = remember(context) { TypingPreferences(context) }
    var profile by rememberSaveable { mutableStateOf(Profiles.active) }
    var style by remember(context, profile) { mutableStateOf(StudioTheme.style(context, profile)) }
    val original = remember(context, profile) { style }
    val wallpaper by StudioTheme.wallpaper.collectAsState()
    val keyColor = typing.drawnKeyColor
    fun save(next: StudioStyle) {
        StudioTheme.save(context, profile, next)
        style = next
    }

    var lighting by rememberSaveable { mutableStateOf(StudioLighting.Phone) }
    var state by rememberSaveable { mutableStateOf(StudioPreview.Keys) }
    var appFont by remember(typing) { mutableStateOf(typing.appFont) }
    val imported = KeyboardFontFile.face(context)
    val profileFont = style.font.takeUnless { it == StudioFont.Imported && imported == null } ?: StudioFont.Default
    val previewStyle = style.copy(enabled = true, font = profileFont).withAppFont(appFont)
    val light = remember(context, configuration) {
        context.createConfigurationContext(Configuration(configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        })
    }
    val dark = remember(context, configuration) {
        context.createConfigurationContext(Configuration(configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
        })
    }
    val lightPaints = remember(light, keyColor, previewStyle, wallpaper) { KeyPaints(light, keyColor, previewStyle) }
    val darkPaints = remember(dark, keyColor, previewStyle, wallpaper) { KeyPaints(dark, keyColor, previewStyle) }
    val oledPaints = remember(dark, previewStyle) {
        KeyPaints(dark, KeyColor.Automatic, previewStyle.copy(palette = StudioPalette.Oled))
    }
    val phonePaints = if (configuration.studioDark()) darkPaints else lightPaints
    val paints = when (lighting) {
        StudioLighting.Phone -> phonePaints
        StudioLighting.Light -> lightPaints
        StudioLighting.Dark -> darkPaints
        StudioLighting.Oled -> oledPaints
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioChoices("App and keyboard font", appFont, StudioFont.appFonts, { it.label }) {
            typing.appFont = it
            appFont = it
        }
        StudioChoices("Edit profile", profile, TypingProfile.entries.map { it.name }, { it }) { profile = it }
        Card {
            Toggle("Use this theme for $profile", if (style.enabled) "Changes apply as you edit." else "Preview only. Turn on to apply changes.", style.enabled) {
                save(style.copy(enabled = it))
            }
        }
        if (original != style && (original.font != StudioFont.Imported || imported != null)) Card {
            Entry("Undo changes for $profile", "Restore the appearance from when you opened this profile.", action = { save(original) })
        }
        StudioHeading("Live preview")
        StudioChoices("Preview lighting", lighting, StudioLighting.entries, { it.label }) { lighting = it }
        StudioChoices("Preview state", state, StudioPreview.entries, { it.label }) { state = it }
        StudioKeyboardPreview(paints, state, typing.voiceButton)
        StudioContrastSummary(paints)
        if (lighting == StudioLighting.Oled && style.palette != StudioPalette.Oled)
            Label("OLED preview shows the OLED palette. Choose OLED below to use it.", muted = true, size = 13, lines = Int.MAX_VALUE)

        StudioChoices("Palette", style.palette, StudioPalette.entries, { it.label }, swatch = {
            expressivePalette(it, paints === darkPaints || paints === oledPaints, wallpaper)?.primary
        }) {
            save(style.copy(palette = it))
            if (it == StudioPalette.Oled) lighting = StudioLighting.Oled
            else if (lighting == StudioLighting.Oled) lighting = StudioLighting.Phone
        }
        when (style.palette) {
            StudioPalette.System -> Label(
                "Follows the phone’s light or dark mode. Automatic Key colors uses Lagoon; other Key colors choices stay the same.",
                muted = true, size = 13, lines = Int.MAX_VALUE)
            StudioPalette.Wallpaper -> Label(
                if (wallpaper == null) "Wallpaper colors unavailable. Using Lagoon until Android supplies a palette."
                else "Uses the wallpaper’s color palette. Kern does not open or copy the wallpaper image.",
                muted = true, size = 13, lines = Int.MAX_VALUE)
            StudioPalette.Custom -> StudioColorEditor(profile, style, if (lighting == StudioLighting.Oled) darkPaints else paints) { save(it) }
            else -> Unit
        }
        TextButton(onClick = {
            save(style.applyAccessPreset())
            lighting = StudioLighting.Dark
        }) { Text("Apply accessibility preset") }
        Label("High contrast, a visible key outline, larger bold letters and hints, and less motion.", muted = true, size = 13, lines = Int.MAX_VALUE)

        StudioHeading("Key shape and type")
        StudioChoices("Shape", style.shape, StudioShape.entries, { it.name }) { save(style.copy(shape = it)) }
        if (style.shape == StudioShape.Rounded)
            StudioSlider("Corner radius", style.radius, 0..24, unit = " dp", update = { style = style.copy(radius = it) }, finish = { save(style) })
        StudioSlider("Key border", style.border, 0..3, unit = " dp", update = { style = style.copy(border = it) }, finish = { save(style) })
        val fonts = StudioFont.entries.filter { it != StudioFont.Imported || imported != null }
        StudioChoices("Keyboard font for $profile", profileFont, fonts, { it.label }) { save(style.copy(font = it)) }
        FontImport(imported != null, select = { save(style.copy(font = StudioFont.Imported)) }, reset = {
            for (item in TypingProfile.entries) {
                val saved = StudioTheme.style(context, item.name)
                if (saved.font == StudioFont.Imported) StudioTheme.save(context, item.name, saved.copy(font = StudioFont.Default))
            }
            style = StudioTheme.style(context, profile)
        })
        StudioChoices("Label weight", style.weight, listOf(0, 400, 500, 600, 700), {
            when (it) { 0 -> "Default"; 400 -> "Regular"; 500 -> "Medium"; 600 -> "Semibold"; else -> "Bold" }
        }) { save(style.copy(weight = it)) }
        StudioSlider("Label size", style.labelPercent, 80..130, unit = "%", update = { style = style.copy(labelPercent = it) }, finish = { save(style) })
        Card {
            Toggle("Corner hints", "Hide the corner label while keeping its hold action.", style.hints) { save(style.copy(hints = it)) }
            if (style.hints) {
                Rule()
                Toggle("Bold hints", null, style.boldHints) { save(style.copy(boldHints = it)) }
            }
        }
        if (style.hints)
            StudioSlider("Hint size", style.hintPercent, 80..140, unit = "%", update = { style = style.copy(hintPercent = it) }, finish = { save(style) })
        StudioSlider("Suggestion size", style.stripSize, 12..20, unit = " dp", update = { style = style.copy(stripSize = it) }, finish = { save(style) })
        Card {
            Toggle("Reduce motion", "Keeps the strip steady and clears the swipe trail without a fade.", style.reducedMotion) {
                save(style.copy(reducedMotion = it))
            }
        }

        StudioHeading("Sound and touch")
        StudioHaptics(profile, style, typing, { style = it }, ::save)
        TextButton(onClick = { save(StudioStyle()) }) { Text("Reset $profile theme to defaults") }
    }
}

@Composable
private fun StudioHeading(text: String) {
    Label(text, size = 18, weight = FontWeight.SemiBold, mod = Modifier.semantics { heading() })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> StudioChoices(title: String, selected: T, options: List<T>, label: (T) -> String,
                              swatch: (T) -> Int? = { null }, pick: (T) -> Unit) {
    Column {
        Label(title, size = 13, muted = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in options) {
                val color = swatch(option)
                FilterChip(selected = option == selected, onClick = { pick(option) }, label = { Text(label(option), fontFamily = (option as? StudioFont)?.family()) },
                    leadingIcon = if (color == null) null else {
                        { Box(Modifier.size(16.dp).background(Color(color), CircleShape)) }
                    })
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
private fun StudioContrastSummary(paints: KeyPaints) {
    val readings = remember(paints) { paints.contrastReadings() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val fails = readings.count { it.ratio < it.target }
    Card {
        Entry("Contrast check", if (fails == 0) "All checked pairs meet their targets." else "$fails pairs below target.",
            value = if (expanded) "Hide" else "Details", action = { expanded = !expanded })
        if (expanded) for (check in readings) {
            Rule()
            val status = if (check.ratio >= check.target) "Pass" else "Below target"
            val score = String.format(Locale.ROOT, "%.2f:1", check.ratio)
            Entry("${check.label} · $score", "$status · Target ${check.target}:1", titleLines = 2)
        }
    }
}

@Composable
private fun StudioKeyboardPreview(paints: KeyPaints, state: StudioPreview, voiceButton: Boolean) {
    val style = paints.studio
    val outline = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxWidth().background(Color(paints.background), outline).border(1.dp, Color(paints.stripRule), outline)
        .clearAndSetSemantics { contentDescription = "${state.label} keyboard preview" }) {
        Column(Modifier.fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().background(Color(paints.strip), RoundedCornerShape(7.dp)).height(34.dp),
                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                StudioPreviewText("the", paints.stripInk, style, style.stripSize, 450)
                Box(Modifier.background(Color(paints.stripChip), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    StudioPreviewText("theme", paints.stripInk, style, style.stripSize, 450)
                }
                StudioPreviewText("there", paints.stripInk, style, style.stripSize, 450)
                if (voiceButton) {
                    Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                        if (paints.grouped) Icon(painterResource(R.drawable.toolbar_mic_face), null,
                            Modifier.fillMaxSize(), tint = Color(paints.accent))
                        Icon(painterResource(if (paints.grouped) R.drawable.ic_mic else R.drawable.kern_mark), null,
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
                StudioPreviewKey("⇧", Modifier.weight(1.5f), paints, fill = paints.modifier, ink = paints.modifierInk, left = true)
                "zxcvbnm".forEach { StudioPreviewKey(it.toString(), Modifier.weight(1f), paints) }
                StudioPreviewKey("⌫", Modifier.weight(1.5f), paints, fill = paints.modifier, ink = paints.modifierInk, right = true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                StudioPreviewKey("?123", Modifier.weight(1.6f), paints, fill = paints.modifier, ink = paints.modifierInk,
                    small = true, left = true)
                StudioPreviewKey(",", Modifier.weight(1f), paints, fill = paints.modifier, ink = paints.modifierInk)
                StudioPreviewKey("English", Modifier.weight(4.8f), paints, fill = paints.spaceFill, ink = paints.spaceInk,
                    space = true, small = true)
                StudioPreviewKey(".", Modifier.weight(1f), paints, fill = paints.modifier, ink = paints.modifierInk)
                val action = paints.action(EditorInfo.IME_ACTION_NONE)
                StudioPreviewKey("↵", Modifier.weight(1.6f), paints, fill = action ?: paints.modifier,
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
    left: Boolean = false, right: Boolean = false,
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
        StudioPreviewText(label, labelInk, style, ((if (small) 13 else 23) * style.labelPercent / 100f).roundToInt(),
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
    Text(label, color = Color(ink), maxLines = 1, overflow = TextOverflow.Clip,
        style = TextStyle(fontFamily = font, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = 1.em))
}
