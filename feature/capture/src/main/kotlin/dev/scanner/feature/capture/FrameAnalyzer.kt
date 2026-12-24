package dev.scanner.feature.capture

import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import dev.scanner.core.*
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

internal data class AnalyzedFrame(
    val quality: FrameQuality = FrameQuality(Guidance.FRAME),
    val display: List<Point>? = null,
    val hint: CaptureHint? = null,
    val sampledAt: Long = 0L,
) {
    fun fresh() = SystemClock.elapsedRealtime() - sampledAt in 0..400
}

internal class FrameAnalyzer(
    private val detector: PageDetector,
    private val report: (AnalyzedFrame) -> Unit,
) : ImageAnalysis.Analyzer {
    private var inspector = FrameInspector()
    private var previous = -1L
    private var previousRotation = -1
    @Volatile private var sensorToView: Matrix? = null

    override fun getTargetCoordinateSystem() = ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED

    override fun updateTransform(matrix: Matrix?) {
        sensorToView = matrix?.let { Matrix(it) }
    }

    override fun analyze(image: ImageProxy) {
        try {
            val time = TimeUnit.NANOSECONDS.toMillis(image.imageInfo.timestamp)
            if (previous >= 0 && time - previous in 0 until 80) return
            previous = time
            val start = SystemClock.elapsedRealtime()
            val planes = image.planes
            if (planes.size != 3) return
            val rect = image.cropRect
            if (rect.isEmpty) return
            val rotation = image.imageInfo.rotationDegrees
            if (rotation != previousRotation) {
                inspector = FrameInspector()
                previousRotation = rotation
            }
            val transform =
                FrameTransform(rect.left, rect.top, rect.width(), rect.height(), rotation)
            val frame = transform.sample(Plane(planes[0]), Plane(planes[1]), Plane(planes[2]))
            val detection = detector.detect(frame, inspector.recentOutline(time))
            val quality = inspector.inspect(frame.luma, time, detection)
            val quad = quality.outline
            val view = sensorToView
            val inverse = Matrix()
            val display =
                if (
                    view != null &&
                        quad != null &&
                        image.imageInfo.sensorToBufferTransformMatrix.invert(inverse)
                ) {
                    val mapping = Matrix().apply { setConcat(view, inverse) }
                    quad.corners.map { point ->
                        val raw = transform.toBuffer(point)
                        val xy = floatArrayOf(raw.x, raw.y)
                        mapping.mapPoints(xy)
                        Point(xy[0], xy[1])
                    }
                } else null
            val hint =
                if (quality.current && quad != null) CaptureHint(quad, transform.aspectRatio)
                else null
            report(AnalyzedFrame(quality, display, hint, start))
        } finally {
            image.close()
        }
    }
}

internal class Plane(
    private val buffer: ByteBuffer,
    private val rowStride: Int,
    private val pixelStride: Int,
) {
    constructor(
        plane: ImageProxy.PlaneProxy
    ) : this(plane.buffer, plane.rowStride, plane.pixelStride)

    private val origin = buffer.position()

    operator fun get(x: Int, y: Int) =
        buffer.get(origin + y * rowStride + x * pixelStride).toInt() and 255
}

/** Inverse of the CameraX rotation, including the viewport's crop origin. */
internal class FrameTransform(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val rotation: Int,
) {
    val aspectRatio =
        if (rotation % 180 == 0) width.toFloat() / height else height.toFloat() / width

    fun toBuffer(point: Point): Point {
        val (u, v) =
            when (rotation) {
                90 -> Point(point.y, 1f - point.x)
                180 -> Point(1f - point.x, 1f - point.y)
                270 -> Point(1f - point.y, point.x)
                else -> point
            }
        return Point(left + u * width, top + v * height)
    }

    fun sample(luma: Plane, cb: Plane, cr: Plane): PageFrame {
        val side = FrameInspector.SIDE
        val frame = ByteArray(side * side)
        val colors = IntArray(frame.size)
        for (y in 0 until side) {
            val v = top + (2 * y + 1) * height / (2 * side)
            for (x in 0 until side) {
                val u = left + (2 * x + 1) * width / (2 * side)
                val dest =
                    when (rotation) {
                        90 -> x * side + side - 1 - y
                        180 -> frame.lastIndex - y * side - x
                        270 -> (side - 1 - x) * side + y
                        else -> y * side + x
                    }
                val value = luma[u, v]
                frame[dest] = value.toByte()
                // YUV_420_888 chroma coordinates are relative to the uncropped sensor buffer.
                val blue = cb[u / 2, v / 2] - 128
                val red = cr[u / 2, v / 2] - 128
                val light = 298 * (value - 16) + 128
                val r = ((light + 409 * red) shr 8).coerceIn(0, 255)
                val g = ((light - 100 * blue - 208 * red) shr 8).coerceIn(0, 255)
                val b = ((light + 516 * blue) shr 8).coerceIn(0, 255)
                colors[dest] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return PageFrame(frame, colors, side, side, aspectRatio)
    }
}
