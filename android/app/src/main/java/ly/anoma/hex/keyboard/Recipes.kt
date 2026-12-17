package ly.anoma.hex.keyboard

import android.content.Context
import android.util.AtomicFile
import ly.anoma.hex.Profiles
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDateTime

internal object Recipes {
    private val cache = mutableMapOf<String, List<Recipe>?>()

    fun items(context: Context): List<String> {
        val profile = Profiles.active
        return forProfile(context, profile).takeIf { Profiles.active == profile }.orEmpty().map { it.name }
    }

    fun render(context: Context, name: String, selection: String): String? =
        renderResult(context, name, selection)?.text

    fun expand(context: Context, word: String): String? = expandResult(context, word)?.text

    /** Call only for an explicit tool pick. Pass "" when there is no selection; chains require a selection. */
    fun renderResult(context: Context, name: String, selection: String): RecipeResult? {
        if (selection.length > RecipeRules.MAX_INPUT) return null
        val profile = Profiles.active
        val recipe = forProfile(context, profile)?.firstOrNull { it.name == name } ?: return null
        return preview(recipe, selection).takeIf { Profiles.active == profile }
    }

    /**
     * Pass the whole candidate (e.g. ";bug") at a word boundary, when committing a delimiter or accepting a trigger.
     * Read up to MAX_TRIGGER + 2 UTF-16 units before the cursor to check the left boundary.
     * Skip secure/private fields, composing text and nonempty selections. A null leaves the editor untouched.
     * On success replace the exact candidate as one edit; keep the typed delimiter after the result.
     * [RecipeResult.fields] holds inclusive UTF-16 ranges relative to the insertion start; select them in order.
     */
    fun expandResult(context: Context, word: String): RecipeResult? {
        val trigger = RecipeRules.trigger(word) ?: return null
        val profile = Profiles.active
        val recipes = forProfile(context, profile) ?: return null
        val recipe = RecipeRules.triggered(recipes, trigger) ?: return null
        return preview(recipe, "").takeIf { Profiles.active == profile }
    }

    fun preview(recipe: Recipe, selection: String): RecipeResult? =
        RecipeRules.render(recipe, selection, LocalDateTime.now()) { name, text ->
            if (TextTools.groups.values.none { name in it }) null
            else try {
                TextTools.apply(name, text)
            } catch (_: RuntimeException) {
                null
            }
        }

    @Synchronized
    fun forProfile(context: Context, profile: String): List<Recipe>? {
        val key = RecipeRules.profileKey(profile) ?: return null
        if (RecipeRules.profileKey(Profiles.active) == null) return null
        if (key !in cache) cache[key] = read(file(context, key))
        return cache[key].takeIf { RecipeRules.profileKey(Profiles.active) != null }
    }

    @Synchronized
    fun save(context: Context, profile: String, old: Recipe?, replacement: Recipe?): List<Recipe>? {
        val key = RecipeRules.profileKey(profile) ?: return null
        val recipes = forProfile(context, profile) ?: return null
        val next = RecipeRules.change(recipes, old, replacement) ?: return null
        if (RecipeRules.profileKey(Profiles.active) == null) return null
        val file = file(context, key)
        try {
            val stream = file.startWrite()
            try {
                RecipeFile.write(DataOutputStream(stream), next)
                file.finishWrite(stream)
            } catch (failure: IOException) {
                file.failWrite(stream)
                return null
            }
        } catch (_: IOException) {
            return null
        }
        val committed = read(file)
        cache[key] = committed
        return next.takeIf { it == committed }
    }

    private fun file(context: Context, key: String) =
        AtomicFile(File(context.noBackupFilesDir, "recipes-$key.dat"))

    private fun read(file: AtomicFile): List<Recipe>? = try {
        DataInputStream(file.openRead().buffered()).use(RecipeFile::read)
    } catch (_: FileNotFoundException) {
        if (file.baseFile.exists()) null else RecipeRules.starters
    } catch (_: IOException) {
        null
    }
}

/** Versioned local data; invalid files stay untouched so a failed read cannot erase saved recipes. */
internal object RecipeFile {
    private const val VERSION = 1

    fun read(input: DataInputStream): List<Recipe>? = with(input) {
        if (readUnsignedByte() != VERSION) return null
        val count = readUnsignedByte()
        if (count > RecipeRules.MAX_RECIPES) return null
        val recipes = List(count) {
            val name = readUTF()
            when (readUnsignedByte()) {
                0 -> Recipe(name, readUTF(), readUTF())
                1 -> {
                    val steps = readUnsignedByte()
                    if (steps > RecipeRules.MAX_STEPS) return null
                    Recipe(name, isTool = true, steps = List(steps) {
                        when (readUnsignedByte()) {
                            0 -> RecipeStep.Tool(readUTF())
                            1 -> RecipeStep.Replace(readUTF(), readUTF())
                            2 -> RecipeStep.Wrap(readUTF(), readUTF())
                            else -> return null
                        }
                    })
                }
                else -> return null
            }
        }
        recipes.takeIf { read() == -1 && RecipeRules.validList(it) }
    }

    fun write(output: DataOutputStream, recipes: List<Recipe>) = with(output) {
        writeByte(VERSION)
        writeByte(recipes.size)
        for (recipe in recipes) {
            writeUTF(recipe.name)
            if (!recipe.isTool) {
                writeByte(0)
                writeUTF(recipe.trigger)
                writeUTF(recipe.template)
                continue
            }
            writeByte(1)
            writeByte(recipe.steps.size)
            for (step in recipe.steps) {
                when (step) {
                    is RecipeStep.Tool -> {
                        writeByte(0)
                        writeUTF(step.name)
                    }
                    is RecipeStep.Replace -> {
                        writeByte(1)
                        writeUTF(step.find)
                        writeUTF(step.replacement)
                    }
                    is RecipeStep.Wrap -> {
                        writeByte(2)
                        writeUTF(step.before)
                        writeUTF(step.after)
                    }
                }
            }
        }
    }
}
