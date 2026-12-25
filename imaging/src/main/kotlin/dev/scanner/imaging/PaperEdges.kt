package dev.scanner.imaging

import dev.scanner.core.Point
import kotlin.math.*

/** Detect residual desk along the predicted perimeter, before the single high-res resampling. */
class PaperEdges(private val width: Int, private val height: Int, private val pixels: IntArray) {
    private fun luminance(point: Point): Int {
        val x = (point.x * (width - 1)).roundToInt().coerceIn(0, width - 1)
        val y = (point.y * (height - 1)).roundToInt().coerceIn(0, height - 1)
        val pixel = pixels[y * width + x]
        return ((pixel shr 16 and 255) * 77 +
            (pixel shr 8 and 255) * 150 +
            (pixel and 255) * 29) shr 8
    }

    /**
     * Sample between mesh nodes too. A short run needs a dark continuation outside the sheet, so an
     * isolated pen stroke or printed line near a margin cannot move the edge.
     */
    private fun profile(count: Int, at: (Float, Float) -> Point): FloatArray {
        val last = (count - 1) * 3
        val margins = IntArray(last + 1)
        val exterior = BooleanArray(last + 1)
        for (i in 0..last) {
            val t = i.toFloat() / last
            val paper = luminance(at(t, .029f))
            val outside = luminance(at(t, 0f))
            if (paper < 130 || paper - outside < 34) continue
            val threshold = (paper + outside) / 2
            val first =
                (1..23).firstOrNull { step ->
                    (step..step + 3).all { luminance(at(t, it * .001f)) > threshold }
                } ?: continue
            margins[i] = first
            val beyond = at(t, -.008f)
            exterior[i] =
                beyond.x in 0f..1f &&
                    beyond.y in 0f..1f &&
                    luminance(beyond) < threshold &&
                    luminance(at(t, -.004f)) < threshold
        }

        // At the sensor boundary there may be no exterior pixels. Only a long strip
        // justifies trimming there, and a uniform correction preserves line straightness.
        val sustained = margins.filter { it > 0 }.sorted()
        if (sustained.size >= last * .65f) {
            val inset = (sustained[(sustained.size * .90).toInt()] + 2) * .001f
            return FloatArray(count) { inset }
        }
        val offsets = FloatArray(count)
        for (i in 1 until last) {
            if (!(exterior[i - 1] && exterior[i] && exterior[i + 1])) continue
            val median =
                margins[i].coerceIn(
                    min(margins[i - 1], margins[i + 1]),
                    max(margins[i - 1], margins[i + 1]),
                )
            val inset = (median + 2) * .001f
            // Cover the span between adjacent control points without moving the entire side.
            offsets[i / 3] = max(offsets[i / 3], inset)
            offsets[(i + 2) / 3] = max(offsets[(i + 2) / 3], inset)
        }
        return offsets
    }

    fun refine(mesh: Mesh): Mesh {
        val left = profile(mesh.rows) { y, t -> mesh.at(t, y) }
        val right = profile(mesh.rows) { y, t -> mesh.at(1 - t, y) }
        val top = profile(mesh.columns) { x, t -> mesh.at(x, t) }
        val bottom = profile(mesh.columns) { x, t -> mesh.at(x, 1 - t) }
        if (listOf(left, right, top, bottom).all { side -> side.all { it == 0f } }) return mesh

        // Fade local adjustments into the margin. Interior nodes stay exactly in place.
        fun position(t: Float, start: Float, end: Float) =
            t + start * (1f - t / .08f).coerceAtLeast(0f) -
                end * (1f - (1f - t) / .08f).coerceAtLeast(0f)
        val nodes =
            List(mesh.rows * mesh.columns) { i ->
                val col = i % mesh.columns
                val row = i / mesh.columns
                val x = col.toFloat() / (mesh.columns - 1)
                val y = row.toFloat() / (mesh.rows - 1)
                val u = position(x, left[row], right[row])
                val v = position(y, top[col], bottom[col])
                if (x == u && y == v) mesh[col, row] else mesh.at(u, v)
            }
        return Mesh(mesh.columns, mesh.rows, nodes).takeIf(Mesh::plausible) ?: mesh
    }
}
