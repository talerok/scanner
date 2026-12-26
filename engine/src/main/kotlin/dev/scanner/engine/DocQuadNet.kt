package dev.scanner.engine

import android.content.Context
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import dev.scanner.core.*
import dev.scanner.imaging.BoundaryFinder
import dev.scanner.imaging.DocQuadCodec
import java.nio.FloatBuffer

/** Serialize camera and still-image inference. Only the reusable native buffers need the lock. */
class DocQuadNet(context: Context) : PageDetector, AutoCloseable {
    private val app = context.applicationContext
    private val input = FloatArray(DocQuadCodec.INPUT_SIZE)
    private val resources = LiteGraph.Resources()
    private val session by lazy {
        val options =
            CompiledModel.Options(Accelerator.CPU).apply {
                cpuOptions = CompiledModel.CpuOptions(numThreads = 2)
            }
        val model = CompiledModel.create(app.assets, "docquad/docquadnet256.tflite", options)
        resources.graph(model)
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
        close()
        Log.w("DocQuadNet", "Using gradient-based boundary detection", error)
    }

    override fun close() {
        synchronized(input) {
            unavailable = true
            resources.close()
        }
    }

    private fun infer(frame: PageFrame, hint: Quad?, finder: BoundaryFinder): PageBoundary? {
        val codec = DocQuadCodec(frame.aspectRatio)
        val (corners, logits) =
            synchronized(input) {
                if (unavailable) return null
                session.run(codec.encode(frame, input))
            }
        val maps = FloatBuffer.wrap(corners)
        val mask = FloatBuffer.wrap(logits)
        val prediction = codec.decode(maps, mask) ?: return null
        val quad = prediction.quad
        val refined = finder.locate(quad, hint) ?: return null
        // A stronger transition inside the sheet may be a table or text block.
        val overlap = codec.overlap(refined.quad, mask)
        return if (overlap + .04f >= prediction.overlap) refined.copy(maskOverlap = overlap)
        else PageBoundary(quad, 0, prediction.overlap)
    }
}
