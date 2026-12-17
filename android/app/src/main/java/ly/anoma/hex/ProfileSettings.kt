package ly.anoma.hex

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ly.anoma.hex.typing.TypingPreferences

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfileSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { TypingPreferences(context) }
    var revision by remember { mutableIntStateOf(0) }
    // SharedPreferences applies changes in memory immediately. Read again after each selection.
    val settings = remember(prefs, revision) {
        Triple(TypingProfile.entries.associateWith(prefs::correctionStrength),
            ProfileField.entries.associateWith(prefs::fieldProfile), prefs.appProfiles())
    }
    val (strengths, fieldRules, apps) = settings
    val editable = TypingProfile.entries.filter { it != TypingProfile.Private }
    var editing by rememberSaveable { mutableStateOf(editable.first()) }
    ConnectedChoices(editable.map { it.name }, editing.name, profiles = true) { editing = TypingProfile.valueOf(it) }
    val icons = LocalIcons.current
    val colors = MaterialTheme.colorScheme
    SectionTitle("Corrections · ${editing.name}")
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CorrectionStrength.entries.forEachIndexed { index, strength ->
            val selected = strengths.getValue(editing) == strength
            val (icon, sample) = when (strength) {
                CorrectionStrength.Literal -> icons.keyboard to "Keep what I type"
                CorrectionStrength.Suggest -> icons.more to "Show suggestions"
                CorrectionStrength.Correct -> icons.stars to "Fix typos on space"
            }
            SegmentedListItem(selected = selected, onClick = {
                prefs.setCorrectionStrength(editing, strength)
                revision++
            }, shapes = ListItemDefaults.segmentedShapes(index, CorrectionStrength.entries.size),
                colors = ListItemDefaults.segmentedColors(containerColor = colors.surfaceContainer,
                    selectedContainerColor = colors.primaryContainer),
                leadingContent = { Icon(painterResource(icon), null, Modifier.size(26.dp)) },
                trailingContent = { RadioButton(selected, onClick = null) },
                supportingContent = { Text(sample) }) {
                Text(strength.name, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    SectionTitle("Use automatically")
    val profiles = listOf(null) + TypingProfile.entries
    val fieldChoices = profiles.associateWith { it?.name ?: "Follow app" }
    Card {
        ProfileField.entries.forEachIndexed { index, field ->
            if (index > 0) Rule()
            SettingsChoices(field.label, fieldRules[field], fieldChoices) {
                prefs.setFieldProfile(field, it)
                revision++
            }
        }
    }

    SectionTitle("App assignments")
    if (apps.isEmpty()) {
        Label("Assign apps from the Kern menu.", muted = true, size = 14)
    } else Card {
        val appChoices = profiles.associateWith { it?.name ?: "Remove assignment" }
        apps.entries.forEachIndexed { index, (app, profile) ->
            if (index > 0) Rule()
            SettingsChoices(app, profile, appChoices) {
                prefs.setAppProfile(app, it)
                revision++
            }
        }
    }
    Surface(shape = RoundedCornerShape(26.dp), color = colors.tertiaryContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = MaterialShapes.Cookie12Sided.toShape(), color = colors.tertiary) {
                Icon(painterResource(icons.lock), null, Modifier.padding(10.dp).size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Private", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Automatic for passwords and no-learning fields. No suggestions, learning, recents, clipboard tools or dictation.",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SettingsChoices(title: String, selected: T, choices: Map<T, String>, pick: (T) -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    Entry(title, value = choices[selected].orEmpty(), action = { expanded = true })
    if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Card(Modifier.selectableGroup()) {
                choices.entries.forEachIndexed { index, (choice, label) ->
                    if (index > 0) Rule()
                    Entry(label, selected = choice == selected, action = {
                        expanded = false
                        pick(choice)
                    })
                }
            }
        }
    }
}
