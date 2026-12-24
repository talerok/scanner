package dev.scanner.imaging

import dev.scanner.core.*
import kotlin.math.*

/**
 * Measure residual background on the outside of an estimated sheet. A uniform inset in rectified
 * coordinates preserves straight lines across the whole page.
 */
class PaperEdges(private val width: Int, private val height: Int, private val pixels: IntArray) {
    private fun luminance(point: Point): Int {
        val x = (point.x * (width - 1)).roundToInt().coerceIn(0, width - 1)
        val y = (point.y * (height - 1)).roundToInt().coerceIn(0, height - 1)
        val pixel = pixels[y * width + x]
        return ((pixel shr 16 and 255) * 77 +
            (pixel shr 8 and 255) * 150 +
            (pixel and 255) * 29) shr 8
    }

    private fun inset(count: Int, at: (Int, Float) -> Point): Float {
        val margins = mutableListOf<Int>()
        for (i in 1 until count - 1) {
            val paper = luminance(at(i, .029f))
            val outside = luminance(at(i, 0f))
            if (paper < 130 || paper - outside < 34) continue
            val threshold = (paper + outside) / 2
            val first =
                (1..23).firstOrNull { step ->
                    (step..step + 3).all { luminance(at(i, it * .001f)) > threshold }
                }
            if (first != null) margins.add(first)
        }
        if (margins.size < (count - 2) * .35f) return 0f
        margins.sort()
        return (margins[(margins.size * .90).toInt()] + 2) * .001f
    }

    fun refine(mesh: Mesh): Mesh {
        val lastX = mesh.columns - 1
        val lastY = mesh.rows - 1
        fun sample(x: Float, y: Float): Point {
            val ix = x.toInt().coerceIn(0, lastX - 1)
            val iy = y.toInt().coerceIn(0, lastY - 1)
            return mix(
                mix(mesh[ix, iy], mesh[ix + 1, iy], x - ix),
                mix(mesh[ix, iy + 1], mesh[ix + 1, iy + 1], x - ix),
                y - iy,
            )
        }
        val left = inset(mesh.rows) { i, t -> sample(t * lastX, i.toFloat()) }
        val right = inset(mesh.rows) { i, t -> sample((1 - t) * lastX, i.toFloat()) }
        val top = inset(mesh.columns) { i, t -> sample(i.toFloat(), t * lastY) }
        val bottom = inset(mesh.columns) { i, t -> sample(i.toFloat(), (1 - t) * lastY) }
        if (left + top + right + bottom == 0f) return mesh
        return Mesh.sample(mesh.columns, mesh.rows) { x, y ->
                sample(
                    (left + (1 - left - right) * x) * lastX,
                    (top + (1 - top - bottom) * y) * lastY,
                )
            }
            .takeIf(Mesh::plausible) ?: mesh
    }

    private fun mix(a: Point, b: Point, t: Float) =
        Point(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y))
}
