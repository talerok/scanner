package dev.scanner.imaging

import dev.scanner.core.*
import java.nio.FloatBuffer
import kotlin.math.*

/** DocQuadNet uses RGB on a black 256-square canvas and stride-four logit maps. */
class DocQuadCodec(aspectRatio: Float) {
    private val width = (SIDE * min(1f, aspectRatio)).roundToInt().coerceAtLeast(1)
    private val height = (SIDE * min(1f, 1f / aspectRatio)).roundToInt().coerceAtLeast(1)
    private val left = (SIDE - width) / 2
    private val top = (SIDE - height) / 2

    fun encode(frame: PageFrame, input: FloatArray = FloatArray(INPUT_SIZE)): FloatArray {
        require(input.size == INPUT_SIZE)
        input.fill(0f)
        for (y in 0 until height) {
            val row = (2 * y + 1) * frame.height / (2 * height) * frame.width
            for (x in 0 until width) {
                val color = frame.argb[row + (2 * x + 1) * frame.width / (2 * width)]
                val i = 3 * ((top + y) * SIDE + left + x)
                input[i] = (color ushr 16 and 255) / 255f
                input[i + 1] = (color ushr 8 and 255) / 255f
                input[i + 2] = (color and 255) / 255f
            }
        }
        return input
    }

    data class Prediction(val quad: Quad, val overlap: Float)

    /** Require a local peak for each corner and independent support from the page mask. */
    fun decode(heatmaps: FloatBuffer, mask: FloatBuffer): Prediction? {
        require(heatmaps.remaining() == 4 * CELLS && mask.remaining() == CELLS)
        val corners = List(4) { peak(heatmaps, it * CELLS) ?: return null }
        val quad = Quad(corners[0], corners[1], corners[2], corners[3])
        if (!quad.valid || quad.area !in 0.065f..0.995f) return null
        val agreement = overlap(quad, mask)
        return if (agreement >= .72f) Prediction(quad, agreement) else null
    }

    private fun peak(data: FloatBuffer, start: Int): Point? {
        var index = -1
        var best = .20f // logit, sigmoid(0.20) ≈ 0.55
        for (i in 0 until CELLS) {
            val logit = data[start + i]
            if (!logit.isFinite()) return null
            if (logit > best) {
                index = i
                best = logit
            }
        }
        if (index < 0) return null
        val cx = index % MAP
        val cy = index / MAP
        var x = 0f
        var y = 0f
        var total = 0f
        for (v in max(0, cy - 1)..min(MAP - 1, cy + 1)) {
            for (u in max(0, cx - 1)..min(MAP - 1, cx + 1)) {
                val w = exp(data[start + v * MAP + u] - best)
                x += (u + .5f) * w
                y += (v + .5f) * w
                total += w
            }
        }
        val u = (x / total * STRIDE - left) / width
        val v = (y / total * STRIDE - top) / height
        if (u !in -.02f..1.02f || v !in -.02f..1.02f) return null
        return Point(u, v).bounded()
    }

    /** Intersection over union at mask cell centers, excluding padding. */
    fun overlap(quad: Quad, mask: FloatBuffer): Float {
        val p = quad.corners
        val edges = List(4) { p[(it + 1) % 4] - p[it] }
        var intersection = 0
        var union = 0
        for (v in 0 until MAP) {
            val y = ((v + .5f) * STRIDE - top) / height
            if (y !in 0f..1f) continue
            for (u in 0 until MAP) {
                val x = ((u + .5f) * STRIDE - left) / width
                if (x !in 0f..1f) continue
                val value = mask[v * MAP + u]
                if (!value.isFinite()) return 0f
                val inside =
                    edges.indices.all { i ->
                        edges[i].x * (y - p[i].y) >= edges[i].y * (x - p[i].x)
                    }
                if (inside && value > 0) intersection++
                if (inside || value > 0) union++
            }
        }
        return intersection.toFloat() / max(1, union)
    }

    companion object {
        const val SIDE = 256
        const val MAP = 64
        private const val STRIDE = SIDE / MAP
        const val INPUT_SIZE = 3 * SIDE * SIDE
        private const val CELLS = MAP * MAP
    }
}
