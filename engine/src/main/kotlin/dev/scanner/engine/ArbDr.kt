package dev.scanner.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import dev.scanner.core.PageFrame
import dev.scanner.core.Point
import dev.scanner.imaging.ArbGeometry
import dev.scanner.imaging.GridInput
import dev.scanner.imaging.Mesh
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/** ArbDR FP32, official fast mode. Only one stage's expanded kernels are resident at a time. */
class ArbDr(context: Context) : DocumentDewarper {
    private val assets = context.applicationContext.assets
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val localize by lazy { map("lnet") }
    private val flatten by lazy { map("cnet") }
    private val refine by lazy { map("fnet") }

    private fun map(name: String) =
        assets.openFd("arbdr/arbdr_$name.onnx").use { asset ->
            asset.createInputStream().use {
                it.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
            }
        }

    override fun detect(photo: PageFrame): Mesh? {
        val input = GridInput(photo, WIDTH, HEIGHT)
        input.fill()
        val location = run(localize, input.rgb) ?: return null
        val viewport = ArbGeometry.viewport(location) ?: return null
        input.fill(viewport)
        val coarse = ArbGeometry.project(viewport, run(flatten, input.rgb) ?: return null)
        input.fill(coarse)
        val residual = run(refine, input.rgb) ?: return null
        val final = ArbGeometry.compose(coarse, residual)
        return final.takeIf(Mesh::plausible) ?: coarse.takeIf(Mesh::plausible)
    }

    private companion object {
        const val WIDTH = 488
        const val HEIGHT = 712
    }

    private fun run(graph: ByteBuffer, input: FloatArray): Mesh? {
        val shape = longArrayOf(1, 3, HEIGHT.toLong(), WIDTH.toLong())
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(3)
            options.setCPUArenaAllocator(false)
            environment.createSession(graph.duplicate(), options).use { session ->
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), shape).use { tensor ->
                    session.run(mapOf("image" to tensor)).use { output ->
                        val result = output[0] as OnnxTensor
                        check(result.info.shape.contentEquals(longArrayOf(1, 2, 45, 31)))
                        val values = result.floatBuffer
                        val count = 31 * 45
                        return Mesh(
                            31,
                            45,
                            List(count) { i ->
                                val x = values[i]
                                val y = values[i + count]
                                if (!x.isFinite() || !y.isFinite()) return null
                                Point((x + 1) * .5f, (y + 1) * .5f)
                            },
                        )
                    }
                }
            }
        }
    }
}
