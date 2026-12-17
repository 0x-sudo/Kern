package ly.anoma.hex.speech

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ly.anoma.hex.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/** Used by the Quick Settings and speech request activities. */
internal interface OfflineScreen

/** Catalog pins ship in the signed app. A picker URI supplies bytes, never a catalog or a destination. */
internal class ModelStore internal constructor(
    private val name: String,
    val size: Long,
    private val hash: String,
    val sourceName: String,
    private val magic: String,
) {
    companion object {
        val tiny = ModelStore("whisper-tiny", 32_152_673, "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7",
            "ggml-tiny-q5_1.bin", "lmgg")
        val small = ModelStore("whisper-small", 190_085_487, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
            "ggml-small-q5_1.bin", "lmgg")
        val english = ModelStore("parakeet-tdt_ctc-110m", 135_373_280, "7dd44c74a331d788a4e5f8b16913b3feb29ced22cf5613aad0e0f6cd30516296",
            "parakeet-tdt_ctc-110m-Q8_0.gguf", "GGUF")

        val whisperPacks = listOf(small, tiny)
        val hasBundledVoice = BuildConfig.BUILD_TYPE != "offline"

        /** Fast permission gate. Checks the active private files by name and length, without reading their contents. */
        fun hasVoice(context: Context): Boolean = hasBundledVoice ||
            hasVoiceIn(context.noBackupFilesDir, SpeechPreferences(context).fastEnglish)
        internal fun hasVoiceIn(dir: File, fasterEnglish: Boolean = true): Boolean =
            whisperPacks.any { it.installedIn(dir) != null } || (fasterEnglish && english.installedIn(dir) != null)

        /** The recorder worker checks that this dictation has a verified, compatible model before opening the mic. */
        fun hasVerifiedVoice(context: Context, engine: Engine): Boolean =
            hasBundledVoice || (engine == Engine.English && english.verified(context) != null) ||
                whisperPacks.any { it.verified(context) != null }

    }

    enum class State { Available, Ready, Inactive }
    enum class Problem { LocalFile, Format, Size, Digest, Space, Check, Storage, Busy }

    private val status = MutableStateFlow(State.Available)
    val state = status.asStateFlow()
    private var working = false
    private var revision = 0L
    private var checked: File? = null

    internal val fileName get() = "$name-$hash.${sourceName.substringAfterLast('.')}"
    val megabytes get() = ((size + 500_000) / 1_000_000).toInt()
    private fun path(dir: File) = File(dir, fileName)
    private fun inactive(dir: File) = File(dir, "$fileName.inactive")
    private fun staged(dir: File) = File(dir, "$name-$hash.import")
    private fun legacyPart(dir: File) = File(dir, "$name-$hash.part")

    fun installed(context: Context) = installedIn(context.noBackupFilesDir)
    internal fun installedIn(dir: File) = path(dir).takeIf { it.isFile && it.length() == size }
    fun storageBytes(context: Context) = storageBytesIn(context.noBackupFilesDir)
    internal fun storageBytesIn(dir: File) =
        path(dir).length() + inactive(dir).length() + staged(dir).length() + legacyPart(dir).length()

    @Synchronized fun refresh(context: Context) {
        val dir = context.noBackupFilesDir
        if (!working) staged(dir).delete()
        legacyPart(dir).delete()
        publish(dir)
    }

    private fun publish(dir: File) {
        status.value = when {
            installedIn(dir) != null -> State.Ready
            inactive(dir).isFile -> State.Inactive
            else -> State.Available
        }
    }

    /** Old installs still use the same path. Verify them before native code sees the bytes. */
    fun verified(context: Context) = verifiedIn(context.noBackupFilesDir)
    internal fun verifiedIn(dir: File): File? {
        val file = path(dir)
        val at = synchronized(this) {
            if (!file.isFile) return null
            if (checked == file && file.length() == size) return file
            revision
        }
        val problem = inspect(file)
        return synchronized(this) {
            if (revision != at) return null
            if (problem == null) {
                checked = file
                file
            } else {
                // An I/O fault is not evidence of corruption.
                if (problem in listOf(Problem.Format, Problem.Size, Problem.Digest)) file.delete()
                checked = null
                publish(dir)
                null
            }
        }
    }

    fun importStream(context: Context, open: () -> InputStream?): Problem? =
        importIn(context.noBackupFilesDir, open) { checkPhrase(context, it) }

    internal fun importIn(dir: File, open: () -> InputStream?, check: (File) -> Boolean): Problem? = operation(dir) {
        if (inactive(dir).exists()) return@operation Problem.Busy
        if (dir.usableSpace < size) return@operation Problem.Space
        val candidate = staged(dir)
        try {
            val input = open() ?: return@operation Problem.LocalFile
            val problem = input.use {
                FileOutputStream(candidate).use { output ->
                    val result = inspect(it, output)
                    if (result == null) output.fd.sync()
                    result
                }
            }
            if (problem != null) return@operation problem
            if (!check(candidate)) return@operation Problem.Check
            activate(dir, candidate)
            null
        } finally {
            candidate.delete()
        }
    }

    fun restore(context: Context) = restoreIn(context.noBackupFilesDir) { checkPhrase(context, it) }

    private fun checkPhrase(context: Context, candidate: File): Boolean {
        val pcm = packTestSamples(context) ?: return false
        return SpeechModel.checkPack(context, candidate, this == english, pcm, small = this == small)?.phraseMatched == true
    }

    internal fun restoreIn(dir: File, check: (File) -> Boolean) = operation(dir) {
        val candidate = inactive(dir)
        if (path(dir).exists()) return@operation Problem.Busy
        inspect(candidate)?.let { return@operation it }
        if (!check(candidate)) return@operation Problem.Check
        activate(dir, candidate)
        null
    }

    /** Atomically switch back to the bundled/standard model and keep the pack for later. */
    fun rollback(context: Context) = rollbackIn(context.noBackupFilesDir)
    internal fun rollbackIn(dir: File) = operation(dir) {
        synchronized(this) {
            move(path(dir), inactive(dir))
            checked = null
            revision++
        }
        null
    }

    fun delete(context: Context) = deleteIn(context.noBackupFilesDir)
    internal fun deleteIn(dir: File) = operation(dir) {
        synchronized(this) {
            checked = null
            revision++
            // Remove unused files first; a failure leaves the active file in place.
            val removed = listOf(staged(dir), legacyPart(dir), inactive(dir), path(dir)).all { !it.exists() || it.delete() }
            if (removed) null else Problem.Storage
        }
    }

    private fun operation(dir: File, run: () -> Problem?): Problem? {
        synchronized(this) {
            if (working) return Problem.Busy
            working = true
        }
        return try {
            run()
        } catch (_: IOException) {
            Problem.Storage
        } catch (_: SecurityException) {
            Problem.LocalFile
        } finally {
            synchronized(this) {
                working = false
                publish(dir)
            }
        }
    }

    @Synchronized private fun activate(dir: File, candidate: File) {
        val target = path(dir)
        move(candidate, target)
        checked = target
        revision++
    }

    private fun move(from: File, to: File) {
        Files.move(from.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    private fun inspect(file: File): Problem? = try {
        if (file.length() != size) Problem.Size else file.inputStream().use { inspect(it, null) }
    } catch (_: IOException) {
        Problem.Storage
    }

    private fun inspect(input: InputStream, output: FileOutputStream?): Problem? {
        val digest = MessageDigest.getInstance("SHA-256")
        val header = magic.toByteArray(Charsets.US_ASCII)
        for (byte in header) if (input.read() != (byte.toInt() and 0xff)) return Problem.Format
        digest.update(header)
        output?.write(header)
        val buffer = ByteArray(128 * 1024)
        var total = header.size.toLong()
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            total += count
            if (total > size) return Problem.Size
            digest.update(buffer, 0, count)
            output?.write(buffer, 0, count)
        }
        if (total != size) return Problem.Size
        return if (digest.digest().joinToString("") { "%02x".format(it) } == hash) null else Problem.Digest
    }
}
