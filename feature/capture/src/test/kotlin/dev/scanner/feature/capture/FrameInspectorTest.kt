package dev.scanner.feature.capture

import org.junit.Assert.*
import org.junit.Test

class FrameInspectorTest {
    private val n = FrameInspector.SIDE

    private fun page(offset: Int = 0, text: Boolean = true) =
        IntArray(n * n) { i ->
            val x = i % n - offset
            val y = i / n
            when {
                x !in 13..82 || y !in 9..86 -> 50
                text && y % 8 == 0 && x in 20..75 -> 20
                else -> 215
            }
        }

    @Test
    fun stableContrastingDocumentOnly() {
        val inspector = FrameInspector()
        assertEquals(Guidance.DARK, inspector.inspect(IntArray(n * n), 1).guidance)
        assertEquals(Guidance.GLARE, inspector.inspect(IntArray(n * n) { 255 }, 150).guidance)
        assertEquals(Guidance.FOCUS, inspector.inspect(page(text = false), 300).guidance)
        for (i in 1..8) assertEquals(
            Guidance.HOLD,
            inspector.inspect(page(), 300L + i * 150L).guidance,
        )
        val ready = inspector.inspect(page(), 1650)
        assertEquals(Guidance.READY, ready.guidance)
        assertNotNull(ready.outline)
        assertEquals(Guidance.HOLD, inspector.inspect(page(6), 1800).guidance)
        assertNotEquals(Guidance.READY, inspector.inspect(page(6), 5000).guidance)
    }
}
