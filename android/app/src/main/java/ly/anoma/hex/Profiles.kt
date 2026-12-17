package ly.anoma.hex

import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ly.anoma.hex.keyboard.FieldTyping
import ly.anoma.hex.keyboard.HexKeyboard

internal enum class CorrectionStrength { Literal, Suggest, Correct }

internal enum class TypingProfile(val strength: CorrectionStrength) {
    Chat(CorrectionStrength.Correct), Work(CorrectionStrength.Suggest),
    Code(CorrectionStrength.Literal), Private(CorrectionStrength.Literal);

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name }
    }
}

internal enum class ProfileField(val label: String, val defaultProfile: TypingProfile?) {
    Email("Email", TypingProfile.Work), Terminal("Terminal", TypingProfile.Code),
    Address("Web address", null);
}

internal data class ProfileSelection(val profile: TypingProfile, val why: String) {
    val shielded get() = profile == TypingProfile.Private

    companion object {
        fun resolve(field: FieldTyping, shield: Boolean, manual: TypingProfile?, rule: TypingProfile?,
                    app: TypingProfile?): ProfileSelection = when {
            field.secure -> ProfileSelection(TypingProfile.Private, "Password field")
            !field.learns -> ProfileSelection(TypingProfile.Private, "App requested no personalized learning")
            shield -> ProfileSelection(TypingProfile.Private, "Shield on for this field")
            manual != null -> ProfileSelection(manual, "Chosen for this field")
            rule != null -> ProfileSelection(rule, "${field.profileField?.label} field rule")
            app != null -> ProfileSelection(app, "Assigned to this app")
            else -> ProfileSelection(TypingProfile.Chat, "Default profile")
        }

        val Default = ProfileSelection(TypingProfile.Chat, "Default profile")
    }
}

internal object Profiles {
    private var selection by mutableStateOf(ProfileSelection.Default)
    val active: String get() = selection.profile.name
    val shielded: Boolean get() = selection.shielded

    fun reason(): String = selection.why
    fun toggleShield(ime: HexKeyboard) = ime.toggleFieldShield()
    fun cycle(ime: HexKeyboard) = ime.cycleFieldProfile()

    /** Cycle to the desired profile first, then save it for the actual editor's app. */
    fun assign(ime: HexKeyboard) {
        val app = ime.assignFieldProfile() ?: return
        Toast.makeText(ime, "$active assigned to $app", Toast.LENGTH_SHORT).show()
    }

    fun show(selection: ProfileSelection) { this.selection = selection }
}