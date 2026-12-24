package dev.scanner.imaging

import dev.scanner.core.*
import java.nio.FloatBuffer
import org.junit.Assert.*
import org.junit.Test

class DocQuadCodecTest {
    private val codec = DocQuadCodec(.5f)
    private val cells = 64 * 64
    private val peaks = intArrayOf(20 + 6 * 64, 43 + 6 * 64, 43 + 57 * 64, 20 + 57 * 64)
    private val maps =
        FloatBuffer.wrap(FloatArray(cells * 4) { if (it % cells == peaks[it / cells]) 9f else -9f })
    private val mask =
        FloatBuffer.wrap(
            FloatArray(cells) { if (it % 64 in 20..43 && it / 64 in 6..57) 1f else -1f }
        )

    @Test
    fun restoresPortraitCoordinatesAndRejectsUnsupportedCorners() {
        val page = requireNotNull(codec.decode(maps, mask)).quad
        assertEquals(4.5f / 32, page.a.x, .001f)
        assertEquals(57.5f / 64, page.c.y, .001f)
        assertTrue(codec.overlap(page, mask) > .9f)
        assertNull(codec.decode(maps, FloatBuffer.allocate(cells)))
        assertNull(codec.decode(maps, FloatBuffer.wrap(FloatArray(cells) { 1f })))
        maps.put(peaks[0], Float.NaN)
        assertNull(codec.decode(maps, mask))
    }

    @Test
    fun rejectsPaddingAndMissingPeaks() {
        maps.put(peaks[0], .1f)
        assertNull(codec.decode(maps, mask))
        maps.put(6 * 64 + 3, 10f)
        assertNull(codec.decode(maps, mask))
    }

    @Test
    fun keepsRgbOrderAndBlackBarsInBothOrientations() {
        for (ratio in listOf(.5f, 2f)) {
            val frame = PageFrame(ByteArray(4), IntArray(4) { 0xffcc6633.toInt() }, 2, 2, ratio)
            val rgb = DocQuadCodec(ratio).encode(frame)
            val plane = 256 * 256
            val start = if (ratio < 1) 64 else 64 * 256
            assertEquals(0f, rgb[start - 1], 0f)
            assertEquals(.8f, rgb[start], .001f)
            assertEquals(.4f, rgb[plane + start], .001f)
            assertEquals(.2f, rgb[2 * plane + start], .001f)
            assertEquals(0f, rgb.last(), 0f)
        }
    }
}
