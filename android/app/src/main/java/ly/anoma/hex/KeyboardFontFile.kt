package ly.anoma.hex

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

// A single private copy. Never keep a provider URI or put font bytes in settings exports.
internal object KeyboardFontFile {
    private fun file(context: Context) = File(context.noBackupFilesDir, "keyboard.font")
    private var loaded = false
    private var current by mutableStateOf<Typeface?>(null)

    fun face(context: Context): Typeface? {
        if (!loaded) {
            val saved = file(context)
            if (saved.isFile) {
                current = runCatching { Typeface.Builder(saved).build() }.getOrNull()
                if (current == null) saved.delete()
            }
            loaded = true
        }
        return current
    }

    suspend fun install(context: Context, uri: Uri) {
        require(uri.scheme == "content")
        val target = file(context)
        val temp = File.createTempFile("font", ".part", context.cacheDir)
        try {
            val font = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                    temp.outputStream().use { copyFont(input, it) }
                }
                requireNotNull(Typeface.Builder(temp).build())
            }
            check(!target.exists() && temp.renameTo(target))
            current = font
        } finally {
            temp.delete()
        }
    }

    fun remove(context: Context): Boolean {
        if (!file(context).delete()) return false
        current = null
        return true
    }
}

internal fun copyFont(input: InputStream, output: OutputStream) {
    val reader = input.buffered()
    val signature = ByteArray(4) { reader.read().also { require(it >= 0) }.toByte() }
    require(signature.contentEquals(byteArrayOf(0, 1, 0, 0)) || signature.contentEquals("OTTO".toByteArray()))
    output.write(signature)
    val buffer = ByteArray(8192)
    var total = signature.size
    while (true) {
        val count = reader.read(buffer)
        if (count == -1) break
        total += count
        require(count > 0 && total <= 8 * 1024 * 1024)
        output.write(buffer, 0, count)
    }
    require(total >= 12)
}

@Composable
internal fun FontImport(installed: Boolean, select: () -> Unit, reset: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(LocalDocument) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = ""
            try {
                KeyboardFontFile.install(context, uri)
                select()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = "Couldn’t load this font. Choose a trusted TTF or OTF file up to 8 MB."
            } finally {
                busy = false
            }
        }
    }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Remove imported font?") },
        text = { Text("Profiles using the font will switch to the app font. The original file stays on your device.") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            if (KeyboardFontFile.remove(context)) reset() else message = "Couldn’t remove the font."
        }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
    Card {
        if (installed) {
            Entry("Remove imported font", "Kern stores one font for all profiles.", action = { confirm = true })
        } else {
            Entry(if (busy) "Checking font…" else "Import a keyboard font",
                "Choose a trusted TTF or OTF file up to 8 MB. Kern keeps a private copy.",
                action = if (busy) null else ({
                    try {
                        picker.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        message = "No file picker available."
                    }
                }))
        }
    }
    if (message.isNotEmpty()) Label(message, lines = Int.MAX_VALUE)
}
