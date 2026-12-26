package dev.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import dev.scanner.core.*
import dev.scanner.engine.*
import dev.scanner.imaging.Mesh
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class ArbDrTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val width = 720
    private val height = 960

    private fun sheet(): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val flat = Bitmap.createBitmap(576, 800, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        with(Canvas(flat)) {
            drawColor(Color.WHITE)
            paint.color = Color.BLACK
            paint.textSize = 17f
            for (row in 0..27) drawText(
                "Document 2026    The quick brown fox jumps over the lazy dog.",
                23f,
                51f + 25 * row,
                paint,
            )
        }
        // Curve glyphs and sheet boundaries by the same amount at every x coordinate.
        bitmap.eraseColor(Color.rgb(65, 48, 36))
        val strip = IntArray(flat.height)
        for (x in 0 until flat.width) {
            val dy = (34 * sin(x * PI / (flat.width - 1))).toInt()
            flat.getPixels(strip, 0, 1, x, 0, 1, flat.height)
            bitmap.setPixels(strip, 0, 1, 72 + x, 54 + dy, 1, flat.height)
        }
        flat.recycle()
        return bitmap
    }

    @Test
    fun bundledCascadeLocatesAndUnbendsAPrintedPageWithoutFallback() {
        val bitmap = sheet()
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        val frame = PageFrame(ByteArray(pixels.size), pixels, width, height)
        val grid =
            ArbDr(app).use { model ->
                model.prepare()
                val first = requireNotNull(model.detect(frame))
                val repeated = requireNotNull(model.detect(frame))
                assertTrue(first.corners.distanceTo(repeated.corners) < .001f)
                first
            }
        val expected =
            Quad(Point(.1f, .05625f), Point(.9f, .05625f), Point(.9f, .88958f), Point(.1f, .88958f))
        assertTrue(grid.plausible())
        assertEquals(31, grid.columns)
        assertEquals(45, grid.rows)
        assertTrue(grid.corners.toString(), grid.corners.distanceTo(expected) < .045f)
        val bend = grid[15, 22].y - (grid[0, 22].y + grid[30, 22].y) / 2
        assertTrue("Center displacement $bend", bend in 0.012f..0.065f)
    }

    @Test
    fun unusableGridRequiresMeasuredEdgesForPerspectiveCrop() {
        val root = File(app.cacheDir, "crop-${System.nanoTime()}").apply { mkdirs() }
        try {
            val file = File(root, "page.png")
            val page = sheet()
            file.outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
            page.recycle()
            val quad = Quad(Point(.1f, .1f), Point(.9f, .1f), Point(.9f, .9f), Point(.1f, .9f))
            val failures =
                listOf(
                    DocumentDewarper { throw UnsatisfiedLinkError("Test failure") },
                    DocumentDewarper { Mesh.sample(3, 3) { x, y -> Point(1 - x, y) } },
                    DocumentDewarper { null },
                )
            val grid = File(root, "page.grid")
            for (model in failures) {
                for (boundary in listOf(PageBoundary(quad, 4), PageBoundary(quad, 0, .95f), null)) {
                    val engine = ScanEngine(model, { _, _ -> boundary }, FseNet(app))
                    val expected =
                        if (boundary?.straightSides == 4) Crop.Manual(quad) else Crop.Full
                    assertEquals(expected, engine.analyze(file, grid))
                    assertFalse(grid.exists())
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun upgradeRemovesOnlyExtractedModelFiles() {
        val root = File(app.cacheDir, "upgrade-${System.nanoTime()}").apply { mkdirs() }
        try {
            val directory = File(root, "uvdoc-39c8284d").apply { mkdirs() }
            val old =
                listOf(
                    "UVDoc_grid.onnx",
                    "UVDoc_grid.onnx.data",
                    "UVDoc_grid.onnx.tmp",
                    "UVDoc_grid.onnx.data.tmp",
                )
            for (name in old) File(directory, name).writeText("old")
            val unrelated = File(directory, "keep.grid").apply { writeText("keep") }
            removeObsoleteWeights(root)
            assertTrue(old.none { File(directory, it).exists() })
            assertEquals("keep", unrelated.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun savedDraftRendersFromItsOriginalGridWithoutInference() {
        val root = File(app.cacheDir, "saved-grid-${System.nanoTime()}").apply { mkdirs() }
        try {
            val photo = File(root, "page.png")
            val bitmap = sheet()
            photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val grid = File(root, "page.grid")
            DataOutputStream(grid.outputStream().buffered()).use { data ->
                data.writeInt(31)
                data.writeInt(45)
                for (y in 0 until 45) for (x in 0 until 31) {
                    data.writeFloat(.1f + .8f * x / 30)
                    data.writeFloat(.1f + .8f * y / 44)
                }
            }
            val engine =
                ScanEngine(
                    { throw AssertionError("Unexpected inference") },
                    { _, _ -> throw AssertionError("Unexpected detection") },
                    FseNet(app),
                )
            val output =
                engine.render(photo, grid, Page(PageId(), Crop.Auto, Filter.ORIGINAL), height)
            assertEquals(576, output.width)
            assertEquals(768, output.height)
            output.recycle()
        } finally {
            root.deleteRecursively()
        }
    }
}
