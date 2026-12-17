package ly.anoma.hex

import android.content.Context
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import ly.anoma.hex.keyboard.LocalRewrite
import ly.anoma.hex.keyboard.REWRITE_PACK_SIZE
import ly.anoma.hex.speech.ModelStore
import ly.anoma.hex.speech.SpeechModel
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.typing.Dictionary
import ly.anoma.hex.typing.DictionaryPacks

internal const val PACKS = "Languages & models"

internal data class Pack(val title: String, val detail: String, val dictionary: Dictionary? = null, val voice: ModelStore? = null) {
    val name = dictionary?.let { "${it.code}.zip" } ?: voice?.sourceName ?: "qwen2.5-0.5b-instruct-q4_k_m.gguf"
    val bytes = dictionary?.bytes ?: voice?.size ?: REWRITE_PACK_SIZE
    fun stored(app: Context) = dictionary?.let { DictionaryPacks.stored(app, it) }
        ?: voice?.storageBytes(app) ?: if (LocalRewrite.installed(app)) bytes else 0L

    fun enabled(app: Context) = when {
        dictionary != null -> DictionaryPacks.directory(app, dictionary.code) != null
        voice == ModelStore.english -> ModelStore.english.installed(app) != null && SpeechPreferences(app).fastEnglish
        voice != null -> voice.installed(app) != null
        else -> LocalRewrite.enabled(app)
    }

    fun change(app: Context, enable: Boolean, remove: Boolean = false): ModelStore.Problem? {
        when {
            dictionary != null -> if (remove) DictionaryPacks.remove(app, dictionary) else DictionaryPacks.enable(app, dictionary, enable)
            voice != null -> {
                val error = when {
                    remove -> voice.delete(app)
                    enable && voice.installed(app) != null -> null
                    enable -> voice.restore(app)
                    else -> voice.rollback(app)
                }
                if (error != null) return error
                if (voice == ModelStore.english) useEnglish(app, !remove && enable)
                SpeechModel.releaseSoon()
            }
            remove -> if (!runBlocking { LocalRewrite.remove(app) }) return ModelStore.Problem.Storage
            else -> LocalRewrite.enable(app, enable)
        }
        return null
    }

    private fun useEnglish(app: Context, on: Boolean) {
        SpeechPreferences(app).apply { fastEnglishOffByHand = !on; fastEnglish = on }
    }

    fun install(app: Context, open: () -> InputStream?): ModelStore.Problem? {
        if (app.noBackupFilesDir.usableSpace < bytes + (if (dictionary != null) 7_000_000 else 0)) return ModelStore.Problem.Space
        when {
            dictionary != null -> {
                val input = open() ?: return ModelStore.Problem.LocalFile
                try { input.use { DictionaryPacks.install(app, dictionary, it) } }
                catch (_: IllegalArgumentException) { return ModelStore.Problem.Digest }
            }
            voice != null -> {
                val problem = voice.importStream(app, open)
                if (problem == null && voice == ModelStore.english) useEnglish(app, true)
                return problem
            }
            !runBlocking { LocalRewrite.install(app, open) } -> return ModelStore.Problem.Digest
        }
        return null
    }
}

internal val packs = DictionaryPacks.catalog.map { dict ->
    val language = Spoken.entries.first { it.layoutCode == dict.code }
    Pack(language.label, language.name, dictionary = dict)
} + listOf(
    Pack("Whisper Tiny", "Multilingual · lowest memory use", voice = ModelStore.tiny),
    Pack("Whisper Small", "Multilingual · takes priority over Tiny", voice = ModelStore.small),
    Pack("Parakeet", "Fast English dictation only", voice = ModelStore.english),
    Pack("Qwen 2.5", "Rewrite and translate · needs about 6 GB RAM"),
)

internal fun allowedPackUrl(url: URL) = url.protocol == "https" && url.port in listOf(-1, 443) &&
    url.userInfo == null && url.host in listOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

/** One explicitly approved batch. No persistent queue, retry, discovery requests or network monitor. */
internal class PackTransfer {
    @Volatile var cancelled = false
        private set
    @Volatile private var connection: HttpsURLConnection? = null

    fun cancel() {
        cancelled = true
        connection?.let { thread(name = "Cancel pack") { it.disconnect() } }
    }

    fun download(app: Context, pack: Pack, progress: (Int) -> Unit): ModelStore.Problem? {
        var url = URL("https://github.com/0x-sudo/Kern/releases/download/packs-v1/${pack.name}")
        repeat(4) {
            require(allowedPackUrl(url))
            if (cancelled) throw IOException()
            val request = url.openConnection() as HttpsURLConnection
            connection = request
            try {
                request.instanceFollowRedirects = false
                request.connectTimeout = 15_000
                request.readTimeout = 20_000
                request.useCaches = false
                request.setRequestProperty("Accept-Encoding", "identity")
                request.setRequestProperty("Connection", "close")
                request.setRequestProperty("User-Agent", "Kern")
                if (cancelled) throw IOException()
                when (request.responseCode) {
                    301, 302, 303, 307, 308 -> url = URL(url, request.getHeaderField("Location") ?: throw IOException())
                    200 -> {
                        if (request.contentLengthLong !in listOf(-1L, pack.bytes)) return ModelStore.Problem.Size
                        return pack.install(app) {
                            object : FilterInputStream(request.inputStream) {
                                private var total = 0L
                                private var last = -1
                                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                                    if (cancelled) throw IOException()
                                    val count = super.read(buffer, offset, length)
                                    if (cancelled) throw IOException()
                                    if (count > 0) total += count
                                    val percent = if (count < 0) 100 else minOf(99, (total * 100 / pack.bytes).toInt())
                                    if (percent != last) { last = percent; progress(percent) }
                                    return count
                                }
                            }
                        }
                    }
                    else -> throw IOException()
                }
            } finally {
                connection = null
                request.disconnect()
            }
        }
        throw IOException()
    }
}
