package dev.scanner.imaging

import dev.scanner.core.*
import kotlin.math.*

/**
 * Fit each side to actual intensity transitions. All distances use the same normalized coordinate
 * system on the preview and still, independent of resolution.
 */
class BoundaryFinder(private val luma: ByteArray, private val width: Int, private val height: Int) {
    init {
        require(width >= 2 && height >= 2 && luma.size == width * height)
    }

    fun locate(prediction: Quad?, hint: Quad? = null): PageBoundary? {
        val proposal = prediction?.takeIf { it.usable() }
        val live = hint?.takeIf { it.usable() }
        // The network can lock onto the text block when the sheet and table are both light.
        // Prefer four matching exterior edges if they surround that block.
        val outside = fit(Quad.Full, true)
        if (
            outside != null &&
                proposal != null &&
                outside.quad.distanceTo(proposal) < .13f &&
                outside.quad.area / proposal.area in .96f..1.46f
        )
            return outside
        val detected = proposal?.let { fit(it, false) }
        if (detected != null && detected.straightSides == 4) return detected
        // A camera hint is only accepted after rechecking the edges in the JPEG.
        val fromCamera = live?.let { fit(it, false) }?.takeIf { it.straightSides >= 3 }
        if (
            fromCamera != null &&
                (detected == null ||
                    fromCamera.straightSides > detected.straightSides &&
                        detected.quad.distanceTo(fromCamera.quad) < .10f)
        ) {
            return fromCamera
        }
        if (detected != null) return detected
        return outside ?: exposedBorders()
    }

    // Last resort for close-ups: fit only long, sustained dark-to-light transitions.
    // Keep the frame boundary wherever the page extends beyond the field of view.
    private fun exposedBorders(): PageBoundary? {
        val frame = Quad.Full.corners
        val sides =
            List(4) { i -> line(frame[i], frame[(i + 1) % 4], wide = true, sustained = true) }
        val count = sides.count { it.fitted }
        if (count !in 1..3) return null
        val p = List(4) { i -> sides[(i + 3) % 4].intersection(sides[i]) ?: return null }
        val quad = Quad(p[0], p[1], p[2], p[3])
        if (!quad.usable() || quad.area < .55f) return null
        return PageBoundary(quad, count)
    }

    /** Synthetic padding can suggest a cut only where a real transition supports it. */
    fun partial(seed: Quad): PageBoundary? {
        if (!seed.usable()) return null
        val p = seed.corners
        val borders = p.indices.count { onBorder(p[it], p[(it + 1) % 4]) }
        if (borders == 0 || borders == 4) return null
        return fit(seed, false)?.takeIf { it.straightSides + borders == 4 }
    }

    private fun onBorder(a: Point, b: Point) =
        (a.x == b.x && (a.x == 0f || a.x == 1f)) || (a.y == b.y && (a.y == 0f || a.y == 1f))

    private fun Quad.usable() =
        valid &&
            area in 0.065f..0.995f &&
            corners.zip(corners.drop(1) + a).all { (p, q) -> hypot(p.x - q.x, p.y - q.y) > .075f }

    private data class Line(val start: Point, val end: Point, val fitted: Boolean) {
        fun intersection(other: Line): Point? {
            val u = end - start
            val v = other.end - other.start
            val denominator = u.cross(v)
            if (abs(denominator) < .003f) return null
            val t = (other.start - start).cross(v) / denominator
            val x = start.x + t * u.x
            val y = start.y + t * u.y
            if (x !in -.012f..1.012f || y !in -.012f..1.012f) return null
            return Point(x, y).bounded()
        }
    }

    private fun fit(seed: Quad, wide: Boolean): PageBoundary? {
        val p = seed.corners
        val lines =
            List(4) { i ->
                val start = p[i]
                val end = p[(i + 1) % 4]
                val pinned = onBorder(start, end)
                if (!wide && pinned) Line(start, end, false) else line(start, end, wide)
            }
        val count = lines.count { it.fitted }
        if (wide && count < 4) return null
        val corners =
            List(4) { i ->
                lines[(i + 3) % 4].intersection(lines[i])
                    ?: return if (wide) null else PageBoundary(seed, 0)
            }
        val refined = Quad(corners[0], corners[1], corners[2], corners[3])
        if (
            !refined.usable() ||
                !wide && (refined.distanceTo(seed) > .095f || refined.area < seed.area * .82f)
        ) {
            return if (wide) null else PageBoundary(seed, 0)
        }
        // A tangent to part of a curled edge may have enough inliers relative to the
        // frame. Check that the entire proposed segment actually separates page and desk.
        if (wide && corners.indices.any { !continuous(corners[it], corners[(it + 1) % 4]) })
            return null
        return PageBoundary(refined, count)
    }

    private fun continuous(a: Point, b: Point): Boolean {
        val d = b - a
        val step = .009f / hypot(d.x, d.y)
        val nx = -d.y * step
        val ny = d.x * step
        var lighter = 0
        var darker = 0
        for (i in 0 until SAMPLES) {
            val x = a.x + fraction(i) * d.x
            val y = a.y + fraction(i) * d.y
            if (x < abs(nx) || x > 1 - abs(nx) || y < abs(ny) || y > 1 - abs(ny)) continue
            val delta = gray(x + nx, y + ny) - gray(x - nx, y - ny)
            if (delta >= 6) lighter++
            if (delta <= -6) darker++
        }
        return max(lighter, darker) >= SAMPLES * .73f
    }

    private fun gray(x: Float, y: Float): Int =
        luma[(y * (height - 1)).roundToInt() * width + (x * (width - 1)).roundToInt()].toInt() and
            255

    // Displacements are expressed relative to the predicted line. Sample several
    // independent cross sections so glare, fingers or printed lines cannot move a corner alone.
    private fun line(a: Point, b: Point, wide: Boolean, sustained: Boolean = false): Line {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = hypot(dx, dy)
        val nx = -dy / length
        val ny = dx / length
        val step = 1f / max(abs(nx) * width, abs(ny) * height)
        val radius = max(.004f, step)
        val limit = if (wide) .49f else min(.068f, length * .16f)
        val start =
            if (sustained) ceil(.03f / step).toInt() else if (wide) 1 else -(limit / step).toInt()
        val end = (limit / step).toInt()
        val offsets = FloatArray(SAMPLES) { Float.NaN }
        val signs = IntArray(SAMPLES)
        val base = Line(a, b, false)
        for (i in offsets.indices) {
            val t = fraction(i)
            val x = a.x + dx * t
            val y = a.y + dy * t
            var best = 0f
            for (j in start..end) {
                val d = j * step
                val u = x + d * nx
                val v = y + d * ny
                if (
                    u < abs(nx) * radius ||
                        u > 1 - abs(nx) * radius ||
                        v < abs(ny) * radius ||
                        v > 1 - abs(ny) * radius
                )
                    continue
                val before = gray(u - nx * radius, v - ny * radius)
                val after = gray(u + nx * radius, v + ny * radius)
                val gradient = after - before
                val strength = abs(gradient)
                if (strength < 7) continue
                if (sustained) {
                    if (gradient < 45 || after < 155) continue
                    val inside = gray(u + nx * .025f, v + ny * .025f)
                    val outside = gray(u - nx * .025f, v - ny * .025f)
                    if (inside < 145 || inside - outside < 45) continue
                    offsets[i] = d
                    signs[i] = 1
                    break
                }
                // Saturate large gradients: a line of black ink should not beat a faint
                // paper edge just because its contrast is ten times as high.
                val score = min(32, strength) / (1f + abs(d) * 28)
                if (score > best) {
                    offsets[i] = d
                    signs[i] = gradient.sign
                    best = score
                }
                if (wide && strength >= 12) break
            }
        }

        // Deterministic two-point consensus, then least squares on the inliers only.
        val tolerance = max(.004f, step * 1.65f)
        var support = 0
        var slope = 0f
        var origin = 0f
        var polarity = 0
        for (i in 0 until SAMPLES step 2) {
            if (signs[i] == 0) continue
            for (j in i + SAMPLES / 4 until SAMPLES) {
                if (signs[j] != signs[i]) continue
                val m = (offsets[j] - offsets[i]) / (fraction(j) - fraction(i))
                val k = offsets[i] - fraction(i) * m
                if (abs(m) > if (wide) .75f else .15f) continue
                var hits = 0
                for (s in offsets.indices) {
                    if (signs[s] == signs[i] && abs(offsets[s] - k - fraction(s) * m) <= tolerance)
                        hits++
                }
                if (hits > support) {
                    support = hits
                    slope = m
                    origin = k
                    polarity = signs[i]
                }
            }
        }
        if (support < SAMPLES * (if (wide && !sustained) .31f else .68f)) return base

        var x = 0f
        var y = 0f
        var xx = 0f
        var xy = 0f
        for (s in offsets.indices) {
            val t = fraction(s)
            if (signs[s] != polarity || abs(offsets[s] - origin - slope * t) > tolerance) continue
            x += t
            y += offsets[s]
            xx += t * t
            xy += t * offsets[s]
        }
        val m = (support * xy - x * y) / (support * xx - x * x)
        val k = (y - m * x) / support
        // A sweep from the frame stops at the first transition, one radius before the edge.
        // A local fit already searches both directions. Keep its inset within one pixel.
        val inset = if (wide) min(.004f, radius) else min(.002f, step)
        fun at(t: Float): Point {
            val d = k + m * t + inset
            return Point(a.x + dx * t + d * nx, a.y + dy * t + d * ny)
        }
        return Line(at(0f), at(1f), true)
    }

    private fun fraction(i: Int) = .075f + .85f * i / (SAMPLES - 1)

    private companion object {
        const val SAMPLES = 48
    }
}
