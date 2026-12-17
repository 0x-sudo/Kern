package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.LocalDateTime

class RecipeRulesTest {
    private val now = LocalDateTime.of(2026, 12, 17, 9, 4)
    private val bug = RecipeRules.starters.single()

    @Test fun starterExpandsOnlyWholeSemicolonTrigger() {
        for (word in listOf("bug", ";", "x;bug", ";bug ", ";bug!", ";;bug", ";${"a".repeat(33)}")) {
            assertNull(word, RecipeRules.trigger(word))
        }
        val trigger = RecipeRules.trigger(";BUG")!!
        assertEquals(bug, RecipeRules.triggered(listOf(bug), trigger))
        val result = render(bug, "")!!
        assertEquals("Steps: {steps}\nExpected: {expected}\nActual: {actual}", result.text)
        assertEquals(listOf("{steps}", "{expected}", "{actual}"), result.fields.map { result.text.substring(it) })
    }

    @Test fun interpolatesSelectionAsLiteralTextAndReportsOnlyAuthoredFields() {
        val recipe = Recipe("Sample", template = "{date} at {time}\n{selection}\n{next_step}")
        val result = render(recipe, "🧪 {date} {not_a_field} $1 \\")!!
        assertEquals("2026-12-17 at 09:04\n🧪 {date} {not_a_field} $1 \\\n{next_step}", result.text)
        assertEquals("{next_step}", result.text.substring(result.fields.single()))
    }

    @Test fun chainUsesExplicitSelectionAndAppliesOperationsInOrder() {
        val recipe = Recipe("Chain", isTool = true, steps = listOf(
            RecipeStep.Tool("Trim"),
            RecipeStep.Replace(".", "$1"),
            RecipeStep.Wrap("[", "]"),
        ))
        var calls = 0
        fun run(selection: String) = RecipeRules.render(recipe, selection, now) { name, text ->
            assertEquals("Trim", name)
            calls++
            text.trim()
        }
        assertNull(run(""))
        assertEquals(0, calls)
        assertEquals("[a$1b$1]", run(" a.b. ")!!.text)
        assertEquals(1, calls)
        assertNull(render(recipe, "abc"))
    }

    @Test fun stopsOnInputOutputAndStepLimits() {
        val text = "x".repeat(RecipeRules.MAX_INPUT)
        assertNull(render(bug, text + "x"))
        assertEquals(RecipeRules.MAX_OUTPUT, render(Recipe("Two", template = "{selection}{selection}"), text)!!.text.length)
        assertNull(render(Recipe("Three", template = "{selection}{selection}{selection}"), text))

        val overgrow = Recipe("Grow", isTool = true, steps = listOf(RecipeStep.Replace("x", "xxx")))
        assertNull(render(overgrow, text))
        assertFalse(RecipeRules.valid(overgrow.copy(steps = List(RecipeRules.MAX_STEPS + 1) { RecipeStep.Wrap("a") })))
        assertNull(RecipeRules.render(overgrow.copy(steps = listOf(RecipeStep.Tool("Large"))), "x", now) { _, _ ->
            "x".repeat(RecipeRules.MAX_OUTPUT + 1)
        })
    }

    @Test fun profileStorageIsIsolatedAndPrivateHasNoKey() {
        assertEquals(listOf("chat", "work", "code"), listOf("Chat", "Work", "Code").map(RecipeRules::profileKey))
        assertNull(RecipeRules.profileKey("Private"))
        assertNull(RecipeRules.profileKey("../../Work"))
    }

    @Test fun editsRejectDuplicatesAndStaleRowsAndCanDeleteTheLastRecipe() {
        val existing = listOf(bug)
        assertNull(RecipeRules.change(existing, null, bug.copy(name = bug.name.uppercase(), trigger = "")))
        assertNull(RecipeRules.change(existing, null, bug.copy(name = "Other", trigger = "BUG")))
        assertNull(RecipeRules.change(existing, bug.copy(template = "Old"), null))
        assertEquals(emptyList<Recipe>(), RecipeRules.change(existing, bug, null))
        val edited = bug.copy(name = "New", trigger = "new")
        assertEquals(listOf(edited), RecipeRules.change(existing, bug, edited))
    }

    @Test fun savedRecipesRoundTripAndRejectInvalidFiles() {
        val all = listOf(
            bug.copy(template = "→ {steps}\n🧪"),
            Recipe("Tool", isTool = true, steps = listOf(
                RecipeStep.Tool("Trim"),
                RecipeStep.Replace("a", "à"),
                RecipeStep.Wrap("(", ")"),
            )),
        )
        val bytes = encode(all)
        assertEquals(all, decode(bytes))
        assertEquals(emptyList<Recipe>(), decode(encode(emptyList())))
        assertNull(decode(bytes + byteArrayOf(0)))
        assertNull(decode(byteArrayOf(99, 0)))
        assertNull(decode(encode(listOf(bug, bug))))
        assertTrue(RecipeRules.validList(all))
    }

    private fun render(recipe: Recipe, selection: String) =
        RecipeRules.render(recipe, selection, now) { _, _ -> null }

    private fun encode(recipes: List<Recipe>): ByteArray = ByteArrayOutputStream().also {
        DataOutputStream(it).use { output -> RecipeFile.write(output, recipes) }
    }.toByteArray()

    private fun decode(bytes: ByteArray): List<Recipe>? =
        DataInputStream(ByteArrayInputStream(bytes)).use(RecipeFile::read)
}
