package dev.scanner.feature.capture

import dev.scanner.core.Point
import dev.scanner.core.Quad
import kotlin.math.abs

enum class Guidance {
    DARK,
    GLARE,
    FRAME,
    FOCUS,
    HOLD,
    READY,
}

data class FrameQuality(val guidance: Guidance, val outline: Quad? = null)

/** Fast luminance-only preflight. The final crop is always estimated from the still image. */
class FrameInspector {
    private var previous: IntArray? = null
    private var stableSince: Long? = null
    private var lastTime = 0L

    fun inspect(luma: IntArray, timestampMs: Long): FrameQuality {
        require(luma.size == SIDE * SIDE)
        val old = previous
        previous = luma
        var center = 0
        var clipped = 0
        var border = 0
        var contrast = 0
        var motion = 0
        for (i in luma.indices) {
            val x = i % SIDE
            val y = i / SIDE
            val value = luma[i]
            if (x in 16..79 && y in 16..79) {
                center += value
                if (value >= 250) clipped++
                if (abs(value - luma[i - 1]) > 45 || abs(value - luma[i - SIDE]) > 45) contrast++
            }
            if (x == 0 || y == 0 || x == SIDE - 1 || y == SIDE - 1) border += value
            if (old != null) motion += abs(value - old[i])
        }
        val paper = center / 4096
        val outside = border / (4 * SIDE - 4)
        val outline = if (paper - outside >= 32) outline(luma, (paper + outside) / 2) else null
        if (old == null || timestampMs - lastTime !in 0..500 || motion > luma.size * 5)
            stableSince = null
        lastTime = timestampMs
        val issue =
            when {
                paper < 85 -> Guidance.DARK
                clipped > 2750 -> Guidance.GLARE
                outline == null -> Guidance.FRAME
                contrast < 110 -> Guidance.FOCUS
                else -> null
            }
        if (issue != null) {
            stableSince = null
            return FrameQuality(issue, outline)
        }
        val since = stableSince ?: timestampMs.also { stableSince = it }
        return FrameQuality(
            if (timestampMs - since >= 1200) Guidance.READY else Guidance.HOLD,
            outline,
        )
    }

    private fun outline(pixels: IntArray, threshold: Int): Quad? {
        var minSum = Int.MAX_VALUE
        var maxSum = Int.MIN_VALUE
        var minDiff = Int.MAX_VALUE
        var maxDiff = Int.MIN_VALUE
        var a = Point(0f, 0f)
        var b = a
        var c = a
        var d = a
        var count = 0
        for (y in 1 until SIDE - 1) for (x in 1 until SIDE - 1) {
            val i = y * SIDE + x
            if (
                pixels[i] < threshold ||
                    pixels[i + 1] < threshold ||
                    pixels[i - 1] < threshold ||
                    pixels[i - SIDE] < threshold ||
                    pixels[i + SIDE] < threshold
            )
                continue
            if (x == 1 || y == 1 || x == SIDE - 2 || y == SIDE - 2) return null
            count++
            fun point() = Point(x / (SIDE - 1f), y / (SIDE - 1f))
            if (x + y < minSum) {
                minSum = x + y
                a = point()
            }
            if (x + y > maxSum) {
                maxSum = x + y
                c = point()
            }
            if (x - y > maxDiff) {
                maxDiff = x - y
                b = point()
            }
            if (x - y < minDiff) {
                minDiff = x - y
                d = point()
            }
        }
        if (count < SIDE * SIDE / 5) return null
        return Quad(a, b, c, d).takeIf { it.valid && c.x - a.x > .42f && c.y - a.y > .42f }
    }

    companion object {
        const val SIDE = 96
    }
}
