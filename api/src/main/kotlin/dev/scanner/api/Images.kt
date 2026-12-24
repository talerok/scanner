package dev.scanner.api

import android.graphics.Bitmap
import dev.scanner.core.*
import java.io.File

/** The UI can adjust corners without depending on the inference or storage backend. */
interface Contour {
    val corners: Quad

    fun boundary(quad: Quad): List<Point>?
}

data class CropSource(val image: Bitmap, val auto: Contour?)

interface PageImages {
    suspend fun preview(page: Page, limit: Int = 1500): Bitmap

    suspend fun original(page: Page): CropSource
}

fun interface PdfImages {
    suspend fun renderPdf(doc: Document, page: Int, limit: Int): Bitmap
}

interface ImageProcessor {
    fun analyze(source: File, grid: File, hint: CaptureHint? = null): Crop

    fun render(source: File, grid: File, page: Page, limit: Int): Bitmap

    fun original(source: File, grid: File): CropSource
}
