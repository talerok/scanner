package dev.scanner.engine

import android.content.Context
import dev.scanner.core.PageFrame
import dev.scanner.core.Point
import dev.scanner.imaging.ArbGeometry
import dev.scanner.imaging.GridInput
import dev.scanner.imaging.Mesh

/** ArbDR fast mode. Inputs and outputs are interleaved RGB and XY respectively (NHWC). */
class ArbDr(context: Context) : DocumentDewarper, AutoCloseable {
    private val runtime = LiteDewarpRuntime(context.applicationContext)

    fun prepare() = runtime.prepare()

    override fun detect(photo: PageFrame): Mesh? = runtime.useStages { stages ->
        val input = GridInput(photo, 488, 712)
        input.fill()
        val location = grid(stages.location.run(input.rgb).single())
        val viewport = ArbGeometry.viewport(location) ?: return@useStages null
        input.fill(viewport)
        val shape = grid(stages.shape.run(input.rgb).single())
        val coarse = ArbGeometry.project(viewport, shape)
        input.fill(coarse)
        val residual = grid(stages.refinement.run(input.rgb).single())
        val final = ArbGeometry.compose(coarse, residual)
        final.takeIf(Mesh::plausible) ?: coarse.takeIf(Mesh::plausible)
    }

    private fun grid(values: FloatArray): Mesh {
        check(values.size == 31 * 45 * 2)
        return Mesh(
            31,
            45,
            List(31 * 45) { i ->
                val x = values[2 * i]
                val y = values[2 * i + 1]
                check(x.isFinite() && y.isFinite()) { "Non-finite ArbDR coordinates" }
                Point((x + 1) * .5f, (y + 1) * .5f)
            },
        )
    }

    override fun close() = runtime.close()
}
