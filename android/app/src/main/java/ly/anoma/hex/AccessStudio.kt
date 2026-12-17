package ly.anoma.hex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import ly.anoma.hex.keyboard.AccessMethod
import ly.anoma.hex.keyboard.AccessPad
import ly.anoma.hex.keyboard.AccessSettings

@Composable
internal fun AccessStudio() {
    val context = LocalContext.current
    var settings by remember(context) { mutableStateOf(AccessSettings.read(context)) }
    var practice by remember { mutableStateOf("") }
    var padOpen by remember { mutableStateOf(true) }
    var readerTest by remember { mutableStateOf(false) }

    fun save(next: AccessSettings) {
        settings = next
        next.save(context)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(stringResource(R.string.access_studio_intro), lines = Int.MAX_VALUE)
        Card {
            Column(Modifier.selectableGroup()) {
                for (method in AccessMethod.entries) {
                    val selected = settings.method == method
                    Row(
                        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
                            save(settings.copy(method = method))
                        }.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(selected, onClick = null)
                        Column {
                            Label(stringResource(method.title), lines = Int.MAX_VALUE)
                            Label(stringResource(method.help), muted = true, size = 14, lines = Int.MAX_VALUE)
                        }
                    }
                }
            }
            if (settings.method != AccessMethod.Tap) {
                Rule()
                val current = settings.method.interval(settings).toInt()
                val intervals = AccessSettings.intervals
                val next = intervals.firstOrNull { it > current } ?: intervals.first()
                Entry(
                    stringResource(if (settings.method == AccessMethod.Scan) R.string.access_scan_interval else R.string.access_dwell_interval),
                    note = stringResource(R.string.access_change_interval, next),
                    value = stringResource(R.string.access_millis, current),
                    titleLines = Int.MAX_VALUE,
                    action = {
                        save(if (settings.method == AccessMethod.Scan) settings.copy(scanMillis = next)
                            else settings.copy(dwellMillis = next))
                    },
                )
            }
        }
        Label(stringResource(R.string.access_practice), mod = Modifier.semantics { heading() })
        Card {
            Toggle(
                stringResource(R.string.access_reader_test),
                stringResource(R.string.access_reader_test_note),
                readerTest,
                noteLines = Int.MAX_VALUE,
            ) {
                readerTest = it
                padOpen = true
            }
        }
        if (readerTest) ReaderPractice() else Label(stringResource(R.string.access_sample), lines = Int.MAX_VALUE)
        Label(
            if (practice.isEmpty()) stringResource(R.string.access_empty) else stringResource(R.string.access_output, practice),
            lines = Int.MAX_VALUE,
        )
        if (practice.isNotEmpty()) Action(stringResource(R.string.access_clear)) { practice = "" }
        if (padOpen) {
            AndroidView(
                factory = {
                    AccessPad(it, type = { value -> if (practice.length < 128) practice += value },
                        delete = { practice = practice.dropLast(1) }, close = { padOpen = false })
                },
                modifier = Modifier.fillMaxWidth(),
                update = { it.setPracticeSettings(if (readerTest) settings.copy(method = AccessMethod.Tap) else settings) },
            )
        } else {
            Action(stringResource(R.string.access_open)) { padOpen = true }
        }
    }
}

@Composable
private fun ReaderPractice() {
    var dictation by remember { mutableStateOf<Int?>(null) }
    Column {
        Label(stringResource(R.string.access_reader_steps), lines = Int.MAX_VALUE)
        dictation?.let {
            Label(stringResource(it), lines = Int.MAX_VALUE, mod = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (dictation == R.string.access_dictation_running) {
            Action(stringResource(R.string.access_dictation_cancel)) { dictation = R.string.access_dictation_cancelled }
        } else {
            Action(stringResource(R.string.access_dictation_start)) { dictation = R.string.access_dictation_running }
        }
    }
}
