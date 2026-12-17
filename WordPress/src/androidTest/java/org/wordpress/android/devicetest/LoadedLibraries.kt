package org.wordpress.android.devicetest

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Names the packaged native libraries that are in this process's memory. Libraries load straight from the APK, so
 * the memory map lists only the APK and an offset, which this matches to the library stored at that offset.
 */
object LoadedLibraries {
    fun names(): Set<String> {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationInfo
        val maps = File("/proc/self/maps").readLines()
        return (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).flatMap { apk ->
            val offsets = maps.filter { it.endsWith(apk) }.map { it.split(WHITESPACE)[OFFSET_COLUMN].toLong(HEX) }
            storedLibraries(apk).filter { (_, range) -> offsets.any { it in range } }.map { it.first }
        }.toSet()
    }

    /** Reads the APK's central directory, because java.util.zip doesn't say where an entry is stored. */
    private fun storedLibraries(apk: String): List<Pair<String, LongRange>> = RandomAccessFile(apk, "r").use { file ->
        val tail = file.read(maxOf(0, file.length() - MAX_END_RECORD), minOf(file.length(), MAX_END_RECORD).toInt())
        val end = (tail.capacity() - END_RECORD downTo 0).first { tail.getInt(it) == END_SIGNATURE }
        val directory = file.read(tail.getInt(end + 16).toUInt().toLong(), tail.getInt(end + 12))
        buildList {
            var at = 0
            while (at < directory.capacity() && directory.getInt(at) == ENTRY_SIGNATURE) {
                val nameLength = directory.getShort(at + 28).toInt()
                val name = String(directory.array(), at + ENTRY_HEADER, nameLength)
                if (name.startsWith("lib/") && name.endsWith(".so")) {
                    val header = directory.getInt(at + 42).toUInt().toLong()
                    val local = file.read(header, LOCAL_HEADER)
                    val start = header + LOCAL_HEADER + local.getShort(26) + local.getShort(28)
                    add(name.substringAfterLast('/') to start until start + directory.getInt(at + 20))
                }
                at += ENTRY_HEADER + nameLength + directory.getShort(at + 30) + directory.getShort(at + 32)
            }
        }
    }

    private infix fun Pair<String, Long>.until(end: Long) = first to (second until end)

    private fun RandomAccessFile.read(position: Long, length: Int): ByteBuffer {
        val bytes = ByteArray(length)
        seek(position)
        readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    private val WHITESPACE = Regex("\\s+")
    private const val OFFSET_COLUMN = 2
    private const val HEX = 16
    private const val END_SIGNATURE = 0x06054b50
    private const val ENTRY_SIGNATURE = 0x02014b50
    private const val END_RECORD = 22
    private const val MAX_END_RECORD = 65_557L
    private const val ENTRY_HEADER = 46
    private const val LOCAL_HEADER = 30
}
