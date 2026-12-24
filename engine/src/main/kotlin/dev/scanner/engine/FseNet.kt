package dev.scanner.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/** RGB planes in [0, 1], both in rectified page coordinates. */
fun interface ShadowEstimator {
    fun restore(rgb: FloatArray): FloatArray

    companion object {
        const val SIDE = 256
    }
}

/** Maps packed weights from the APK. Expanded kernels live only for one inference. */
class FseNet(context: Context) : ShadowEstimator {
    private val assets = context.applicationContext.assets
    private val graph by lazy {
        assets.openFd("fsenet/sd7k.onnx").use { asset ->
            asset.createInputStream().use { stream ->
                stream.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
            }
        }
    }

    override fun restore(rgb: FloatArray): FloatArray {
        val side = ShadowEstimator.SIDE.toLong()
        val shape = longArrayOf(1, 3, side, side)
        val environment = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(3)
            options.setCPUArenaAllocator(false)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
            environment.createSession(graph.duplicate(), options).use { session ->
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(rgb), shape).use { tensor ->
                    session.run(mapOf("image" to tensor)).use { output ->
                        val result = output[0] as OnnxTensor
                        check(result.info.shape.contentEquals(shape))
                        return FloatArray(rgb.size).also { result.floatBuffer.get(it) }
                    }
                }
            }
        }
    }
}
