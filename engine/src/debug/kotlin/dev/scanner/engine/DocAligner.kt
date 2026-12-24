package dev.scanner.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import dev.scanner.core.*
import dev.scanner.imaging.BoundaryFinder
import java.nio.FloatBuffer
import kotlin.math.*

/** One shared LCNet100 session for CameraX analysis and the final exposure. */
class DocAligner(context: Context) : PageDetector {
    private val app = context.applicationContext
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val session by lazy {
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            val bytes =
                app.assets.open("docaligner/docaligner-lcnet100.onnx").use { it.readBytes() }
            environment.createSession(bytes, options)
        }
    }

    @Volatile private var unavailable = false

    override fun detect(frame: PageFrame, hint: Quad?): PageBoundary? {
        val luma = frame.luma
        val width = frame.width
        val height = frame.height
        val finder = BoundaryFinder(luma, width, height)
        if (unavailable) return finder.locate(null, hint)
        try {
            val prediction = predict(luma, width, height, 0)
            if (prediction != null) return finder.locate(prediction, hint)
            // A page may fill the photograph. Give the heatmap model some context,
            // then require support for each newly proposed cut in the real image.
            val padded = predict(luma, width, height, 16)
            if (padded != null)
                finder.partial(padded)?.let {
                    return it
                }
        } catch (e: Exception) {
            disable(e)
        } catch (e: LinkageError) {
            disable(e)
        }
        return finder.locate(null, hint)
    }

    private fun disable(error: Throwable) {
        unavailable = true
        Log.w("DocAligner", "Using gradient-based boundary detection", error)
    }

    private fun predict(pixels: ByteArray, width: Int, height: Int, padding: Int): Quad? {
        // Use the luminance plane for both paths, including devices with non-contiguous chroma.
        val plane = SIDE * SIDE
        val input = FloatArray(plane * 3)
        val span = SIDE - 2 * padding
        if (padding != 0) input.fill(.27f)
        for (y in 0 until span) {
            val row = (2 * y + 1) * height / (2 * span) * width
            for (x in 0 until span) {
                val value = (pixels[row + (2 * x + 1) * width / (2 * span)].toInt() and 255) / 255f
                val i = (y + padding) * SIDE + x + padding
                input[i] = value
                input[i + plane] = value
                input[i + 2 * plane] = value
            }
        }
        val shape = longArrayOf(1, 3, SIDE.toLong(), SIDE.toLong())
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf("img" to tensor)).use { output ->
                val result = output[0] as OnnxTensor
                check(result.info.shape.contentEquals(longArrayOf(1, 4, 128, 128)))
                val values = result.floatBuffer
                fun map(v: Float): Float {
                    if (padding == 0) return v
                    val p = (v * SIDE - padding) / span
                    return when {
                        p < .025f -> 0f
                        p > .975f -> 1f
                        else -> p
                    }
                }
                val points =
                    List(4) { channel ->
                        val p = peak(values, channel) ?: return null
                        Point(map(p.x), map(p.y))
                    }
                return Quad(points[0], points[1], points[2], points[3]).takeIf { it.valid }
            }
        }
    }

    /** Weighted centroid of the strongest local peak, without averaging competing documents. */
    private fun peak(values: FloatBuffer, channel: Int): Point? {
        val start = channel * MAP * MAP
        var center = 0
        var best = .30f
        for (i in 0 until MAP * MAP) {
            val score = values[start + i]
            if (score > best) {
                center = i
                best = score
            }
        }
        val cx = center % MAP
        val cy = center / MAP
        var x = 0f
        var y = 0f
        var weight = 0f
        for (v in max(0, cy - 5)..min(MAP - 1, cy + 5)) for (u in
            max(0, cx - 5)..min(MAP - 1, cx + 5)) {
            val score = values[start + v * MAP + u]
            if (score < max(.30f, .5f * best)) continue
            weight += score
            x += u * score
            y += v * score
        }
        if (weight < .65f) return null
        return Point((x / weight + .5f) / MAP, (y / weight + .5f) / MAP)
    }

    private companion object {
        const val SIDE = 256
        const val MAP = 128
    }
}
