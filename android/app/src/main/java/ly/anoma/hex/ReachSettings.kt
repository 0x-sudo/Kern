package ly.anoma.hex

import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ly.anoma.hex.keyboard.ReachCalibration
import ly.anoma.hex.keyboard.ReachMode
import ly.anoma.hex.keyboard.ReachPreferences
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReachSettings() {
    val context = LocalContext.current
    val currentLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var landscape by remember(currentLandscape) { mutableStateOf(currentLandscape) }
    val prefs = remember(context, landscape) { ReachPreferences(context, landscape) }
    var mode by remember(prefs) { mutableStateOf(prefs.mode) }
    var gap by remember(prefs) { mutableFloatStateOf(prefs.splitGap) }
    var sensitivity by remember(prefs) { mutableFloatStateOf(prefs.sensitivity) }
    var motor by remember(prefs) { mutableStateOf(prefs.motorFilter) }
    var trackpad by remember(prefs) { mutableStateOf(prefs.trackpad) }
    var flicks by remember(prefs) { mutableStateOf(prefs.flicks) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> mode = prefs.mode }
        prefs.store.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    ConnectedChoices(listOf("Portrait", "Landscape"), if (landscape) "Landscape" else "Portrait") {
        landscape = it == "Landscape"
    }
    val config = LocalConfiguration.current
    val columns = if (config.screenWidthDp / config.fontScale >= 300) 2 else 1
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LayoutTile(ReachMode.Full, mode == ReachMode.Full, gap, Modifier.fillMaxWidth()) { prefs.mode = ReachMode.Full }
        for (pair in ReachMode.entries.drop(1).chunked(columns)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (layout in pair) LayoutTile(layout, mode == layout, gap, Modifier.weight(1f).fillMaxHeight()) {
                    prefs.mode = layout
                }
            }
        }
    }
    when (mode) {
        ReachMode.Split -> SettingsPanel {
            Row(Modifier.fillMaxWidth()) {
                Text("Center gap", Modifier.weight(1f))
                Text("${gap.roundToInt()} dp", style = MaterialTheme.typography.labelLarge)
            }
            Slider(gap, { gap = it }, valueRange = 18f..100f, onValueChangeFinished = { prefs.splitGap = gap },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Center gap" })
        }
        ReachMode.Left, ReachMode.Right -> Label("Switch hands above the keys.", size = 14, muted = true)
        ReachMode.Floating -> Label("Drag the handle to move. Tap to reset.", size = 14, muted = true)
        ReachMode.Full -> Unit
    }
    ThumbPractice(prefs, mode, if (landscape) "landscape" else "portrait")
    SectionTitle("Gestures")
    Card {
        Toggle("Ignore small movements", null, motor) { motor = it; prefs.motorFilter = it }
        Rule()
        Toggle("Space trackpad", if (trackpad) "Slide on space. Add a finger to select." else null,
            trackpad) { trackpad = it; prefs.trackpad = it }
        Column(Modifier.animateContentSize()) {
            if (trackpad) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Sensitivity", Modifier.weight(1f))
                        Text("${(sensitivity * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
                    }
                    Slider(sensitivity, { sensitivity = it }, valueRange = .5f..2f,
                        onValueChangeFinished = { prefs.sensitivity = sensitivity },
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Trackpad sensitivity" })
                }
            }
        }
        Rule()
        Toggle("Custom key flicks", if (flicks) "Flick for actions. Drag for words." else null,
            flicks) { flicks = it; prefs.flicks = it }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LayoutTile(layout: ReachMode, selected: Boolean, gap: Float, modifier: Modifier, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ToggleButton(checked = selected, onCheckedChange = { choose() }, modifier = modifier,
        colors = ToggleButtonDefaults.toggleButtonColors(containerColor = colors.surfaceContainerHigh,
            checkedContainerColor = colors.primaryContainer, checkedContentColor = colors.onPrimaryContainer),
        shapes = ToggleButtonDefaults.shapes(shape = RoundedCornerShape(26.dp),
            pressedShape = RoundedCornerShape(12.dp), checkedShape = RoundedCornerShape(18.dp)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val key = if (selected) colors.primary else colors.onSurfaceVariant
            val space = if (selected) colors.onPrimaryContainer else colors.tertiary
            Canvas(Modifier.widthIn(max = 128.dp).fillMaxWidth().height(42.dp)) {
                val width = size.width
                val board = ReachPreferences.bounds(layout, width.roundToInt(), (width * gap / 400).roundToInt(),
                    ReachCalibration(), .5f)
                val cell = (width - board.left - board.right - board.splitGap) / 10
                val unit = size.height / 4
                val gutter = minOf(2.dp.toPx(), cell * .25f)
                val corner = CornerRadius(gutter)
                fun cap(row: Int, col: Int, span: Int = 1) {
                    val x = board.left + col * cell + if (col >= 5) board.splitGap else 0
                    drawRoundRect(if (span > 1) space else key, Offset(x, row * unit),
                        Size(cell * span - gutter, unit - gutter), corner)
                }
                for (row in 0..2) for (col in 0..9) cap(row, col)
                cap(3, 0); cap(3, 1); cap(3, 8); cap(3, 9)
                if (layout == ReachMode.Split) { cap(3, 2, 3); cap(3, 5, 3) } else cap(3, 2, 6)
                if (layout == ReachMode.Floating) {
                    drawRoundRect(space, Offset(width * .32f, -6.dp.toPx()), Size(width * .36f, 3.dp.toPx()), corner)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (selected) Icon(painterResource(LocalIcons.current.check), null, Modifier.size(18.dp))
                Text(layout.label, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThumbPractice(prefs: ReachPreferences, mode: ReachMode, orientation: String) {
    var step by remember(prefs, mode) { mutableIntStateOf(-1) }
    var suggestion by remember(prefs, mode) { mutableStateOf<ReachCalibration?>(null) }
    var status by remember(prefs, mode) { mutableStateOf("") }
    var confirmReset by remember(prefs, mode) { mutableStateOf(false) }
    val taps = remember(prefs, mode) { FloatArray(ReachCalibration.targets.size) }
    val layout = if (mode.otherHand != null) mode.label.lowercase() else "split and floating"
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.tertiaryContainer, shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = MaterialShapes.Clover8Leaf.toShape(), color = colors.tertiary) {
                    Icon(painterResource(LocalIcons.current.reach), null, Modifier.padding(12.dp).size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Thumb calibration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("5 taps · $layout", style = MaterialTheme.typography.bodyMedium)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step >= 0 || suggestion != null) {
                    TextButton(onClick = { step = -1; suggestion = null }) { Text("Cancel") }
                } else {
                    Button(onClick = { status = ""; step = 0 }, shapes = ButtonDefaults.shapesFor(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.tertiary, contentColor = colors.onTertiary),
                        modifier = Modifier.heightIn(min = 48.dp).weight(1f)) { Text("Start") }
                    TextButton(onClick = { confirmReset = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onTertiaryContainer)) { Text("Reset") }
                }
            }
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset thumb calibration?") },
        text = { Text("Restore the default width, inset and Space position for $layout in $orientation.") },
        confirmButton = {
            TextButton(onClick = {
                prefs.reset(mode)
                confirmReset = false
                status = "Calibration reset."
            }) { Text("Reset calibration") }
        },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
    if (step >= 0) {
        val index = step
        // Start with the target nearest the active hand.
        val target = if (mode == ReachMode.Right && index < 2) 1 - index else index
        val x = ReachCalibration.targets[target]
        val y = ReachCalibration.rows[target]
        fun record(atX: Float) {
            if (step != index) return
            taps[target] = atX.coerceIn(0f, 1f)
            if (index == taps.lastIndex) {
                suggestion = ReachCalibration.from(taps, mode)
                step = -1
            } else step++
        }
        val targetColor = MaterialTheme.colorScheme.onPrimaryContainer
        val frame = MaterialTheme.colorScheme.primaryContainer
        Text(when (mode) {
            ReachMode.Left -> "Left thumb. Tap toward the dot without stretching."
            ReachMode.Right -> "Right thumb. Tap toward the dot without stretching."
            else -> "Use both thumbs. Tap toward the dot without stretching."
        }, style = MaterialTheme.typography.bodyMedium)
        Text("Target ${index + 1} of ${taps.size}", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelLarge)
        Canvas(Modifier.fillMaxWidth().height(148.dp).clip(MaterialTheme.shapes.large)
            .pointerInput(prefs, mode, index) {
                detectTapGestures { point -> if (size.width > 0) record(point.x / size.width) }
            }) {
            drawRect(frame)
            val center = Offset(size.width * x, size.height * y)
            val radius = minOf(24.dp.toPx(), center.x, size.width - center.x, center.y, size.height - center.y)
            drawCircle(targetColor.copy(alpha = .3f), radius, center)
            drawCircle(targetColor, 7.dp.toPx(), center)
        }
        TextButton(onClick = { record(x) }) { Text("Use target center") }
    }
    suggestion?.let { result ->
        Text("Suggested: ${(result.width * 100).roundToInt()}% width, ${(result.inset * 100).roundToInt()}% edge inset. " +
            when {
                result.space < -.05f -> "Move Space left."
                result.space > .05f -> "Move Space right."
                else -> "Keep Space centered."
            })
        Button(onClick = { prefs.save(mode, result); suggestion = null; status = "Calibration saved." }) { Text("Apply calibration") }
    }
    if (status.isNotEmpty()) Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}
