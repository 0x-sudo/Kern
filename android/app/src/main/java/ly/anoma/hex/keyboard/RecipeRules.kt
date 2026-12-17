package ly.anoma.hex.keyboard

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal data class Recipe(
    val name: String = "",
    val trigger: String = "",
    val template: String = "",
    val steps: List<RecipeStep> = emptyList(),
    val isTool: Boolean = false,
)

internal sealed interface RecipeStep {
    data class Tool(val name: String) : RecipeStep
    data class Replace(val find: String = "", val replacement: String = "") : RecipeStep
    data class Wrap(val before: String = "", val after: String = "") : RecipeStep
}

internal data class RecipeResult(val text: String, val fields: List<IntRange> = emptyList())

internal object RecipeRules {
    const val MAX_RECIPES = 24
    const val MAX_NAME = 48
    const val MAX_TRIGGER = 32
    const val MAX_INPUT = 4_096
    const val MAX_OUTPUT = 8_192
    const val MAX_STEPS = 8
    const val MAX_ARGUMENT = 128
    const val MAX_TOOL_NAME = 80

    private val abbreviation = Regex("[a-zA-Z0-9_-]{1,$MAX_TRIGGER}")
    private val token = Regex("\\{([a-zA-Z][a-zA-Z0-9_-]{0,39})\\}")
    private val reserved = setOf("date", "time", "selection")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)

    val starters = listOf(Recipe(
        name = "Bug report",
        trigger = "bug",
        template = "Steps: {steps}\nExpected: {expected}\nActual: {actual}",
    ))

    val profiles = listOf("Chat", "Work", "Code")

    fun profileKey(profile: String): String? = profile.takeIf { it in profiles }?.lowercase()

    fun valid(recipe: Recipe): Boolean {
        if (recipe.name.length !in 1..MAX_NAME || recipe.name != recipe.name.trim() ||
            recipe.name.any { it.isISOControl() }) return false
        if (!recipe.isTool) return recipe.steps.isEmpty() && recipe.template.length in 1..MAX_INPUT &&
            (recipe.trigger.isEmpty() || abbreviation.matches(recipe.trigger))
        return recipe.template.isEmpty() && recipe.trigger.isEmpty() &&
            recipe.steps.size in 1..MAX_STEPS && recipe.steps.all {
                when (it) {
                    is RecipeStep.Tool -> it.name.length in 1..MAX_TOOL_NAME
                    is RecipeStep.Replace -> it.find.length in 1..MAX_ARGUMENT && it.replacement.length <= MAX_ARGUMENT
                    is RecipeStep.Wrap -> it.before.length <= MAX_ARGUMENT && it.after.length <= MAX_ARGUMENT &&
                        (it.before.isNotEmpty() || it.after.isNotEmpty())
                }
            }
    }

    fun validList(recipes: List<Recipe>): Boolean =
        recipes.size <= MAX_RECIPES && recipes.all(::valid) &&
            recipes.distinctBy { it.name.lowercase() }.size == recipes.size &&
            recipes.filter { it.trigger.isNotEmpty() }.let { triggers ->
                triggers.distinctBy { it.trigger.lowercase() }.size == triggers.size
            }

    fun change(recipes: List<Recipe>, old: Recipe?, replacement: Recipe?): List<Recipe>? {
        val index = if (old == null) -1 else recipes.indexOf(old).takeIf { it >= 0 } ?: return null
        val next = recipes.toMutableList()
        when {
            replacement == null && index >= 0 -> next.removeAt(index)
            replacement == null -> return null
            index >= 0 -> next[index] = replacement
            else -> next.add(replacement)
        }
        return next.takeIf(::validList)
    }

    fun trigger(word: String): String? =
        if (word.length in 2..(MAX_TRIGGER + 1) && word.startsWith(';')) {
            word.substring(1).takeIf(abbreviation::matches)
        } else null

    fun triggered(recipes: List<Recipe>, trigger: String): Recipe? =
        recipes.firstOrNull { !it.isTool && it.trigger.equals(trigger, ignoreCase = true) }

    fun render(
        recipe: Recipe,
        selection: String,
        now: LocalDateTime,
        applyTool: (String, String) -> String?,
    ): RecipeResult? {
        if (selection.length > MAX_INPUT || !valid(recipe)) return null
        if (!recipe.isTool) return renderTemplate(recipe.template, selection, now)
        if (selection.isEmpty()) return null
        var text = selection
        for (step in recipe.steps) {
            text = (when (step) {
                is RecipeStep.Tool -> applyTool(step.name, text)
                is RecipeStep.Replace -> replace(text, step)
                is RecipeStep.Wrap -> step.before + text + step.after
            }) ?: return null
            if (text.length > MAX_OUTPUT) return null
        }
        return RecipeResult(text)
    }

    private fun renderTemplate(template: String, selection: String, now: LocalDateTime): RecipeResult? {
        val output = StringBuilder()
        val fields = mutableListOf<IntRange>()
        var cursor = 0
        for (match in token.findAll(template)) {
            val name = match.groupValues[1]
            val value = when (name) {
                "date" -> now.toLocalDate().toString()
                "time" -> now.format(timeFormat)
                "selection" -> selection
                else -> match.value
            }
            if (output.length + (match.range.first - cursor) + value.length > MAX_OUTPUT) return null
            output.append(template, cursor, match.range.first)
            if (name !in reserved) fields.add(output.length until (output.length + value.length))
            output.append(value)
            cursor = match.range.last + 1
        }
        if (output.length + (template.length - cursor) > MAX_OUTPUT) return null
        output.append(template, cursor, template.length)
        return RecipeResult(output.toString(), fields)
    }

    private fun replace(text: String, step: RecipeStep.Replace): String? {
        val output = StringBuilder()
        var cursor = 0
        var match = text.indexOf(step.find, cursor)
        while (match >= 0) {
            if (output.length + (match - cursor) + step.replacement.length > MAX_OUTPUT) return null
            output.append(text, cursor, match).append(step.replacement)
            cursor = match + step.find.length
            match = text.indexOf(step.find, cursor)
        }
        if (output.length + (text.length - cursor) > MAX_OUTPUT) return null
        return output.append(text, cursor, text.length).toString()
    }
}
