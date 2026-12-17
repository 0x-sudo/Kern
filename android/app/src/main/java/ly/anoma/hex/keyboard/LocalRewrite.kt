package ly.anoma.hex.keyboard

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.StatFs
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object LocalRewrite {
    private const val FILE = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
    private const val MIN_TOTAL_RAM = 5_400_000_000L
    private const val FREE_RAM_RESERVE = 850L * 1024 * 1024
    private val worker = Mutex()
    private val nativeAvailable by lazy {
        try {
            System.loadLibrary("hexrewrite")
            true
        } catch (_: LinkageError) {
            false
        }
    }

    private fun model(context: Context) = File(context.noBackupFilesDir, FILE)

    internal fun installed(context: Context): Boolean {
        val file = model(context)
        return file.isFile && file.length() == REWRITE_PACK_SIZE
    }

    private fun memoryAllowsRewrite(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        if (manager.isLowRamDevice) return false
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return memory.totalMem >= MIN_TOTAL_RAM && !memory.lowMemory &&
            memory.availMem - memory.threshold >= FREE_RAM_RESERVE
    }

    fun enabled(context: Context) = context.getSharedPreferences("rewrite", Context.MODE_PRIVATE).getBoolean("enabled", true)

    fun enable(context: Context, value: Boolean) {
        context.getSharedPreferences("rewrite", Context.MODE_PRIVATE).edit().putBoolean("enabled", value).apply()
    }

    fun ready(context: Context): Boolean = installed(context) && enabled(context) && memoryAllowsRewrite(context)

    suspend fun run(context: Context, instruction: String, text: String): String? {
        if (text.isBlank() || text.length > REWRITE_TEXT_LIMIT ||
            instruction.isBlank() || instruction.length > 256 || '\u0000' in text || '\u0000' in instruction) return null

        return withContext(Dispatchers.IO) {
            if (!worker.tryLock()) return@withContext null
            try {
                if (!ready(context) || !nativeAvailable) return@withContext null
                val user = rewritePrompt(instruction, text).encodeToByteArray()
                val reply = try {
                    suspendCancellableCoroutine<ByteArray?> { continuation ->
                        val cancelled = AtomicBoolean()
                        continuation.invokeOnCancellation { cancelled.set(true) }
                        if (continuation.isActive) {
                            continuation.resume(generate(model(context).absolutePath, user, cancelled))
                        }
                    }
                } catch (_: LinkageError) {
                    null
                }
                ensureActive()
                reply?.let {
                    try {
                        it.decodeToString(throwOnInvalidSequence = true)
                    } catch (_: java.nio.charset.CharacterCodingException) {
                        null
                    }
                }?.trim()?.takeIf { it.isNotEmpty() && it.none { c -> c.isISOControl() && c !in "\n\r\t" } }
            } finally {
                worker.unlock()
            }
        }
    }

    internal suspend fun install(context: Context, uri: Uri): Boolean =
        install(context) { context.contentResolver.openInputStream(uri) }

    internal suspend fun install(context: Context, open: () -> InputStream?): Boolean = withContext(Dispatchers.IO) {
        worker.withLock {
            val destination = model(context)
            val directory = context.noBackupFilesDir
            val staged = File(directory, "$FILE.part")
            try {
                Files.deleteIfExists(staged.toPath())
                if (StatFs(directory.path).availableBytes < REWRITE_PACK_SIZE) return@withLock false
                val valid = open()?.use { input ->
                    staged.outputStream().use { output ->
                        copyVerifiedPack(input, output) { ensureActive() }.also {
                            if (it) output.fd.sync()
                        }
                    }
                } ?: false
                if (!valid) return@withLock false
                ensureActive()
                Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING)
                enable(context, true)
                true
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            } finally {
                staged.delete()
            }
        }
    }

    internal suspend fun remove(context: Context): Boolean = withContext(Dispatchers.IO) {
        worker.withLock {
            val file = model(context)
            val staged = File(context.noBackupFilesDir, "$FILE.part")
            (!staged.exists() || staged.delete()) && (!file.exists() || file.delete())
        }
    }

    // The native call owns and releases the model, text context and sampler before returning.
    private external fun generate(path: String, user: ByteArray, cancelled: AtomicBoolean): ByteArray?
}
