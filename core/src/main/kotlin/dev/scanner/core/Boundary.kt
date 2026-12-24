package dev.scanner.core

import kotlin.math.abs
import kotlin.math.hypot

/** Coordinates are normalized to the upright, cropped camera image, before display scaling. */
data class CaptureHint(val quad: Quad, val aspectRatio: Float)

/** maskOverlap is absent when the boundary came from geometry alone. */
data class PageBoundary(val quad: Quad, val straightSides: Int, val maskOverlap: Float? = null)

/** Upright samples. Preview buffers are square, aspectRatio describes the original viewport. */
class PageFrame(
    val luma: ByteArray,
    val argb: IntArray,
    val width: Int,
    val height: Int,
    val aspectRatio: Float = width.toFloat() / height,
) {
    init {
        require(width >= 2 && height >= 2 && luma.size == width * height && argb.size == luma.size)
        require(aspectRatio.isFinite() && aspectRatio > 0f)
    }
}

fun interface PageDetector {
    fun detect(frame: PageFrame, hint: Quad?): PageBoundary?
}

fun Quad.distanceTo(other: Quad): Float =
    corners.zip(other.corners).maxOf { (p, q) ->
        hypot(p.x - q.x, p.y - q.y)
    }

val Quad.area: Float
    get() = abs((c - a).cross(d - b)) / 2f
