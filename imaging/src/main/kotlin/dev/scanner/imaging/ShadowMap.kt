package dev.scanner.imaging

import kotlin.math.roundToInt

/**
 * A low-resolution, achromatic exposure field plus a single white point per page. The network does
 * not supply output pixels. Strokes and colour come from the still image.
 */
class ShadowMap
private constructor(
    private val side: Int,
    private val gain: FloatArray,
    private val whiteBalance: FloatArray,
) {
    fun correctLine(row: Int, height: Int, pixels: IntArray) {
        val v = row * (side - 1f) / (height - 1)
        val y = v.toInt().coerceAtMost(side - 2)
        val fy = v - y
        val scale = (side - 1f) / (pixels.size - 1)
        for (i in pixels.indices) {
            val u = i * scale
            val x = u.toInt().coerceAtMost(side - 2)
            val fx = u - x
            val a = y * side + x
            val next = a + side
            val top = gain[a] + fx * (gain[a + 1] - gain[a])
            val bottom = gain[next] + fx * (gain[next + 1] - gain[next])
            val exposure = top + fy * (bottom - top)
            val c = pixels[i]
            val r = (c ushr 16 and 255) * exposure * whiteBalance[0]
            val g = (c ushr 8 and 255) * exposure * whiteBalance[1]
            val b = (c and 255) * exposure * whiteBalance[2]
            val level = .299f * r + .587f * g + .114f * b
            // Neutralize weak casts only in highlights. Saturated marks keep their colour.
            val neutral =
                ((level - 185f) / 55f).coerceIn(0f, 1f) *
                    ((38f - maxOf(r, g, b) + minOf(r, g, b)) / 28f).coerceIn(0f, 1f)
            fun adjust(channel: Float): Int {
                val value = (channel + neutral * (level - channel)).coerceAtMost(255f)
                val t = value / 255f
                // Smooth contrast curve with fixed black/white endpoints, no binary threshold.
                return (value + .66f * value * (1f - t) * (2f * t - 1f)).roundToInt()
            }
            pixels[i] = -0x1000000 or (adjust(r) shl 16) or (adjust(g) shl 8) or adjust(b)
        }
    }

    companion object {
        fun estimate(input: FloatArray, restored: FloatArray, side: Int): ShadowMap {
            require(side in 2..1024)
            val n = side * side
            require(input.size == n * 3 && restored.size == n * 3)
            require(input.all { it in 0f..1f } && restored.all(Float::isFinite))
            fun luma(data: FloatArray, i: Int) =
                .299f * data[i] + .587f * data[n + i] + .114f * data[2 * n + i]

            // Estimate a correction from local light levels. Weight bright paper more than
            // dark ink so the network's low-resolution character edges cannot imprint on the scan.
            val original = FloatArray(n)
            val predicted = FloatArray(n)
            for (i in 0 until n) {
                val src = luma(input, i)
                val dst = luma(restored, i).coerceIn(0f, 1f)
                original[i] = src * src
                predicted[i] = dst * src
            }
            val dark = smooth(original, side, 3)
            val light = smooth(predicted, side, 3)
            val ratio =
                FloatArray(n) { i ->
                    ((light[i] + .012f) / (dark[i] + .012f)).coerceIn(1f, 2.25f)
                }
            val field = smooth(ratio, side, 2)
            // Estimate colour from highlights across the entire page, never from a
            // single tile (which could contain only a coloured stamp or logo).
            val highlights = FloatArray(n)
            val balance =
                FloatArray(3) { c ->
                    for (i in 0 until n) highlights[i] = input[c * n + i] * field[i]
                    highlights.sort()
                    val white = highlights[(n * .96f).toInt()]
                    (1f / white.coerceAtLeast(.62f)).coerceIn(1f, 1.58f)
                }
            return ShadowMap(side, field, balance)
        }

        private fun smooth(input: FloatArray, side: Int, radius: Int): FloatArray {
            val buffer = FloatArray(input.size)
            val output = FloatArray(input.size)
            for (y in 0 until side) for (x in 0 until side) {
                val start = maxOf(0, x - radius)
                val end = minOf(side - 1, x + radius)
                var sum = 0f
                for (u in start..end) sum += input[y * side + u]
                buffer[y * side + x] = sum / (end - start + 1)
            }
            for (y in 0 until side) for (x in 0 until side) {
                val start = maxOf(0, y - radius)
                val end = minOf(side - 1, y + radius)
                var sum = 0f
                for (v in start..end) sum += buffer[v * side + x]
                output[y * side + x] = sum / (end - start + 1)
            }
            return output
        }
    }
}
