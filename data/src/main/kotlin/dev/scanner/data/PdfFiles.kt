package dev.scanner.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import dev.scanner.api.*
import dev.scanner.core.*
import dev.scanner.pdf.JpegPdf
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class LocalPdfPublisher(
    private val files: ScanFiles,
    private val catalog: RoomCatalog,
    private val processor: ImageProcessor,
    private val cpu: CoroutineDispatcher,
    private val memory: Semaphore,
) : PdfPublisher {
    override suspend fun publish(
        draft: Draft,
        title: String,
        progress: (Int) -> Unit,
    ): Publication {
        if (catalog.load() != draft) throw ScanFailure.Conflict()
        val doc = Document(DocumentId(), title, System.currentTimeMillis(), draft.pages.size)
        val row = CleanupRow(doc.id.toString(), "document")
        val pending = files.partial(doc.id)
        val marker = withContext(Dispatchers.IO) { files.begin(row) }
        try {
            memory.withPermit {
                withContext(cpu) {
                    val job = coroutineContext.job
                    JpegPdf.write(pending) {
                        draft.pages.forEachIndexed { index, page ->
                            job.ensureActive()
                            progress(index + 1)
                            val image =
                                processor.render(
                                    files.source(page.id),
                                    files.grid(page.id),
                                    page,
                                    3400,
                                )
                            try {
                                add(image.width, image.height) {
                                    if (!image.compress(Bitmap.CompressFormat.JPEG, 95, it))
                                        throw IOException("JPEG")
                                }
                            } finally {
                                image.recycle()
                            }
                        }
                    }
                    if (!pending.renameTo(files.pdf(doc.id)))
                        throw IOException("Cannot publish PDF")
                }
            }
            return Publication(doc, catalog.publish(draft, doc))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ScanFailure) {
            throw e
        } catch (e: Exception) {
            throw ScanFailure.Export(e)
        } finally {
            withContext(Dispatchers.IO + NonCancellable) {
                if (catalog.published(doc) || files.remove(row)) marker.delete()
            }
        }
    }
}

internal class PdfReader(private val files: ScanFiles, io: CoroutineDispatcher) : PdfImages {
    private val worker = io.limitedParallelism(2)

    override suspend fun renderPdf(doc: Document, page: Int, limit: Int) =
        withContext(worker) {
            val descriptor =
                ParcelFileDescriptor.open(files.pdf(doc.id), ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRenderer(descriptor).use { renderer ->
                renderer.openPage(page).use { p ->
                    val scale = limit.toFloat() / maxOf(p.width, p.height)
                    val image =
                        createBitmap(
                            (p.width * scale).toInt().coerceAtLeast(1),
                            (p.height * scale).toInt().coerceAtLeast(1),
                        )
                    image.eraseColor(Color.WHITE)
                    p.render(image, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    image
                }
            }
        }
}
