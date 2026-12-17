package ly.anoma.hex

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ly.anoma.hex.keyboard.ReachCalibration
import ly.anoma.hex.keyboard.ReachMode
import ly.anoma.hex.keyboard.ReachPreferences
import kotlin.math.hypot
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReachSettings() {
    val context = LocalContext.current
    var landscape by remember { mutableStateOf(false) }
    val prefs = remember(context, landscape) { ReachPreferences(context, landscape) }
    var mode by remember(prefs) { mutableStateOf(prefs.mode) }
    var gap by remember(prefs) { mutableFloatStateOf(prefs.splitGap) }
    var sensitivity by remember(prefs) { mutableFloatStateOf(prefs.sensitivity) }
    var motor by remember(prefs) { mutableStateOf(prefs.motorFilter) }
    var trackpad by remember(prefs) { mutableStateOf(prefs.trackpad) }
    var flicks by remember(prefs) { mutableStateOf(prefs.flicks) }
    Text("Keyboard reach and gestures", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!landscape, { landscape = false }, label = { Text("Portrait") })
        FilterChip(landscape, { landscape = true }, label = { Text("Landscape") })
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (layout in ReachMode.entries) {
            FilterChip(mode == layout, { mode = layout; prefs.mode = layout }, label = { Text(layout.label) })
        }
    }
    if (mode == ReachMode.Split) {
        Text("Center gap: ${gap.roundToInt()} dp")
        Slider(gap, { gap = it }, valueRange = 18f..100f, onValueChangeFinished = { prefs.splitGap = gap },
            modifier = Modifier.semantics { contentDescription = "Center gap" })
    }
    if (mode == ReachMode.Floating) Text("Drag the handle above the keys to move the board.")
    if (mode == ReachMode.Full) Text("Two-thumb practice adjusts the Split and Floating layouts.")
    ReachToggle("Filter small involuntary movements", motor) { motor = it; prefs.motorFilter = it }
    ReachToggle("Two-dimensional space trackpad", trackpad) { trackpad = it; prefs.trackpad = it }
    if (trackpad) {
        Text("Slide on Space to move. Add another finger to select.")
        Text("Trackpad sensitivity: ${(sensitivity * 100).roundToInt()}%")
        Slider(sensitivity, { sensitivity = it }, valueRange = .5f..2f,
            onValueChangeFinished = { prefs.sensitivity = sensitivity },
            modifier = Modifier.semantics { contentDescription = "Trackpad sensitivity" })
    }
    ReachToggle("Custom key flicks", flicks) { flicks = it; prefs.flicks = it }
    if (flicks) Text("Quick, straight flicks use a key’s assigned action. Longer drags swipe words.")
    ThumbPractice(prefs, mode)
}

@Composable
private fun ReachToggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Switch(value, change, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun ThumbPractice(prefs: ReachPreferences, mode: ReachMode) {
    var step by remember(prefs, mode) { mutableIntStateOf(-1) }
    var suggestion by remember(prefs, mode) { mutableStateOf<ReachCalibration?>(null) }
    var saved by remember(prefs, mode) { mutableStateOf(false) }
    val taps = remember(prefs, mode) { FloatArray(ReachCalibration.targets.size) }
    Text("Thumb practice", style = MaterialTheme.typography.titleSmall)
    Text(when (mode) {
        ReachMode.Left -> "Hold the phone in your left hand."
        ReachMode.Right -> "Hold the phone in your right hand."
        else -> "Hold the phone as you normally type with both thumbs."
    })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { taps.fill(0f); suggestion = null; saved = false; step = 0 }) { Text("Practice") }
        TextButton(onClick = { prefs.reset(mode); taps.fill(0f); suggestion = null; saved = false; step = -1 }) {
            Text("Reset calibration")
        }
    }
    if (step >= 0) {
        val x = ReachCalibration.targets[step]
        val y = ReachCalibration.rows[step]
        val label = "Target ${step + 1} of ${taps.size}"
        val targetColor = MaterialTheme.colorScheme.primary
        val frame = MaterialTheme.colorScheme.surfaceVariant
        Text(label)
        Canvas(Modifier.fillMaxWidth().height(148.dp)
            .semantics { contentDescription = label }
            .pointerInput(step) {
                detectTapGestures { point ->
                    val atX = point.x / size.width
                    val atY = point.y / size.height
                    if (hypot(atX - x, atY - y) < .22f) {
                        taps[step] = atX
                        if (step == taps.lastIndex) {
                            suggestion = ReachCalibration.from(taps, mode)
                            taps.fill(0f)
                            step = -1
                        } else step++
                    }
                }
            }) {
            drawRect(frame)
            val center = Offset(size.width * x, size.height * y)
            drawCircle(targetColor.copy(alpha = .3f), 20.dp.toPx(), center)
            drawCircle(targetColor, 7.dp.toPx(), center)
        }
    }
    suggestion?.let { result ->
        Text("Suggested: ${(result.width * 100).roundToInt()}% width, ${(result.inset * 100).roundToInt()}% edge inset. " +
            when {
                result.space < -.05f -> "Move Space left."
                result.space > .05f -> "Move Space right."
                else -> "Keep Space centered."
            })
        TextButton(onClick = { prefs.save(mode, result); suggestion = null; saved = true }) { Text("Apply calibration") }
    }
    if (saved) Text("Calibration saved.")
}
