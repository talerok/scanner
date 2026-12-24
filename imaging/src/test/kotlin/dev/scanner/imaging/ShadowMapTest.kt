package dev.scanner.imaging

import dev.scanner.core.Filter
import dev.scanner.core.Point
import dev.scanner.core.Quad
import org.junit.Assert.*
import org.junit.Test

class ShadowMapTest {
    @Test
    fun rectifiedModelInputHasRgbPlanesAndUsesTheCrop() {
        val pixels =
            IntArray(512 * 512) { i ->
                if (i % 512 < 256) 0xffcc3300.toInt() else 0xff0033cc.toInt()
            }
        val tensor = Raster(pixels, 512, 512).modelInput(Quad.Full.perspective(), 256)
        val plane = 256 * 256
        assertEquals(plane * 3, tensor.size)
        assertEquals(.8f, tensor[0], .001f)
        assertEquals(.2f, tensor[plane], .001f)
        assertEquals(0f, tensor[2 * plane], .001f)
        assertEquals(.8f, tensor.last(), .001f)
        val right = Quad(Point(.55f, 0f), Point(1f, 0f), Point(1f, 1f), Point(.55f, 1f))
        val crop = Raster(pixels, 512, 512).modelInput(right.perspective(), 256)
        assertEquals(0f, crop[0], .001f)
        assertEquals(.8f, crop[2 * plane], .001f)
    }

    @Test
    fun exposureCorrectsShadeWithoutReplacingStrokesOrBleachingMarks() {
        val pixels = IntArray(720 * 720) { if (it % 720 < 360) 0xff868686.toInt() else -1 }
        for (row in 0 until 720) pixels[row * 720 + 85] = 0xff000000.toInt()
        pixels[630] = 0xffbb1930.toInt()
        val raster = Raster(pixels, 720, 720)
        val mesh = Quad.Full.perspective()
        val input = raster.modelInput(mesh, 128)
        // The small network output deliberately has neither the signature nor the red mark.
        val shadows = ShadowMap.estimate(input, FloatArray(input.size) { 1f }, 128)
        raster.render(mesh, Filter.SHADOW, shadows) { row, line ->
            assertEquals(720, line.size)
            assertEquals(0xff000000.toInt(), line[85])
            assertTrue((line[200] and 255) > 238)
            assertTrue((line[86] and 255) > 230)
            if (row == 0) {
                val red = line[630] ushr 16 and 255
                val green = line[630] ushr 8 and 255
                assertTrue(red - green > 100)
            }
        }
    }

    @Test
    fun rejectsInvalidTensors() {
        val src = FloatArray(12) { .5f }
        assertThrows(IllegalArgumentException::class.java) {
            ShadowMap.estimate(src, FloatArray(12) { Float.NaN }, 2)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ShadowMap.estimate(src, FloatArray(11), 2)
        }
    }
}
