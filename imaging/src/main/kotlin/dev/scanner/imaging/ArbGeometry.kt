package dev.scanner.imaging

import dev.scanner.core.Point
import kotlin.math.abs
import kotlin.math.floor

/**
 * Inverse affine normalization and grid composition for ArbDR. Adapted from chaoyunwang/ArbDR
 * deploy/geometry_np.py (Apache-2.0). Scanner uses [0, 1] instead of [-1, 1] and fits the two axes
 * by centered least squares.
 */
object ArbGeometry {
    private const val MARGIN = .03

    /** Map the canonical L-Net viewport back to the source photograph. */
    fun viewport(location: Mesh): Mesh? {
        val points = location.nodes
        if (points.any { !it.x.isFinite() || !it.y.isFinite() }) return null
        val visible =
            points.indices.filter { i ->
                val p = points[i]
                p.x in 0f..1f && p.y in 0f..1f
            }
        if (visible.size < 3) return null
        val mx = visible.sumOf { points[it].x.toDouble() } / visible.size
        val my = visible.sumOf { points[it].y.toDouble() } / visible.size
        fun u(i: Int) = (i % location.columns).toDouble() / (location.columns - 1)
        fun v(i: Int) = (i / location.columns).toDouble() / (location.rows - 1)
        val mu = visible.sumOf(::u) / visible.size
        val mv = visible.sumOf(::v) / visible.size
        var xx = 0.0
        var xy = 0.0
        var yy = 0.0
        var xu = 0.0
        var yu = 0.0
        var xv = 0.0
        var yv = 0.0
        for (i in visible) {
            val x = points[i].x - mx
            val y = points[i].y - my
            xx += x * x
            xy += x * y
            yy += y * y
            xu += x * (u(i) - mu)
            yu += y * (u(i) - mu)
            xv += x * (v(i) - mv)
            yv += y * (v(i) - mv)
        }
        val det = xx * yy - xy * xy
        if (det < 1e-10) return null
        val a = (yy * xu - xy * yu) / det
        val b = (xx * yu - xy * xu) / det
        val c = (yy * xv - xy * yv) / det
        val d = (xx * yv - xy * xv) / det
        val inverse = a * d - b * c
        if (inverse < 1e-8) return null

        // Fit using visible nodes, but keep the projected extent of the entire sheet.
        fun projectX(p: Point) = a * (p.x - mx) + b * (p.y - my) + mu - .5
        fun projectY(p: Point) = c * (p.x - mx) + d * (p.y - my) + mv - .5
        val left = points.minOf(::projectX)
        val top = points.minOf(::projectY)
        val width = points.maxOf(::projectX) - left
        val height = points.maxOf(::projectY) - top
        return Mesh.sample(2, 2) { x, y ->
            val dx = (left + x * width) / (1 - 2 * MARGIN) - mu + .5
            val dy = (top + y * height) / (1 - 2 * MARGIN) - mv + .5
            Point(
                (mx + (d * dx - b * dy) / inverse).toFloat(),
                (my + (a * dy - c * dx) / inverse).toFloat(),
            )
        }
    }

    /** C-Net is in affine space. Its predictions may extend beyond the normalized viewport. */
    fun project(viewport: Mesh, coarse: Mesh): Mesh = coarse.map { p -> viewport.at(p.x, p.y) }

    /** F-Net predicts residual coordinates. The reference reflects them at both boundaries. */
    fun compose(coarse: Mesh, residual: Mesh): Mesh = residual.map { p ->
        coarse.at(reflect(p.x), reflect(p.y))
    }

    private fun reflect(value: Float): Float = abs(value - 2f * floor((value + 1f) / 2f))
}
