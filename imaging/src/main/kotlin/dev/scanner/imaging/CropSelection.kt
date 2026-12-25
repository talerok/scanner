package dev.scanner.imaging

import dev.scanner.core.*
import kotlin.math.*

/** Keep a projective crop for flat paper. Require visible edge evidence for nonlinear warps. */
class CropSelection(private val luma: ByteArray, private val width: Int, private val height: Int) {
    fun choose(boundary: PageBoundary?, mesh: Mesh?): Crop {
        val quad = boundary?.quad
        val flat = quad?.let { Crop.Manual(it) } ?: Crop.Full
        // Without a usable mesh, a prediction with no measured sides can be a text block.
        val confirmed = if (boundary?.straightSides == 0) Crop.Full else flat
        if (mesh == null || !mesh.plausible()) return confirmed
        val partial =
            quad?.corners?.any { it.x == 0f || it.y == 0f || it.x == 1f || it.y == 1f } == true
        if (
            quad != null &&
                !partial &&
                (mesh.corners.distanceTo(quad) > .09f ||
                    mesh.corners.area / quad.area !in .82f..1.24f)
        )
            return confirmed

        // Require independent evidence along the sheet outline before using a curved mapping.
        val edges =
            listOf(
                List(mesh.columns) { mesh[it, 0] },
                List(mesh.rows) { mesh[mesh.columns - 1, it] },
                List(mesh.columns) { mesh[mesh.columns - 1 - it, mesh.rows - 1] },
                List(mesh.rows) { mesh[0, mesh.rows - 1 - it] },
            )
        val supported = edges.filter { edge -> hasEdge(edge) }
        // A cropped page can look identical to a bent sheet with two straight sides.
        // Only replace the conservative partial crop when all four curved edges are visible.
        if (partial && supported.size < 4) return flat
        if (quad == null && supported.size < 3) return Crop.Full
        // A straight fit to the middle of an edge can miss a curled corner. Require
        // corroboration on the other sides before overriding four measured lines.
        if (boundary?.straightSides == 4 && supported.size < 3) return flat
        if (supported.any { bow(it) > .010f }) return Crop.Auto
        return if (quad == null) Crop.Manual(mesh.corners) else flat
    }

    private fun bow(edge: List<Point>): Float {
        val direction = edge.last() - edge.first()
        val length = hypot(direction.x, direction.y)
        return edge.maxOf { p -> abs((p - edge.first()).cross(direction)) / length }
    }

    private fun hasEdge(edge: List<Point>): Boolean {
        val direction = edge.last() - edge.first()
        val length = hypot(direction.x, direction.y)
        val nx = -direction.y / length
        val ny = direction.x / length
        var hits = 0
        for (i in 1 until edge.lastIndex) {
            val p = edge[i]
            fun at(t: Float): Int {
                val x = ((p.x + nx * t) * (width - 1)).roundToInt().coerceIn(0, width - 1)
                val y = ((p.y + ny * t) * (height - 1)).roundToInt().coerceIn(0, height - 1)
                return luma[y * width + x].toInt() and 255
            }
            if (abs(at(.013f) - at(-.013f)) >= 11) hits++
        }
        return hits >= (edge.size - 2) * .55f
    }
}
