package ly.anoma.hex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ly.anoma.hex.keyboard.Recipe
import ly.anoma.hex.keyboard.RecipeRules
import ly.anoma.hex.keyboard.RecipeStep
import ly.anoma.hex.keyboard.Recipes
import ly.anoma.hex.keyboard.TextTools

@Composable
internal fun RecipeStudio() {
    val active = Profiles.active
    if (RecipeRules.profileKey(active) == null) {
        SettingsPanel { Text("Recipes are unavailable in the Private profile.") }
        return
    }
    // Opening a text field in Settings can change the active keyboard profile.
    var profile by remember { mutableStateOf(active) }
    key(profile) { ProfileRecipes(profile, selectProfile = { profile = it }) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileRecipes(profile: String, selectProfile: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var recipes by remember { mutableStateOf<List<Recipe>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Recipe?>(null) }
    var draft by remember { mutableStateOf<Recipe?>(null) }
    var error by remember { mutableStateOf(false) }

    LaunchedEffect(profile) {
        recipes = withContext(Dispatchers.IO) { Recipes.forProfile(context, profile) }
        loading = false
    }

    fun save(old: Recipe?, replacement: Recipe?) {
        if (saving) return
        saving = true
        error = false
        scope.launch {
            val updated = withContext(Dispatchers.IO) { Recipes.save(context, profile, old, replacement) }
            saving = false
            if (updated == null) {
                error = true
            } else {
                recipes = updated
                draft = null
            }
        }
    }

    val saved = recipes
    val current = draft
    when {
        loading -> SettingsPanel { Text("Loading recipes…") }
        saved == null -> {
            RecipeProfiles(profile, selectProfile)
            SettingsPanel { Text("Could not read recipes for $profile.", color = MaterialTheme.colorScheme.error) }
        }
        current == null -> {
            RecipeProfiles(profile, selectProfile)
            SectionTitle("Saved recipes")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(shapes = ButtonDefaults.shapesFor(40.dp), enabled = saved.size < RecipeRules.MAX_RECIPES, onClick = {
                    editing = null
                    draft = Recipe()
                }) { Text("New snippet") }
                FilledTonalButton(shapes = ButtonDefaults.shapesFor(40.dp), enabled = saved.size < RecipeRules.MAX_RECIPES, onClick = {
                    editing = null
                    draft = Recipe(isTool = true)
                }) { Text("New text tool") }
            }
            if (saved.size == RecipeRules.MAX_RECIPES) Text("This profile has reached its recipe limit.")
            if (saved.isEmpty()) SettingsPanel { Text("No saved recipes.") }
            else Card {
                saved.forEachIndexed { index, recipe ->
                    if (index > 0) Rule()
                    val note = when {
                        recipe.isTool -> "Text tool · ${recipe.steps.size} steps"
                        recipe.trigger.isNotEmpty() -> ";${recipe.trigger}"
                        else -> "Snippet"
                    }
                    Entry(recipe.name, note, action = {
                        editing = recipe
                        draft = recipe
                    })
                }
            }
        }
        else -> {
            RecipeEditor(
                profile, current, editing != null, saving, error,
                canSave = RecipeRules.change(saved, editing, current) != null,
                change = { draft = it },
                save = { save(editing, current) },
                cancel = { draft = null; error = false },
                delete = { save(editing, null) },
            )
        }
    }
}

@Composable
private fun RecipeProfiles(profile: String, select: (String) -> Unit) {
    ConnectedChoices(RecipeRules.profiles, profile, profiles = true, choose = select)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecipeEditor(
    profile: String,
    recipe: Recipe,
    existing: Boolean,
    saving: Boolean,
    error: Boolean,
    canSave: Boolean,
    change: (Recipe) -> Unit,
    save: () -> Unit,
    cancel: () -> Unit,
    delete: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sample by remember { mutableStateOf("") }
    var preview by remember(recipe, sample) { mutableStateOf<String?>(null) }
    var previewing by remember(recipe, sample) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    SettingsPanel {
        StudioPanelTitle(if (recipe.isTool) "Text tool" else "Snippet")
        Text(profile, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RecipeInput("Name", recipe.name, RecipeRules.MAX_NAME, saving) { change(recipe.copy(name = it)) }
        if (!recipe.isTool) {
            RecipeInput("Abbreviation (optional)", recipe.trigger, RecipeRules.MAX_TRIGGER, saving,
                hint = "Use A–Z, 0–9, _ or -. Type ; first (e.g. ;bug).",
            ) { change(recipe.copy(trigger = it.removePrefix(";"))) }
            RecipeInput("Snippet text", recipe.template, RecipeRules.MAX_INPUT, saving, multiline = true,
                hint = "{date}, {time}, {selection} insert values. Other names, like {steps}, are fill-in fields.",
            ) { change(recipe.copy(template = it)) }
        }
    }
    if (recipe.isTool) {
        SectionTitle("Operations")
        Text("Runs on selected text in this order.", style = MaterialTheme.typography.bodyMedium)
        RecipeSteps(recipe.steps, saving) { change(recipe.copy(steps = it)) }
    }
    SettingsPanel {
        StudioPanelTitle("Preview")
        RecipeInput("Sample selection", sample, RecipeRules.MAX_INPUT, saving, multiline = true) { sample = it }
        FilledTonalButton(
            shapes = ButtonDefaults.shapesFor(40.dp),
            enabled = !saving && !previewing && RecipeRules.valid(recipe) && (!recipe.isTool || sample.isNotEmpty()),
            onClick = {
                val selection = sample
                previewing = true
                scope.launch {
                    val result = withContext(Dispatchers.Default) { Recipes.preview(recipe, selection) }
                    preview = when {
                        result == null -> "Could not render this recipe. Check the steps and output size."
                        result.text.isEmpty() -> "Empty result"
                        else -> result.text
                    }
                    previewing = false
                }
            },
        ) { Text(if (previewing) "Previewing…" else "Preview") }
        preview?.let {
            StudioPanelTitle("Result")
            Text(it)
        }
    }
    if (error) Text("Could not save the change.", color = MaterialTheme.colorScheme.error)
    if (!canSave && RecipeRules.valid(recipe)) {
        Text("Use a unique name and abbreviation.", color = MaterialTheme.colorScheme.error)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = save, enabled = canSave && !saving, shapes = ButtonDefaults.shapesFor(40.dp)) { Text("Save") }
        TextButton(onClick = cancel, enabled = !saving) { Text("Cancel") }
        if (existing) TextButton(onClick = { confirmDelete = true }, enabled = !saving) { Text("Delete") }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this recipe?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; delete() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecipeSteps(steps: List<RecipeStep>, saving: Boolean, change: (List<RecipeStep>) -> Unit) {
    steps.forEachIndexed { index, step ->
        val name = when (step) {
            is RecipeStep.Tool -> step.name
            is RecipeStep.Replace -> "Replace literal text"
            is RecipeStep.Wrap -> "Wrap text"
        }
        fun update(replacement: RecipeStep) {
            change(steps.toMutableList().apply { this[index] = replacement })
        }
        SettingsPanel {
            StudioPanelTitle("${index + 1}. $name")
            when (step) {
                is RecipeStep.Tool -> Unit
                is RecipeStep.Replace -> {
                    RecipeInput("Find", step.find, RecipeRules.MAX_ARGUMENT, saving, multiline = true) {
                        update(step.copy(find = it))
                    }
                    RecipeInput("Replace with", step.replacement, RecipeRules.MAX_ARGUMENT, saving, multiline = true) {
                        update(step.copy(replacement = it))
                    }
                }
                is RecipeStep.Wrap -> {
                    RecipeInput("Before", step.before, RecipeRules.MAX_ARGUMENT, saving, multiline = true) {
                        update(step.copy(before = it))
                    }
                    RecipeInput("After", step.after, RecipeRules.MAX_ARGUMENT, saving, multiline = true) {
                        update(step.copy(after = it))
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = !saving && index > 0, onClick = {
                    change(steps.toMutableList().apply { add(index - 1, removeAt(index)) })
                }) { Text("Move up") }
                TextButton(enabled = !saving, onClick = {
                    change(steps.toMutableList().apply { removeAt(index) })
                }) { Text("Remove step") }
            }
        }
    }

    var menu by remember { mutableStateOf(false) }
    FilledTonalButton(
        onClick = { menu = true }, shapes = ButtonDefaults.shapesFor(40.dp),
        enabled = !saving && steps.size < RecipeRules.MAX_STEPS,
    ) { Text("Add operation") }
    if (steps.size == RecipeRules.MAX_STEPS) Text("Maximum ${RecipeRules.MAX_STEPS} operations.")
    if (menu) {
        fun add(step: RecipeStep) {
            menu = false
            change(steps + step)
        }
        ModalBottomSheet(
            onDismissRequest = { menu = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle("Add operation")
                Card {
                    Entry("Replace literal text", action = { add(RecipeStep.Replace()) }, value = "")
                    Rule()
                    Entry("Wrap text", action = { add(RecipeStep.Wrap()) }, value = "")
                }
                for ((group, names) in TextTools.groups) {
                    SectionTitle(group)
                    Card {
                        names.forEachIndexed { index, name ->
                            if (index > 0) Rule()
                            Entry(name, action = { add(RecipeStep.Tool(name)) }, value = "")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipeInput(
    label: String,
    value: String,
    limit: Int,
    saving: Boolean,
    multiline: Boolean = false,
    hint: String? = null,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= limit) change(it) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !saving,
        label = { Text(label) },
        shape = MaterialTheme.shapes.large,
        supportingText = if (hint == null) null else ({ Text(hint) }),
        singleLine = !multiline,
        maxLines = if (multiline) 5 else 1,
    )
}

@Composable
internal fun StudioPanelTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}
