package dev.scanner.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import dev.scanner.core.Point
import dev.scanner.imaging.Mesh
import java.io.File
import java.nio.FloatBuffer

/** Application-scoped session. The graph references a sibling external weights file. */
class UvDoc(context: Context) : DocumentDewarper {
    private val app = context.applicationContext
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val session by lazy {
        val dir = File(app.noBackupFilesDir, "uvdoc-39c8284d")
        dir.mkdirs()
        val graph = "UVDoc_grid.onnx"
        for (name in listOf(graph, "$graph.data")) {
            val file = File(dir, name)
            if (!file.isFile) {
                val temp = File(dir, "$name.tmp")
                app.assets.open("uvdoc/$name").use { input ->
                    temp.outputStream().use { input.copyTo(it) }
                }
                check(temp.renameTo(file))
            }
        }
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(3)
            options.setCPUArenaAllocator(false)
            environment.createSession(File(dir, graph).path, options)
        }
    }

    override fun detect(photo: Bitmap): Mesh? {
        val input = session.inputInfo.entries.single()
        val shape = (input.value.info as TensorInfo).shape
        val w = shape[3].toInt()
        val h = shape[2].toInt()
        val scaled = Bitmap.createScaledBitmap(photo, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== photo) scaled.recycle()
        val plane = pixels.size
        val rgb = FloatArray(plane * 3)
        for (i in pixels.indices) {
            val c = pixels[i]
            rgb[i] = (c ushr 16 and 255) / 255f
            rgb[i + plane] = (c ushr 8 and 255) / 255f
            rgb[i + 2 * plane] = (c and 255) / 255f
        }
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(rgb), shape).use { tensor ->
            session.run(mapOf(input.key to tensor)).use { output ->
                val result = output[0] as OnnxTensor
                val dims = result.info.shape
                check(dims.size == 4 && dims[1] == 2L)
                val count = (dims[2] * dims[3]).toInt()
                val values = result.floatBuffer
                val mesh =
                    Mesh(
                        dims[3].toInt(),
                        dims[2].toInt(),
                        List(count) { i ->
                            Point((values[i] + 1) / 2, (values[i + count] + 1) / 2)
                        },
                    )
                return mesh.takeIf(Mesh::plausible)
            }
        }
    }
}
