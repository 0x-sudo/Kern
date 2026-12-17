package ly.anoma.hex

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class KeyboardFontFileTest {
    @Test fun acceptsOnlyBoundedFontContainersBeforeAndroidValidatesTheFont() {
        for (tag in listOf(byteArrayOf(0, 1, 0, 0), "OTTO".toByteArray())) {
            val bytes = tag + ByteArray(8193)
            val output = ByteArrayOutputStream()
            copyFont(bytes.inputStream(), output)
            assertArrayEquals(bytes, output.toByteArray())
        }
        for (bytes in listOf(ByteArray(0), "OTTO".toByteArray(), ByteArray(50),
            "OTTO".toByteArray() + ByteArray(8 * 1024 * 1024))) {
            assertThrows(IllegalArgumentException::class.java) {
                copyFont(bytes.inputStream(), ByteArrayOutputStream())
            }
        }
    }
}
