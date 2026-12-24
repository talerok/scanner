package dev.scanner.core

data class Point(val x: Float, val y: Float) {
    operator fun minus(other: Point) = Point(x - other.x, y - other.y)

    fun cross(other: Point) = x * other.y - y * other.x

    fun bounded() = Point(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

data class Quad(val a: Point, val b: Point, val c: Point, val d: Point) {
    val corners
        get() = listOf(a, b, c, d)

    // Clockwise in image space. Reject crossed, concave and near-degenerate crops.
    val valid: Boolean
        get() {
            val p = corners
            return p.all { it == it.bounded() } &&
                p.indices.all { i ->
                    val start = p[i]
                    (p[(i + 1) % 4] - start).cross(p[(i + 2) % 4] - start) > .005f
                }
        }

    fun moving(index: Int, point: Point): Quad {
        val p = corners.toMutableList().apply { set(index, point.bounded()) }
        return Quad(p[0], p[1], p[2], p[3]).takeIf { it.valid } ?: this
    }

    companion object {
        val Full = Quad(Point(0f, 0f), Point(1f, 0f), Point(1f, 1f), Point(0f, 1f))
    }
}
