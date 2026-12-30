package `in`.home.tvremote

import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.min

/**
 * Which way up an MP4 is shown is nine numbers in its header, which players follow. Turning a video means sending other numbers
 * in the same place; the picture itself, and the file on the phone, stay as they are.
 */
class Mp4Turner private constructor(/** Where the numbers are in the file. */ val at: Long, private val now: ByteBuffer) {
    /** The numbers for this many quarter turns clockwise from how the video is shown now. */
    fun turned(quarters: Int): ByteArray {
        // Across and down, for a step right and a step down in the stored picture. This keeps mirrored videos mirrored.
        var a = now.getInt(0); var b = now.getInt(4); var c = now.getInt(12); var d = now.getInt(16)
        repeat(quarters) { val oldA = a; val oldC = c; a = -b; b = oldA; c = -d; d = oldC }
        val width = now.getInt(NUMBERS); val height = now.getInt(NUMBERS + 4)
        fun side(n: Int, length: Int) = if (n < 0) length else 0 // moves the turned picture back into view
        return ByteBuffer.allocate(NUMBERS).putInt(a).putInt(b).putInt(0).putInt(c).putInt(d).putInt(0)
            .putInt(side(a, width) + side(c, height)).putInt(side(b, width) + side(d, height)).putInt(0x40000000).array()
    }

    companion object {
        const val NUMBERS = 36
        private class Box(val type: String, val start: Long, val end: Long)

        /** Null for anything that isn't an MP4 with a picture. */
        fun find(file: VideoFile): Mp4Turner? = try {
            fun read(at: Long, count: Int) = ByteBuffer.wrap(ByteArray(count).also { file.open(at).use { video -> DataInputStream(video).readFully(it) } })
            fun boxes(from: Long, to: Long) = sequence {
                var at = from
                var most = 1000
                while (at + 8 <= to && most-- > 0) {
                    val head = read(at, min(16, to - at).toInt())
                    val short = head.getInt(0).toLong() and 0xFFFFFFFF
                    val size = when (short) { 0L -> to - at; 1L -> head.getLong(8); else -> short }
                    val start = at + if (short == 1L) 16 else 8
                    if (at + size !in start..to) break
                    yield(Box(String(head.array(), 4, 4, Charsets.ISO_8859_1), start, at + size))
                    at += size
                }
            }
            fun Box.inside(type: String) = boxes(start, end).filter { it.type == type }
            boxes(0, file.size).first { it.type == "moov" }.inside("trak")
                .first { track -> track.inside("mdia").first().inside("hdlr").first().let { String(read(it.start + 8, 4).array()) == "vide" } }
                .inside("tkhd").first().let { about ->
                    val at = about.start + if (read(about.start, 1).get(0).toInt() == 0) 40 else 52
                    val numbers = read(at, NUMBERS + 8)
                    // Only plain turns and mirrors; anything slanted or stretched is left alone.
                    val sizes = listOf(0, 4, 12, 16).map { numbers.getInt(it) }
                    if (sizes.count { it == 0 } == 2 && sizes.all { it == 0 || it == 0x10000 || it == -0x10000 }) Mp4Turner(at, numbers) else null
                }
        } catch (e: IOException) { null } catch (e: NoSuchElementException) { null } catch (e: IndexOutOfBoundsException) { null }
    }
}
