package ly.anoma.hex

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ly.anoma.hex.keyboard.KeyLayer
import ly.anoma.hex.keyboard.LayerKey
import ly.anoma.hex.keyboard.LayerPreset
import ly.anoma.hex.keyboard.LayerPresetStore

/** Content for the Labs settings page; its parent supplies the title and vertical scrolling. */
@Composable
internal fun LayerStudio() {
    val context = LocalContext.current
    val store = remember(context) { LayerPresetStore(context) }
    var active by remember { mutableStateOf(store.active) }
    var layer by rememberSaveable { mutableStateOf(KeyLayer.Custom) }
    var preset by rememberSaveable { mutableStateOf(active) }
    var saved by remember(preset) { mutableStateOf(store.source(preset)) }
    var draft by rememberSaveable(preset) { mutableStateOf(saved) }
    val custom = remember(draft) { LayerPreset.keys(draft) }
    val preview = if (layer == KeyLayer.Custom) custom.orEmpty() else layer.keys

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.layer_instructions), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyLayer.entries.forEach { choice ->
                FilterChip(selected = layer == choice, onClick = { layer = choice },
                    label = { Text(stringResource(choice.label)) })
            }
        }
        Text(stringResource(R.string.layer_preview), style = MaterialTheme.typography.titleSmall)
        preview.chunked(6).forEach { keys ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                keys.forEach { key ->
                    Text(when (key) {
                        is LayerKey.Text -> key.value
                        is LayerKey.Command -> stringResource(key.spoken)
                    }, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        if (layer == KeyLayer.Custom) {
            Text(stringResource(R.string.layer_preset_active, stringResource(active.label)),
                style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LayerPreset.entries.forEach { choice ->
                    FilterChip(selected = preset == choice, onClick = { preset = choice },
                        label = { Text(stringResource(choice.label)) })
                }
            }
            OutlinedTextField(value = draft, onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                label = { Text(stringResource(R.string.layer_preset_keys)) }, isError = custom == null,
                supportingText = {
                    Text(stringResource(R.string.layer_preset_limit, LayerPreset.maxKeys, LayerPreset.maxLength))
                })
            Button(enabled = custom != null && (preset != active || draft != saved),
                onClick = {
                    if (store.save(preset, draft)) {
                        active = preset
                        saved = draft
                    }
                }) {
                Text(stringResource(R.string.layer_preset_save))
            }
        }
    }
}