package ly.anoma.hex

import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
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
    Text("Keyboard reach and gestures", style = MaterialTheme.typography.titleMedium)
    Text("Choose a layout for each screen orientation.")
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
    when (mode) {
        ReachMode.Left, ReachMode.Right -> Text("Use the buttons above the keys to switch hands or return to full width.")
        ReachMode.Floating -> Text("Drag the control above the keys to move the keyboard. Tap it to reset its position.")
        ReachMode.Full -> Text("Choose Left hand or Right hand to bring the keys closer to your thumb.")
        ReachMode.Split -> Unit
    }
    ThumbPractice(prefs, mode, if (landscape) "landscape" else "portrait")
    ReachToggle("Filter small involuntary movements", motor) { motor = it; prefs.motorFilter = it }
    ReachToggle("Two-dimensional space trackpad", trackpad) { trackpad = it; prefs.trackpad = it }
    if (trackpad) {
        Text("Touch Space and slide to move the cursor. Once it starts moving, add another finger to select text.")
        Text("Trackpad sensitivity: ${(sensitivity * 100).roundToInt()}%")
        Slider(sensitivity, { sensitivity = it }, valueRange = .5f..2f,
            onValueChangeFinished = { prefs.sensitivity = sensitivity },
            modifier = Modifier.semantics { contentDescription = "Trackpad sensitivity" })
    }
    ReachToggle("Custom key flicks", flicks) { flicks = it; prefs.flicks = it }
    if (flicks) Text("Quick, straight flicks use a key’s assigned action. Longer drags swipe words.")
}

@Composable
private fun ReachToggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f))
        Switch(value, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThumbPractice(prefs: ReachPreferences, mode: ReachMode, orientation: String) {
    var step by remember(prefs, mode) { mutableIntStateOf(-1) }
    var suggestion by remember(prefs, mode) { mutableStateOf<ReachCalibration?>(null) }
    var status by remember(prefs, mode) { mutableStateOf("") }
    var confirmReset by remember(prefs, mode) { mutableStateOf(false) }
    val taps = remember(prefs, mode) { FloatArray(ReachCalibration.targets.size) }
    val layout = if (mode.otherHand != null) mode.label.lowercase() else "split and floating"
    Text("Thumb practice", style = MaterialTheme.typography.titleSmall)
    Text("Try five taps to find a comfortable fit for $layout in $orientation. Apply the result only if you want to keep it.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (step >= 0 || suggestion != null) {
            TextButton(onClick = { step = -1; suggestion = null }) { Text("Cancel practice") }
        } else {
            OutlinedButton(onClick = { status = ""; step = 0 }) { Text("Start practice") }
            TextButton(onClick = { confirmReset = true }) { Text("Reset calibration") }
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
        val targetColor = MaterialTheme.colorScheme.primary
        val frame = MaterialTheme.colorScheme.surfaceVariant
        Text(when (mode) {
            ReachMode.Left -> "Hold the phone in your left hand."
            ReachMode.Right -> "Hold the phone in your right hand."
            else -> "Hold the phone as you normally type with both thumbs."
        })
        Text("Tap toward the dot without stretching. It’s fine to land short.")
        Text("Target ${index + 1} of ${taps.size}", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Canvas(Modifier.fillMaxWidth().height(148.dp)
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
