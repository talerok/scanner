package dev.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import dev.scanner.core.*
import dev.scanner.engine.DocAligner
import dev.scanner.engine.DocQuadNet
import dev.scanner.feature.capture.FrameInspector
import dev.scanner.feature.capture.Guidance
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class BoundaryPipelineTest {
    private val detector = DocQuadNet(InstrumentationRegistry.getInstrumentation().targetContext)
    private val side = FrameInspector.SIDE

    @After fun closeDetector() = detector.close()

    private fun gray(pixels: ByteArray) =
        PageFrame(
            pixels,
            IntArray(pixels.size) { (pixels[it].toInt() and 255) * 0x010101 },
            side,
            side,
        )

    private fun frame(dx: Int, dy: Int, background: Int): ByteArray =
        ByteArray(side * side) { i ->
            val x = i % side - dx
            val y = i / side - dy
            when {
                x < 12 && y < 12 -> 255
                x !in 40..199 || y !in 28..220 -> background
                y in 45..209 && (y - 45) % 9 == 0 && x in 50..189 -> 32
                else -> 232
            }.toByte()
        }

    @Test
    fun liveDetectionFollowsTremorAgainstLightBackground() {
        val inspector = FrameInspector()
        var visible = 0
        var segmented = 0
        var fired = false
        var worst = 0f
        for (i in 0 until 16) {
            val x = listOf(-2, 1, 2, -1)[i % 4]
            val y = listOf(1, -2, 2, 0)[i % 4]
            val pixels = frame(x, y, 210)
            val detected = detector.detect(gray(pixels), null)
            if (detected?.maskOverlap != null) segmented++
            val status = inspector.inspect(pixels, 100L * i, detected)
            if (status.current) {
                visible++
                val quad = requireNotNull(status.outline)
                fun at(u: Int, v: Int) = Point((u + x) / 255f, (v + y) / 255f)
                val truth = Quad(at(40, 28), at(199, 28), at(199, 220), at(40, 220))
                worst = maxOf(worst, quad.distanceTo(truth))
            }
            if (status.guidance == Guidance.READY) fired = true
        }
        android.util.Log.i(
            "BoundaryTest",
            "visible=$visible segmented=$segmented worst=$worst ready=$fired",
        )
        assertEquals(16, visible)
        assertTrue("Worst corner error = $worst", worst < .04f)
        assertTrue(fired)
    }

    @Test
    fun printedPortraitUsesBundledModelAndPreservesMargins() {
        val baseline = DocAligner(InstrumentationRegistry.getInstrumentation().targetContext)
        val width = 480
        val height = 640
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val sheet = Quad(Point(.1f, .075f), Point(.9f, .075f), Point(.9f, .925f), Point(.1f, .925f))
        for (background in
            listOf(
                0xff664931.toInt(),
                0xffb3bec8.toInt(),
                0xffdad6c8.toInt(),
                // Same luma (244) as the sheet. Only the RGB input shows the outer edge.
                Color.rgb(255, 255, 162),
            )) {
            canvas.drawColor(background)
            paint.color = Color.rgb(245, 245, 242)
            canvas.drawRect(48f, 48f, 432f, 592f, paint)
            paint.color = Color.BLACK
            paint.textSize = 19f
            canvas.drawText("Invoice 2026", 72f, 88f, paint)
            paint.textSize = 11f
            for (row in 0..28) {
                canvas.drawText(
                    "Item ${row+1}     Service description and quantity",
                    72f,
                    120f + row * 15,
                    paint,
                )
                canvas.drawText("14.20", 364f, 120f + row * 15, paint)
            }
            val colors = IntArray(width * height)
            image.getPixels(colors, 0, width, 0, 0, width, height)
            val luma =
                ByteArray(colors.size) { i ->
                    val c = colors[i]
                    ((77 * Color.red(c) + 150 * Color.green(c) + 29 * Color.blue(c)) shr 8).toByte()
                }
            val input = PageFrame(luma, colors, width, height)
            val result = requireNotNull(detector.detect(input, null))
            val comparison = baseline.detect(input, null)
            android.util.Log.i(
                "BoundaryTest",
                "mask=${result.maskOverlap} error=${result.quad.distanceTo(sheet)} baseline=${comparison?.quad?.distanceTo(sheet)}",
            )
            assertNotNull("No page mask on background $background", result.maskOverlap)
            assertTrue(result.toString(), result.quad.distanceTo(sheet) < .025f)
        }
        image.recycle()
    }

    @Test
    fun clipsOnlyExposedTableAndRejectsAnEmptyScene() {
        val image =
            ByteArray(side * side) {
                val x = it % side
                val y = it / side
                when {
                    y >= 210 -> 56 + (x * 19 + y * 5) % 70
                    x in 30..190 && y < 177 && y % 8 == 0 -> 60
                    else -> 248
                }.toByte()
            }
        val quad = requireNotNull(detector.detect(gray(image), null)).quad
        assertEquals(0f, quad.a.y, .01f)
        assertEquals(1f, quad.b.x, .01f)
        assertEquals(.82f, quad.c.y, .02f)
        assertEquals(.82f, quad.d.y, .02f)
        assertNull(detector.detect(gray(ByteArray(side * side) { 222.toByte() }), null))
    }
}
