package dev.scanner.imaging

import dev.scanner.core.*
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ArbGeometryTest {
    @Test
    fun normalizationMatchesReferenceWithPartialVisibility() {
        val page =
            Mesh.sample(31, 45) { x, y ->
                Point(
                    .12f + .78f * x + .19f * y + .04f * x * y,
                    .02f + .1f * x + .75f * y + .035f * sin(x * PI).toFloat(),
                )
            }
        // recAffineFromGrid in the authors' browser_onnx.js, transformed to unit coordinates.
        val expected =
            listOf(
                Point(.0686559f, -.0149381f),
                Point(.9436833f, .1011832f),
                Point(.2999077f, .8231858f),
                Point(1.1749351f, .9393071f),
            )
        val grid = requireNotNull(ArbGeometry.viewport(page))
        for (i in expected.indices) {
            assertEquals(expected[i].x, grid[i % 2, i / 2].x, .00001f)
            assertEquals(expected[i].y, grid[i % 2, i / 2].y, .00001f)
        }
        assertNull(ArbGeometry.viewport(Mesh.sample(31, 45) { x, _ -> Point(x, .5f) }))
        assertNull(ArbGeometry.viewport(Mesh.sample(31, 45) { _, y -> Point(Float.NaN, y) }))
    }

    @Test
    fun extrapolatesAffineButReflectsResidualCoordinates() {
        val location = Mesh.sample(31, 45) { x, y -> Point(.1f + .8f * x, .25f + .5f * y) }
        val viewport = requireNotNull(ArbGeometry.viewport(location))
        val projected =
            ArbGeometry.project(
                viewport,
                Mesh.sample(31, 45) { x, y ->
                    Point(.03f + .94f * x, .03f + .94f * y)
                },
            )
        assertTrue(projected.corners.distanceTo(location.corners) < 1e-5f)
        val residual = Mesh.sample(3, 3) { x, y -> Point(x * 1.2f - .1f, y) }
        val result = ArbGeometry.compose(projected, residual)
        assertEquals(.18f, result[0, 0].x, .0001f)
        assertEquals(.82f, result[2, 2].x, .0001f)
        assertEquals(.5f, result[1, 1].y, .0001f)
    }

    @Test
    fun samplesRgbPlanesWithZeroPaddingAndAlignedCorners() {
        val pixels = intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), -1)
        val frame = PageFrame(ByteArray(4), pixels, 2, 2)
        val input = GridInput(frame, 3, 3)
        input.fill()
        for (i in listOf(4, 13, 22)) assertEquals(.5f, input.rgb[i], .001f)
        input.fill(Mesh.sample(2, 2) { x, y -> Point(2 * x - 1, y) })
        assertEquals(0f, input.rgb[0], 0f)
        assertEquals(1f, input.rgb[1], 0f)
        assertEquals(1f, input.rgb[9 + 2], 0f)
        assertEquals(1f, input.rgb[18 + 7], 0f)
    }

    @Test
    fun straightFitsDoNotVetoMeasuredCurvature() {
        val size = 400
        fun bend(x: Float) = .04f * sin(PI * x).toFloat()
        val mesh = Mesh.sample(31, 45) { x, y -> Point(.1f + .8f * x, .1f + .8f * y + bend(x)) }
        val pixels =
            ByteArray(size * size) {
                val u = (it % size / (size - 1f) - .1f) / .8f
                val v = it / size / (size - 1f) - bend(u)
                if (u in 0f..1f && v in 0.1f..0.9f) 235.toByte() else 55
            }
        val boundary = PageBoundary(mesh.corners, 4)
        assertEquals(Crop.Auto, CropSelection(pixels, size, size).choose(boundary, mesh))
        assertEquals(
            Crop.Manual(mesh.corners),
            CropSelection(ByteArray(pixels.size), size, size).choose(boundary, mesh),
        )
        val textBlock =
            PageBoundary(
                Quad(Point(.3f, .3f), Point(.7f, .3f), Point(.7f, .7f), Point(.3f, .7f)),
                0,
            )
        assertEquals(Crop.Full, CropSelection(pixels, size, size).choose(textBlock, mesh))
    }

    @Test
    fun trimsLocalDarkRimWithoutMovingNotesOrCenter() {
        val size = 801
        val mesh = Mesh.sample(31, 45) { x, y -> Point(.1f + .8f * x, .1f + .8f * y) }
        val photo =
            IntArray(size * size) {
                val x = it % size
                val y = it / size
                val table = x in 270..415 && y < 89
                val handwrittenMark = x in 500..525 && y in 79..91
                if (table || handwrittenMark) -0x1000000 else -1
            }
        val adjusted = PaperEdges(size, size, photo).refine(mesh)
        assertTrue(adjusted[12, 0].y > .111f)
        assertEquals(mesh[20, 0], adjusted[20, 0])
        assertEquals(mesh[12, 22], adjusted[12, 22])
        assertEquals(mesh.corners, adjusted.corners)
    }
}
