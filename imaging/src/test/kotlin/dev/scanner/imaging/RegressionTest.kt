package dev.scanner.imaging

import dev.scanner.core.Filter
import dev.scanner.core.Point
import dev.scanner.core.Quad
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class RegressionTest {
    private fun render(pixels: IntArray, filter: Filter): IntArray {
        val result = IntArray(pixels.size)
        val raster = Raster(pixels, 320, 320)
        val mesh = Quad.Full.perspective()
        val shadow =
            if (filter == Filter.SHADOW) {
                val input = raster.modelInput(mesh, 32)
                ShadowMap.estimate(input, input, 32)
            } else null
        raster.render(mesh, filter, shadow) { y, row ->
            row.copyInto(result, y * row.size)
        }
        return result
    }

    @Test
    fun alphaCompositesOnWhite() {
        val input = IntArray(320 * 320)
        input[21] = 0xff000000.toInt()
        input[22] = 0x80000000.toInt()
        for (filter in Filter.entries) {
            val result = render(input, filter)
            assertEquals(-1, result[0])
            assertEquals(0xff000000.toInt(), result[21])
            if (filter == Filter.ORIGINAL) assertEquals(0xff7f7f7f.toInt(), result[22])
        }
    }

    @Test
    fun keepBlueFill() {
        val input = IntArray(320 * 320) { -1 }
        for (y in 90 until 230) for (x in 90 until 230) input[y * 320 + x] = 0xff88aacc.toInt()
        val output = render(input, Filter.PAPER)
        for (y in 90 until 230) for (x in 90 until 230) {
            val pixel = output[y * 320 + x]
            assertTrue((pixel and 255) - (pixel ushr 16 and 255) > 40)
        }
    }

    @Test
    fun rejectOutsideAndExcessiveLocalStretch() {
        assertFalse(Mesh.sample(31, 45) { x, y -> Point(x * 1.1f - .05f, y) }.plausible())
        assertFalse(
            Mesh.sample(31, 45) { x, y -> Point(if (x == 0f) x else .7f + x * .3f, y) }.plausible()
        )
    }

    @Test
    fun manualAdjustmentRetainsCurvature() {
        val initial =
            Mesh.sample(31, 45) { x, y ->
                Point(.1f + .8f * x, .1f + .7f * y + .08f * sin(Math.PI * x).toFloat())
            }
        val target = initial.corners.moving(0, Point(.16f, .14f))
        val moved = requireNotNull(initial.adjusted(target))
        assertEquals(.16f, moved[0, 0].x, .0001f)
        assertEquals(.08f, moved[15, 0].y - (moved[0, 0].y + moved[30, 0].y) / 2, .0001f)
    }
}
