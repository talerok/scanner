package dev.scanner.engine

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import java.util.concurrent.ExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Compile, run and release on a single thread, including the OpenGL context and reusable buffers.
 */
internal class LiteDewarpRuntime(private val app: Context) : AutoCloseable {
    private val worker =
        ScheduledThreadPoolExecutor(1) { task -> Thread(task, "Scanner-ArbDR") }
            .apply { removeOnCancelPolicy = true }
    private var stages: Stages? = null
    private var eviction: ScheduledFuture<*>? = null
    // The Android emulator runs a software GPU. Use its native CPU kernels instead.
    private var tryGpu = Build.HARDWARE !in setOf("ranchu", "goldfish")

    fun prepare() {
        worker.execute {
            try {
                withBackend { Unit }
            } catch (e: Exception) {
                Log.w(TAG, "Deferring LiteRT initialization until capture", e)
            } catch (e: LinkageError) {
                Log.w(TAG, "LiteRT library unavailable", e)
            }
        }
    }

    fun <T> useStages(block: (Stages) -> T): T {
        val job = worker.submit<T> { withBackend(block) }
        return try {
            job.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            job.cancel(false)
            Thread.currentThread().interrupt()
            throw java.util.concurrent.CancellationException("Interrupted during dewarping")
        }
    }

    private fun <T> withBackend(block: (Stages) -> T): T {
        eviction?.cancel(false)
        try {
            if (tryGpu) {
                try {
                    return block(acquire(true))
                } catch (e: java.util.concurrent.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    disableGpu(e)
                } catch (e: LinkageError) {
                    disableGpu(e)
                }
            }
            return block(acquire(false))
        } finally {
            synchronized(worker) {
                if (!worker.isShutdown)
                    eviction = worker.schedule({ release() }, 60, TimeUnit.SECONDS)
            }
        }
    }

    private fun acquire(gpu: Boolean): Stages =
        stages ?: Stages.create(app, gpu).also { stages = it }

    private fun disableGpu(error: Throwable) {
        tryGpu = false
        release()
        Log.w(TAG, "GPU unavailable, retrying ArbDR on LiteRT CPU", error)
    }

    private fun release() {
        stages?.close()
        stages = null
    }

    override fun close() {
        synchronized(worker) {
            if (worker.isShutdown) return
            worker.execute {
                eviction?.cancel(false)
                release()
            }
            worker.shutdown()
        }
    }

    internal class Stages
    private constructor(
        val location: LiteGraph,
        val shape: LiteGraph,
        val refinement: LiteGraph,
        private val resources: LiteGraph.Resources,
    ) : AutoCloseable {
        override fun close() = resources.close()

        companion object {
            fun create(app: Context, gpu: Boolean): Stages {
                val handles = LiteGraph.Resources()
                try {
                    val environment = handles.own(Environment.create(app))
                    val stages =
                        listOf("lnet", "cnet", "fnet").map { id ->
                            val options =
                                if (gpu) CompiledModel.Options(Accelerator.GPU, Accelerator.CPU)
                                else CompiledModel.Options(Accelerator.CPU)
                            options.cpuOptions = CompiledModel.CpuOptions(numThreads = 4)
                            if (gpu)
                                options.gpuOptions =
                                    CompiledModel.GpuOptions(
                                        precision =
                                            CompiledModel.GpuOptions.Precision.FP16_WITH_FP32_ACCUM,
                                        serializationDir = app.codeCacheDir.absolutePath,
                                        modelCacheKey = "arbdr-7dea00e-fp16-v1-$id",
                                    )
                            val model =
                                CompiledModel.create(
                                    app.assets,
                                    "arbdr/arbdr_$id.tflite",
                                    options,
                                    environment,
                                )
                            val graph = handles.graph(model)
                            Log.i(
                                TAG,
                                "$id: GPU requested=$gpu, fully on GPU=${gpu && model.isNonCpuFullyAccelerated()}",
                            )
                            graph
                        }
                    return Stages(stages[0], stages[1], stages[2], handles)
                } catch (failure: Throwable) {
                    handles.close()
                    throw failure
                }
            }
        }
    }

    private companion object {
        const val TAG = "ScannerLiteRT"
    }
}
