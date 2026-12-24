package dev.scanner.engine

import android.util.LruCache
import dev.scanner.core.Crop
import dev.scanner.core.Page
import dev.scanner.core.PageId
import dev.scanner.core.ScanFailure
import dev.scanner.imaging.Mesh
import dev.scanner.imaging.Raster
import dev.scanner.imaging.ShadowMap
import java.io.File
import java.util.concurrent.CancellationException

internal class ShadowCorrection(private val estimator: ShadowEstimator) {
    // Source files are immutable. Rotation is applied after correction and does not invalidate it.
    private data class Key(val id: PageId, val crop: Crop, val gridTime: Long)

    private val cache = LruCache<Key, ShadowMap>(8)

    fun estimate(source: File, grid: File, page: Page, mesh: Mesh): ShadowMap {
        val key = Key(page.id, page.crop, grid.lastModified())
        cache.get(key)?.let {
            return it
        }
        // Use the same input for preview and export. Run inference before allocating the full
        // raster.
        val input = input(source, mesh)
        return try {
            ShadowMap.estimate(input, estimator.restore(input), ShadowEstimator.SIDE).also {
                cache.put(key, it)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ScanFailure.Shadow(e)
        } catch (e: LinkageError) {
            throw ScanFailure.Shadow(e)
        }
    }

    private fun input(source: File, mesh: Mesh): FloatArray {
        val preview = ScanEngine.decode(source, 1024)
        val w = preview.width
        val h = preview.height
        val pixels = IntArray(w * h)
        try {
            preview.getPixels(pixels, 0, w, 0, 0, w, h)
        } finally {
            preview.recycle()
        }
        return Raster(pixels, w, h).modelInput(mesh, ShadowEstimator.SIDE)
    }
}
