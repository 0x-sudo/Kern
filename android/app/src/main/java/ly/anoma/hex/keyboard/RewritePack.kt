package ly.anoma.hex.keyboard

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal const val REWRITE_PACK_URL =
    "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf"
internal const val REWRITE_PACK_SIZE = 491_400_032L
internal const val REWRITE_PACK_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
internal const val REWRITE_TEXT_LIMIT = 1200

private val translation = Regex("""Translate(?: from (?:English|French|Spanish))? to (English|French|Spanish)\.?""")

internal fun rewritePrompt(instruction: String, text: String): String {
    val match = translation.matchEntire(instruction.trim())
    if (match == null) return "Task: $instruction\nText to edit:\n$text"
    val target = match.groupValues[1]
    return "Translate into $target: $text\n$target:"
}

/** The output must stay staged until this returns true. Never pass an unverified file to the model parser. */
internal fun copyVerifiedRewritePack(
    input: InputStream,
    output: OutputStream,
    size: Long = REWRITE_PACK_SIZE,
    sha256: String = REWRITE_PACK_SHA256,
    checkCancelled: () -> Unit = {},
): Boolean {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var remaining = size
    while (remaining > 0) {
        checkCancelled()
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (count <= 0) return false
        digest.update(buffer, 0, count)
        output.write(buffer, 0, count)
        remaining -= count
    }
    checkCancelled()
    return input.read() == -1 && digest.digest().joinToString("") { "%02x".format(it) } == sha256
}
