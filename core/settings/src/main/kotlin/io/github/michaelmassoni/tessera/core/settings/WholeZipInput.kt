package io.github.michaelmassoni.tessera.core.settings

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * A zip read as a stream that must be whole: reaching the end of one that was cut off throws
 * [RestoreRefused] (Incomplete).
 *
 * `ZipInputStream` can't tell: it stops quietly when the file ends between two entries. But every zip,
 * so also every backup made before this check, finishes with a record that says where the zip's
 * directory is and how long it is, and that must add up to the length of the file.
 */
internal class WholeZipInput(
    private val input: InputStream,
) : InputStream() {
    /** The last [END] bytes read; the oldest is at [length] mod [END]. */
    private val tail = ByteArray(END)
    private var length = 0L

    override fun read(): Int {
        val b = input.read()
        if (b < 0) return ended()
        tail[(length++ % END).toInt()] = b.toByte()
        return b
    }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int {
        val n = input.read(b, off, len)
        if (n < 0) return ended()
        for (i in maxOf(0, n - END) until n) tail[((length + i) % END).toInt()] = b[off + i]
        length += n
        return n
    }

    override fun close() = input.close()

    /** Reads what's left, which checks the end. */
    fun readToEnd() {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        do {
            val n = read(buffer)
        } while (n >= 0)
    }

    private fun ended(): Int {
        val end = ByteArray(END) { tail[((length + it) % END).toInt()] }
        if (!isEnd(end, length)) throw RestoreRefused(RestoreRefused.Reason.Incomplete)
        return -1
    }

    companion object {
        /** The size of a zip's end record (backups have no comment after it). */
        private const val END = 22
        private const val SIGNATURE = 0x06054b50L
        private const val DIRECTORY_SIZE = 12
        private const val DIRECTORY_OFFSET = 16
        private const val ZIP64 = 0xFFFFFFFFL
        private const val ENTRIES = 10
        private const val ZIP64_ENTRIES = 0xFFFFL

        /** Whether [file] is a zip that wasn't cut off. */
        fun isWhole(file: File): Boolean {
            if (file.length() < END) return false
            val end = ByteArray(END)
            RandomAccessFile(file, "r").use {
                it.seek(it.length() - END)
                it.readFully(end)
            }
            return isEnd(end, file.length())
        }

        private fun isEnd(
            end: ByteArray,
            length: Long,
        ): Boolean {
            if (length < END || end.number(0, 4) != SIGNATURE) return false
            val size = end.number(DIRECTORY_SIZE, 4)
            val offset = end.number(DIRECTORY_OFFSET, 4)
            // Over 4 GB or 65,535 files: the real numbers are in the zip64 records before this one.
            if (size == ZIP64 || offset == ZIP64 || end.number(ENTRIES, 2) == ZIP64_ENTRIES) return true
            return offset + size + END == length
        }

        /** A little-endian number of [bytes] bytes. */
        private fun ByteArray.number(
            at: Int,
            bytes: Int,
        ): Long = (bytes - 1 downTo 0).fold(0L) { n, i -> (n shl 8) or (this[at + i].toLong() and 0xFF) }
    }
}
