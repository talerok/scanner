package dev.scanner.imaging

import dev.scanner.core.Point
import dev.scanner.core.Quad
import kotlin.math.hypot
import kotlin.math.roundToInt

// Homography from the unit square into the source quadrilateral.
fun Quad.perspective(): Mesh {
    require(valid)
    val u = b - c
    val v = d - c
    val diff = (a - b) - (d - c)
    val g = diff.cross(v) / u.cross(v)
    val h = u.cross(diff) / u.cross(v)
    return Mesh.sample(65, 65) { x, y ->
        val s = 1f + g * x + h * y
        Point(
            (a.x + (b.x * (1 + g) - a.x) * x + (d.x * (1 + h) - a.x) * y) / s,
            (a.y + (b.y * (1 + g) - a.y) * x + (d.y * (1 + h) - a.y) * y) / s,
        )
    }
}

/** Nodes are inverse coordinates in the original, EXIF-oriented photo. */
class Mesh(val columns: Int, val rows: Int, internal val nodes: List<Point>) {
    init {
        require(columns in 2..128 && rows in 2..128 && nodes.size == columns * rows)
    }

    operator fun get(x: Int, y: Int) = nodes[y * columns + x]

    internal fun map(transform: (Point) -> Point) = Mesh(columns, rows, nodes.map(transform))

    /** Bilinear sampling in unit coordinates. Outside the grid, extrapolate the last cell. */
    internal inline fun <T> interpolateAt(x: Float, y: Float, sample: (Float, Float) -> T): T {
        val u = x * (columns - 1)
        val v = y * (rows - 1)
        val i = u.toInt().coerceIn(0, columns - 2)
        val j = v.toInt().coerceIn(0, rows - 2)
        val a = this[i, j]
        val b = this[i + 1, j]
        val c = this[i, j + 1]
        val d = this[i + 1, j + 1]
        val fx = u - i
        val fy = v - j
        return sample(
            (a.x + (b.x - a.x) * fx) * (1 - fy) + (c.x + (d.x - c.x) * fx) * fy,
            (a.y + (b.y - a.y) * fx) * (1 - fy) + (c.y + (d.y - c.y) * fx) * fy,
        )
    }

    internal fun at(x: Float, y: Float) = interpolateAt(x, y, ::Point)

    val corners
        get() =
            Quad(
                nodes.first().bounded(),
                this[columns - 1, 0].bounded(),
                nodes.last().bounded(),
                this[0, rows - 1].bounded(),
            )

    fun plausible(): Boolean {
        if (!corners.valid || nodes.any { it.x !in 0f..1f || it.y !in 0f..1f }) return false
        val cell = 1f / ((columns - 1) * (rows - 1))
        var area = 0f
        for (y in 0 until rows - 1) for (x in 0 until columns - 1) {
            val a = this[x, y]
            val b = this[x + 1, y]
            val c = this[x + 1, y + 1]
            val d = this[x, y + 1]
            val first = (b - a).cross(d - a)
            val second = (d - c).cross(b - c)
            val minArea = cell * .012f
            if (
                first < minArea ||
                    second < minArea ||
                    first + second > cell * 14 ||
                    (c - b).cross(a - b) < minArea ||
                    (a - d).cross(c - d) < minArea
            )
                return false
            area += (first + second) / 2
        }
        return area in 0.12f..1.25f
    }

    /** Interpolate the four corner displacements over the original inverse map. */
    fun adjusted(target: Quad): Mesh? {
        if (target == corners) return this
        if (!target.valid) return null
        val delta = target.corners.zip(corners.corners) { end, start -> end - start }
        val moved = nodes.mapIndexed { i, point ->
            val u = (i % columns).toFloat() / (columns - 1)
            val v = (i / columns).toFloat() / (rows - 1)
            fun shift(a: Float, b: Float, c: Float, d: Float) =
                (a * (1 - u) + b * u) * (1 - v) + (d * (1 - u) + c * u) * v
            Point(
                point.x + shift(delta[0].x, delta[1].x, delta[2].x, delta[3].x),
                point.y + shift(delta[0].y, delta[1].y, delta[2].y, delta[3].y),
            )
        }
        return Mesh(columns, rows, moved).takeIf(Mesh::plausible)
    }

    fun boundary(): List<Point> = buildList {
        for (x in 0 until columns) add(get(x, 0))
        for (y in 1 until rows) add(get(columns - 1, y))
        for (x in columns - 2 downTo 0) add(get(x, rows - 1))
        for (y in rows - 2 downTo 1) add(get(0, y))
    }

    // Estimate aspect from arc lengths, so a curved edge isn't reduced to its chord.
    fun size(width: Int, height: Int): Pair<Int, Int> {
        fun length(delta: Point) = hypot(delta.x * width, delta.y * height)
        val w =
            (0 until rows).maxOf { y ->
                (1 until columns).sumOf { length(this[it, y] - this[it - 1, y]).toDouble() }
            }
        val h =
            (0 until columns).maxOf { x ->
                (1 until rows).sumOf { length(this[x, it] - this[x, it - 1]).toDouble() }
            }
        val factor = minOf(1.0, maxOf(width, height) / maxOf(w, h))
        return (w * factor).roundToInt().coerceAtLeast(2) to
            (h * factor).roundToInt().coerceAtLeast(2)
    }

    companion object {
        fun sample(columns: Int, rows: Int, at: (Float, Float) -> Point) =
            Mesh(
                columns,
                rows,
                List(columns * rows) {
                    at(
                        (it % columns).toFloat() / (columns - 1),
                        (it / columns).toFloat() / (rows - 1),
                    )
                },
            )
    }
}
