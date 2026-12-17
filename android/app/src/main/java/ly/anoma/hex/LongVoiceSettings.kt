package ly.anoma.hex

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ly.anoma.hex.speech.LONG_SPEECH_SECONDS
import ly.anoma.hex.speech.longDictation

@Composable internal fun LongVoiceSettings() {
    if (!BuildConfig.VOICE) return
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(context.longDictation) }
    Toggle(stringResource(R.string.long_dictation), stringResource(R.string.long_dictation_detail, LONG_SPEECH_SECONDS / 60),
        enabled, noteLines = 5) {
        context.longDictation = it
        enabled = it
    }
}
