package ly.anoma.hex.typing

import android.content.Context
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.zip.ZipInputStream
import ly.anoma.hex.keyboard.copyVerifiedPack

internal data class Dictionary(val code: String, val bytes: Long, val sha256: String)

internal object DictionaryPacks {
    const val PREFS = "dictionary-packs"
    val catalog = listOf(
        Dictionary("de", 2339289, "8c3b3631de373084246b0361b83484ad55ca3283767e99d78363cc122e59de9e"),
        Dictionary("es", 1876274, "d663993776cc478f93c28303fda19b594c98e27c6d90300bc7c8b4db208a8a9b"),
        Dictionary("fr", 2089077, "b1ff7f661a94762ae4c2bf5b71ca005e13295f79280a6d0fb0eb720a53a25d58"),
        Dictionary("it", 1937171, "e598cacdebb3b3234c390707176204ec2c1a6600c326b17ff6b9365fdc7ed701"),
        Dictionary("nb", 1680199, "9908dc38481d1c44eac73983aff8b476449897acfbf40af15515168279f6e15c"),
        Dictionary("pt", 1777217, "460a75e835771d124288e727da53605f781760698eeb06af6c91deceff1042d9"),
    )
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun path(context: Context, pack: Dictionary) = File(context.noBackupFilesDir, "typing-${pack.code}-${pack.sha256}")

    fun directory(context: Context, language: String): File? {
        val pack = catalog.find { it.code == language } ?: return null
        if (!prefs(context).getBoolean(language, false)) return null
        return path(context, pack).takeIf { it.isDirectory }
    }

    fun stored(context: Context, pack: Dictionary) = path(context, pack).listFiles()?.sumOf { it.length() } ?: 0L

    fun enable(context: Context, pack: Dictionary, enabled: Boolean) {
        prefs(context).edit().putBoolean(pack.code, enabled).apply()
    }

    fun remove(context: Context, pack: Dictionary) {
        val file = path(context, pack)
        val trash = File(context.noBackupFilesDir, "typing-trash")
        check(trash.deleteRecursively())
        Files.move(file.toPath(), trash.toPath(), ATOMIC_MOVE)
        prefs(context).edit().remove(pack.code).apply()
        check(trash.deleteRecursively())
    }

    fun install(context: Context, pack: Dictionary, input: InputStream) {
        unpack(pack, input, path(context, pack))
        enable(context, pack, true)
    }

    // Authenticate the entire archive before the ZIP parser sees any bytes.
    internal fun unpack(pack: Dictionary, input: InputStream, destination: File) {
        val archive = File(destination.parentFile, "typing.zip.part")
        val stage = File(destination.parentFile, "typing-stage")
        try {
            require(archive.outputStream().use { copyVerifiedPack(input, it, pack.bytes, pack.sha256) })
            check(stage.deleteRecursively() && stage.mkdir())
            val code = pack.code
            val names = mutableSetOf("$code.hextm", "$code.valid")
            if (code != "nb") names.add("$code.capitals")
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(names.remove(entry.name))
                    File(stage, entry.name).outputStream().use { zip.copyTo(it) }
                }
            }
            require(names.isEmpty())
            Files.move(stage.toPath(), destination.toPath(), ATOMIC_MOVE)
        } finally {
            archive.delete()
            stage.deleteRecursively()
        }
    }
}
