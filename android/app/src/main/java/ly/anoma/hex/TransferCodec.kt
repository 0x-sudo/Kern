package ly.anoma.hex

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal enum class TransferKind(val wire: Int) { Backup(1), Pack(2) }

internal data class TransferFile(val kind: TransferKind, val values: Map<String, Any?>)

internal enum class TransferProblem { TooLarge, Version, Format, Password }
internal class TransferInvalid(val problem: TransferProblem) : Exception()

/** A versioned binary envelope. Only this version's fixed KDF cost and data schema are accepted. */
internal object TransferCodec {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MIN_PASSWORD = 12
    const val MAX_PASSWORD = 256
    private const val VERSION = 1
    private const val ITERATIONS = 600_000
    private val magic = "HEX-XFER".encodeToByteArray()
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16
    private val headerBytes = magic.size + 1 + SALT_BYTES + IV_BYTES
    private val random = SecureRandom()

    fun read(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES + 1 - output.size()))
            if (count < 0) return output.toByteArray()
            if (count == 0) invalid()
            if (output.size() + count > MAX_BYTES) throw TransferInvalid(TransferProblem.TooLarge)
            output.write(buffer, 0, count)
        }
    }

    fun seal(file: TransferFile, password: CharArray): ByteArray {
        checkPassword(password)
        val bytes = pack(file)
        return try {
            val header = ByteArray(headerBytes).also(random::nextBytes)
            magic.copyInto(header)
            header[magic.size] = VERSION.toByte()
            header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    fun open(bytes: ByteArray, password: CharArray): TransferFile {
        checkPassword(password)
        if (bytes.size > MAX_BYTES) throw TransferInvalid(TransferProblem.TooLarge)
        if (bytes.size < headerBytes + TAG_BYTES || !magic.contentEquals(bytes.copyOf(magic.size))) invalid()
        if (bytes[magic.size].toInt() != VERSION) throw TransferInvalid(TransferProblem.Version)
        val header = bytes.copyOf(headerBytes)
        val plain = try {
            cipher(Cipher.DECRYPT_MODE, password, header).doFinal(bytes, headerBytes, bytes.size - headerBytes)
        } catch (_: AEADBadTagException) {
            throw TransferInvalid(TransferProblem.Password)
        }
        return try {
            unpack(plain)
        } finally {
            plain.fill(0)
        }
    }

    private fun checkPassword(password: CharArray) {
        if (password.size !in MIN_PASSWORD..MAX_PASSWORD || password.all(Char::isWhitespace))
            throw TransferInvalid(TransferProblem.Password)
    }

    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        val saltStart = magic.size + 1
        val ivStart = saltStart + SALT_BYTES
        val spec = PBEKeySpec(password, header.copyOfRange(saltStart, ivStart), ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BYTES * 8, header.copyOfRange(ivStart, header.size)))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    // Value tags: unset, false, true, int32, UTF-8. No object deserialization or executable fields.
    internal fun pack(file: TransferFile): ByteArray {
        if (file.values.size !in 1..transferFields.size) invalid()
        val bytes = ByteArrayOutputStream()
        val output = DataOutputStream(bytes)
        output.writeByte(file.kind.wire)
        output.writeShort(file.values.size)
        for ((id, value) in file.values) {
            val field = transferFields[id] ?: invalid()
            if (!field.accepts(file.kind, value)) invalid()
            output.writeUTF(id) // Field identifiers are fixed ASCII.
            when (value) {
                null -> output.writeByte(0)
                false -> output.writeByte(1)
                true -> output.writeByte(2)
                is Int -> { output.writeByte(3); output.writeInt(value) }
                is String -> {
                    val encoded = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(value))
                    val data = ByteArray(encoded.remaining())
                    try {
                        encoded.get(data)
                        output.writeByte(4)
                        output.writeInt(data.size)
                        output.write(data)
                    } finally {
                        data.fill(0)
                    }
                }
                else -> invalid()
            }
            if (bytes.size() > MAX_BYTES - headerBytes - TAG_BYTES) throw TransferInvalid(TransferProblem.TooLarge)
        }
        return bytes.toByteArray()
    }

    internal fun unpack(bytes: ByteArray): TransferFile {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        try {
            val type = input.readUnsignedByte()
            val kind = TransferKind.entries.firstOrNull { it.wire == type } ?: invalid()
            val count = input.readUnsignedShort()
            if (count !in 1..transferFields.size) invalid()
            val values = LinkedHashMap<String, Any?>(count)
            repeat(count) {
                val id = input.readUTF()
                val field = transferFields[id] ?: invalid()
                if (values.containsKey(id)) invalid()
                val value = when (input.readUnsignedByte()) {
                    0 -> null
                    1 -> false
                    2 -> true
                    3 -> input.readInt()
                    4 -> {
                        val length = input.readInt()
                        if (length !in 0..input.available()) invalid()
                        val start = bytes.size - input.available()
                        if (input.skipBytes(length) != length) invalid()
                        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, length)).toString()
                    }
                    else -> invalid()
                }
                if (!field.accepts(kind, value)) invalid()
                values[id] = value
            }
            if (input.available() != 0) invalid()
            return TransferFile(kind, values)
        } catch (_: java.io.IOException) {
            invalid()
        }
    }

    private fun invalid(): Nothing = throw TransferInvalid(TransferProblem.Format)
}
