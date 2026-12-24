package dev.scanner.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import dev.scanner.core.*
import dev.scanner.imaging.BoundaryFinder
import dev.scanner.imaging.DocQuadCodec
import java.nio.FloatBuffer

/** Shared CPU session. All buffers and coordinate transforms belong to one invocation. */
class DocQuadNet(context: Context) : PageDetector {
    private val app = context.applicationContext
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val session by lazy {
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            val bytes = app.assets.open("docquad/docquadnet256.ort").use { it.readBytes() }
            environment.createSession(bytes, options)
        }
    }

    @Volatile private var unavailable = false

    override fun detect(frame: PageFrame, hint: Quad?): PageBoundary? {
        val finder = BoundaryFinder(frame.luma, frame.width, frame.height)
        if (!unavailable) {
            try {
                infer(frame, hint, finder)?.let {
                    return it
                }
            } catch (e: Exception) {
                disable(e)
            } catch (e: LinkageError) {
                disable(e)
            }
        }
        // Keep the preview responsive on a missed frame. Do not run a second network.
        return finder.locate(null, hint)
    }

    private fun disable(error: Throwable) {
        unavailable = true
        Log.w("DocQuadNet", "Using gradient-based boundary detection", error)
    }

    private fun infer(frame: PageFrame, hint: Quad?, finder: BoundaryFinder): PageBoundary? {
        val codec = DocQuadCodec(frame.aspectRatio)
        val input = FloatBuffer.wrap(codec.encode(frame))
        val side = DocQuadCodec.SIDE.toLong()
        OnnxTensor.createTensor(environment, input, longArrayOf(1, 3, side, side)).use { tensor ->
            session.run(mapOf("input" to tensor)).use { output ->
                val maps = (output[0] as OnnxTensor).floatBuffer
                val mask = (output[1] as OnnxTensor).floatBuffer
                val prediction = codec.decode(maps, mask) ?: return null
                val quad = prediction.quad
                val refined = finder.locate(quad, hint) ?: return null
                // A stronger transition inside the sheet may be a table or text block.
                val overlap = codec.overlap(refined.quad, mask)
                return if (overlap + .04f >= prediction.overlap) refined.copy(maskOverlap = overlap)
                else PageBoundary(quad, 0, prediction.overlap)
            }
        }
    }
}
