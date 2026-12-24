package dev.scanner.feature.capture

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.TimeUnit

internal class FrameAnalyzer(private val report: (FrameQuality) -> Unit) : ImageAnalysis.Analyzer {
    private val inspector = FrameInspector()
    private var previous = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val time = TimeUnit.NANOSECONDS.toMillis(image.imageInfo.timestamp)
            if (time - previous in 0 until 125) return
            previous = time
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val rect = image.cropRect
            val side = FrameInspector.SIDE
            val frame = IntArray(side * side)
            val rotation = image.imageInfo.rotationDegrees
            for (y in 0 until side) for (x in 0 until side) {
                val u = rect.left + ((2 * x + 1) * rect.width()) / (2 * side)
                val v = rect.top + ((2 * y + 1) * rect.height()) / (2 * side)
                val dest =
                    when (rotation) {
                        90 -> x * side + side - 1 - y
                        180 -> frame.lastIndex - y * side - x
                        270 -> (side - 1 - x) * side + y
                        else -> y * side + x
                    }
                frame[dest] =
                    buffer.get(v * plane.rowStride + u * plane.pixelStride).toInt() and 255
            }
            report(inspector.inspect(frame, time))
        } finally {
            image.close()
        }
    }
}
