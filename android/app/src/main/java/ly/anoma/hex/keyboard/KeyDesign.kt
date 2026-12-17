package ly.anoma.hex.keyboard

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import ly.anoma.hex.Profiles
import ly.anoma.hex.speech.LetterCase

internal object KeyDesign {
    val profiles = listOf("Chat", "Work", "Code", "Private")

    @Volatile private var saved = emptyMap<String, DesignedLayout>()

    val current: DesignedLayout? get() = saved[Profiles.active]
    fun saved(profile: String): DesignedLayout? = saved[profile]

    /** Load outside key handling, before the IME configures the new field's language and geometry. */
    @Synchronized
    fun prepare(context: Context) {
        saved = profiles.mapNotNull { profile ->
            val layout = runCatching {
                val text = file(context, profile).openRead().use(LayoutFile::read)
                if (text == "null") null else LayoutFile.decode(text)
            }.getOrNull()
            layout?.let { profile to it }
        }.toMap()
    }

    @Synchronized
    fun save(context: Context, profile: String, layout: DesignedLayout?) {
        require(profile in profiles)
        val text = layout?.let(LayoutFile::encode) ?: "null"
        val target = file(context, profile)
        val stream = target.startWrite()
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
        } catch (failure: IOException) {
            target.failWrite(stream)
            throw failure
        }
        target.finishWrite(stream)
        if (target.openRead().use(LayoutFile::read) != text) throw IOException("The layout was not saved.")
        saved = if (layout == null) saved - profile else saved + (profile to layout)
    }

    fun hold(key: String): List<String>? {
        val layout = current ?: return null
        val char = key.singleOrNull() ?: return null
        return layout.hold(LetterCase.lower(char, layout.language.layoutCode))
    }

    fun flick(key: String, direction: String): String? {
        val layout = current ?: return null
        val char = key.singleOrNull() ?: return null
        return layout.flick(LetterCase.lower(char, layout.language.layoutCode), direction)
    }

    private fun file(context: Context, profile: String) =
        AtomicFile(File(context.filesDir, "key-layout-$profile.json"))
}