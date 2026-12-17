package ly.anoma.hex

import android.media.AudioManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import ly.anoma.hex.keyboard.KeyClick
import ly.anoma.hex.typing.TypingPreferences

/** Muting preserves the selected volume for the next time sounds are enabled. */
@Composable
internal fun KeyClickRows(typing: TypingPreferences, revision: Int) {
    val context = LocalContext.current
    val enabled = remember(revision) { typing.keySounds }
    Toggle("Key sounds", if (enabled) "Follows Android’s touch sounds." else null, enabled) { typing.keySounds = it }
    if (!enabled) return
    Rule()
    val on = remember(revision) { typing.keyClickVolume }
    // Saved when the drag ends, so the settings listener doesn't recompose the page at every step.
    var percent by remember(revision) { mutableIntStateOf(typing.keyClickPercent) }
    Toggle(stringResource(R.string.key_click_volume), stringResource(R.string.key_click_volume_detail), on) {
        typing.keyClickVolume = it
    }
    if (!on) return
    val name = stringResource(R.string.key_click_volume)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Slider(value = percent.toFloat(),
            onValueChange = { v ->
                val p = KeyClick.clamp((v / KeyClick.STEP).roundToInt() * KeyClick.STEP)
                if (p != percent) { percent = p; KeyClick.play(context, AudioManager.FX_KEYPRESS_STANDARD, typing, p) }
            },
            onValueChangeFinished = { typing.keyClickPercent = percent },
            valueRange = KeyClick.MIN.toFloat()..KeyClick.MAX.toFloat(),
            steps = (KeyClick.MAX - KeyClick.MIN) / KeyClick.STEP - 1,
            modifier = Modifier.weight(1f).semantics { contentDescription = name })
        Label(stringResource(R.string.key_click_volume_percent, percent), size = 14,
            mod = Modifier.widthIn(min = 44.dp))
    }
}
