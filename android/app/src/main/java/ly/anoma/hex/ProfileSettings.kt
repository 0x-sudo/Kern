package ly.anoma.hex

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ly.anoma.hex.typing.TypingPreferences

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
    Card {
        Entry("Profiles", "Use the Kern menu to switch for one field or assign the chosen profile to its app.", value = "")
        Rule()
        Entry("Private", "Shield blocks suggestions, learning, recents, clipboard tools and dictation. Passwords and no-learning fields always use Private.",
            value = "", noteLines = 4)
        Rule()
        Entry("Correction strength", "Literal types as tapped. Suggest offers choices. Correct also fixes words as you type.",
            value = "", noteLines = 3)
        TypingProfile.entries.filter { it != TypingProfile.Private }.forEach { profile ->
            Rule()
            ProfileChoices("${profile.name} correction", strengths.getValue(profile), CorrectionStrength.entries, { it.name }) {
                prefs.setCorrectionStrength(profile, it)
                revision++
            }
        }
    }
    Card {
        ProfileField.entries.forEachIndexed { index, field ->
            if (index != 0) Rule()
            ProfileChoices("${field.label} fields", fieldRules[field], listOf(null) + TypingProfile.entries,
                { it?.name ?: "Follow app" }) {
                prefs.setFieldProfile(field, it)
                revision++
            }
        }
    }
    Card {
        Entry("App assignments", if (apps.isEmpty()) "No apps assigned." else "Select an app to edit or remove its assignment.", value = "")
        for ((app, profile) in apps) {
            Rule()
            ProfileChoices(app, profile, listOf(null) + TypingProfile.entries, { it?.name ?: "Remove assignment" }) {
                prefs.setAppProfile(app, it)
                revision++
            }
        }
    }
}

@Composable
private fun <T> ProfileChoices(title: String, selected: T, choices: List<T>, label: (T) -> String, pick: (T) -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    Entry(title, value = label(selected), action = { expanded = !expanded })
    if (expanded) choices.forEach { choice ->
        Entry(label(choice), value = if (choice == selected) "✓" else "", action = {
            pick(choice)
            expanded = false
        })
    }
}
