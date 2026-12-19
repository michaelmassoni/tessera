package io.github.michaelmassoni.tessera.authenticator.engine

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** RFC 4648 Base32, the alphabet authenticator keys are written in. */
object Base32 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /**
     * The key's bytes, or null if it isn't Base32. Lenient as people type keys: case, spaces,
     * dashes and padding don't matter.
     */
    fun decode(text: String): ByteArray? {
        val clean = text.uppercase().filterNot { it.isWhitespace() || it == '-' || it == '=' }
        if (clean.isEmpty()) return null
        val out = java.io.ByteArrayOutputStream(clean.length * 5 / 8)
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = ALPHABET.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        // A lone trailing character can't make a byte. Spare bits after the last byte are ignored,
        // as Google Authenticator does: sites that pick random Base32 letters leave them set.
        if (bits >= 5) return null
        return out.toByteArray()
    }

    /** Unpadded, upper case (as `otpauth://` links carry keys). */
    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                out.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) out.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }
}

/** Keys are stored as Base32 text, so the vault's JSON reads like an export. */
object Base32Serializer : KSerializer<ByteArray> {
    override val descriptor = PrimitiveSerialDescriptor("Base32", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: ByteArray,
    ) = encoder.encodeString(Base32.encode(value))

    override fun deserialize(decoder: Decoder): ByteArray = Base32.decode(decoder.decodeString()) ?: ByteArray(0)
}
