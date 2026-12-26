package dev.scanner.engine

import com.google.ai.edge.litert.CompiledModel

/** A single-input model. Callers serialize all access, including resource disposal. */
internal class LiteGraph
private constructor(
    private val model: CompiledModel,
    own: (AutoCloseable) -> Unit,
) {
    private val inputs = model.createInputBuffers().also { it.forEach(own) }
    private val outputs = model.createOutputBuffers().also { it.forEach(own) }

    fun run(rgb: FloatArray): List<FloatArray> {
        inputs.single().writeFloat(rgb)
        model.run(inputs, outputs)
        return outputs.map { it.readFloat() }
    }

    /**
     * Close buffers before graphs and graphs before the shared environment, even on partial setup.
     */
    class Resources : AutoCloseable {
        private val handles = ArrayDeque<AutoCloseable>()

        fun <T : AutoCloseable> own(handle: T): T = handle.also { handles.addFirst(it) }

        fun graph(model: CompiledModel) = LiteGraph(own(model)) { own(it) }

        override fun close() {
            while (handles.isNotEmpty()) {
                val handle = handles.removeFirst()
                try {
                    handle.close()
                } catch (e: Exception) {
                    android.util.Log.w("ScannerLiteRT", "Failed to release a LiteRT resource", e)
                }
            }
        }
    }
}
