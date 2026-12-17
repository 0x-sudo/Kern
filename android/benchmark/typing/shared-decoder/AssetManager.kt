package android.content.res

// Only TypingModel.file() is wired into the host replay. Fail if it tries to use an APK.
class AssetManager {
    fun openFd(name: String): AssetFileDescriptor = error("No Android assets: $name")
    fun open(name: String): java.io.InputStream = error("No Android assets: $name")
    fun list(path: String): Array<String>? = error("No Android assets: $path")
}

class AssetFileDescriptor : AutoCloseable {
    val fileDescriptor: java.io.FileDescriptor get() = error("No Android assets")
    val startOffset: Long get() = error("No Android assets")
    val declaredLength: Long get() = error("No Android assets")
    override fun close() = error("No Android assets")
}
