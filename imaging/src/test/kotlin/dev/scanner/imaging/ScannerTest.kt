package dev.scanner.imaging

import dev.scanner.core.*
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class ScannerTest {
    @Test
    fun reorderAndRemovalPreserveSelectedPage() {
        val pages = List(3) { Page(PageId(), Crop.Full) }
        val draft = Draft(pages, 1).move(2)
        assertEquals(pages[1], draft.current)
        assertEquals(pages[2], draft.remove().current)
        assertEquals(Draft(), draft.remove().remove().remove())
        assertEquals(pages[0], generateSequence(pages[0], Page::rotated).elementAt(4))
        assertThrows(IllegalArgumentException::class.java) { draft.replace(pages[0]) }
    }

    @Test
    fun perspectiveMapsCornersAndKeepsStraightLinesStraight() {
        val quad = Quad(Point(.22f, .1f), Point(.74f, .13f), Point(.96f, .9f), Point(.02f, .85f))
        val grid = quad.perspective()
        assertTrue(grid.plausible())
        quad.corners.zip(grid.corners.corners).forEach { (expected, actual) ->
            assertEquals(expected.x, actual.x, .00001f)
            assertEquals(expected.y, actual.y, .00001f)
        }
        val origin = grid[0, 27]
        val direction = grid[64, 27] - origin
        for (x in 1..63) assertTrue(abs(direction.cross(grid[x, 27] - origin)) < .00001f)
        assertEquals(quad, quad.moving(0, Point(1f, 1f)))
    }

    @Test
    fun invalidNetworksCannotInvertOrCollapseTheSheet() {
        assertFalse(Mesh.sample(3, 3) { x, y -> Point(x, if (y == .5f) 1f else y) }.plausible())
        assertFalse(Mesh.sample(3, 3) { x, y -> Point(x * .2f, y * .2f) }.plausible())
        assertFalse(
            Mesh.sample(3, 3) { x, y -> Point(if (x == .5f) Float.NaN else x, y) }.plausible()
        )
    }

    @Test
    fun originalPreservesPixelsIncludingOuterEdges() {
        val input = IntArray(73 * 111) { -0x1000000 or (it * 7837 and 0xffffff) }
        val output = IntArray(input.size)
        Raster(input, 73, 111).render(Quad.Full.perspective(), Filter.ORIGINAL) { row, pixels ->
            pixels.copyInto(output, row * 73)
        }
        assertArrayEquals(input, output)
    }

    @Test
    fun correctsCurvedBaseline() {
        val width = 321
        val height = 401
        fun bend(x: Float) = .045f * sin(x * Math.PI).toFloat()
        val mesh = Mesh.sample(31, 45) { x, y -> Point(x, .05f + y * .9f + bend(x)) }
        val source =
            IntArray(width * height) { i ->
                val y = i / width / (height - 1f)
                val x = i % width / (width - 1f)
                if (abs(y - .5f - bend(x)) <= .006f) -0x1000000 else -1
            }
        val (w, h) = mesh.size(width, height)
        val totals = IntArray(h)
        Raster(source, width, height).render(mesh, Filter.ORIGINAL) { row, pixels ->
            totals[row] = pixels.count { (it and 255) < 70 }
        }
        assertTrue(totals[h / 2] > w * .98)
        assertEquals(0, totals[h / 2 + 10])
    }

    @Test
    fun backgroundRemovalMaintainsDarkInkAndColouredStamps() {
        val paper = IntArray(160 * 160) { 0xff9ec4fa.toInt() }
        paper[7] = 0xff112238.toInt()
        paper[12] = 0xff960c24.toInt()
        Raster(paper, 160, 160).render(Quad.Full.perspective(), Filter.PAPER) { row, pixels ->
            if (row == 0) {
                assertEquals(-1, pixels[3])
                assertTrue((pixels[7] and 255) < 60)
                assertTrue((pixels[12] ushr 16 and 255) > 200 && (pixels[12] and 255) < 50)
            }
        }
    }

    @Test
    fun trimsOutsideShadowButDoesNotFollowIsolatedInk() {
        val photo =
            IntArray(500 * 500) {
                if (it % 500 >= 493 || it < 4800 && it % 500 < 50) -0x1000000 else -1
            }
        val grid = PaperEdges(500, 500, photo).refine(Quad.Full.perspective())
        assertTrue(grid.corners.b.x in 0.98f..0.988f)
        assertEquals(Point(0f, 0f), grid.corners.a)
    }
}
