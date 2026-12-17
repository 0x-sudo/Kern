package ly.anoma.hex

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import ly.anoma.hex.keyboard.ClipboardRules
import ly.anoma.hex.keyboard.hexClip

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VisionStudio() {
    val context = LocalContext.current
    val strokes = remember { mutableStateListOf<SnapshotStateList<Offset>>() }
    val strokeWidth = with(LocalDensity.current) { 4.dp.toPx() }
    var input by remember { mutableStateOf<VisionInput?>(null) }
    var review by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data
        if (uri?.scheme != "content") {
            status = R.string.vision_error_image
        } else {
            strokes.clear()
            status = null
            input = VisionInput.Image(uri)
        }
    }
    LaunchedEffect(input) {
        val source = input ?: return@LaunchedEffect
        try {
            val text = VisionOcr.read(context.applicationContext, source)
            ensureActive()
            if (text.isBlank()) {
                status = R.string.vision_no_text
            } else {
                strokes.clear()
                review = text
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = if (source is VisionInput.Image) R.string.vision_error_image else R.string.vision_error_ink
        } catch (_: LinkageError) {
            status = R.string.vision_unavailable
        } finally {
            if (input === source) input = null
        }
    }

    fun discard() {
        input = null
        review = null
        status = null
        strokes.clear()
    }

    Text(stringResource(R.string.vision_privacy), style = MaterialTheme.typography.bodyMedium)
    val text = review
    when {
        text != null -> SettingsPanel {
            StudioPanelTitle(stringResource(R.string.vision_review))
            Text(text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(shapes = ButtonDefaults.shapesFor(40.dp), onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    if (clipboard != null) {
                        val clip = hexClip(context.getString(R.string.vision_clipboard), text)
                        clip.description.extras = clip.description.extras?.apply {
                            putBoolean(ClipboardRules.SENSITIVE, true)
                        }
                        clipboard.setPrimaryClip(clip)
                        status = R.string.vision_copied
                    }
                }) { Text(stringResource(R.string.vision_copy)) }
                TextButton(onClick = ::discard) { Text(stringResource(R.string.vision_discard)) }
            }
        }
        input != null -> SettingsPanel {
            Text(
                stringResource(R.string.vision_recognizing),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = ::discard) { Text(stringResource(R.string.vision_discard)) }
        }
        else -> {
            SettingsPanel {
                StudioPanelTitle("Image")
                FilledTonalButton(shapes = ButtonDefaults.shapesFor(40.dp), onClick = {
                    status = null
                    try {
                        picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        })
                    } catch (_: ActivityNotFoundException) {
                        status = R.string.vision_error_picker
                    }
                }) { Text(stringResource(R.string.vision_choose_image)) }
            }
            SettingsPanel {
                StudioPanelTitle(stringResource(R.string.vision_ink_label))
                Text(stringResource(R.string.vision_ink_hint), style = MaterialTheme.typography.bodyMedium)
                VisionPad(strokes, strokeWidth) { status = null }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = strokes.isNotEmpty(), onClick = {
                        status = null
                        input = VisionInput.Ink(strokes.map { it.toList() }, strokeWidth)
                    }) { Text(stringResource(R.string.vision_read_ink)) }
                    TextButton(enabled = strokes.isNotEmpty(), onClick = {
                        strokes.removeAt(strokes.lastIndex)
                        status = null
                    }) { Text(stringResource(R.string.vision_undo)) }
                    TextButton(enabled = strokes.isNotEmpty(), onClick = ::discard) {
                        Text(stringResource(R.string.vision_clear))
                    }
                }
            }
        }
    }
    status?.let {
        SettingsPanel {
            Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun VisionPad(
    strokes: SnapshotStateList<SnapshotStateList<Offset>>,
    strokeWidth: Float,
    onDraw: () -> Unit,
) {
    val description = stringResource(R.string.vision_ink_label)
    val colors = MaterialTheme.colorScheme
    val color = colors.onSurface.toArgb()
    val pen = remember(strokeWidth, color) { visionPen(strokeWidth, color) }
    val shape = MaterialTheme.shapes.large
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(shape)
            .background(colors.surfaceContainerLowest)
            .border(1.dp, colors.outlineVariant, shape)
            .semantics { contentDescription = description }
            .pointerInput(strokes) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (strokes.size >= 128) return@awaitEachGesture
                    down.consume()
                    val stroke = mutableStateListOf(down.position)
                    strokes.add(stroke)
                    onDraw()
                    val spacing = 1.dp.toPx()
                    do {
                        val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val position = Offset(
                            point.position.x.coerceIn(0f, size.width.toFloat()),
                            point.position.y.coerceIn(0f, size.height.toFloat()),
                        )
                        if (stroke.size < 1024 && (position - stroke.last()).getDistance() >= spacing) {
                            stroke.add(position)
                        }
                        point.consume()
                    } while (point.pressed)
                }
            },
    ) {
        drawVisionStrokes(drawContext.canvas.nativeCanvas, strokes, pen)
    }
}
