package dev.scanner.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.util.Log
import dev.scanner.api.*
import dev.scanner.core.*
import dev.scanner.imaging.*
import java.io.File
import kotlin.math.roundToInt
import kotlin.math.sqrt

fun interface DocumentDewarper {
    fun detect(photo: PageFrame): Mesh?
}

private class MeshContour(private val mesh: Mesh) : Contour {
    override val corners = mesh.corners

    override fun boundary(quad: Quad) = mesh.adjusted(quad)?.boundary()
}

class ScanEngine(
    private val model: DocumentDewarper,
    private val detector: PageDetector,
    shadows: ShadowEstimator,
) : ImageProcessor {
    private val correction = ShadowCorrection(shadows)

    override fun analyze(source: File, grid: File, hint: CaptureHint?): Crop {
        val preview = decode(source, 1200)
        try {
            val w = preview.width
            val h = preview.height
            val pixels = IntArray(w * h)
            preview.getPixels(pixels, 0, w, 0, 0, w, h)
            val luma =
                ByteArray(pixels.size) { i ->
                    val color = pixels[i]
                    (((color shr 16 and 255) * 77 +
                            (color shr 8 and 255) * 150 +
                            (color and 255) * 29) shr 8)
                        .toByte()
                }
            // CameraX may rotate or recrop between analysis and the actual exposure.
            val matching = hint?.takeIf {
                kotlin.math.abs(w.toFloat() / h / it.aspectRatio - 1f) < .04f
            }
            val frame = PageFrame(luma, pixels, w, h)
            val boundary = detector.detect(frame, matching?.quad)
            val mesh = predict(frame)?.let { PaperEdges(w, h, pixels).refine(it) }
            val choice = CropSelection(luma, w, h).choose(boundary, mesh)
            // Preserve a separate curved alternative for manual review on flat pages.
            if (
                mesh != null &&
                    choice != Crop.Full &&
                    (choice !is Crop.Manual || mesh.corners.distanceTo(choice.quad) < .09f)
            )
                GridCache.write(grid, mesh)
            return choice
        } finally {
            preview.recycle()
        }
    }

    private fun predict(frame: PageFrame): Mesh? =
        try {
            model.detect(frame)?.takeIf(Mesh::plausible)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Scanner", "Dewarping unavailable", e)
            null
        } catch (e: LinkageError) {
            Log.w("Scanner", "Native runtime unavailable", e)
            null
        }

    override fun original(source: File, grid: File) =
        CropSource(decode(source, 1600), GridCache.read(grid)?.let(::MeshContour))

    private fun recover(source: File, grid: File): Mesh? {
        GridCache.read(grid)?.let {
            return it
        }
        return when (val choice = analyze(source, grid)) {
            Crop.Auto -> GridCache.read(grid)
            is Crop.Manual -> GridCache.read(grid) ?: choice.quad.perspective()
            Crop.Full -> null
        }
    }

    override fun render(source: File, grid: File, page: Page, limit: Int): Bitmap {
        val mesh =
            when (val crop = page.crop) {
                Crop.Auto -> recover(source, grid) ?: Quad.Full.perspective()
                Crop.Full -> Quad.Full.perspective()
                is Crop.Manual ->
                    if (crop.preserveCurves) {
                        recover(source, grid)?.adjusted(crop.quad) ?: crop.quad.perspective()
                    } else crop.quad.perspective()
            }
        val exposure =
            if (page.filter == Filter.SHADOW) correction.estimate(source, grid, page, mesh)
            else null
        val photo = decode(source, limit)
        val w = photo.width
        val h = photo.height
        val pixels = IntArray(w * h)
        photo.getPixels(pixels, 0, w, 0, 0, w, h)
        photo.recycle()
        val (width, height) = mesh.size(w, h)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Raster(pixels, w, h).render(mesh, page.filter, exposure) { y, row ->
            result.setPixels(row, 0, width, 0, y, width, 1)
        }
        if (page.turns == 0) return result
        val rotation = Matrix().apply { setRotate(page.turns * 90f) }
        return Bitmap.createBitmap(result, 0, 0, width, height, rotation, false).also {
            result.recycle()
        }
    }

    companion object {
        fun decode(source: File, limit: Int): Bitmap =
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                        val w = info.size.width
                        val h = info.size.height
                        if (minOf(w, h) < 2 || maxOf(w, h) > 65535) throw ScanFailure.BadImage()
                        val scale =
                            minOf(1.0, limit.toDouble() / maxOf(w, h), sqrt(8_000_000.0 / w / h))
                        decoder.setTargetSize(
                            maxOf(2, (w * scale).roundToInt()),
                            maxOf(2, (h * scale).roundToInt()),
                        )
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.isMutableRequired = true
                        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                    }
                    .also { bitmap ->
                        if (bitmap.hasAlpha())
                            Canvas(bitmap).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
                    }
            } catch (e: ImageDecoder.DecodeException) {
                throw ScanFailure.BadImage(e)
            }
    }
}
