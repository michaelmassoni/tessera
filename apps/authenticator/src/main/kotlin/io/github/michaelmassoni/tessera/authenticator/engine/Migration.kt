package io.github.michaelmassoni.tessera.authenticator.engine

import java.net.URLDecoder
import java.util.Base64

/**
 * Google Authenticator's "Transfer accounts" QR codes: `otpauth-migration://offline?data=…`, the
 * data a Base64 protobuf `MigrationPayload` (repeated `OtpParameters` = 1, version = 2,
 * batch_size = 3, batch_index = 4, batch_id = 5). Each `OtpParameters`: secret = 1 (bytes),
 * name = 2, issuer = 3, algorithm = 4 (1 SHA-1, 2 SHA-256, 3 SHA-512, 4 MD5), digits = 5 (1 six,
 * 2 eight), type = 6 (1 HOTP, 2 TOTP), counter = 7. Read by hand: two messages don't need a
 * protobuf library.
 */
object Migration {
    fun parse(
        uri: String,
        now: Long,
        newId: () -> String,
    ): Scanned? {
        val data =
            uri
                .substringAfter('?', "")
                .split('&')
                .firstOrNull { it.startsWith("data=") }
                ?.removePrefix("data=") ?: return null
        val bytes =
            runCatching {
                val b64 = URLDecoder.decode(data, "UTF-8").replace(' ', '+')
                Base64.getMimeDecoder().decode(b64)
            }.getOrNull() ?: return null
        return runCatching { payload(bytes, now, newId) }.getOrNull()
    }

    private fun payload(
        bytes: ByteArray,
        now: Long,
        newId: () -> String,
    ): Scanned {
        val accounts = mutableListOf<Account>()
        var size = 1
        var index = 0
        var batchId = 0
        Reader(bytes).fields { field, reader ->
            when (field) {
                1 -> otp(reader.bytes(), now, newId)?.let { accounts += it }
                3 -> size = reader.varint().toInt()
                4 -> index = reader.varint().toInt()
                5 -> batchId = reader.varint().toInt()
                else -> reader.skip()
            }
        }
        return if (size > 1) Scanned.TransferPart(accounts, index, size, batchId) else Scanned.Accounts(accounts)
    }

    private fun otp(
        bytes: ByteArray,
        now: Long,
        newId: () -> String,
    ): Account? {
        var secret = ByteArray(0)
        var name = ""
        var issuer = ""
        var algorithm: Algorithm? = Algorithm.Sha1
        var digits = 6
        var type = OtpType.Totp
        var counter = 0L
        Reader(bytes).fields { field, reader ->
            when (field) {
                1 -> {
                    secret = reader.bytes()
                }

                2 -> {
                    name = String(reader.bytes())
                }

                3 -> {
                    issuer = String(reader.bytes())
                }

                4 -> {
                    algorithm =
                        when (reader.varint().toInt()) {
                            0, 1 -> Algorithm.Sha1
                            2 -> Algorithm.Sha256
                            3 -> Algorithm.Sha512
                            else -> null
                        }
                }

                5 -> {
                    digits = if (reader.varint().toInt() == 2) 8 else 6
                }

                6 -> {
                    type = if (reader.varint().toInt() == 1) OtpType.Hotp else OtpType.Totp
                }

                7 -> {
                    counter = reader.varint()
                }

                else -> {
                    reader.skip()
                }
            }
        }
        val algo = algorithm ?: return null
        if (Account.problem(secret, type, digits, 30) != null) return null
        // Names come as "Issuer:account"; drop the issuer when it's repeated.
        val prefix = name.substringBefore(':', "").trim()
        val account =
            if (prefix.isNotEmpty() &&
                (issuer.isBlank() || prefix.equals(issuer.trim(), true))
            ) {
                name.substringAfter(':').trim()
            } else {
                name.trim()
            }
        return Account(newId(), issuer.trim().ifBlank { prefix }, account, secret, type, algo, digits, 30, counter, now)
    }

    /** The bits of the protobuf wire format these messages use. */
    private class Reader(
        private val bytes: ByteArray,
    ) {
        private var pos = 0
        private var wire = 0

        fun fields(each: (Int, Reader) -> Unit) {
            while (pos < bytes.size) {
                val key = varint().toInt()
                wire = key and 7
                each(key ushr 3, this)
            }
        }

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = bytes[pos++].toInt()
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                require(shift < 64)
            }
        }

        fun bytes(): ByteArray {
            require(wire == 2)
            val length = varint().toInt()
            require(length >= 0 && pos + length <= bytes.size)
            return bytes.copyOfRange(pos, pos + length).also { pos += length }
        }

        fun skip() {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> bytes()
                5 -> pos += 4
                else -> error("wire type $wire")
            }
        }
    }

    /** Writes a payload (for tests, and to check a round trip). */
    fun encode(
        accounts: List<Account>,
        size: Int = 1,
        index: Int = 0,
        batchId: Int = 0,
    ): String {
        val out = java.io.ByteArrayOutputStream()
        accounts.forEach { a ->
            val otp = java.io.ByteArrayOutputStream()
            otp.field(1, a.secret)
            otp.field(2, (if (a.issuer.isBlank()) a.name else "${a.issuer}:${a.name}").toByteArray())
            otp.field(3, a.issuer.toByteArray())
            otp.varintField(4, a.algorithm.ordinal + 1L)
            otp.varintField(5, if (a.digits == 8) 2 else 1)
            otp.varintField(6, if (a.type == OtpType.Hotp) 1 else 2)
            otp.varintField(7, a.counter)
            out.field(1, otp.toByteArray())
        }
        out.varintField(2, 1)
        out.varintField(3, size.toLong())
        out.varintField(4, index.toLong())
        out.varintField(5, batchId.toLong())
        val data = java.net.URLEncoder.encode(Base64.getEncoder().encodeToString(out.toByteArray()), "UTF-8")
        return "otpauth-migration://offline?data=$data"
    }

    private fun java.io.ByteArrayOutputStream.varint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7f.inv().toLong() == 0L) {
                write(v.toInt())
                return
            }
            write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
    }

    private fun java.io.ByteArrayOutputStream.varintField(
        field: Int,
        value: Long,
    ) {
        varint((field shl 3).toLong())
        varint(value)
    }

    private fun java.io.ByteArrayOutputStream.field(
        field: Int,
        value: ByteArray,
    ) {
        varint(((field shl 3) or 2).toLong())
        varint(value.size.toLong())
        write(value)
    }
}
