package dev.scanner.feature.capture

import dev.scanner.core.*
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class FrameInspectorTest {
    private val n = FrameInspector.SIDE

    private fun boundary(x: Float = .15f) =
        PageBoundary(
            Quad(Point(x, .1f), Point(x + .65f, .14f), Point(x + .68f, .9f), Point(x, .87f)),
            4,
        )

    private val paper = ByteArray(n * n) { if ((it / n) % 9 == 0) 37 else 210.toByte() }

    @Test
    fun smallHandTremorDoesNotHideOutlineOrBlockAuto() {
        val inspector = FrameInspector()
        var last = FrameQuality(Guidance.FRAME)
        for (i in 0..10) {
            val x = if (i % 2 == 0) .14f else .16f
            val movingText =
                ByteArray(n * n) { j -> paper[(j + if (i % 2 == 0) 0 else 2 * n) % paper.size] }
            last = inspector.inspect(movingText, 100L * i, boundary(x))
            assertTrue(last.current)
            assertNotNull(last.outline)
            if (i > 3) assertEquals(.15f, last.outline!!.a.x, .007f)
            if (i < 7) assertNotEquals(Guidance.READY, last.guidance)
        }
        assertEquals(Guidance.READY, last.guidance)
        val missed = inspector.inspect(paper, 1100, null)
        assertFalse(missed.current)
        assertNotNull(missed.outline)
        assertEquals(missed.outline, inspector.recentOutline(1230))
        assertNull(inspector.recentOutline(1330))
        assertNotEquals(Guidance.READY, missed.guidance)
        assertNull(inspector.inspect(paper, 1400, null).outline)
    }

    @Test
    fun panTracksWithoutShootingAndDoesNotCarryAcrossPause() {
        val inspector = FrameInspector()
        for (i in 0..17) {
            val result = inspector.inspect(paper, i * 100L, boundary(.05f + .012f * i))
            assertNotNull(result.outline)
            assertNotEquals(Guidance.READY, result.guidance)
        }
        assertEquals(Guidance.HOLD, inspector.inspect(paper, 4000, boundary()).guidance)
        assertEquals(Guidance.DARK, inspector.inspect(ByteArray(n * n), 4200, null).guidance)
        assertEquals(
            Guidance.GLARE,
            inspector.inspect(ByteArray(n * n) { -1 }, 4400, null).guidance,
        )
    }

    @Test
    fun featurelessAndPartialPagesNeverFire() {
        val inspector = FrameInspector()
        for (i in 0..12) {
            assertEquals(
                Guidance.FOCUS,
                inspector.inspect(ByteArray(n * n) { 201.toByte() }, i * 100L, boundary()).guidance,
            )
        }
        for (i in 13..26) {
            assertEquals(Guidance.FRAME, inspector.inspect(paper, i * 100L, boundary(0f)).guidance)
        }
    }

    @Test
    fun bufferRotationMatchesOverlayWithOffsetAndPaddedRows() {
        val raw = ByteBuffer.allocate(20 * 10)
        for (y in 0 until 10) for (x in 0 until 10) raw.put(y * 20 + x * 2, (10 * y + x).toByte())
        val topLeft = mapOf(0 to 32, 90 to 62, 180 to 67, 270 to 37)
        val chroma = ByteBuffer.allocate(62).apply { position(2) }
        for (y in 0..4) for (x in 0..4) chroma.put(2 + y * 12 + x * 2, 128.toByte())
        val cb = Plane(chroma, 12, 2)
        val cr = Plane(ByteBuffer.wrap(ByteArray(25) { 170.toByte() }), 5, 1)
        for ((rotation, expected) in topLeft) {
            val transform = FrameTransform(2, 3, 6, 4, rotation)
            val frame = transform.sample(Plane(raw, 20, 2), cb, cr)
            assertEquals(expected, frame.luma[0].toInt())
            val blue = (298 * (expected - 16) + 128) shr 8
            assertEquals(blue, frame.argb[0] and 255)
            val red = (298 * (expected - 16) + 409 * 42 + 128) shr 8
            assertEquals(red, (frame.argb[0] ushr 16) and 255)
            val p = transform.toBuffer(Point(.001f, .001f))
            assertEquals(expected, p.y.toInt() * 10 + p.x.toInt())
            assertEquals(if (rotation % 180 == 0) 1.5f else 4f / 6f, transform.aspectRatio, .001f)
        }
    }
}
