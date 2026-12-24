package dev.scanner.imaging

import dev.scanner.core.Filter
import kotlin.math.min
import kotlin.math.roundToInt

/** Composite non-premultiplied ARGB over the white backing of a printed page. */
fun onPaper(pixel: Int): Int {
    val alpha = pixel ushr 24
    if (alpha == 255) return pixel
    fun channel(c: Int) = 255 - alpha + ((c and 255) * alpha + 127) / 255
    return rgb(channel(pixel ushr 16), channel(pixel ushr 8), channel(pixel))
}

/** Bilinear sampling with aligned corners, one output scanline at a time. */
class Raster(input: IntArray, private val width: Int, private val height: Int) {
    init {
        require(width >= 2 && height >= 2 && input.size == width * height)
    }

    private val pixels =
        if (input.any { it ushr 24 != 255 }) IntArray(input.size) { onPaper(input[it]) } else input

    /** Sample the same inverse map as the PDF renderer, then box-filter each 3x3 group. */
    fun modelInput(mesh: Mesh, side: Int): FloatArray {
        require(side in 2..1024)
        val plane = side * side
        val input = FloatArray(3 * plane)
        resample(mesh, side * 3, side * 3, null, Filter.ORIGINAL) { row, pixels ->
            val start = row / 3 * side
            for (x in pixels.indices) {
                val i = start + x / 3
                val pixel = pixels[x]
                input[i] += (pixel ushr 16 and 255).toFloat()
                input[i + plane] += (pixel ushr 8 and 255).toFloat()
                input[i + 2 * plane] += (pixel and 255).toFloat()
            }
        }
        for (i in input.indices) input[i] /= 9f * 255f
        return input
    }

    fun render(
        mesh: Mesh,
        filter: Filter,
        shadows: ShadowMap? = null,
        write: (Int, IntArray) -> Unit,
    ) {
        require((filter == Filter.SHADOW) == (shadows != null))
        val (w, h) = mesh.size(width, height)
        resample(mesh, w, h, shadows, filter, write)
    }

    private fun resample(
        mesh: Mesh,
        w: Int,
        h: Int,
        shadows: ShadowMap?,
        filter: Filter,
        write: (Int, IntArray) -> Unit,
    ) {
        val line = IntArray(w)
        val light = if (filter == Filter.PAPER || filter == Filter.MONO) background() else null
        val xScale = (mesh.columns - 1f) / (w - 1)
        for (row in 0 until h) {
            val y = row * (mesh.rows - 1f) / (h - 1)
            val j = min(y.toInt(), mesh.rows - 2)
            val fy = y - j
            for (column in 0 until w) {
                val x = column * xScale
                val i = min(x.toInt(), mesh.columns - 2)
                val fx = x - i
                val a = mesh[i, j]
                val b = mesh[i + 1, j]
                val c = mesh[i, j + 1]
                val d = mesh[i + 1, j + 1]
                val sx = interpolate(a.x, b.x, c.x, d.x, fx, fy).coerceIn(0f, 1f) * (width - 1)
                val sy = interpolate(a.y, b.y, c.y, d.y, fx, fy).coerceIn(0f, 1f) * (height - 1)
                val color = sample(sx, sy)
                line[column] = if (light == null) color else light.enhance(color, sx, sy, filter)
            }
            shadows?.correctLine(row, h, line)
            write(row, line)
        }
    }

    private fun sample(x: Float, y: Float): Int {
        val u = min(x.toInt(), width - 2)
        val v = min(y.toInt(), height - 2)
        val k = v * width + u
        val fx = x - u
        val fy = y - v
        fun channel(shift: Int): Int =
            interpolate(
                    (pixels[k] ushr shift and 255).toFloat(),
                    (pixels[k + 1] ushr shift and 255).toFloat(),
                    (pixels[k + width] ushr shift and 255).toFloat(),
                    (pixels[k + width + 1] ushr shift and 255).toFloat(),
                    fx,
                    fy,
                )
                .roundToInt()
        return rgb(channel(16), channel(8), channel(0))
    }

    // Per-channel paper whites correct both shadows and tinted illumination.
    private fun background(): Light {
        val step = (maxOf(width, height) / 32).coerceAtLeast(8)
        val cols = (width + step - 1) / step
        val rows = (height + step - 1) / step
        val hist = Array(3) { IntArray(256) }
        val values = Array(3) { FloatArray(cols * rows) }
        for (n in 0 until cols * rows) {
            hist.forEach { it.fill(0) }
            val x = n % cols * step
            val y = n / cols * step
            var count = 0
            for (v in y until min(y + step, height) step 2) {
                for (u in x until min(x + step, width) step 2) {
                    val pixel = pixels[v * width + u]
                    hist[0][pixel ushr 16 and 255]++
                    hist[1][pixel ushr 8 and 255]++
                    hist[2][pixel and 255]++
                    count++
                }
            }
            for (channel in hist.indices) {
                var p = 255
                var above = 0
                val bins = hist[channel]
                while (p > 110 && above + bins[p] < count * .12f) above += bins[p--]
                values[channel][n] = p.toFloat()
            }
        }
        // A coloured region that fills a tile is not itself a paper-white reference.
        // Keep global chromaticity in those tiles, still allowing neutral shadows.
        val white =
            FloatArray(3) { c ->
                val sorted = values[c].sortedArray()
                sorted[(sorted.size * .85f).toInt()]
            }
        for (i in 0 until cols * rows) {
            val r = values[0][i] / white[0]
            val g = values[1][i] / white[1]
            val b = values[2][i] / white[2]
            val protect = ((maxOf(r, g, b) - minOf(r, g, b) - .14f) / .11f).coerceIn(0f, 1f)
            for (c in values.indices) values[c][i] += protect * (white[c] - values[c][i])
        }
        return Light(values, step, cols, rows)
    }

    private class Light(
        val whites: Array<FloatArray>,
        val step: Int,
        val cols: Int,
        val rows: Int,
    ) {
        fun enhance(color: Int, x: Float, y: Float, filter: Filter): Int {
            val u = (x / step - .5f).coerceIn(0f, cols - 1f)
            val v = (y / step - .5f).coerceIn(0f, rows - 1f)
            val i = u.toInt()
            val j = v.toInt()
            val next = min(i + 1, cols - 1)
            val lower = min(j + 1, rows - 1)
            fun at(values: FloatArray) =
                interpolate(
                    values[j * cols + i],
                    values[j * cols + next],
                    values[lower * cols + i],
                    values[lower * cols + next],
                    u - i,
                    v - j,
                )
            val r = (color ushr 16 and 255) / at(whites[0])
            val g = (color ushr 8 and 255) / at(whites[1])
            val b = (color and 255) / at(whites[2])
            val luminosity = .299f * r + .587f * g + .114f * b
            if (filter == Filter.MONO) {
                val ink = ((luminosity - .72f) * 1500 + 128).toInt().coerceIn(0, 255)
                return rgb(ink, ink, ink)
            }
            // Suppress weak colour noise in neutral ink while preserving coloured marks.
            val saturation = ((maxOf(r, g, b) - minOf(r, g, b)) * 4 - .28f).coerceIn(0f, 1f)
            fun adjust(c: Float) =
                ((luminosity + (c - luminosity) * saturation) * 305 - 46)
                    .roundToInt()
                    .coerceIn(0, 255)
            return rgb(adjust(r), adjust(g), adjust(b))
        }
    }
}

private fun interpolate(a: Float, b: Float, c: Float, d: Float, x: Float, y: Float) =
    (a + (b - a) * x) * (1 - y) + (c + (d - c) * x) * y

private fun rgb(r: Int, g: Int, b: Int) = -0x1000000 or (r shl 16) or (g shl 8) or b
