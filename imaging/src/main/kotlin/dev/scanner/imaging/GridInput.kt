package dev.scanner.imaging

import dev.scanner.core.PageFrame
import kotlin.math.floor
import kotlin.math.roundToInt

/** ArbDR fast path. All three inputs sample the same source, avoiding repeated resampling. */
class GridInput(source: PageFrame, private val cols: Int, private val rows: Int) {
    private val width = source.width
    private val height = source.height
    private val pixels = source.argb
    val rgb = FloatArray(3 * cols * rows)
    private val plane = cols * rows

    init {
        require(cols >= 2 && rows >= 2)
    }

    /**
     * Overwritten at each stage. The first resize uses pixel centers and replicated borders.
     * Subsequent remaps align corners and use the reference's black border and 1/32-pixel steps.
     */
    fun fill(grid: Mesh? = null) {
        for (row in 0 until rows) {
            val y = row.toFloat() / (rows - 1)
            for (col in 0 until cols) {
                val index = row * cols + col
                if (grid == null) {
                    val sx = ((col + .5f) * width / cols - .5f).coerceIn(0f, width - 1f)
                    val sy = ((row + .5f) * height / rows - .5f).coerceIn(0f, height - 1f)
                    sample(index, sx, sy)
                } else {
                    grid.interpolateAt(col.toFloat() / (cols - 1), y) { u, v ->
                        val sx = (u * (width - 1) * 32).roundToInt() / 32f
                        val sy = (v * (height - 1) * 32).roundToInt() / 32f
                        sample(index, sx, sy)
                    }
                }
            }
        }
    }

    private fun pixel(x: Int, y: Int) =
        if (x in 0 until width && y in 0 until height) pixels[y * width + x] else 0

    private fun sample(index: Int, x: Float, y: Float) {
        val i = floor(x).toInt()
        val j = floor(y).toInt()
        val dx = x - i
        val dy = y - j
        val a = pixel(i, j)
        val b = pixel(i + 1, j)
        val c = pixel(i, j + 1)
        val d = pixel(i + 1, j + 1)
        fun channel(shift: Int): Float {
            val top = (a ushr shift and 255) * (1 - dx) + (b ushr shift and 255) * dx
            val bottom = (c ushr shift and 255) * (1 - dx) + (d ushr shift and 255) * dx
            return (top * (1 - dy) + bottom * dy) / 255f
        }
        rgb[index] = channel(16)
        rgb[index + plane] = channel(8)
        rgb[index + 2 * plane] = channel(0)
    }
}
