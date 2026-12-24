package dev.scanner.feature.capture

import dev.scanner.core.*
import kotlin.math.*

enum class Guidance {
    DARK,
    GLARE,
    FRAME,
    FOCUS,
    HOLD,
    READY,
}

data class FrameQuality(
    val guidance: Guidance,
    val outline: Quad? = null,
    val current: Boolean = false,
)

/** Tracking never waits for the auto-shutter. Brief misses keep the overlay but disarm capture. */
class FrameInspector {
    private var previous: ByteArray? = null
    private var lastTime = -1L
    private var lastSeen = -1L
    private var tracked: Quad? = null
    private val filter = OneEuroOutline()
    private var anchor: Quad? = null
    private var stableSince = 0L

    /** A recent observation can seed an edge search, but cannot renew itself after a miss. */
    internal fun recentOutline(timestampMs: Long): Quad? = tracked?.takeIf {
        timestampMs - lastSeen in 0..MAX_MISS_MS
    }

    fun inspect(luma: ByteArray, timestampMs: Long, detection: PageBoundary?): FrameQuality {
        require(luma.size == SIDE * SIDE)
        if (timestampMs - lastTime !in 0..500) {
            previous = null
            tracked = null
            anchor = null
        }
        lastTime = timestampMs
        val old = previous
        previous = luma
        val raw = detection?.quad
        val prior = tracked
        val displacement = if (raw != null && prior != null) raw.distanceTo(prior) else 1f
        val outline =
            when {
                raw == null -> recentOutline(timestampMs)
                prior == null || displacement >= .065f || timestampMs - lastSeen > MAX_MISS_MS ->
                    filter.reset(raw)
                else -> filter.update(prior, raw, timestampMs - lastSeen)
            }
        if (raw != null) lastSeen = timestampMs
        tracked = outline

        // Compare local average brightness, not individual glyph pixels. A two-pixel shift
        // can invert many samples of black text even when the page barely moves.
        val tileDifferences = IntArray(16 * 16)
        var brightness = 0
        var clipped = 0
        var contrast = 0
        var samples = 0
        // Judge the document itself, even when it is off-centre.
        val points = (outline ?: Quad.Full).corners
        val left = (points.minOf { it.x } * SIDE).toInt().coerceIn(1, SIDE - 1)
        val right = (points.maxOf { it.x } * SIDE).toInt().coerceIn(left + 1, SIDE)
        val top = (points.minOf { it.y } * SIDE).toInt().coerceIn(1, SIDE - 1)
        val bottom = (points.maxOf { it.y } * SIDE).toInt().coerceIn(top + 1, SIDE)
        for (y in top until bottom step 2) for (x in left until right step 2) {
            val i = y * SIDE + x
            val v = luma[i].toInt() and 255
            brightness += v
            if (v >= 250) clipped++
            if (
                abs(v - (luma[i - 1].toInt() and 255)) > 28 ||
                    abs(v - (luma[i - SIDE].toInt() and 255)) > 28
            )
                contrast++
            if (old != null) tileDifferences[(y / 16) * 16 + x / 16] += v - (old[i].toInt() and 255)
            samples++
        }
        val issue =
            when {
                brightness < samples * 58 -> Guidance.DARK
                clipped > samples * .82f && contrast < samples * .012f -> Guidance.GLARE
                raw == null ||
                    raw.corners.any { min(it.x, it.y) < .008f || max(it.x, it.y) > .992f } ->
                    Guidance.FRAME
                contrast < samples * .009f -> Guidance.FOCUS
                else -> null
            }
        if (issue != null || outline == null) {
            anchor = null
            return FrameQuality(issue ?: Guidance.FRAME, outline, raw != null)
        }
        // Compare positions against the entire hold interval, not just adjacent frames.
        // Small hand tremors are fine; steady panning and sudden changes reset the timer.
        if (
            anchor?.distanceTo(outline)?.let { it < .026f } != true ||
                displacement > .05f ||
                tileDifferences.sumOf { abs(it) } > samples * 17
        ) {
            anchor = outline
            stableSince = timestampMs
        }
        val ready = timestampMs - stableSince >= 700
        return FrameQuality(if (ready) Guidance.READY else Guidance.HOLD, outline, true)
    }

    companion object {
        const val SIDE = 256
        private const val MAX_MISS_MS = 320L
    }
}

/** One Euro filter in viewport units. Fast movements raise the cutoff to reduce visual lag. */
private class OneEuroOutline {
    private val velocity = FloatArray(8)
    private var lastRaw = Quad.Full

    fun reset(raw: Quad): Quad {
        velocity.fill(0f)
        lastRaw = raw
        return raw
    }

    fun update(previous: Quad, raw: Quad, elapsedMs: Long): Quad {
        val dt = elapsedMs.coerceAtLeast(1) / 1000f
        fun alpha(hz: Float): Float {
            val r = 2f * PI.toFloat() * hz * dt
            return r / (1f + r)
        }
        val smoothing = alpha(1f)
        fun axis(i: Int, filtered: Float, old: Float, next: Float): Float {
            velocity[i] += smoothing * ((next - old) / dt - velocity[i])
            val cutoff = 1.05f + 10f * abs(velocity[i])
            return filtered + alpha(cutoff) * (next - filtered)
        }
        fun point(i: Int, p: Point, old: Point, next: Point) =
            Point(axis(i, p.x, old.x, next.x), axis(i + 1, p.y, old.y, next.y))
        val result =
            Quad(
                point(0, previous.a, lastRaw.a, raw.a),
                point(2, previous.b, lastRaw.b, raw.b),
                point(4, previous.c, lastRaw.c, raw.c),
                point(6, previous.d, lastRaw.d, raw.d),
            )
        lastRaw = raw
        return if (result.valid) result else reset(raw)
    }
}
