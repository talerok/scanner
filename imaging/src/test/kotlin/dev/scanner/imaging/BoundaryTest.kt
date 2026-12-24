package dev.scanner.imaging

import dev.scanner.core.*
import org.junit.Assert.*
import org.junit.Test

class BoundaryTest {
    private val side = 256
    private val target =
        Quad(Point(.13f, .06f), Point(.89f, .13f), Point(.82f, .91f), Point(.08f, .83f))

    private fun scene(quad: Quad, paper: Int, table: Int): ByteArray {
        val points = quad.corners
        return ByteArray(side * side) {
            val u = (it % side) / (side - 1f)
            val v = (it / side) / (side - 1f)
            val p = Point(u, v)
            val inside =
                points.indices.all { i ->
                    (points[(i + 1) % 4] - points[i]).cross(p - points[i]) >= 0
                }
            when {
                u < .045 && v < .06 -> 255
                inside && u in 0.25f..0.70f && v in 0.23f..0.69f && (it / side) % 10 == 0 -> 60
                inside -> paper
                else -> table
            }.toByte()
        }
    }

    @Test
    fun refinesOffCenterCornersOverLightDarkAndInvertedBackgrounds() {
        val proposed =
            Quad(Point(.15f, .08f), Point(.85f, .12f), Point(.80f, .92f), Point(.09f, .84f))
        for (table in listOf(55, 191, 238)) {
            val pixels = scene(target, 208, table)
            val found = requireNotNull(BoundaryFinder(pixels, side, side).locate(proposed))
            assertEquals(4, found.straightSides)
            assertTrue("$table $found", found.quad.distanceTo(target) < .014f)
        }
    }

    @Test
    fun recoversFromMissingNeuralEstimateAndUsesOnlyConfirmedCameraHints() {
        val pixels = scene(target, 210, 65)
        val finder = BoundaryFinder(pixels, side, side)
        assertTrue(requireNotNull(finder.locate(null)).quad.distanceTo(target) < .02f)
        assertTrue(requireNotNull(finder.locate(null, target)).quad.distanceTo(target) < .02f)
        assertNull(BoundaryFinder(ByteArray(side * side), side, side).locate(null, target))
    }

    @Test
    fun partialPageKeepsUnseenMarginsAndRemovesTheTable() {
        val expected = Quad(Point(0f, 0f), Point(1f, 0f), Point(1f, .81f), Point(0f, .82f))
        val guess = Quad(Point(0f, 0f), Point(1f, 0f), Point(1f, .80f), Point(0f, .84f))
        val pixels = scene(expected, 239, 57)
        val found = requireNotNull(BoundaryFinder(pixels, side, side).partial(guess))
        assertEquals(1, found.straightSides)
        assertTrue(found.quad.distanceTo(expected) < .01f)
        assertEquals(0f, found.quad.a.x, 0f)
        assertEquals(1f, found.quad.b.x, 0f)
    }

    @Test
    fun flatPageDoesNotInheritNeuralDistortion() {
        val mesh =
            Mesh.sample(31, 45) { x, y ->
                Point(
                    .10f + x * .78f,
                    .1f + y * .78f + .035f * kotlin.math.sin(x * Math.PI).toFloat(),
                )
            }
        val selection = CropSelection(scene(target, 210, 55), side, side)
        assertEquals(Crop.Manual(target), selection.choose(PageBoundary(target, 4), mesh))
        assertEquals(
            Crop.Full,
            CropSelection(ByteArray(side * side), side, side).choose(null, mesh),
        )
    }
}
