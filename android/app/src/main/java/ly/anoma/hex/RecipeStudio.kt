package ly.anoma.hex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        Text("Recipes are unavailable in the Private profile.")
        return
    }
    // Opening a text field in Settings can change the active keyboard profile.
    var profile by remember { mutableStateOf(active) }
    key(profile) { ProfileRecipes(profile, selectProfile = { profile = it }) }
}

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
        loading -> Text("Loading recipes…")
        saved == null -> {
            RecipeProfileMenu(profile, selectProfile)
            Text("Could not read recipes for $profile.")
        }
        current == null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RecipeProfileMenu(profile, selectProfile)
            Text("Recipes are saved on this device only.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(enabled = saved.size < RecipeRules.MAX_RECIPES, onClick = {
                    editing = null
                    draft = Recipe()
                }) { Text("New snippet") }
                TextButton(enabled = saved.size < RecipeRules.MAX_RECIPES, onClick = {
                    editing = null
                    draft = Recipe(isTool = true)
                }) { Text("New text tool") }
            }
            if (saved.size == RecipeRules.MAX_RECIPES) Text("This profile has reached its recipe limit.")
            if (saved.isEmpty()) Text("No saved recipes.")
            else Card {
                saved.forEachIndexed { index, recipe ->
                    if (index > 0) Rule()
                    val note = when {
                        recipe.isTool -> "Text tool · ${recipe.steps.size} steps"
                        recipe.trigger.isNotEmpty() -> ";${recipe.trigger}"
                        else -> "Snippet"
                    }
                    Entry(recipe.name, note, titleLines = 2, action = {
                        editing = recipe
                        draft = recipe
                    })
                }
            }
        }
        else -> {
            Text("Profile: $profile")
            RecipeEditor(
                current, editing != null, saving, error,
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
private fun RecipeProfileMenu(profile: String, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("Profile: $profile") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in RecipeRules.profiles) {
                DropdownMenuItem(text = { Text(choice) }, onClick = { open = false; select(choice) })
            }
        }
    }
}

@Composable
private fun RecipeEditor(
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RecipeInput("Name", recipe.name, RecipeRules.MAX_NAME, saving) { change(recipe.copy(name = it)) }
        if (recipe.isTool) {
            Text("Runs only on selected text. Operations run in the order shown.")
            RecipeSteps(recipe.steps, saving) { change(recipe.copy(steps = it)) }
        } else {
            RecipeInput("Abbreviation (optional)", recipe.trigger, RecipeRules.MAX_TRIGGER, saving) {
                change(recipe.copy(trigger = it.removePrefix(";")))
            }
            Text("Type a semicolon before the abbreviation, for example ;bug. Use letters A–Z, numbers, _ or -.")
            RecipeInput("Snippet text", recipe.template, RecipeRules.MAX_INPUT, saving, multiline = true) {
                change(recipe.copy(template = it))
            }
            Text("Use {date}, {time} and {selection} to insert values. Other names, like {steps}, are fields to fill in the keyboard.")
        }
        RecipeInput("Sample selection", sample, RecipeRules.MAX_INPUT, saving, multiline = true) { sample = it }
        Text("The sample is used for preview only.")
        TextButton(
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
        ) { Text("Preview") }
        preview?.let { Text(it) }
        if (error) Text("Could not save the change.")
        if (!canSave && RecipeRules.valid(recipe)) Text("Use a unique name and abbreviation.")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = save, enabled = canSave && !saving) { Text("Save") }
            TextButton(onClick = cancel, enabled = !saving) { Text("Cancel") }
            if (existing) TextButton(onClick = { confirmDelete = true }, enabled = !saving) { Text("Delete") }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this recipe?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; delete() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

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
        Text("${index + 1}. $name")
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
        Row {
            TextButton(enabled = !saving && index > 0, onClick = {
                change(steps.toMutableList().apply { add(index - 1, removeAt(index)) })
            }) { Text("Move up") }
            TextButton(enabled = !saving, onClick = {
                change(steps.toMutableList().apply { removeAt(index) })
            }) { Text("Remove step") }
        }
    }

    var menu by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = !saving && steps.size < RecipeRules.MAX_STEPS, onClick = { menu = true }) {
            Text("Add operation")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Replace literal text") }, onClick = {
                menu = false
                change(steps + RecipeStep.Replace())
            })
            DropdownMenuItem(text = { Text("Wrap text") }, onClick = {
                menu = false
                change(steps + RecipeStep.Wrap())
            })
            for ((group, names) in TextTools.groups) {
                for (name in names) {
                    DropdownMenuItem(text = { Text("$name · $group") }, onClick = {
                        menu = false
                        change(steps + RecipeStep.Tool(name))
                    })
                }
            }
        }
    }
    if (steps.size == RecipeRules.MAX_STEPS) Text("Maximum ${RecipeRules.MAX_STEPS} operations.")
}

@Composable
private fun RecipeInput(
    label: String,
    value: String,
    limit: Int,
    saving: Boolean,
    multiline: Boolean = false,
    change: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= limit) change(it) },
        modifier = Modifier.fillMaxWidth(),
        enabled = !saving,
        label = { Text(label) },
        singleLine = !multiline,
        maxLines = if (multiline) 5 else 1,
    )
}
